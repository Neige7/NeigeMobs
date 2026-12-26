package pers.neige.mobs.entity;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.common.MobSnapshot;

/** 同一后端的各区域只在预留、结算和恢复时进入此锁，不在锁内生成实体。 */
final class SpawnLedger implements AutoCloseable {
    record Key(@NonNull UUID world, @NonNull String id) {}
    record Slot(@NonNull Key point, @NonNull Key group, int cost) {}
    record Usage(int reserved, int live, int waiting) {
        int total() { return reserved + live + waiting; }
    }

    private final @NonNull Map<Key, Usage> usage = new HashMap<>();
    private final @NonNull Map<UUID, Slot> slots = new HashMap<>();
    private final @NonNull Set<UUID> live = new HashSet<>();
    private final @NonNull Set<UUID> untyped = new HashSet<>();
    private final @NonNull Map<String, UUID> generations = new HashMap<>();
    private final @NonNull Map<Key, Long> cooldowns = new HashMap<>();
    private final @NonNull Connection db;

    SpawnLedger(@NonNull Path folder) throws SQLException {
        db = DriverManager.getConnection("jdbc:sqlite:" + folder.resolve("deaths.sqlite").toAbsolutePath());
        try (val sql = db.createStatement()) {
            sql.execute("PRAGMA synchronous=NORMAL");
            sql.execute("CREATE TABLE IF NOT EXISTS occupants (hi INTEGER,lo INTEGER,world TEXT,point TEXT,army TEXT,cost INTEGER,"
                    + "mob TEXT,PRIMARY KEY(hi,lo)) WITHOUT ROWID");
            // 旧占位可能来自随机池，只能等实际实体出现后补全类型。
            try (val columns = sql.executeQuery("SELECT 1 FROM pragma_table_info('occupants') WHERE name='mob'")) {
                if (!columns.next()) sql.execute("ALTER TABLE occupants ADD COLUMN mob TEXT");
            }
            sql.execute("CREATE INDEX IF NOT EXISTS occupants_mob ON occupants(mob)");
            sql.execute("CREATE TABLE IF NOT EXISTS generations (mob TEXT PRIMARY KEY, value TEXT NOT NULL) WITHOUT ROWID");
            try (val rows = sql.executeQuery("SELECT mob,value FROM generations")) {
                while (rows.next()) generations.put(rows.getString(1), UUID.fromString(rows.getString(2)));
            }
            sql.execute("CREATE TABLE IF NOT EXISTS cooldowns (world TEXT,point TEXT,expires INTEGER,"
                    + "PRIMARY KEY(world,point)) WITHOUT ROWID");
            sql.execute("CREATE TABLE IF NOT EXISTS encounters (id TEXT PRIMARY KEY,state TEXT NOT NULL,tracking INTEGER NOT NULL) WITHOUT ROWID");
            sql.execute("DELETE FROM occupants WHERE EXISTS (SELECT 1 FROM deaths WHERE deaths.hi=occupants.hi AND deaths.lo=occupants.lo)");
            sql.execute("DELETE FROM cooldowns WHERE expires <= " + System.currentTimeMillis());
            try (val rows = sql.executeQuery("SELECT hi,lo,world,point,army,cost,mob FROM occupants")) {
                while (rows.next()) {
                    val world = UUID.fromString(rows.getString(3));
                    val slot = new Slot(new Key(world, rows.getString(4)), new Key(world, rows.getString(5)), rows.getInt(6));
                    if (slot.cost <= 0) throw new SQLException("INVALID_SLOT");
                    val id = new UUID(rows.getLong(1), rows.getLong(2));
                    slots.put(id, slot);
                    if (rows.getString(7) == null) untyped.add(id);
                    update(slot.group, 0, 0, slot.cost);
                }
            }
            try (val rows = sql.executeQuery("SELECT world,point,expires FROM cooldowns")) {
                while (rows.next()) cooldowns.put(new Key(UUID.fromString(rows.getString(1)), rows.getString(2)), rows.getLong(3));
            }
        } catch (SQLException | RuntimeException error) {
            db.close();
            throw error;
        }
    }

