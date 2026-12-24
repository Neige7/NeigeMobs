package pers.neige.mobs.variable;

import com.germmc.mysqlsafermodified.storage.implementation.StorageImplementation;
import com.germmc.mysqlsafermodified.storage.implementation.sql.LockDao;
import com.germmc.mysqlsafermodified.utils.UUIDUtils;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.NonNull;
import lombok.Value;
import lombok.val;
import org.bukkit.plugin.Plugin;
import pers.neige.mobs.entity.MobVariables;

/** 本服键使用 MySQLSaferModified 当前持锁后端的 UUID，共享键使用独立分区。 */
final class PlayerStorage extends StorageImplementation {
    private static final byte @NonNull [] ZERO = new byte[16];
    private static final @NonNull String LOCK = "SELECT server_uuid FROM mysqlsafer_m_v2 WHERE player_uuid=? "
            + "AND lock_time > CURRENT_TIMESTAMP - INTERVAL 61 SECOND FOR UPDATE";
    private final @NonNull String select = statementProcessor.apply("SELECT backend,name,number,expires,boot,`type`,`text`,`flag` FROM "
            + "`{prefix}_variables` WHERE player_uuid=? AND backend IN (?,?)");
    private final @NonNull String upsert = statementProcessor.apply("INSERT INTO `{prefix}_variables` "
            + "(player_uuid,backend,name,number,expires,boot,`type`,`text`,`flag`) VALUES(?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE "
            + "number=VALUES(number),expires=VALUES(expires),boot=VALUES(boot),`type`=VALUES(`type`),"
            + "`text`=VALUES(`text`),`flag`=VALUES(`flag`)");
    private final @NonNull String delete = statementProcessor.apply("DELETE FROM `{prefix}_variables` "
            + "WHERE player_uuid=? AND backend=? AND name=?");
    private final byte @NonNull [] boot;

    PlayerStorage(@NonNull Plugin plugin, @NonNull UUID session) throws SQLException {
        super(plugin, "neigemobs");
        boot = UUIDUtils.bytesFromUuid(session);
        // 前置初始化异常只写日志，启用时再验证表确实可读。
        try (val connection = getConnectionFactory().getConnection(); val statement = connection.createStatement()) {
            val table = statementProcessor.apply("`{prefix}_variables`");
            val columns = new java.util.HashSet<String>();
            try (val rows = statement.executeQuery("SELECT * FROM " + table + " WHERE 1=0")) {
                val meta = rows.getMetaData();
                for (int i = 1; i <= meta.getColumnCount(); i++) columns.add(meta.getColumnName(i));
            }
            for (val field : Map.of("type", "VARCHAR(8) NULL", "text", "TEXT NULL", "flag", "TINYINT NOT NULL DEFAULT 0").entrySet()) {
                if (columns.contains(field.getKey())) continue;
                try {
                    statement.execute("ALTER TABLE " + table + " ADD COLUMN `" + field.getKey() + "` " + field.getValue());
                } catch (SQLException error) {
                    if (error.getErrorCode() != 1060) throw error; // 同库其他后端可能刚补齐该列。
                }
            }
            statement.executeQuery(statementProcessor.apply(
                    "SELECT player_uuid,backend,name,number,expires,boot,`type`,`text`,`flag` FROM `{prefix}_variables` WHERE 1=0")).close();
        }
    }

    static final class LockLost extends SQLException {
        LockLost() {
            super("LOCK_LOST");
        }
    }

    @Value
    static class Loaded {
        byte @NonNull [] backend;
        @NonNull ChangeBatch data;
    }

    private static byte @NonNull [] locked(@NonNull Connection connection, byte @NonNull [] player) throws SQLException {
        try (val lock = connection.prepareStatement(LOCK)) {
            lock.setBytes(1, player);
            try (val rows = lock.executeQuery()) {
                if (!rows.next()) throw new LockLost();
                val owner = rows.getBytes(1);
                if (Arrays.equals(owner, ZERO)) throw new LockLost();
                return owner;
            }
        }
    }

