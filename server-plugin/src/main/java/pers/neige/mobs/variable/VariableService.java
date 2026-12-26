package pers.neige.mobs.variable;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import lombok.NonNull;
import lombok.val;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.definition.DefinitionStore;
import pers.neige.mobs.variable.VariableSet.State;

// 保留旧附属编译时使用的 Numbers 返回描述符。javac 为协变返回值生成桥接方法。
interface NumericScopes {
    @NonNull Numbers server();
    @NonNull Numbers player(@NonNull Player player);
    @NonNull Numbers world(@NonNull UUID id);
    @NonNull Numbers spawner(@NonNull UUID world, @NonNull String id);
}

/** 按稳定身份管理容器，活动索引不保存 World、区块、玩家或施法对象。 */
public final class VariableService implements Listener, AutoCloseable, NumericScopes {
    private final @NonNull NeigeMobsPlugin plugin;
    private final @NonNull DefinitionStore definitions;
    private final @NonNull LocalVariables local;
    private final @NonNull PlayerVariables players;
    private final @NonNull VariableSet server;
    private final @NonNull Map<UUID, VariableSet> worlds = new ConcurrentHashMap<>();
    private final @NonNull Map<String, VariableSet> spawners = new ConcurrentHashMap<>();
    private final @NonNull ScheduledTask task;
    private volatile boolean closed;
    private volatile boolean saveFailed;

    public VariableService(@NonNull NeigeMobsPlugin plugin) throws Exception {
        this.plugin = plugin;
        definitions = plugin.getDefinitions();
        local = new LocalVariables(plugin.getDataFolder().toPath());
        try {
            players = new PlayerVariables(plugin);
        } catch (Exception failure) {
            local.close();
            throw failure;
        }
        server = open("server", "server/", null, null);
        for (val world : Bukkit.getWorlds()) load(world.getUID());
        Bukkit.getPluginManager().registerEvents(this, plugin);
        task = Bukkit.getAsyncScheduler().runAtFixedRate(plugin, ignored -> save(), 5, 5, TimeUnit.SECONDS);
    }

    private @NonNull VariableSet open(@NonNull String scope, @NonNull String key, @Nullable UUID world,
                                      @Nullable String spawner) {
        if (closed) throw new IllegalStateException("STALE");
        val handle = new VariableSet(scope, key, definitions::getActive, local.entries.values, world, spawner);
        if (saveFailed) handle.transition(State.SAVE_FAILED);
        return handle;
    }

    public @NonNull VariableSet cast() {
        if (closed) throw new IllegalStateException("STALE");
        return new VariableSet("cast", "", definitions::getActive, Map.of());
    }

    public @NonNull Variables server() {
        return server;
    }

    public @NonNull State playerState(@NonNull Player player) {
        return players.state(player);
    }

    public @NonNull Variables player(@NonNull Player player) {
        return players.get(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(@NonNull PlayerQuitEvent event) {
        players.quit(event.getPlayer());
    }

    public @NonNull Variables world(@NonNull UUID id) {
        val handle = worlds.get(id);
        if (handle == null) throw new IllegalStateException("NOT_LOADED");
        return handle;
    }

    public synchronized @NonNull Variables spawner(@NonNull UUID world, @NonNull String id) {
        world(world);
        val active = definitions.getActive();
        if (active == null || !active.getSpawners().containsKey(id)) throw new IllegalArgumentException("UNKNOWN_SPAWNER " + id);
        val key = world + "/" + id + "#";
        return spawners.computeIfAbsent(key, ignored -> open("spawner", "spawner/" + key, world, id));
    }

    public synchronized void unloadSpawner(@NonNull UUID world, @NonNull String id) {
        val handle = spawners.remove(world + "/" + id + "#");
        if (handle != null) handle.close();
    }

    private synchronized void load(@NonNull UUID id) {
        worlds.computeIfAbsent(id, ignored -> open("world", "world/" + id + "/", id, null));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLoad(@NonNull WorldLoadEvent event) {
        load(event.getWorld().getUID());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public synchronized void onUnload(@NonNull WorldUnloadEvent event) {
        val id = event.getWorld().getUID();
        val old = worlds.remove(id);
        if (old != null) old.close();
        val prefix = id + "/";
        spawners.entrySet().removeIf(row -> {
            if (!row.getKey().startsWith(prefix)) return false;
            row.getValue().close();
            return true;
        });
    }

    private void save() {
        if (closed) return;
        players.sweep();
        try {
            local.flush();
            if (saveFailed) setFailed(false);
        } catch (SQLException failure) {
            setFailed(true);
            plugin.getLogger().log(Level.SEVERE, "本服变量保存失败，保留批次重试", failure);
        }
    }

    private synchronized void setFailed(boolean failed) {
        saveFailed = failed;
        val next = failed ? State.SAVE_FAILED : State.READY;
        server.transition(next);
        worlds.values().forEach(value -> value.transition(next));
        spawners.values().forEach(value -> value.transition(next));
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        task.cancel();
        HandlerList.unregisterAll(this);
        players.close();
        server.close();
        worlds.values().forEach(VariableSet::close);
        worlds.clear();
        spawners.values().forEach(VariableSet::close);
        spawners.clear();
        try {
            local.close();
        } catch (SQLException failure) {
            plugin.getLogger().log(Level.SEVERE, "停服时本服变量保存失败", failure);
        }
    }
}
