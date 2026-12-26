package pers.neige.mobs.entity;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.bukkit.entity.Mob;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.common.MobSnapshot;

/** 从存档校验通过到离开世界。锁内只传递实体引用，实体操作留在所属区域。 */
@RequiredArgsConstructor
final class ActiveMobs {
    @RequiredArgsConstructor
    private static final class Entry {
        final @NonNull String type;
        @NonNull Mob mob;
        boolean pending;
    }

    record Batch(@NonNull List<Mob> targets, @NonNull List<UUID> released) {}

    private final @NonNull SpawnLedger ledger;
    private final @NonNull Map<UUID, Entry> byId = new LinkedHashMap<>();
    private final @NonNull Map<String, Set<Entry>> byType = new HashMap<>();

    synchronized boolean add(@NonNull Mob mob, @NonNull MobSnapshot snapshot) {
        val id = snapshot.getUuid();
        val old = byId.get(id);
        if (old != null && old.mob == mob) return !old.pending;
        if (old != null) remove(id, old.mob);
        if (!ledger.current(snapshot)) return false;
        val entry = new Entry(snapshot.getType(), mob);
        byId.put(id, entry);
        byType.computeIfAbsent(entry.type, ignored -> new LinkedHashSet<>()).add(entry);
        return true;
    }

    // 原版占位实体和 NMS 实例使用同一个 UUID。替换期间不能让按 UUID 清除漏掉它。
    synchronized boolean replace(@NonNull UUID id, @NonNull Mob old, @NonNull Mob replacement) {
        val entry = byId.get(id);
        if (entry == null || entry.mob != old || entry.pending) return false;
        entry.mob = replacement;
        return true;
    }

    synchronized void remove(@NonNull UUID id, @NonNull Mob mob) {
        val entry = byId.get(id);
        if (entry == null || entry.mob != mob) return;
        byId.remove(id);
        val entries = byType.get(entry.type);
        entries.remove(entry);
        if (entries.isEmpty()) byType.remove(entry.type);
    }

    synchronized boolean pending(@NonNull UUID id) {
        val entry = byId.get(id);
        return entry != null && entry.pending;
    }

    synchronized @NonNull Batch invalidate(@Nullable UUID id, @Nullable String type) throws SQLException {
        val released = ledger.invalidate(id, type);
        val matches = id != null ? Collections.singleton(byId.get(id))
                : type != null ? byType.getOrDefault(type, Set.of()) : byId.values();
        val targets = new ArrayList<Mob>(matches.size());
        for (val entry : matches) {
            if (entry == null || entry.pending) continue;
            entry.pending = true;
            targets.add(entry.mob);
        }
        return new Batch(targets, released);
    }

    synchronized void clear() {
        byId.clear();
        byType.clear();
    }
}
