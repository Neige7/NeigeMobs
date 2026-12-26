package pers.neige.mobs.entity;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import lombok.NonNull;
import lombok.Getter;
import lombok.val;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Mob;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.event.NeigeMobSpawnEvent;
import pers.neige.mobs.event.NeigeMobSpawnerCooldownEvent;
import pers.neige.mobs.definition.DefinitionSet;
import pers.neige.mobs.definition.DefinitionSet.Rule;
import pers.neige.mobs.definition.SpawnIndex.ChunkKey;
import pers.neige.mobs.entity.SpawnLedger.Key;
import pers.neige.mobs.entity.SpawnLedger.Slot;
import pers.neige.mobs.script.ScriptCall;
import pers.neige.mobs.script.ScriptProgram;

public final class SpawnService implements Listener, AutoCloseable {
    private record Due(long tick, @NonNull String id) {}
    public record Result(@NonNull String reason, @Nullable UUID entity) {}
    private final @NonNull NeigeMobsPlugin plugin;
    @Getter(lombok.AccessLevel.PACKAGE) private final @NonNull SpawnLedger ledger;
    @Getter(lombok.AccessLevel.PACKAGE) private final @NonNull ActiveMobs activeMobs;
    @Getter private final @NonNull Encounters encounters;
    private final @NonNull ScheduledTask clock;
    private final @NonNull Set<String> queued = new HashSet<>();
    private final @NonNull PriorityQueue<Due> queue = new PriorityQueue<>(Comparator.comparingLong(Due::tick).thenComparing(Due::id));
    private final @NonNull Map<String, String> reasons = new ConcurrentHashMap<>();
    private final @NonNull Map<String, Boolean> switches = new HashMap<>();
    private @Nullable String switchRevision;
    private final @NonNull ThreadLocal<Boolean> spawning = new ThreadLocal<>();
    private @Nullable DefinitionSet current;
    private long tick;
    private final @NonNull LongAdder attempts = new LongAdder();
    private int polled;
    private long oldest, elapsed, rebuildTime;

    public record Activity(long tick, int queued, int polled, long lateTicks, long totalAttempts,
                           long elapsedNanos, long rebuildNanos) {}

    /** 全局任务记录最近一刻，区域任务累计实际落点尝试次数。 */
    public synchronized @NonNull Activity activity() {
        return new Activity(tick, queue.size(), polled, oldest, attempts.sum(), elapsed, rebuildTime);
    }

    public SpawnService(@NonNull NeigeMobsPlugin plugin) throws SQLException {
        this(plugin, false);
    }

    SpawnService(@NonNull NeigeMobsPlugin plugin, boolean existing) {
        this.plugin = plugin;
        ledger = new SpawnLedger(plugin.getDataFolder().toPath(), existing, plugin.getLogger(),
                Bukkit.getWorlds().stream().map(World::getUID).toList());
        activeMobs = new ActiveMobs(ledger);
        encounters = new Encounters(plugin, this, ledger);
        Bukkit.getPluginManager().registerEvents(this, plugin);
        clock = Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, task -> advance(), 1, 1);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void worldLoaded(@NonNull WorldLoadEvent event) {
        val id = event.getWorld().getUID();
        ledger.writer.started.thenRun(() -> ledger.writer.submit(128, 0, true, db -> {
            LedgerWriter.update(db, "INSERT OR IGNORE INTO ledger_worlds VALUES(?)", id);
            return true;
        }));
    }

    private void schedule(@NonNull String id, long due) {
        if (queued.add(id)) queue.add(new Due(due, id));
    }

    private void rebuild(@NonNull DefinitionSet definitions) {
        current = definitions;
        resetSwitches(definitions);
        queue.clear();
        queued.clear();
        reasons.keySet().retainAll(definitions.getSpawners().keySet());
        definitions.getSpawnIndex().getAnchors().forEach((chunk, ids) -> {
            val level = Bukkit.getWorld(chunk.world());
            if (level != null && level.isChunkLoaded(chunk.x(), chunk.z())) {
                for (val id : ids) schedule(id, tick);
            } else for (val id : ids) reasons.remove(id);
        });
    }