    synchronized @NonNull Usage usage(@NonNull Key group) {
        return usage.getOrDefault(group, new Usage(0, 0, 0));
    }

    private void update(@NonNull Key group, int reserved, int active, int waiting) {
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
        if (cooling(slot.point, now) || slot.cost > capacity - usage(slot.group).total()) return null;
        update(slot.group, slot.cost, 0, 0);
        return new Reservation(slot);
    }

    @RequiredArgsConstructor
    final class Reservation implements AutoCloseable {
        private final @NonNull Slot slot;
        private boolean done;

        boolean confirm(@NonNull MobSnapshot mob) throws SQLException {
            synchronized (SpawnLedger.this) {
                val id = mob.getUuid();
                if (done || slots.containsKey(id)) throw new IllegalStateException("DUPLICATE_CONFIRM");
                if (!current(mob)) return false;
                try (val sql = db.prepareStatement("INSERT INTO occupants SELECT ?,?,?,?,?,?,? "
                        + "WHERE NOT EXISTS (SELECT 1 FROM deaths WHERE hi=? AND lo=?)")) {
                    sql.setLong(1, id.getMostSignificantBits());
                    sql.setLong(2, id.getLeastSignificantBits());
                    sql.setString(3, slot.point.world.toString());
                    sql.setString(4, slot.point.id);
                    sql.setString(5, slot.group.id);
                    sql.setInt(6, slot.cost);
                    sql.setString(7, mob.getType());
                    sql.setLong(8, id.getMostSignificantBits());
                    sql.setLong(9, id.getLeastSignificantBits());
                    if (sql.executeUpdate() == 0) return false;
                }
                slots.put(id, slot);
                live.add(id);
                update(slot.group, -slot.cost, slot.cost, 0);
                done = true;
                return true;
            }
        }

        public void close() {
            synchronized (SpawnLedger.this) {
                if (!done) update(slot.group, -slot.cost, 0, 0);
                done = true;
            }
        }
    }

    synchronized @Nullable Slot slot(@NonNull UUID id) {
        return slots.get(id);
    }

    synchronized void identify(@NonNull MobSnapshot mob) throws SQLException {
        val id = mob.getUuid();
        if (!untyped.contains(id)) return;
        try (val sql = db.prepareStatement("UPDATE occupants SET mob=? WHERE hi=? AND lo=?")) {
            sql.setString(1, mob.getType());
            sql.setLong(2, id.getMostSignificantBits());
            sql.setLong(3, id.getLeastSignificantBits());
            sql.executeUpdate();
        }
        untyped.remove(id);
    }

    // 空键是全服默认值。按类型清除只覆盖一个键，全服清除同时废弃全部覆盖值。
    synchronized @NonNull UUID generation(@NonNull String type) {
        return generations.getOrDefault(type, generations.getOrDefault("", MobSnapshot.INITIAL_GENERATION));
    }

    synchronized boolean current(@NonNull MobSnapshot mob) {
        return generation(mob.getType()).equals(mob.getGeneration());
    }