    @NonNull Loaded load(@NonNull UUID id) throws SQLException {
        val player = UUIDUtils.bytesFromUuid(id);
        val rows = new HashMap<String, MobVariables.Value>();
        val stale = new java.util.ArrayList<String>();
        byte[] backend;
        try (val connection = getConnectionFactory().getConnection()) {
            connection.setAutoCommit(false);
            try {
                backend = locked(connection, player);
                try (val query = connection.prepareStatement(select)) {
                    query.setBytes(1, player);
                    query.setBytes(2, backend);
                    query.setBytes(3, ZERO);
                    try (val rs = query.executeQuery()) {
                        long now = System.currentTimeMillis();
                        while (rs.next()) {
                            val key = rs.getString(2);
                            boolean session = key.startsWith("s/");
                            boolean shared = key.startsWith("g/");
                            if (shared != Arrays.equals(ZERO, rs.getBytes(1)) || !(session || shared || key.startsWith("l/"))) {
                                throw new SQLException("INVALID_PARTITION");
                            }
                            val value = switch (java.util.Objects.toString(rs.getString("type"), "number")) {
                                case "number" -> new MobVariables.Value(rs.getDouble(3), session ? "session" : "persistent", rs.getLong(4));
                                case "text" -> new MobVariables.Value(rs.getString("text"), session ? "session" : "persistent", rs.getLong(4));
                                case "boolean" -> new MobVariables.Value(rs.getBoolean("flag"), session ? "session" : "persistent", rs.getLong(4));
                                default -> throw new SQLException("INVALID_VARIABLE");
                            };
                            if (value.getExpiresAt() < 0) throw new SQLException("INVALID_VARIABLE");
                            rows.put(key, value);
                            if (value.expired(now) || session && !Arrays.equals(rs.getBytes(5), boot)) stale.add(key);
                        }
                    }
                }
                connection.commit();
            } catch (SQLException | RuntimeException failure) {
                connection.rollback();
                throw failure;
            }
        }
        if (!LockDao.INSTANCE.isGetLocked(id)) throw new LockLost();
        val data = new ChangeBatch(rows);
        stale.forEach(data.values::remove);
        return new Loaded(backend, data);
    }

    void save(@NonNull UUID id, byte @NonNull [] backend,
              @NonNull Map<String, MobVariables.Value> changes) throws SQLException {
        val player = UUIDUtils.bytesFromUuid(id);
        try (val connection = getConnectionFactory().getConnection()) {
            connection.setAutoCommit(false);
            try {
                if (!Arrays.equals(backend, locked(connection, player))) throw new LockLost();
                if (!changes.isEmpty()) write(connection, player, backend, changes);
                connection.commit();
            } catch (SQLException | RuntimeException failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    private void write(@NonNull Connection connection, byte @NonNull [] player, byte @NonNull [] backend,
                       @NonNull Map<String, MobVariables.Value> changes) throws SQLException {
        try (val set = connection.prepareStatement(upsert); val remove = connection.prepareStatement(delete)) {
            for (val row : changes.entrySet()) {
                val key = row.getKey();
                val value = row.getValue();
                val statement = value == null ? remove : set;
                statement.setBytes(1, player);
                statement.setBytes(2, key.startsWith("g/") ? ZERO : backend);
                statement.setString(3, key);
                if (value != null) {
                    set.setDouble(4, value.getNumber());
                    set.setLong(5, value.getExpiresAt());
                    set.setBytes(6, key.startsWith("s/") ? boot : ZERO);
                    set.setString(7, value.getType());
                    set.setString(8, value.getText());
                    set.setInt(9, value.isFlag() ? 1 : 0);
                }
                statement.addBatch();
            }
            set.executeBatch();
            remove.executeBatch();
        }
    }
}