    private void resetSwitches(@NonNull DefinitionSet definitions) {
        if (switchRevision == definitions.getRevision()) return;
        switchRevision = definitions.getRevision();
        switches.clear();
    }

    private synchronized boolean active(@NonNull DefinitionSet definitions, @NonNull String id, @NonNull Rule rule) {
        return switchRevision == definitions.getRevision() && switches.containsKey(id)
                ? switches.get(id) : Boolean.TRUE.equals(rule.getParams().get("active"));
    }

    private synchronized @NonNull String setActive(@NonNull DefinitionSet definitions, @NonNull String id, boolean active) {
        if (plugin.getDefinitions().getActive() != definitions) return "RELOADED";
        resetSwitches(definitions);
        switches.put(id, active);
        return active ? "ENABLED" : "DISABLED";
    }

    @EventHandler
    public synchronized void onChunk(@NonNull ChunkLoadEvent event) {
        val chunk = event.getChunk();
        if (current == null) return;
        val points = current.getSpawnIndex().getAnchors().get(new ChunkKey(event.getWorld().getName(), chunk.getX(), chunk.getZ()));
        if (points != null) for (val id : points) schedule(id, tick + 1);
    }

    private synchronized void advance() {
        if (!ledger.writer.ready()) return;
        val definitions = plugin.getDefinitions().getActive();
        if (definitions == null) return;
        tick++;
        long start = System.nanoTime();
        polled = 0;
        oldest = rebuildTime = 0;
        if (definitions != current) {
            rebuild(definitions);
            rebuildTime = System.nanoTime() - start;
        }
        for (int budget = 32; budget > 0 && !queue.isEmpty() && queue.element().tick <= tick; budget--) {
            val due = queue.remove();
            if (polled++ == 0) oldest = tick - due.tick;
            val id = due.id;
            queued.remove(id);
            val rule = definitions.getSpawners().get(id);
            val world = Bukkit.getWorld(rule.text("world"));
            if (world == null || !loaded(origin(world, rule))) {
                reasons.put(id, "UNLOADED");
                continue;
            }
            schedule(id, tick + (long) rule.number("interval"));
            if (!active(definitions, id, rule)) continue;
            val anchor = origin(world, rule);
            Bukkit.getRegionScheduler().run(plugin, anchor, task -> {
                if (plugin.getDefinitions().getActive() != definitions || !loaded(anchor) || !active(definitions, id, rule)) return;
                double radius = rule.number("player-radius");
                if (rule.text("activation").equals("nearby") && world.getNearbyPlayers(anchor, radius).stream().noneMatch(
                        player -> Bukkit.isOwnedByCurrentRegion(player) && player.getLocation().distanceSquared(anchor) <= radius * radius)) {
                    reasons.put(id, "NO_PLAYER");
                    return;
                }
                val players = playerCount(rule, anchor);
                for (int i = 0; i < rule.number("batch"); i++) {
                    val at = pick(anchor, rule);
                    if (!loaded(at)) {
                        reasons.put(id, "UNLOADED");
                        continue;
                    }
                    if (Bukkit.isOwnedByCurrentRegion(at)) {
                        if (attempt(definitions, id, rule, at, players, List.of(id)).entity == null) break;
                    } else Bukkit.getRegionScheduler().run(plugin, at, next -> attempt(definitions, id, rule, at, players, List.of(id)));
                }
            });
        }
        elapsed = System.nanoTime() - start;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void replace(@NonNull CreatureSpawnEvent event) {
        if (event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.NATURAL || !(event.getEntity() instanceof Mob)) return;
        val at = event.getLocation();
        val world = at.getWorld();
        val definitions = plugin.getDefinitions().getActive();
        if (definitions == null) return;
        List<String> ids;
        synchronized (this) {
            if (definitions != current) return;
            ids = definitions.getSpawnIndex().getNatural().get(new ChunkKey(world.getName(), at.getBlockX() >> 4, at.getBlockZ() >> 4));
        }
        if (ids == null) return;
        val source = MobService.base(event.getEntity());
        for (val id : ids) {
            val rule = definitions.getSpawners().get(id);
            if (!source.equals(rule.text("source"))) continue;
            double radius = rule.number("radius");
            if (at.distanceSquared(origin(world, rule)) > radius * radius) continue;
            if (attempt(definitions, id, rule, at, playerCount(rule, origin(world, rule)), List.of(id)).entity != null) {
                event.setCancelled(true);
                return;
            }
        }
    }

    private static @NonNull Location origin(@NonNull World world, @NonNull Rule rule) {
        return new Location(world, rule.number("x"), rule.number("y"), rule.number("z"));
    }

    private static @NonNull Location pick(@NonNull Location origin, @NonNull Rule rule) {
        if (!rule.getType().equals("area")) return origin;
        val random = ThreadLocalRandom.current();
        double angle = random.nextDouble() * Math.PI * 2;
        double radius = rule.number("radius") * Math.sqrt(random.nextDouble());
        return origin.clone().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
    }

    private static int count(@NonNull Rule rule, @NonNull Location anchor) {
        if (!loaded(anchor) || !Bukkit.isOwnedByCurrentRegion(anchor)) return -1;
        val radius = rule.number("scaling-range");
        int players = 0;
        for (val player : anchor.getWorld().getNearbyPlayers(anchor, radius)) {
            if (Bukkit.isOwnedByCurrentRegion(player) && player.isValid() && !player.isDead()
                    && player.getLocation().distanceSquared(anchor) <= radius * radius) players++;
        }
        return players;
    }

    private static int playerCount(@NonNull Rule rule, @NonNull Location anchor) {
        return needsPlayerCount(rule) ? count(rule, anchor) : -1;
    }

    static boolean needsPlayerCount(@NonNull Rule rule) {
        if (rule.number("level-per-player") > 0) return true;
        for (val condition : rule.getConditions()) {
            // Java 扩展没有脚本读取清单，完整 Java 脚本使用 ContextReads.ALL。
            if (!(condition.getParams().get("program") instanceof ScriptProgram program)
                    || program.getContextReads().spawnerPlayers()) return true;
        }
        return false;
    }

    double players(@NonNull Key point, @NonNull World world) {
        if (!point.world().equals(world.getUID())) return Double.NaN;
        val definitions = plugin.getDefinitions().getActive();
        val rule = definitions == null ? null : definitions.getSpawners().get(point.id());
        if (rule == null || rule.getType().equals("encounter") || !rule.text("world").equals(world.getName())) return Double.NaN;
        val count = count(rule, origin(world, rule));
        return count < 0 ? Double.NaN : count;
    }

    static @Nullable Double level(@NonNull Rule mob, @NonNull Rule rule, @NonNull Location at, int players) {
        val fixed = (Number) rule.getParams().get("level");
        boolean scaling = Boolean.TRUE.equals(rule.getParams().get("world-scaling"));
        double increment = rule.number("level-per-player");
        if (!scaling && fixed == null && increment == 0) return null;
        double level = (fixed == null ? mob.number("level") : fixed.doubleValue()) + players * increment;
        if (!scaling) return level;
        level += rule.number("world-scale-base");
        if (rule.getParams().get("world-scale-per-blocks") instanceof Number per) {
            val spawn = at.getWorld().getSpawnLocation();
            level += Math.hypot(at.getX() - spawn.getX(), at.getZ() - spawn.getZ()) / per.doubleValue();
        }
        if (at.getY() < 0) level += rule.number("world-scale-below-zero");
        return Math.max(0.0001, level);
    }

    private static boolean loaded(@NonNull Location at) {
        return at.isWorldLoaded() && at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4);
    }

