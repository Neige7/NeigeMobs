package pers.neige.mobs.entity;

import static pers.neige.mobs.entity.LedgerWriter.update;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.common.MobSnapshot;

/** 运行期只锁定内存中的占位、世代和入队顺序。写失败时停止使用推测状态，重启后以已提交数据为准。 */
final class SpawnLedger implements AutoCloseable {
    record Key(@NonNull UUID world, @NonNull String id) {}
    record Slot(@NonNull Key point, @NonNull Key group, int cost) {}
    record Usage(int reserved, int live, int waiting) {
        int total() { return reserved + live + waiting; }
    }
    record Change(@NonNull String key, @NonNull String json, boolean tracking) {
        int bytes() { return 128 + (key.length() + json.length()) * 2; }
        void write(@NonNull Connection db) throws SQLException {
            update(db, "INSERT OR REPLACE INTO encounters VALUES(?,?,?)", key, json, tracking ? 1 : 0);
        }
    }

    private final @NonNull Map<Key, Usage> usage = new HashMap<>();
    private final @NonNull Map<UUID, Slot> slots = new HashMap<>();
    private final @NonNull Set<UUID> live = new HashSet<>();
    private final @NonNull Map<UUID, String> types = new HashMap<>();
    private final @NonNull Map<String, Set<UUID>> byType = new HashMap<>();
    private final @NonNull Map<String, UUID> generations = new HashMap<>();
    private @NonNull CompletableFuture<Boolean> lastRotation = CompletableFuture.completedFuture(true);
    private final @NonNull Map<Key, Long> cooldowns = new HashMap<>();
    final @NonNull Map<String, String> encounters = new HashMap<>();
    final @NonNull Map<UUID, String> owners = new HashMap<>();
    final @NonNull LedgerWriter writer;
    // 以下两个字段仅由工作线程使用，旧 UUID 例外与新怪死亡完全分开。
    private boolean legacy;
    private int exceptions;

    SpawnLedger(@NonNull Path folder, boolean existing, @NonNull Logger logger) {
        this(folder, existing, logger, List.of());
    }

    SpawnLedger(@NonNull Path folder, boolean existing, @NonNull Logger logger, @NonNull List<UUID> worlds) {
        writer = new LedgerWriter(folder, existing, logger, (db, create) -> {
            load(db, create, logger);
            for (val world : worlds) update(db, "INSERT OR IGNORE INTO ledger_worlds VALUES(?)", world);
        });
        writer.start();
    }

