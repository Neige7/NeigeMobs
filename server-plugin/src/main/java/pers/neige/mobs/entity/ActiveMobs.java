package pers.neige.mobs.entity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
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
        final @NonNull UUID id;
        final @NonNull String type;
        @NonNull Mob mob;
        @Nullable MobInstance instance;
        boolean pending;
    }

    record Batch(@NonNull List<Mob> targets, @NonNull CompletableFuture<Boolean> committed) {}
    private record Claim(@NonNull String type, @NonNull UUID operation, @NonNull CompletableFuture<Void> settled) {}

    private final @NonNull SpawnLedger ledger;
    private final @NonNull Map<UUID, Entry> byId = new LinkedHashMap<>();
    private final @NonNull Map<String, Set<Entry>> byType = new HashMap<>();
    private final @NonNull Map<UUID, Claim> claims = new HashMap<>();
    private final @NonNull Map<Object, Integer> clearing = new HashMap<>();

    synchronized boolean add(@NonNull Mob mob, @NonNull MobSnapshot snapshot, @Nullable MobInstance instance) {
        val id = snapshot.getUuid();
        val old = byId.get(id);
        if (old != null && old.mob == mob) {
            old.instance = instance;
            if (old.pending && instance != null) instance.clearing();
            return !old.pending;
        }
        if (old != null || !ledger.current(snapshot)) return false;
        val entry = new Entry(id, snapshot.getType(), mob);
        entry.instance = instance;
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

    synchronized boolean remove(@NonNull UUID id, @NonNull Mob mob) {
        val entry = byId.get(id);
        if (entry == null || entry.mob != mob) return false;
        byId.remove(id);
        val entries = byType.get(entry.type);
        entries.remove(entry);
        if (entries.isEmpty()) byType.remove(entry.type);
        return !entry.pending;
    }

    synchronized boolean owns(@NonNull UUID id, @NonNull Mob mob) {
        val entry = byId.get(id);
        return entry != null && entry.mob == mob && !entry.pending;
    }

    synchronized @Nullable Mob tracked(@NonNull UUID id) {
        val entry = byId.get(id);
        return entry == null || entry.pending || entry.instance == null ? null : entry.mob;
    }

    synchronized @NonNull Set<UUID> ids(@Nullable String type) {
        val ids = new LinkedHashSet<UUID>();
        for (val entry : type == null ? byId.values() : byType.getOrDefault(type, Set.of())) {
            if (!entry.pending && entry.instance != null) ids.add(entry.id);
        }
        return Collections.unmodifiableSet(ids);
    }

    synchronized @Nullable CompletableFuture<Boolean> claim(@NonNull Mob mob, @NonNull MobSnapshot snapshot, @NonNull UUID op) {
        val id = snapshot.getUuid();
        if (!owns(id, mob) || claims.containsKey(id)) return null;
        if (clearing.containsKey("") || clearing.containsKey(snapshot.getType()) || clearing.containsKey(id)) {
            throw new IllegalStateException("CLEAR_PENDING");
        }
        val result = ledger.claim(snapshot, op);
        claims.put(id, new Claim(snapshot.getType(), op, new CompletableFuture<>()));
        return result;
    }

    synchronized @Nullable UUID operation(@NonNull UUID id) {
        val claim = claims.get(id);
        return claim == null ? null : claim.operation;
    }

    // 同一操作只有一个收尾者。取消或结算入队后，后续恢复、清除按同一队列的顺序执行。
    @Nullable CompletableFuture<Boolean> resolve(@NonNull UUID id, @NonNull UUID op,
                                                 @NonNull Supplier<CompletableFuture<Boolean>> enqueue) {
        Claim claim = null;
        try {
            synchronized (this) {
                if (!op.equals(operation(id))) return null;
                claim = claims.remove(id);
                return enqueue.get();
            }
        } finally {
            if (claim != null) claim.settled.complete(null);
        }
    }

    // 先取得预留的死亡先完成。等待期间不持锁，不阻塞线程。
    @NonNull CompletableFuture<Batch> invalidate(@NonNull Encounters encounters, @Nullable UUID id, @Nullable String type) {
        CompletableFuture<?> waiting;
        Object scope = id != null ? id : type == null ? "" : type;
        synchronized (this) {
            if (!ledger.writer.ready()) throw new IllegalStateException("LEDGER_UNAVAILABLE");
            if (id != null) {
                val claim = claims.get(id);
                waiting = claim == null ? null : claim.settled;
            } else {
                val pending = claims.values().stream().filter(claim -> type == null || type.equals(claim.type))
                        .map(Claim::settled).toArray(CompletableFuture[]::new);
                waiting = pending.length == 0 ? null : CompletableFuture.allOf(pending);
            }
            if (waiting == null) return CompletableFuture.completedFuture(mark(encounters, id, type));
            // 持续有怪物死亡时也只等待本次已受理的一批，不能无限延后全服清除。
            clearing.merge(scope, 1, Integer::sum);
        }
        return waiting.thenApplyAsync(ignored -> {
            synchronized (this) {
                if (!clearing.containsKey(scope)) throw new IllegalStateException("NOT_LOADED");
                clearing.compute(scope, (key, count) -> count == 1 ? null : count - 1);
                return mark(encounters, id, type);
            }
        });
    }

    private @NonNull Batch mark(@NonNull Encounters encounters, @Nullable UUID id, @Nullable String type) {
        val committed = encounters.clear(id, type);
        val matches = id != null ? Collections.singleton(byId.get(id))
                : type != null ? byType.getOrDefault(type, Set.of()) : byId.values();
        val targets = new ArrayList<Mob>(matches.size());
        for (val entry : matches) {
            if (entry == null || entry.pending) continue;
            entry.pending = true;
            if (entry.instance != null) entry.instance.clearing();
            targets.add(entry.mob);
        }
        return new Batch(targets, committed);
    }

    void clear() {
        List<Claim> pending;
        synchronized (this) {
            byId.clear();
            byType.clear();
            pending = List.copyOf(claims.values());
            claims.clear();
            clearing.clear();
        }
        for (val claim : pending) claim.settled.completeExceptionally(new IllegalStateException("NOT_LOADED"));
    }
}