    private static boolean safe(@NonNull Location at) {
        val world = at.getWorld();
        if (at.getBlockY() <= world.getMinHeight() || at.getY() + 2 >= world.getMaxHeight()
                || !world.getWorldBorder().isInside(at)) return false;
        val feet = at.getBlock();
        val head = feet.getRelative(0, 1, 0);
        return feet.getRelative(0, -1, 0).getType().isSolid() && feet.isPassable() && head.isPassable()
                && !feet.isLiquid() && !head.isLiquid();
    }

    @SuppressWarnings("unchecked")
    private static @NonNull String choose(@NonNull Rule rule) {
        if (!rule.getParams().containsKey("pool")) return rule.text("mob");
        val pool = (NavigableMap<Integer, String>) rule.getParams().get("pool");
        return pool.higherEntry(ThreadLocalRandom.current().nextInt(pool.lastKey())).getValue();
    }

    private static @NonNull Slot slot(@NonNull UUID world, @NonNull String id, @NonNull Rule rule) {
        return new Slot(new Key(world, id), new Key(world, (String) rule.getParams().getOrDefault("group", id)),
                (int) rule.number("cost"));
    }

    public @NonNull Result request(@NonNull String id) {
        return request(id, null);
    }

    @NonNull Result request(@NonNull String id, @Nullable Encounters.Ticket ticket) {
        val definitions = plugin.getDefinitions().getActive();
        val rule = definitions == null ? null : definitions.getSpawners().get(id);
        if (rule == null) return new Result("UNKNOWN_SPAWNER", null);
        if (rule.getType().equals("encounter")) return new Result("ENCOUNTER_ONLY", null);
        if (rule.getType().equals("natural")) return new Result("NATURAL_ONLY", null);
        val world = Bukkit.getWorld(rule.text("world"));
        if (world == null) return failed(id, "UNLOADED");
        val anchor = origin(world, rule);
        return attempt(definitions, id, rule, pick(anchor, rule), playerCount(rule, anchor), List.of(id), ticket);
    }

