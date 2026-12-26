package pers.neige.mobs.entity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import lombok.NonNull;
import lombok.val;
import org.jetbrains.annotations.Nullable;

/** 唯一持有 deaths.sqlite 的线程。入队锁从不覆盖 JDBC 或完成通知。 */
final class LedgerWriter implements AutoCloseable {
    interface Work {
        boolean run(@NonNull Connection db) throws SQLException;
    }
    interface Loader {
        void load(@NonNull Connection db, boolean create) throws SQLException;
    }

    private record Job(@NonNull Work work, int bytes, long since, @NonNull CompletableFuture<Boolean> result) {}
    private static final int LIMIT = 8192;
    private static final int BYTES = 16 << 20;
    static final int LIFE_LIMIT = 1 << 20;
    private final @NonNull ArrayBlockingQueue<Job> queue = new ArrayBlockingQueue<>(LIMIT);
    private final @NonNull Logger logger;
    private final @NonNull Thread thread;
    final @NonNull CompletableFuture<Void> started = new CompletableFuture<>();
    private volatile boolean stopped;
    private volatile boolean failed;
    private boolean sweep;
    private record Obsolete(@NonNull String type, @NonNull UUID generation) {}
    private final @NonNull ArrayDeque<Obsolete> obsolete = new ArrayDeque<>();
    private boolean pruneLegacy;
    private volatile long oldest;
    private volatile long commitNanos;
    private volatile int batchSize;
    private volatile int peak;
    private int bytes;
    private int claims;
    // 含已受理的新生。旧怪接管不受上限影响，删除只有在提交后才腾出名额。
    private volatile long lives;
    private int released;
    private volatile long rejected;
    private long cursor;

    LedgerWriter(@NonNull Path folder, boolean existing, @NonNull Logger logger, @NonNull Loader load) {
        this.logger = logger;
        thread = new Thread(() -> loop(folder, existing, load), "NeigeMobs-ledger");
        thread.setDaemon(true);
    }

    void start() {
        thread.start();
    }

    boolean ready() {
        return started.isDone() && !failed && !stopped;
    }

    boolean atCapacity() {
        return lives >= LIFE_LIMIT;
    }

    synchronized @NonNull CompletableFuture<Boolean> birth(int size, @NonNull Work work) {
        if (atCapacity()) {
            rejected++;
            throw new IllegalStateException("LEDGER_CAPACITY");
        }
        val result = submit(size, 0, false, work);
        lives++;
        return result;
    }

    synchronized void adopted() {
        lives++;
    }

    // 仅账本线程调用。
    void release(int rows) {
        released += rows;
    }

    private synchronized void committed(int total) {
        lives -= released;
        released = 0;
        bytes -= total;
    }

    synchronized @NonNull CompletableFuture<Boolean> submit(int size, int claimDelta, boolean required, @NonNull Work work) {
        // 每个已受理的死亡独占一个收尾名额。普通请求另留出 1/4 的空间用于释放和结算。
        int count = queue.size() + claims + claimDelta;
        if (!ready() || count >= (required ? LIMIT : LIMIT * 3 / 4)
                || size > (required ? BYTES : BYTES * 3 / 4) - bytes) {
            rejected++;
            if (required && ready()) failed = true;
            throw new IllegalStateException(ready() ? "LEDGER_BUSY" : "LEDGER_UNAVAILABLE");
        }
        val result = new CompletableFuture<Boolean>();
        bytes += size;
        claims += claimDelta;
        queue.add(new Job(work, size, System.nanoTime(), result));
        peak = Math.max(peak, queue.size());
        return result;
    }

    synchronized @NonNull com.google.gson.JsonObject status() {
        val result = new com.google.gson.JsonObject();
        result.addProperty("ready", ready());
        result.addProperty("failed", failed);
        result.addProperty("queued", queue.size());
        result.addProperty("bytes", bytes);
        result.addProperty("peak", peak);
        result.addProperty("claims", claims);
        result.addProperty("lives", lives);
        result.addProperty("life-limit", LIFE_LIMIT);
        result.addProperty("rejected", rejected);
        result.addProperty("last-batch", batchSize);
        result.addProperty("commit-nanos", commitNanos);
        val first = queue.peek();
        long since = oldest != 0 ? oldest : first == null ? 0 : first.since;
        result.addProperty("oldest-ms", since == 0 ? 0 : (System.nanoTime() - since) / 1_000_000);
        return result;
    }

