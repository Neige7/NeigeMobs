package pers.neige.mobs.entity;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.logging.Level;
import lombok.NonNull;
import lombok.val;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.definition.DefinitionSet;
import pers.neige.mobs.definition.DefinitionSet.Rule;
import pers.neige.mobs.common.MobSnapshot;
import pers.neige.mobs.entity.SpawnLedger.Change;

/** 外部副本系统提供队伍或房间 UUID，场景只持有编号和各波进度。 */
public final class Encounters {
    private static final @NonNull Gson JSON = new Gson();
    private final @NonNull NeigeMobsPlugin plugin;
    private final @NonNull SpawnService spawns;
    private final @NonNull SpawnLedger ledger;
    private final @NonNull Map<UUID, String> owners;
    private final @NonNull Set<String> pending = new HashSet<>();
    private boolean closed;

    private static final class Progress {
        @NonNull String id = "";
        @NonNull Set<UUID> normal = new HashSet<>();
        @Nullable UUID elite;
        boolean eliteKilled;
        boolean entered;
        boolean finished;
        int wave;
        int kills;
        int segment = -1;
        long signal = -1;
        double alert;
        boolean armed = true;
        boolean ambush;
        boolean reinforcement;
        @NonNull String last = "IDLE";
    }

    private record Next(@NonNull String role, @NonNull String point) {}
    record Ticket(@NonNull String key, @NonNull String role) {}

    Encounters(@NonNull NeigeMobsPlugin plugin, @NonNull SpawnService spawns, @NonNull SpawnLedger ledger) {
        this.plugin = plugin;
        this.spawns = spawns;
        this.ledger = ledger;
        owners = ledger.owners;
    }

    static void recover(@NonNull SpawnLedger ledger, @NonNull Connection db) throws SQLException {
        for (val row : ledger.encounters.entrySet()) {
            val key = row.getKey();
            val state = JSON.fromJson(row.getValue(), Progress.class);
            // 占位释放已提交、遭遇进度尚未保存时中断，重启后不能继续等待旧成员。
            val change = prune(key, state, id -> ledger.slot(id) == null);
            if (change != null) {
                change.write(db);
                row.setValue(change.json());
            }
            state.normal.forEach(member -> ledger.owners.put(member, key));
            if (state.elite != null) ledger.owners.put(state.elite, key);
        }
    }

    static @Nullable Change prune(@NonNull String key, @NonNull String json, @NonNull Predicate<UUID> missing) {
        return prune(key, JSON.fromJson(json, Progress.class), missing);
    }

    private static @Nullable Change prune(@NonNull String key, @NonNull Progress state, @NonNull Predicate<UUID> missing) {
        boolean changed = state.normal.removeIf(missing);
        if (state.elite != null && missing.test(state.elite)) {
            state.elite = null;
            changed = true;
        }
        return changed ? change(key, state) : null;
    }

    private @NonNull String key(@NonNull String id, @NonNull UUID owner) {
        if (closed || !ledger.writer.ready()) throw new IllegalStateException("NOT_LOADED");
        val definitions = plugin.getDefinitions().getActive();
        val rule = definitions == null ? null : definitions.getSpawners().get(id);
        if (rule == null || !rule.getType().equals("encounter")) throw new IllegalArgumentException("UNKNOWN_ENCOUNTER " + id);
        val world = Bukkit.getWorld(rule.text("world"));
        if (world == null) throw new IllegalStateException("UNLOADED");
        return world.getUID() + "/" + owner + "/" + id;
    }

    private @NonNull Progress read(@NonNull String key) {
        val json = ledger.encounters.get(key);
        if (json != null) return JSON.fromJson(json, Progress.class);
        val state = new Progress();
        state.id = key.split("/", 3)[2];
        return state;
    }

    private static @NonNull Change change(@NonNull String key, @NonNull Progress state) {
        return new Change(key, JSON.toJson(state), !state.normal.isEmpty() || state.elite != null);
    }

    private void save(@NonNull String key, @NonNull Progress state) {
        val change = change(key, state);
        ledger.writer.submit(change.bytes(), 0, false, db -> {
            change.write(db);
            return true;
        });
        ledger.encounters.put(key, change.json());
    }

    public @NonNull String enter(@NonNull String id, @NonNull UUID owner) {
        return revise(id, owner, state -> {
            if (state.entered) return false;
            state.entered = true;
            return true;
        });
    }