    private void load(@NonNull Connection db, boolean create, @NonNull Logger logger) throws SQLException {
        try (val sql = db.createStatement()) {
            int version;
            try (val rows = sql.executeQuery("PRAGMA user_version")) {
                if (!rows.next()) throw new SQLException("MISSING_LEDGER_VERSION");
                version = rows.getInt(1);
            }
            if (version != 0 && version != 4) throw new SQLException("UNKNOWN_LEDGER " + version);
            sql.execute("CREATE TABLE IF NOT EXISTS ledger_worlds (world TEXT PRIMARY KEY) WITHOUT ROWID");
            if (version == 0) {
                sql.execute("CREATE TABLE mob_lives(hi INTEGER,lo INTEGER,mob TEXT NOT NULL,generation TEXT NOT NULL,"
                        + "claim TEXT,PRIMARY KEY(hi,lo))");
                sql.execute("CREATE INDEX lives_type ON mob_lives(mob,generation)");
                sql.execute("CREATE INDEX pending_claims ON mob_lives(claim) WHERE claim IS NOT NULL");
                sql.execute("CREATE TABLE legacy_seals(hi INTEGER,lo INTEGER,forced INTEGER,PRIMARY KEY(hi,lo)) WITHOUT ROWID");
                sql.execute("CREATE TABLE migration(legacy INTEGER NOT NULL)");
                update(db, "INSERT INTO migration VALUES(?)", create ? 0 : 1);
                sql.execute("CREATE TABLE IF NOT EXISTS occupants (hi INTEGER,lo INTEGER,world TEXT,point TEXT,army TEXT,cost INTEGER,"
                        + "mob TEXT,PRIMARY KEY(hi,lo)) WITHOUT ROWID");
                try (val columns = sql.executeQuery("SELECT 1 FROM pragma_table_info('occupants') WHERE name='mob'")) {
                    if (!columns.next()) update(db, "ALTER TABLE occupants ADD COLUMN mob TEXT");
                }
                sql.execute("CREATE INDEX IF NOT EXISTS occupants_mob ON occupants(mob)");
                sql.execute("CREATE TABLE IF NOT EXISTS generations (mob TEXT PRIMARY KEY, value TEXT NOT NULL) WITHOUT ROWID");
                sql.execute("CREATE TABLE IF NOT EXISTS cooldowns (world TEXT,point TEXT,expires INTEGER,PRIMARY KEY(world,point)) WITHOUT ROWID");
                sql.execute("CREATE TABLE IF NOT EXISTS encounters (id TEXT PRIMARY KEY,state TEXT NOT NULL,tracking INTEGER NOT NULL) WITHOUT ROWID");
                sql.execute("DELETE FROM occupants WHERE EXISTS (SELECT 1 FROM deaths WHERE deaths.hi=occupants.hi AND deaths.lo=occupants.lo)");
                sql.execute("PRAGMA user_version=4");
            }
            try (val rows = sql.executeQuery("SELECT legacy,(SELECT count(*) FROM legacy_seals WHERE forced=1) FROM migration")) {
                if (!rows.next()) throw new SQLException("MISSING_MIGRATION");
                legacy = rows.getBoolean(1);
                exceptions = rows.getInt(2);
                if (!legacy) writer.pruneLegacy();
            }
            // 未决死亡可能已经产生原版副作用。无奖励关闭，随后在同一事务核对遭遇成员。
            sql.execute("DELETE FROM occupants WHERE (hi,lo) IN (SELECT hi,lo FROM mob_lives WHERE claim IS NOT NULL)");
            int abandoned = sql.executeUpdate("DELETE FROM mob_lives WHERE claim IS NOT NULL");
            if (abandoned > 0) logger.warning("上次中断的死亡预留 " + abandoned + " 个，按无奖励移除处理");
            try (val rows = sql.executeQuery("SELECT mob,value FROM generations")) {
                while (rows.next()) generations.put(rows.getString(1), UUID.fromString(rows.getString(2)));
            }
            sql.execute("DELETE FROM cooldowns WHERE expires <= " + System.currentTimeMillis());
            try (val rows = sql.executeQuery("SELECT hi,lo,world,point,army,cost,mob FROM occupants")) {
                while (rows.next()) {
                    val world = UUID.fromString(rows.getString(3));
                    val slot = new Slot(new Key(world, rows.getString(4)), new Key(world, rows.getString(5)), rows.getInt(6));
                    if (slot.cost <= 0) throw new SQLException("INVALID_SLOT");
                    val id = new UUID(rows.getLong(1), rows.getLong(2));
                    slots.put(id, slot);
                    if (rows.getString(7) != null) index(id, rows.getString(7));
                    adjust(slot.group, 0, 0, slot.cost);
                }
            }
            try (val rows = sql.executeQuery("SELECT world,point,expires FROM cooldowns")) {
                while (rows.next()) cooldowns.put(new Key(UUID.fromString(rows.getString(1)), rows.getString(2)), rows.getLong(3));
            }
            try (val rows = sql.executeQuery("SELECT id,state FROM encounters")) {
                while (rows.next()) encounters.put(rows.getString(1), rows.getString(2));
            }
            Encounters.recover(this, db);
        }
    }

    private void index(@NonNull UUID id, @NonNull String type) {
        types.put(id, type);
        byType.computeIfAbsent(type, ignored -> new HashSet<>()).add(id);
    }

    synchronized @NonNull Usage usage(@NonNull Key group) {
        return usage.getOrDefault(group, new Usage(0, 0, 0));
    }

    private void adjust(@NonNull Key group, int reserved, int active, int waiting) {
        val old = usage(group);
        val next = new Usage(old.reserved + reserved, old.live + active, old.waiting + waiting);
        if (next.total() == 0) usage.remove(group);
        else usage.put(group, next);
    }

    synchronized boolean cooling(@NonNull Key point, long now) {
        val until = cooldowns.get(point);
        if (until == null) return false;
        if (until > now) return true;
        cooldowns.remove(point);
        return false;
    }

    synchronized @Nullable Reservation reserve(@NonNull Slot slot, int capacity, long now) {
        if (slot.cost <= 0 || !slot.point.world.equals(slot.group.world)) throw new IllegalArgumentException("INVALID_SLOT");
        if (!writer.ready() || cooling(slot.point, now) || slot.cost > capacity - usage(slot.group).total()) return null;
        adjust(slot.group, slot.cost, 0, 0);
        return new Reservation(slot);
    }

    @RequiredArgsConstructor
    final class Reservation implements AutoCloseable {
        private final @NonNull Slot slot;
        private boolean done;

        public void close() {
            synchronized (SpawnLedger.this) {
                if (!done) adjust(slot.group, -slot.cost, 0, 0);
                done = true;
            }
        }
    }

    synchronized @Nullable Slot slot(@NonNull UUID id) {
        return slots.get(id);
    }