    private void loop(@NonNull Path folder, boolean existing, @NonNull Loader load) {
        val batch = new ArrayList<Job>(256);
        val results = new boolean[256];
        try {
            val path = folder.resolve("deaths.sqlite");
            boolean create = Files.notExists(path);
            if (create && (existing || Files.exists(folder.resolve("version.txt")))) throw new SQLException("MISSING_LEDGER");
            if (!create && Files.size(path) == 0) throw new SQLException("EMPTY_LEDGER");
            try (val db = DriverManager.getConnection("jdbc:sqlite:" + path.toAbsolutePath());
                 val sql = db.createStatement()) {
                sql.execute("PRAGMA busy_timeout=5000");
                try (val mode = sql.executeQuery("PRAGMA journal_mode=WAL")) {
                    if (!mode.next() || !"wal".equalsIgnoreCase(mode.getString(1))) throw new SQLException("WAL_REQUIRED");
                }
                sql.execute("PRAGMA synchronous=FULL");
                try (val info = sql.executeQuery("SELECT sqlite_version(),synchronous FROM pragma_synchronous")) {
                    if (!info.next() || info.getInt(2) != 2) throw new SQLException("FULL_REQUIRED");
                    logger.info("NeigeMobs SQLite " + info.getString(1) + " WAL FULL");
                }
                db.setAutoCommit(false);
                try {
                    if (create) sql.execute("CREATE TABLE deaths(hi INTEGER,lo INTEGER,PRIMARY KEY(hi,lo)) WITHOUT ROWID");
                    else sql.executeQuery("SELECT hi,lo FROM deaths LIMIT 0").close();
                    if (!create) {
                        try (val rows = sql.executeQuery("PRAGMA quick_check")) {
                            if (!rows.next() || !"ok".equals(rows.getString(1))) throw new SQLException("DAMAGED_LEDGER");
                        }
                    }
                    load.load(db, create);
                    try (val rows = sql.executeQuery("SELECT COUNT(*) FROM mob_lives")) {
                        rows.next();
                        lives = rows.getLong(1);
                    }
                    db.commit();
                    sweep = true;
                    started.complete(null);
                    long warned = 0;
                    boolean nearLimit = false;
                    int batches = 0;
                    while (!stopped || !queue.isEmpty()) {
                        if (failed) throw new SQLException("LEDGER_OVERFLOW");
                        if (!nearLimit && lives >= LIFE_LIMIT * 9 / 10) {
                            nearLimit = true;
                            logger.warning("存活登记接近出生上限 " + lives + "/" + LIFE_LIMIT + "，请停服核对世界存档");
                        } else if (lives < LIFE_LIMIT * 8 / 10) nearLimit = false;
                        if (warned != rejected) {
                            warned = rejected;
                            logger.warning("账本已拒绝请求 " + warned);
                        }
                        if ((sweep || pruneLegacy || !obsolete.isEmpty()) && (queue.isEmpty() || batches >= 16)) {
                            collect(db);
                            db.commit();
                            committed(0);
                            batches = 0;
                            continue;
                        }
                        val first = queue.poll(50, TimeUnit.MILLISECONDS);
                        if (first == null) continue;
                        oldest = first.since;
                        batch.add(first);
                        long left = first.since + 1_000_000 - System.nanoTime();
                        if (left > 0) {
                            val second = queue.poll(left, TimeUnit.NANOSECONDS);
                            if (second != null) batch.add(second);
                        }
                        queue.drainTo(batch, results.length - batch.size());
                        long start = System.nanoTime();
                        int total = 0;
                        for (int i = 0; i < batch.size(); i++) {
                            val job = batch.get(i);
                            results[i] = job.work.run(db);
                            total += job.bytes;
                        }
                        db.commit();
                        batches++;
                        commitNanos = System.nanoTime() - start;
                        batchSize = batch.size();
                        oldest = 0;
                        committed(total);
                        for (int i = 0; i < batch.size(); i++) batch.get(i).result.complete(results[i]);
                        batch.clear();
                    }
                } catch (Throwable failure) {
                    db.rollback();
                    throw failure;
                }
            }
        } catch (Throwable failure) {
            synchronized (this) { failed = true; }
            started.completeExceptionally(failure);
            queue.drainTo(batch);
            for (val job : batch) job.result.completeExceptionally(failure);
            logger.log(Level.SEVERE, "怪物账本不可用，已暂停生成、恢复与结算。请检查磁盘、锁和备份后重启", failure);
        }
    }

    // 只由工作线程调用。行号分页，避免清除命令等待所有离线生命回收。
    void sweep(@Nullable String type, @NonNull UUID generation) {
        if (type != null && obsolete.size() < 512) {
            obsolete.add(new Obsolete(type, generation));
            return;
        }
        obsolete.clear();
        cursor = 0;
        sweep = true;
    }

    void pruneLegacy() {
        pruneLegacy = true;
    }

    private void collect(@NonNull Connection db) throws SQLException {
        val old = obsolete.peek();
        if (old != null) {
            int rows = update(db, "DELETE FROM mob_lives WHERE rowid IN (SELECT rowid FROM mob_lives "
                    + "WHERE mob=? AND generation=? LIMIT 512)", old.type, old.generation);
            release(rows);
            if (rows < 512) obsolete.remove();
            return;
        }
        if (pruneLegacy) {
            if (update(db, "DELETE FROM deaths WHERE (hi,lo) IN (SELECT hi,lo FROM deaths LIMIT 512)") > 0) return;
            if (update(db, "DELETE FROM legacy_seals WHERE (hi,lo) IN (SELECT hi,lo FROM legacy_seals LIMIT 512)") > 0) return;
            pruneLegacy = false;
        }
        long last;
        try (val sql = db.prepareStatement("SELECT MAX(rowid) FROM (SELECT rowid FROM mob_lives WHERE rowid>? ORDER BY rowid LIMIT 512)")) {
            sql.setLong(1, cursor);
            try (val rows = sql.executeQuery()) {
                last = rows.next() ? rows.getLong(1) : 0;
            }
        }
        if (last == 0) {
            sweep = false;
            return;
        }
        release(update(db, "DELETE FROM mob_lives WHERE rowid>? AND rowid<=? AND generation<>COALESCE("
                + "(SELECT value FROM generations WHERE mob=mob_lives.mob),(SELECT value FROM generations WHERE mob=''),?)",
                cursor, last, pers.neige.mobs.common.MobSnapshot.INITIAL_GENERATION));
        cursor = last;
    }

    static int update(@NonNull Connection db, @NonNull String query, @Nullable Object... args) throws SQLException {
        try (val sql = db.prepareStatement(query)) {
            for (int i = 0; i < args.length; i++) {
                val arg = args[i];
                sql.setObject(i + 1, arg instanceof UUID ? arg.toString() : arg);
            }
            return sql.executeUpdate();
        }
    }

    public void close() {
        synchronized (this) { stopped = true; }
        try {
            thread.join(5000);
            if (thread.isAlive()) logger.warning("怪物账本未在 5 秒内排空，请检查存储状态");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