    /** 同一事务标记失效并释放占位。全服清除时不物化已卸载的占位 UUID。 */
    synchronized @NonNull List<UUID> invalidate(@Nullable UUID id, @Nullable String type) throws SQLException {
        boolean all = id == null && type == null;
        val released = new ArrayList<UUID>();
        val key = type == null ? "" : type;
        val next = id == null ? UUID.randomUUID() : null;
        db.setAutoCommit(false);
        try {
            if (id != null) {
                try (val sql = db.prepareStatement("INSERT OR IGNORE INTO deaths(hi,lo) VALUES(?,?)")) {
                    sql.setLong(1, id.getMostSignificantBits());
                    sql.setLong(2, id.getLeastSignificantBits());
                    sql.executeUpdate();
                }
            } else {
                if (all) {
                    try (val sql = db.createStatement()) {
                        sql.executeUpdate("DELETE FROM generations");
                        sql.executeUpdate("DELETE FROM occupants");
                    }
                }
                try (val sql = db.prepareStatement("INSERT OR REPLACE INTO generations VALUES(?,?)")) {
                    sql.setString(1, key);
                    sql.setString(2, next.toString());
                    sql.executeUpdate();
                }
            }
            if (!all) {
                val filter = id != null ? "hi=? AND lo=?" : "mob=?";
                try (val sql = db.prepareStatement("DELETE FROM occupants WHERE " + filter + " RETURNING hi,lo")) {
                    if (id != null) {
                        sql.setLong(1, id.getMostSignificantBits());
                        sql.setLong(2, id.getLeastSignificantBits());
                    } else sql.setString(1, type);
                    try (val rows = sql.executeQuery()) {
                        while (rows.next()) released.add(new UUID(rows.getLong(1), rows.getLong(2)));
                    }
                }
            }
            db.commit();
        } catch (SQLException failure) {
            db.rollback();
            throw failure;
        } finally {
            db.setAutoCommit(true);
        }
        if (all) {
            generations.clear();
            slots.clear();
            live.clear();
            untyped.clear();
            usage.values().removeIf(value -> value.reserved == 0);
            usage.replaceAll((group, value) -> new Usage(value.reserved, 0, 0));
        } else released.forEach(this::forget);
        if (id == null) generations.put(key, next);
        return released;
    }

    synchronized void loaded(@NonNull UUID id, boolean active) {
        val slot = slots.get(id);
        if (slot == null) return;
        if (active ? live.add(id) : live.remove(id)) {
            int delta = active ? slot.cost : -slot.cost;
            update(slot.group, 0, delta, -delta);
        }
    }

    synchronized boolean release(@NonNull UUID id, long expires) throws SQLException {
        val slot = slots.get(id);
        if (slot == null) return false;
        db.setAutoCommit(false);
        try (val sql = db.prepareStatement("DELETE FROM occupants WHERE hi=? AND lo=?")) {
            sql.setLong(1, id.getMostSignificantBits());
            sql.setLong(2, id.getLeastSignificantBits());
            sql.executeUpdate();
            if (expires > 0) {
                try (val timer = db.prepareStatement("INSERT INTO cooldowns VALUES(?,?,?) ON CONFLICT(world,point)"
                        + " DO UPDATE SET expires=MAX(expires,excluded.expires)")) {
                    timer.setString(1, slot.point.world.toString());
                    timer.setString(2, slot.point.id);
                    timer.setLong(3, expires);
                    timer.executeUpdate();
                }
            }
            db.commit();
        } catch (SQLException failure) {
            db.rollback();
            throw failure;
        } finally {
            db.setAutoCommit(true);
        }
        if (expires > 0) cooldowns.merge(slot.point, expires, Math::max);
        forget(id);
        return true;
    }

    private void forget(@NonNull UUID id) {
        val slot = slots.remove(id);
        untyped.remove(id);
        if (live.remove(id)) update(slot.group, 0, -slot.cost, 0);
        else update(slot.group, 0, 0, -slot.cost);
    }

    synchronized @NonNull Map<String, String> tracking() throws SQLException {
        val result = new HashMap<String, String>();
        try (val sql = db.createStatement(); val rows = sql.executeQuery("SELECT id,state FROM encounters WHERE tracking=1")) {
            while (rows.next()) result.put(rows.getString(1), rows.getString(2));
        }
        return result;
    }

    synchronized @Nullable String encounter(@NonNull String key) throws SQLException {
        try (val sql = db.prepareStatement("SELECT state FROM encounters WHERE id=?")) {
            sql.setString(1, key);
            try (val rows = sql.executeQuery()) {
                return rows.next() ? rows.getString(1) : null;
            }
        }
    }

    synchronized void saveEncounter(@NonNull String key, @NonNull String state, boolean tracking) throws SQLException {
        try (val sql = db.prepareStatement("INSERT OR REPLACE INTO encounters VALUES(?,?,?)")) {
            sql.setString(1, key);
            sql.setString(2, state);
            sql.setBoolean(3, tracking);
            sql.executeUpdate();
        }
    }

    public synchronized void close() throws SQLException {
        db.close();
    }
}
