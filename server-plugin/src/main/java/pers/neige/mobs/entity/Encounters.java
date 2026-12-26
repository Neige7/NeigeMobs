package pers.neige.mobs.entity;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import lombok.NonNull;
import lombok.val;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.definition.DefinitionSet;
import pers.neige.mobs.definition.DefinitionSet.Rule;

/** 外部副本系统提供队伍或房间 UUID，场景只持有编号和各波进度。 */
public final class Encounters {
    private static final @NonNull Gson JSON = new Gson();
    private final @NonNull NeigeMobsPlugin plugin;
    private final @NonNull SpawnService spawns;
    private final @NonNull SpawnLedger ledger;
    private final @NonNull Map<UUID, String> owners = new HashMap<>();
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

    Encounters(@NonNull NeigeMobsPlugin plugin, @NonNull SpawnService spawns, @NonNull SpawnLedger ledger) throws SQLException {
        this.plugin = plugin;
        this.spawns = spawns;
        this.ledger = ledger;
        ledger.tracking().forEach((key, value) -> {
            val state = JSON.fromJson(value, Progress.class);
            // 占位释放已提交、遭遇进度尚未保存时中断，重启后不能继续等待旧成员。
            boolean changed = state.normal.removeIf(id -> ledger.slot(id) == null);
            if (state.elite != null && ledger.slot(state.elite) == null) {
                state.elite = null;
                changed = true;
            }
            if (changed) save(key, state);
            state.normal.forEach(member -> owners.put(member, key));
            if (state.elite != null) owners.put(state.elite, key);
        });
    }

    private @NonNull String key(@NonNull String id, @NonNull UUID owner) {
        if (closed) throw new IllegalStateException("CLOSED");
        val definitions = plugin.getDefinitions().getActive();
        val rule = definitions == null ? null : definitions.getSpawners().get(id);
        if (rule == null || !rule.getType().equals("encounter")) throw new IllegalArgumentException("UNKNOWN_ENCOUNTER " + id);
        val world = Bukkit.getWorld(rule.text("world"));
        if (world == null) throw new IllegalStateException("UNLOADED");
        return world.getUID() + "/" + owner + "/" + id;
    }

    private @NonNull Progress read(@NonNull String key) {
        try {
            val json = ledger.encounter(key);
            if (json != null) return JSON.fromJson(json, Progress.class);
            val state = new Progress();
            state.id = key.split("/", 3)[2];
            return state;
        } catch (SQLException failure) {
            throw new IllegalStateException("ENCOUNTER_LOAD", failure);
        }
    }

    private void save(@NonNull String key, @NonNull Progress state) {
        try {
            ledger.saveEncounter(key, JSON.toJson(state), !state.normal.isEmpty() || state.elite != null);
        } catch (SQLException failure) {
            throw new IllegalStateException("ENCOUNTER_SAVE", failure);
        }
    }

    public synchronized @NonNull String enter(@NonNull String id, @NonNull UUID owner) {
        val key = key(id, owner);
        val state = read(key);
        if (state.entered) return "DUPLICATE";
        state.entered = true;
        return submit(key, state);
    }

    public synchronized @NonNull String escort(@NonNull String id, @NonNull UUID owner, int segment) {
        if (segment < 0) throw new IllegalArgumentException("SEGMENT");
        val key = key(id, owner);
        val state = read(key);
        if (segment <= state.segment || state.finished) return "DUPLICATE";
        state.segment = segment;
        state.ambush = true;
        return submit(key, state);
    }

    public synchronized @NonNull String alert(@NonNull String id, @NonNull UUID owner, long sequence, double delta) {
        if (!Double.isFinite(delta) || sequence < 0) throw new IllegalArgumentException("ALERT");
        val key = key(id, owner);
        val state = read(key);
        if (sequence <= state.signal || state.finished) return "DUPLICATE";
        val rule = plugin.getDefinitions().getActive().getSpawners().get(id);
        state.signal = sequence;
        state.alert = Math.min(100, Math.max(0, state.alert + delta));
        if (state.alert <= rule.number("alert-low")) state.armed = true;
        if (state.armed && state.alert >= rule.number("alert-high")) {
            state.armed = false;
            state.reinforcement = true;
        }
        return submit(key, state);
    }