    static @Nullable List<String> extend(@NonNull List<String> chain, @NonNull String id) {
        if (chain.size() >= 8 || chain.contains(id)) return null;
        val next = new ArrayList<>(chain);
        next.add(id);
        return List.copyOf(next);
    }

    @NonNull String control(@NonNull DefinitionSet definitions, @NonNull MobInstance caster, @NonNull Rule action) {
        val id = action.text("spawner");
        val rule = definitions.getSpawners().get(id);
        if (rule == null || rule.getType().equals("encounter")) return "UNKNOWN_SPAWNER";
        if (plugin.getDefinitions().getActive() != definitions) return "RELOADED";
        val world = caster.getMob().getWorld();
        if (!world.getName().equals(rule.text("world"))) return failed(id, "FOREIGN_WORLD").reason;
        val anchor = origin(world, rule);
        if (!loaded(anchor)) return failed(id, "UNLOADED").reason;
        if (!Bukkit.isOwnedByCurrentRegion(anchor)) return failed(id, "FOREIGN_REGION").reason;
        if (action.getType().equals("set-spawner-active")) return setActive(definitions, id, (boolean) action.getParams().get("value"));
        if (rule.getType().equals("natural")) return "NATURAL_ONLY";
        if (!active(definitions, id, rule)) return failed(id, "DISABLED").reason;
        val chain = extend(caster.spawnerChain(), id);
        if (chain == null) return failed(id, "SPAWNER_CHAIN").reason;
        val players = playerCount(rule, anchor);
        for (int i = 0; i < rule.number("batch"); i++) {
            val result = attempt(definitions, id, rule, pick(anchor, rule), players, chain);
            if (result.entity == null) return result.reason;
        }
        return "SPAWNED";
    }

    private @NonNull Result failed(@NonNull String id, @NonNull String reason) {
        reasons.put(id, reason);
        return new Result(reason, null);
    }

    private @NonNull Result attempt(@NonNull DefinitionSet definitions, @NonNull String id, @NonNull Rule rule,
                                    @NonNull Location at, int players, @NonNull List<String> chain) {
        return attempt(definitions, id, rule, at, players, chain, null);
    }