    synchronized @NonNull UUID generation(@NonNull String type) {
        return generations.getOrDefault(type, generations.getOrDefault("", MobSnapshot.INITIAL_GENERATION));
    }

    synchronized boolean current(@NonNull MobSnapshot mob) {
        return generation(mob.getType()).equals(mob.getGeneration());
    }

    synchronized @NonNull CompletableFuture<Boolean> rotation() {
        return lastRotation;
    }

    private static void insert(@NonNull Connection db, @NonNull MobSnapshot mob) throws SQLException {
        val id = mob.getUuid();
        update(db, "INSERT INTO mob_lives VALUES(?,?,?,?,NULL)", id.getMostSignificantBits(), id.getLeastSignificantBits(),
                mob.getType(), mob.getGeneration());
    }

    synchronized @NonNull CompletableFuture<Boolean> birth(@NonNull MobSnapshot mob, @Nullable Reservation reservation,
                                                           @Nullable Change change) {
        val id = mob.getUuid();
        if (reservation != null && reservation.done || slots.containsKey(id)) throw new IllegalStateException("DUPLICATE_CONFIRM");
        if (!current(mob)) return CompletableFuture.completedFuture(false);
        val slot = reservation == null ? null : reservation.slot;
        val result = writer.birth(1024 + (change == null ? 0 : change.bytes()), db -> {
            insert(db, mob);
            if (slot != null) update(db, "INSERT INTO occupants VALUES(?,?,?,?,?,?,?)", id.getMostSignificantBits(),
                    id.getLeastSignificantBits(), slot.point.world, slot.point.id, slot.group.id, slot.cost, mob.getType());
            if (change != null) change.write(db);
            return true;
        });
        if (reservation != null) {
            reservation.done = true;
            slots.put(id, slot);
            index(id, mob.getType());
            live.add(id);
            adjust(slot.group, -slot.cost, slot.cost, 0);
        }
        if (change != null) encounters.put(change.key, change.json);
        return result;
    }

    synchronized @NonNull CompletableFuture<Boolean> restore(@NonNull MobSnapshot mob, boolean old) {
        val id = mob.getUuid();
        long hi = id.getMostSignificantBits(), lo = id.getLeastSignificantBits();
        if (!current(mob)) return CompletableFuture.completedFuture(false);
        boolean identify = slots.containsKey(id) && !types.containsKey(id);
        val result = writer.submit(512, 0, false, db -> {
            try (val sql = db.prepareStatement("SELECT mob,generation,claim FROM mob_lives WHERE hi=? AND lo=?")) {
                sql.setLong(1, hi);
                sql.setLong(2, lo);
                try (val rows = sql.executeQuery()) {
                    if (rows.next()) return mob.getType().equals(rows.getString(1))
                            && mob.getGeneration().toString().equals(rows.getString(2)) && rows.getString(3) == null;
                }
            }
            if (!old || !legacy || update(db, "INSERT OR IGNORE INTO legacy_seals SELECT ?,?,0 "
                    + "WHERE NOT EXISTS (SELECT 1 FROM deaths WHERE hi=? AND lo=?)", hi, lo, hi, lo) != 1) return false;
            insert(db, mob);
            writer.adopted();
            if (identify) update(db, "UPDATE occupants SET mob=? WHERE hi=? AND lo=?", mob.getType(), hi, lo);
            return true;
        });
        if (identify) index(id, mob.getType());
        return result;
    }

    synchronized @NonNull CompletableFuture<Boolean> claim(@NonNull MobSnapshot mob, @NonNull UUID op) {
        val id = mob.getUuid();
        if (!current(mob)) throw new IllegalStateException("STALE_LIFE");
        return writer.submit(512, 1, false, db -> {
            if (update(db, "UPDATE mob_lives SET claim=? WHERE hi=? AND lo=? AND mob=? AND generation=? AND claim IS NULL",
                    op, id.getMostSignificantBits(), id.getLeastSignificantBits(), mob.getType(), mob.getGeneration()) != 1) {
                throw new SQLException("LOST_LIFE " + id);
            }
            return true;
        });
    }

    synchronized @NonNull CompletableFuture<Boolean> cancel(@NonNull UUID id, @NonNull UUID op) {
        return writer.submit(256, -1, true, db -> {
            if (update(db, "UPDATE mob_lives SET claim=NULL WHERE hi=? AND lo=? AND claim=?",
                    id.getMostSignificantBits(), id.getLeastSignificantBits(), op) != 1) throw new SQLException("LOST_CLAIM " + id);
            return true;
        });
    }

