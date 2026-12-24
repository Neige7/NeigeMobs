package pers.neige.mobs.variable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import lombok.NonNull;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.entity.MobVariables.Value;

/** 世界、刷怪点和服务器按后端存放。只在启动、异步刷盘及停服时进行文件 I/O。 */
final class LocalVariables implements AutoCloseable {
    private final @NonNull Connection database;
    final @NonNull ChangeBatch entries;
    private boolean closed;
    private @Nullable Iterator<String> sweep;

    LocalVariables(@NonNull Path folder) throws Exception {
        Files.createDirectories(folder);
        database = DriverManager.getConnection("jdbc:sqlite:" + folder.resolve("variables.sqlite").toAbsolutePath());
        try (val setup = database.createStatement()) {
            setup.execute("PRAGMA journal_mode=WAL");
            setup.execute("CREATE TABLE IF NOT EXISTS numbers (id TEXT PRIMARY KEY, value REAL NOT NULL, expires INTEGER NOT NULL, "
                    + "type TEXT NOT NULL DEFAULT 'number', text TEXT, flag INTEGER NOT NULL DEFAULT 0)");
            val columns = new java.util.HashSet<String>();
            try (val rows = setup.executeQuery("PRAGMA table_info(numbers)")) {
                while (rows.next()) columns.add(rows.getString("name"));
            }
            if (!columns.contains("type")) setup.execute("ALTER TABLE numbers ADD COLUMN type TEXT NOT NULL DEFAULT 'number'");
            if (!columns.contains("text")) setup.execute("ALTER TABLE numbers ADD COLUMN text TEXT");
            if (!columns.contains("flag")) setup.execute("ALTER TABLE numbers ADD COLUMN flag INTEGER NOT NULL DEFAULT 0");
            val loaded = new HashMap<String, Value>();
            try (val rows = setup.executeQuery("SELECT id,value,expires,type,text,flag FROM numbers")) {
                while (rows.next()) {
                    val item = switch (rows.getString(4)) {
                        case "number" -> new Value(rows.getDouble(2), "persistent", rows.getLong(3));
                        case "text" -> new Value(rows.getString(5), "persistent", rows.getLong(3));
                        case "boolean" -> new Value(rows.getInt(6) != 0, "persistent", rows.getLong(3));
                        default -> throw new SQLException("CORRUPT_VALUE");
                    };
                    if (item.getExpiresAt() < 0) throw new SQLException("CORRUPT_VALUE");
                    loaded.put(rows.getString(1), item);
                }
            }
            entries = new ChangeBatch(loaded);
            database.setAutoCommit(false);
        } catch (Exception error) {
            database.close();
            throw error;
        }
    }

    synchronized void flush() throws SQLException {
        if (closed) return;
        if (sweep == null || !sweep.hasNext()) sweep = entries.values.keySet().iterator();
        long now = System.currentTimeMillis();
        for (int i = 0; i < 256 && sweep.hasNext(); i++) {
            val key = sweep.next();
            val old = entries.values.get(key);
            if (old != null && old.expired(now)) entries.values.remove(key, old);
        }
        entries.flush(this::write, false);
    }

    private void write(@NonNull Map<String, Value> changes) throws SQLException {
        try (val update = database.prepareStatement("INSERT INTO numbers(id,value,expires,type,text,flag) VALUES(?,?,?,?,?,?) "
                + "ON CONFLICT(id) DO UPDATE SET value=excluded.value,expires=excluded.expires,type=excluded.type,"
                + "text=excluded.text,flag=excluded.flag");
             val remove = database.prepareStatement("DELETE FROM numbers WHERE id=?")) {
            for (val row : changes.entrySet()) {
                val key = row.getKey();
                if (key.startsWith("s/")) continue;
                val value = row.getValue();
                if (value == null) {
                    remove.setString(1, key);
                    remove.addBatch();
                } else {
                    update.setString(1, key);
                    update.setDouble(2, value.getNumber());
                    update.setLong(3, value.getExpiresAt());
                    update.setString(4, value.getType());
                    update.setString(5, value.getText());
                    update.setInt(6, value.isFlag() ? 1 : 0);
                    update.addBatch();
                }
            }
            update.executeBatch();
            remove.executeBatch();
            database.commit();
        } catch (SQLException e) {
            database.rollback();
            throw e;
        }
    }

    @Override
    public synchronized void close() throws SQLException {
        if (closed) return;
        try {
            flush();
        } finally {
            closed = true;
            database.close();
        }
    }
}