    private @NonNull Result attempt(@NonNull DefinitionSet definitions, @NonNull String id, @NonNull Rule rule,
                                    @NonNull Location at, int players, @NonNull List<String> chain, @Nullable Encounters.Ticket ticket) {
        if (!ledger.writer.ready()) return failed(id, "LEDGER_UNAVAILABLE");
        if (ledger.writer.atCapacity()) return failed(id, "LEDGER_CAPACITY");
        if (plugin.getDefinitions().getActive() != definitions) return new Result("RELOADED", null);
        if (!active(definitions, id, rule)) return failed(id, "DISABLED");
        if (spawning.get() != null) return failed(id, "SPAWNER_CHAIN");
        if (!loaded(at)) return failed(id, "UNLOADED");
        if (!Bukkit.isOwnedByCurrentRegion(at)) return failed(id, "FOREIGN_REGION");
        if (players < 0 && rule.number("level-per-player") > 0) return failed(id, "NO_PLAYER_COUNT");
        attempts.increment();
        val slot = slot(at.getWorld().getUID(), id, rule);
        long now = System.currentTimeMillis();
        spawning.set(true);
        try (val reservation = ledger.reserve(slot, (int) rule.number("capacity"), now)) {
            if (reservation == null) return failed(id, ledger.cooling(slot.point(), now) ? "COOLDOWN" : "CAPACITY");
            if (!safe(at)) return failed(id, "UNSAFE");
            val type = choose(rule);
            val definition = definitions.getMobs().get(type);
            val level = level(definition, rule, at, players);
            if (level != null && (!Double.isFinite(level) || level <= 0 || level > Float.MAX_VALUE)) return failed(id, "INVALID_LEVEL");
            if (!rule.getConditions().isEmpty() && !permitted(rule, slot, at, players,
                    level == null ? definition.number("level") : level)) return failed(id, "CONDITION");
            if (plugin.getDefinitions().getActive() != definitions) return failed(id, "RELOADED");
            if (!active(definitions, id, rule)) return failed(id, "DISABLED");
            val reason = ticket != null ? NeigeMobSpawnEvent.Reason.ENCOUNTER
                    : rule.getType().equals("natural") ? NeigeMobSpawnEvent.Reason.NATURAL : NeigeMobSpawnEvent.Reason.SPAWNER;
            val mob = plugin.getMobs().spawn(type, at, level, reservation, ticket, reason, id);
            if (mob == null || !mob.getMob().isValid() || mob.getMob().isDead()) return failed(id, "CANCELLED");
            val entity = mob.getMob();
            try {
                if (plugin.getDefinitions().getActive() != definitions) {
                    entity.remove();
                    return failed(id, "RELOADED");
                }
                if (!active(definitions, id, rule)) {
                    entity.remove();
                    return failed(id, "DISABLED");
                }
                mob.spawnPoint(slot.point());
                if (chain.size() > 1) mob.spawnerChain(chain);
            } catch (RuntimeException failure) {
                entity.remove();
                throw failure;
            }
            reasons.put(id, "SPAWNED");
            leash(entity, slot, rule);
            if (!rule.getType().equals("natural") && definitions.getMobs().get(type).getParams().containsKey("has-ready")) {
                mob.encounter().enqueue(definitions, "ready", null, null, 1);
            }
            return new Result("SPAWNED", entity.getUniqueId());
        } catch (RuntimeException error) {
            plugin.getLogger().log(Level.SEVERE, "刷怪失败 " + id, error);
            return failed(id, "SPAWN_FAILED");
        } finally {
            spawning.remove();
        }
    }

    public @NonNull JsonObject inspect(@NonNull String id) {
        val result = new JsonObject();
        result.addProperty("id", id);
        if (!ledger.writer.ready()) {
            result.addProperty("status", "failed");
            result.addProperty("code", "LEDGER_UNAVAILABLE");
            return result;
        }
        val definitions = plugin.getDefinitions().getActive();
        val rule = definitions == null ? null : definitions.getSpawners().get(id);
        if (rule == null) {
            result.addProperty("status", "failed");
            result.addProperty("code", "UNKNOWN_SPAWNER");
            return result;
        }
        result.addProperty("status", "passed");
        if (rule.getType().equals("encounter")) {
            result.addProperty("type", "encounter");
            result.addProperty("waves", ((List<?>) rule.getParams().get("waves")).size());
            return result;
        }
        val world = Bukkit.getWorld(rule.text("world"));
        boolean asleep = !rule.getType().equals("natural") && !"manual".equals(rule.text("activation"))
                && (world == null || !loaded(origin(world, rule)));
        result.addProperty("active", active(definitions, id, rule));
        result.addProperty("last", reasons.getOrDefault(id, asleep ? "UNLOADED" : "IDLE"));
        if (world != null) {
            val slot = slot(world.getUID(), id, rule);
            val usage = ledger.usage(slot.group());
            result.addProperty("reserved", usage.reserved());
            result.addProperty("live", usage.live());
            result.addProperty("waiting", usage.waiting());
            result.addProperty("capacity", (int) rule.number("capacity"));
            result.addProperty("cooling", ledger.cooling(slot.point(), System.currentTimeMillis()));
        }
        return result;
    }