    synchronized @NonNull CompletableFuture<Boolean> finish(@NonNull UUID id, @Nullable UUID op, long expires,
                                                            @Nullable Change change) {
        val slot = slots.get(id);
        long hi = id.getMostSignificantBits(), lo = id.getLeastSignificantBits();
        val result = writer.submit(512 + (change == null ? 0 : change.bytes()), op == null ? 0 : -1, true, db -> {
            int deleted = update(db, "DELETE FROM mob_lives WHERE hi=? AND lo=? AND claim IS ?", hi, lo, op);
            if (deleted == 0 && op != null) throw new SQLException("LOST_CLAIM " + id);
            writer.release(deleted);
            if (slot != null) {
                update(db, "DELETE FROM occupants WHERE hi=? AND lo=?", hi, lo);
                if (expires > 0) update(db, "INSERT INTO cooldowns VALUES(?,?,?) ON CONFLICT(world,point)"
                        + " DO UPDATE SET expires=MAX(expires,excluded.expires)", slot.point.world, slot.point.id, expires);
            }
            if (change != null) change.write(db);
            return deleted != 0;
        });
        if (slot != null && expires > 0) cooldowns.merge(slot.point, expires, Math::max);
        forget(id);
        if (change != null) encounters.put(change.key, change.json);
        return result;
    }

    synchronized @NonNull List<UUID> members(@Nullable UUID id, @Nullable String type) {
        if (id != null) return List.of(id);
        if (type == null) return List.copyOf(owners.keySet());
        return byType.getOrDefault(type, Set.of()).stream().filter(owners::containsKey).toList();
    }

    synchronized @NonNull CompletableFuture<Boolean> invalidate(@Nullable UUID id, @Nullable String type,
                                                                @NonNull List<Change> changes) {
        val key = type == null ? "" : type;
        val previous = generation(key);
        boolean knownSlot = id != null && slots.containsKey(id);
        val next = UUID.randomUUID();
        long size = 512 + changes.stream().mapToLong(Change::bytes).sum();
        if (size > Integer.MAX_VALUE) throw new IllegalStateException("LEDGER_BUSY");
        val result = writer.submit((int) size, 0, false, db -> {
            if (id != null) {
                long hi = id.getMostSignificantBits(), lo = id.getLeastSignificantBits();
                int deleted = update(db, "DELETE FROM mob_lives WHERE hi=? AND lo=?", hi, lo);
                writer.release(deleted);
                if (deleted == 0 && legacy) {
                    if (knownSlot) update(db, "INSERT OR IGNORE INTO legacy_seals VALUES(?,?,0)", hi, lo);
                    else {
                        if (exceptions >= 65536) return false;
                        exceptions += update(db, "INSERT OR IGNORE INTO legacy_seals VALUES(?,?,1)", hi, lo);
                    }
                }
                update(db, "DELETE FROM occupants WHERE hi=? AND lo=?", hi, lo);
            } else {
                if (type == null) {
                    update(db, "DELETE FROM generations");
                    update(db, "DELETE FROM occupants");
                    update(db, "UPDATE migration SET legacy=0");
                    legacy = false;
                    writer.pruneLegacy();
                } else update(db, "DELETE FROM occupants WHERE mob=?", type);
                update(db, "INSERT OR REPLACE INTO generations VALUES(?,?)", key, next);
                writer.sweep(type, previous);
            }
            for (val change : changes) change.write(db);
            return true;
        });
        if (id != null) forget(id);
        else {
            lastRotation = result;
            if (type == null) {
                generations.clear();
                slots.clear();
                types.clear();
                byType.clear();
                live.clear();
                usage.values().removeIf(value -> value.reserved == 0);
                usage.replaceAll((group, value) -> new Usage(value.reserved, 0, 0));
            } else {
                val members = byType.remove(type);
                if (members != null) members.forEach(this::forget);
            }
            generations.put(key, next);
        }
        for (val change : changes) encounters.put(change.key, change.json);
        return result;
    }

    synchronized void loaded(@NonNull UUID id, boolean active) {
        val slot = slots.get(id);
        if (slot == null) return;
        if (active ? live.add(id) : live.remove(id)) {
            int delta = active ? slot.cost : -slot.cost;
            adjust(slot.group, 0, delta, -delta);
        }
    }

    private void forget(@NonNull UUID id) {
        val slot = slots.remove(id);
        if (slot == null) return;
        val type = types.remove(id);
        val members = byType.get(type);
        if (members != null && members.remove(id) && members.isEmpty()) byType.remove(type);
        if (live.remove(id)) adjust(slot.group, 0, -slot.cost, 0);
        else adjust(slot.group, 0, 0, -slot.cost);
    }

    public void close() {
        writer.close();
    }
}
