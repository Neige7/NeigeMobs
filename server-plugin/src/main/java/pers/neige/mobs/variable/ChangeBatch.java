package pers.neige.mobs.variable;

import com.germmc.mysqlsafermodified.storage.v2.StorageMapV2;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.NonNull;
import lombok.val;
import pers.neige.mobs.entity.MobVariables.Value;

/** 同一存储通道只允许一批在途。写入值均为绝对值，提交结果未知时能安全重放。 */
final class ChangeBatch {
    final @NonNull StorageMapV2<String, Value, ConcurrentHashMap<String, Value>> values;
    private final @NonNull Map<String, Value> pending = new HashMap<>();

    ChangeBatch(@NonNull Map<String, Value> loaded) {
        values = new StorageMapV2<>(ConcurrentHashMap::new, loaded);
    }

    @FunctionalInterface
    interface Writer {
        void commit(@NonNull Map<String, Value> changes) throws SQLException;
    }

    synchronized void flush(@NonNull Writer writer, boolean checkEvenIfEmpty) throws SQLException {
        val batch = values.exportChanges();
        pending.putAll(batch);
        if (!pending.isEmpty() || checkEvenIfEmpty) writer.commit(pending);
        pending.clear();
    }
}