    public @NonNull String escort(@NonNull String id, @NonNull UUID owner, int segment) {
        if (segment < 0) throw new IllegalArgumentException("SEGMENT");
        return revise(id, owner, state -> {
            if (segment <= state.segment || state.finished) return false;
            state.segment = segment;
            state.ambush = true;
            return true;
        });
    }

    public @NonNull String alert(@NonNull String id, @NonNull UUID owner, long sequence, double delta) {
        if (!Double.isFinite(delta) || sequence < 0) throw new IllegalArgumentException("ALERT");
        return revise(id, owner, state -> {
            if (sequence <= state.signal || state.finished) return false;
            val rule = plugin.getDefinitions().getActive().getSpawners().get(id);
            state.signal = sequence;
            state.alert = Math.min(100, Math.max(0, state.alert + delta));
            if (state.alert <= rule.number("alert-low")) state.armed = true;
            if (state.armed && state.alert >= rule.number("alert-high")) {
                state.armed = false;
                state.reinforcement = true;
            }
            return true;
        });
    }

    public @NonNull String resume(@NonNull String id, @NonNull UUID owner) {
        return revise(id, owner, state -> true);
    }

    private @NonNull String revise(@NonNull String id, @NonNull UUID owner, @NonNull Predicate<Progress> edit) {
        Plan plan;
        synchronized (this) {
            val key = key(id, owner);
            val state = read(key);
            if (!edit.test(state)) return "DUPLICATE";
            plan = submit(key, state);
        }
        return plan.schedule();
    }

    public synchronized @NonNull JsonObject inspect(@NonNull String id, @NonNull UUID owner) {
        val key = key(id, owner);
        val state = read(key);
        val result = JSON.toJsonTree(state).getAsJsonObject();
        result.addProperty("wave-number", state.wave + 1);
        result.addProperty("pending", pending.contains(key));
        return result;
    }

    synchronized @NonNull CompletableFuture<Boolean> birth(@NonNull MobSnapshot mob, @Nullable SpawnLedger.Reservation reservation,
                                                          @Nullable Ticket ticket) {
        if (ticket == null) return ledger.birth(mob, reservation, null);
        val state = read(ticket.key);
        val id = mob.getUuid();
        state.last = "SPAWNED";
        switch (ticket.role) {
            case "ambush" -> state.ambush = false;
            case "reinforcement" -> state.reinforcement = false;
            case "normal" -> state.normal.add(id);
            case "elite" -> state.elite = id;
        }
        val commit = ledger.birth(mob, reservation, change(ticket.key, state));
        if (state.normal.contains(id) || id.equals(state.elite)) owners.put(id, ticket.key);
        return commit;
    }

    synchronized @NonNull CompletableFuture<Boolean> removed(@NonNull UUID entity, @Nullable UUID op,
                                                             boolean killed, long until) {
        val key = owners.get(entity);
        if (key == null || closed) return ledger.finish(entity, op, until, null);
        val state = read(key);
        if (entity.equals(state.elite)) {
            state.elite = null;
            state.eliteKilled = killed;
        } else if (state.normal.remove(entity) && killed) state.kills++;
        val definitions = plugin.getDefinitions().getActive();
        val rule = definitions == null ? null : definitions.getSpawners().get(state.id);
        val next = rule != null && rule.getType().equals("encounter") ? next(rule, state) : null;
        val change = change(key, state);
        val commit = ledger.finish(entity, op, until, change);
        owners.remove(entity);
        if (next != null) commit.thenRunAsync(() -> {
            Plan plan;
            synchronized (this) {
                if (closed || !ledger.writer.ready() || pending.contains(key) || definitions != plugin.getDefinitions().getActive()
                        || ledger.encounters.get(key) != change.json()) return;
                plan = submit(key, state);
            }
            plan.schedule();
        });
        return commit;
    }

    // 管理清除不累计击杀，也不主动补怪。同一场遭遇只读写一次。
    synchronized @NonNull CompletableFuture<Boolean> clear(@Nullable UUID target, @Nullable String type) {
        if (closed || !ledger.writer.ready()) throw new IllegalStateException("NOT_LOADED");
        val ids = ledger.members(target, type);
        val changes = new HashMap<String, Progress>();
        for (val id : ids) {
            val key = owners.get(id);
            if (key == null) continue;
            val state = changes.computeIfAbsent(key, this::read);
            if (id.equals(state.elite)) state.elite = null;
            else state.normal.remove(id);
        }
        val result = ledger.invalidate(target, type, changes.entrySet().stream().map(row -> change(row.getKey(), row.getValue())).toList());
        ids.forEach(owners::remove);
        return result;
    }