    private boolean permitted(@NonNull Rule rule, @NonNull Slot slot, @NonNull Location at, int players, double level) {
        val usage = ledger.usage(slot.group());
        val input = new JsonObject();
        input.addProperty("spawner", slot.point().id());
        input.addProperty("players", players < 0 ? null : players);
        input.addProperty("spawnLevel", level);
        input.addProperty("world", rule.text("world"));
        input.addProperty("capacity", rule.number("capacity"));
        input.addProperty("cost", slot.cost());
        input.addProperty("reserved", usage.reserved());
        input.addProperty("live", usage.live());
        input.addProperty("waiting", usage.waiting());
        val point = new JsonArray();
        point.add(at.getX());
        point.add(at.getY());
        point.add(at.getZ());
        input.add("origin", point);
        for (val condition : rule.getConditions()) {
            if (!new ScriptCall(condition, input, false).test()) return false;
        }
        return true;
    }

    void loaded(@NonNull Mob entity) {
        val slot = ledger.slot(entity.getUniqueId());
        if (slot == null) return;
        val instance = NmsAccess.find(entity);
        if (instance != null) instance.spawnPoint(slot.point());
        ledger.loaded(entity.getUniqueId(), true);
        val definitions = plugin.getDefinitions().getActive();
        val rule = definitions == null ? null : definitions.getSpawners().get(slot.point().id());
        if (rule != null) leash(entity, slot, rule);
    }

    private void leash(@NonNull Mob entity, @NonNull Slot slot, @NonNull Rule rule) {
        if (!rule.getParams().containsKey("leash")) return;
        entity.getScheduler().runAtFixedRate(plugin, task -> {
            val definitions = plugin.getDefinitions().getActive();
            val point = definitions == null ? null : definitions.getSpawners().get(slot.point().id());
            if (point == null || !point.getParams().containsKey("leash") || ledger.slot(entity.getUniqueId()) != slot
                    || !entity.isValid() || entity.isDead()) {
                task.cancel();
                return;
            }
            val world = entity.getWorld();
            if (!world.getUID().equals(slot.point().world())) return;
            val home = origin(world, point);
            double limit = point.number("leash");
            if (entity.getLocation().distanceSquared(home) <= limit * limit || !loaded(home)) return;
            if (!Bukkit.isOwnedByCurrentRegion(home) || !safe(home)) return;
            entity.setTarget(null);
            entity.getPathfinder().stopPathfinding();
            entity.teleportAsync(home);
        }, null, 20, 20);
    }

    @NonNull CompletableFuture<Boolean> removed(@NonNull UUID id, @Nullable UUID op, boolean killed) {
        val slot = ledger.slot(id);
        val definitions = plugin.getDefinitions().getActive();
        val rule = definitions == null || slot == null ? null : definitions.getSpawners().get(slot.point().id());
        long until = killed && rule != null && rule.getParams().containsKey("cooldown")
                ? System.currentTimeMillis() + (long) rule.number("cooldown") : 0;
        val commit = encounters.removed(id, op, killed, until);
        if (until > 0 && NeigeMobSpawnerCooldownEvent.hasListeners()) commit.thenAcceptAsync(ok -> {
            if (ok && plugin.isEnabled()) Bukkit.getGlobalRegionScheduler().execute(plugin,
                    () -> new NeigeMobSpawnerCooldownEvent(slot.point().world(), slot.point().id(), id, until).call());
        });
        return commit;
    }

    public void close() throws SQLException {
        clock.cancel();
        encounters.close();
        activeMobs.clear();
        HandlerList.unregisterAll(this);
        ledger.close();
    }
}
