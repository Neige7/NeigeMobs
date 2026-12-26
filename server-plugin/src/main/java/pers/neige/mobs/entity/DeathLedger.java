package pers.neige.mobs.entity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;
import lombok.NonNull;
import lombok.val;

/** 世界保存前进程退出时，旧实体记录可能还在。记录已死亡或被单独清除的 UUID。 */
final class DeathLedger implements AutoCloseable {
    private final @NonNull Connection database;
    private final @NonNull PreparedStatement record;
    private final @NonNull PreparedStatement lookup;

    DeathLedger(@NonNull Path folder) throws IOException, SQLException {
        Files.createDirectories(folder);
        database = DriverManager.getConnection("jdbc:sqlite:" + folder.resolve("deaths.sqlite").toAbsolutePath());
        try (val setup = database.createStatement()) {
            setup.execute("PRAGMA journal_mode=WAL");
            setup.execute("PRAGMA synchronous=NORMAL");
            setup.execute("CREATE TABLE IF NOT EXISTS deaths (hi INTEGER, lo INTEGER, PRIMARY KEY (hi,lo)) WITHOUT ROWID");
            record = database.prepareStatement("INSERT INTO deaths(hi,lo) VALUES(?,?) ON CONFLICT DO NOTHING");
            lookup = database.prepareStatement("SELECT 1 FROM deaths WHERE hi=? AND lo=?");
        } catch (SQLException failure) {
            database.close();
            throw failure;
        }
    }

    synchronized boolean record(@NonNull UUID uuid) throws SQLException {
        record.setLong(1, uuid.getMostSignificantBits());
        record.setLong(2, uuid.getLeastSignificantBits());
        return record.executeUpdate() == 1;
    }

    synchronized boolean contains(@NonNull UUID uuid) throws SQLException {
        lookup.setLong(1, uuid.getMostSignificantBits());
        lookup.setLong(2, uuid.getLeastSignificantBits());
        try (val result = lookup.executeQuery()) {
            return result.next();
        }
    }

    @Override
    public synchronized void close() throws SQLException {
        database.close();
    }
}