    private @Nullable Next next(@NonNull Rule rule, @NonNull Progress state) {
        if (state.finished) return null;
        if (state.ambush && rule.getParams().containsKey("ambush")) return new Next("ambush", rule.text("ambush"));
        if (state.reinforcement && rule.getParams().containsKey("reinforcement")) {
            return new Next("reinforcement", rule.text("reinforcement"));
        }
        if (!state.entered) return null;
        val waves = (List<?>) rule.getParams().get("waves");
        if (state.wave >= waves.size()) {
            state.last = "WAVE_CHANGED";
            return null;
        }
        val wave = (Rule) waves.get(state.wave);
        boolean elite = wave.getParams().containsKey("elite");
        if (state.kills >= wave.number("kills") && (!elite || state.eliteKilled)) {
            state.normal.forEach(owners::remove);
            state.normal.clear();
            if (state.wave + 1 == waves.size()) {
                state.finished = true;
                state.last = "FINISHED";
                return null;
            }
            state.kills = 0;
            state.eliteKilled = false;
            state.wave++;
            return next(rule, state);
        }
        if (state.kills + state.normal.size() < wave.number("count")) return new Next("normal", wave.text("point"));
        if (elite && !state.eliteKilled && state.elite == null) return new Next("elite", wave.text("elite"));
        return null;
    }

    private record Plan(@NonNull String result, @Nullable Runnable action) {
        @NonNull String schedule() {
            if (action != null) action.run();
            return result;
        }
    }

    private @NonNull Plan submit(@NonNull String key, @NonNull Progress state) {
        if (pending.contains(key)) {
            save(key, state);
            return new Plan("PENDING", null);
        }
        val definitions = plugin.getDefinitions().getActive();
        val rule = definitions == null ? null : definitions.getSpawners().get(state.id);
        if (rule == null || !rule.getType().equals("encounter")) {
            save(key, state);
            return new Plan("UNAVAILABLE", null);
        }
        val next = next(rule, state);
        if (next == null) {
            save(key, state);
            return new Plan(state.last, null);
        }
        val point = definitions.getSpawners().get(next.point);
        val world = Bukkit.getWorld(rule.text("world"));
        if (world == null || !key.startsWith(world.getUID() + "/")
                || !world.isChunkLoaded((int) Math.floor(point.number("x")) >> 4, (int) Math.floor(point.number("z")) >> 4)) {
            state.last = "UNLOADED";
            save(key, state);
            return new Plan(state.last, null);
        }
        val at = new Location(world, point.number("x"), point.number("y"), point.number("z"));
        state.last = "PENDING";
        save(key, state);
        pending.add(key);
        // 出生登记排在进度写入之后，登记提交前实体受保护。调度本身不需要等待磁盘。
        return new Plan(state.last, () -> {
            try {
                Bukkit.getRegionScheduler().run(plugin, at, task -> dispatch(key, definitions, next));
            } catch (RuntimeException failure) {
                synchronized (this) { pending.remove(key); }
                throw failure;
            }
        });
    }

    private void dispatch(@NonNull String key, @NonNull DefinitionSet definitions, @NonNull Next request) {
        try {
            val result = definitions != plugin.getDefinitions().getActive()
                    ? new SpawnService.Result("RELOADED", null) : spawns.request(request.point, new Ticket(key, request.role));
            Plan plan;
            synchronized (this) {
                pending.remove(key);
                if (closed) return;
                val state = read(key);
                state.last = result.reason();
                val id = result.entity();
                if (id == null || ledger.slot(id) == null) {
                    save(key, state);
                    return;
                }
                plan = submit(key, state);
            }
            plan.schedule();
        } catch (RuntimeException error) {
            synchronized (this) { pending.remove(key); }
            plugin.getLogger().log(Level.SEVERE, "遭遇调度失败 " + key, error);
        }
    }

    synchronized void close() {
        closed = true;
        pending.clear();
    }
}