    public synchronized @NonNull String resume(@NonNull String id, @NonNull UUID owner) {
        val key = key(id, owner);
        return submit(key, read(key));
    }

    public synchronized @NonNull JsonObject inspect(@NonNull String id, @NonNull UUID owner) {
        val key = key(id, owner);
        val state = read(key);
        val result = JSON.toJsonTree(state).getAsJsonObject();
        result.addProperty("wave-number", state.wave + 1);
        result.addProperty("pending", pending.contains(key));
        return result;
    }

    synchronized void removed(@NonNull UUID entity, boolean killed) {
        val key = owners.remove(entity);
        if (key == null || closed) return;
        val state = read(key);
        if (entity.equals(state.elite)) {
            state.elite = null;
            state.eliteKilled = killed;
        } else if (state.normal.remove(entity) && killed) state.kills++;
        submit(key, state);
    }

    // 管理清除不累计击杀，也不主动补怪。同一场遭遇只读写一次。
    synchronized void cleared(@NonNull List<UUID> released, boolean all) {
        if (closed || owners.isEmpty()) return;
        val ids = all ? owners.keySet().stream().filter(id -> ledger.slot(id) == null).toList() : released;
        val changes = new HashMap<String, Progress>();
        for (val id : ids) {
            val key = owners.remove(id);
            if (key == null) continue;
            val state = changes.computeIfAbsent(key, this::read);
            if (id.equals(state.elite)) state.elite = null;
            else state.normal.remove(id);
        }
        changes.forEach(this::save);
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

    private @NonNull String submit(@NonNull String key, @NonNull Progress state) {
        if (pending.contains(key)) {
            save(key, state);
            return "PENDING";
        }
        val definitions = plugin.getDefinitions().getActive();
        val rule = definitions == null ? null : definitions.getSpawners().get(state.id);
        if (rule == null || !rule.getType().equals("encounter")) {
            save(key, state);
            return "UNAVAILABLE";
        }
        val next = next(rule, state);
        if (next == null) {
            save(key, state);
            return state.last;
        }
        val point = definitions.getSpawners().get(next.point);
        val world = Bukkit.getWorld(rule.text("world"));
        if (world == null || !key.startsWith(world.getUID() + "/")
                || !world.isChunkLoaded((int) Math.floor(point.number("x")) >> 4, (int) Math.floor(point.number("z")) >> 4)) {
            state.last = "UNLOADED";
            save(key, state);
            return state.last;
        }
        val at = new Location(world, point.number("x"), point.number("y"), point.number("z"));
        state.last = "PENDING";
        save(key, state);
        pending.add(key);
        try {
            Bukkit.getRegionScheduler().run(plugin, at, task -> dispatch(key, definitions, next));
        } catch (RuntimeException error) {
            pending.remove(key);
            throw error;
        }
        return state.last;
    }

    private void dispatch(@NonNull String key, @NonNull DefinitionSet definitions, @NonNull Next request) {
        try {
            val result = definitions != plugin.getDefinitions().getActive()
                    ? new SpawnService.Result("RELOADED", null) : spawns.request(request.point);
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
                switch (request.role) {
                    case "ambush" -> state.ambush = false;
                    case "reinforcement" -> state.reinforcement = false;
                    case "normal" -> {
                        state.normal.add(id);
                        owners.put(id, key);
                    }
                    case "elite" -> {
                        state.elite = id;
                        owners.put(id, key);
                    }
                }
                submit(key, state);
            }
        } catch (RuntimeException error) {
            synchronized (this) { pending.remove(key); }
            plugin.getLogger().log(Level.SEVERE, "遭遇调度失败 " + key, error);
        }
    }

    synchronized void close() {
        closed = true;
        pending.clear();
        owners.clear();
    }
}
