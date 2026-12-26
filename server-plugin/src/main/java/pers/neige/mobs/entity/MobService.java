package pers.neige.mobs.entity;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import java.io.IOException;
import java.sql.SQLException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.combat.CombatChange;
import pers.neige.mobs.common.MobSnapshot;
import pers.neige.mobs.script.SkillExtensions;

@RequiredArgsConstructor
public final class MobService implements Listener, AutoCloseable {
    public static final @NonNull String GUARDIAN = "ruins:guardian";
    private final @NonNull NeigeMobsPlugin plugin;
    @Getter private final @NonNull AttributeOverrides attributes = new AttributeOverrides();
    @Getter private final @NonNull MobNavigation navigation = new MobNavigation();
    @Getter private final @NonNull MobGoals goals = new MobGoals();
    final @NonNull TargetEffects targetEffects = new TargetEffects();
    private final @NonNull MobEvents events = new PlatformMobEvents();
    private @Nullable DeathLedger deaths;
    private volatile @Nullable SpawnService spawners;
    private final @NonNull Set<CompletableFuture<Integer>> removals = ConcurrentHashMap.newKeySet();

    public @NonNull SpawnService getSpawners() {
        val service = spawners;
        if (service == null) throw new IllegalStateException("NOT_LOADED");
        return service;
    }

    public void start() {
        try {
            deaths = new DeathLedger(plugin.getDataFolder().toPath());
            spawners = new SpawnService(plugin);
        } catch (IOException | SQLException failure) {
            throw new IllegalStateException("无法打开守卫死亡记录，停止加载以免恢复旧实体", failure);
        }
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getPluginManager().registerEvents(events, plugin);
        // POSTWORLD 时出生点可能早已载入。此后只在实体进入世界时处理。
        for (val world : Bukkit.getWorlds()) {
            for (val mob : world.getEntitiesByClass(Mob.class)) {
                mob.getScheduler().run(plugin, task -> prepare(mob, true), null);
            }
        }
    }

    public @Nullable MobInstance spawn(@NonNull Location at) {
        return spawn(GUARDIAN, at);
    }

    public @Nullable MobInstance spawn(@NonNull String type, @NonNull Location at) {
        return spawn(type, at, null);
    }

    public @Nullable MobInstance spawn(@NonNull String type, @NonNull Location at, @Nullable Double level) {
        val definitions = plugin.getDefinitions().getActive();
        if (definitions == null || !definitions.getMobs().containsKey(type)) return null;
        if (level != null && (!Double.isFinite(level) || level <= 0 || level > Float.MAX_VALUE)) {
            throw new IllegalArgumentException("INVALID_LEVEL");
        }
        if (!at.isWorldLoaded() || !Bukkit.isOwnedByCurrentRegion(at)) {
            throw new IllegalStateException("WORLD_OR_REGION_UNAVAILABLE");
        }
        at.checkFinite();
        val world = at.getWorld();
        if (at.getY() < world.getMinHeight() || at.getY() >= world.getMaxHeight()
                || !world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
            throw new IllegalArgumentException("INVALID_OR_UNLOADED_LOCATION");
        }
        val definition = definitions.getMobs().get(type);
        val guard = NmsAccess.create(at, definition.getType(), type, definition.number("max-health"));
        guard.getInstance().configure(definition, false, level);
        guard.getInstance().prepareAttributes(attributes);
        MobItems.equip(guard.getMob(), definition);
        if (!NmsAccess.insert(guard, false)) return null;
        val instance = guard.getInstance();
        instance.syncAttributes(attributes);
        return instance;
    }

    public @Nullable MobInstance find(@NonNull Entity entity) {
        val mob = handle(entity);
        return mob == null ? null : mob.getInstance();
    }

    /** 按 UUID 持久标记，即使当前未加载。返回本次新标记的已加载目标数。 */
    public @NonNull CompletableFuture<Integer> kill(@NonNull UUID id) {
        return clear(id, null);
    }

    /** 按 NM 定义 ID 清除，允许清理已从配置删除的类型。 */
    public @NonNull CompletableFuture<Integer> killType(@NonNull String type) {
        if (!MobSnapshot.validType(type)) throw new IllegalArgumentException("INVALID_TYPE");
        return clear(null, type);
    }

    /** 清除本后端的所有 NM 实体。完成时标记已落盘，已加载目标已提交给各自的区域。 */
    public @NonNull CompletableFuture<Integer> killAll() {
        return clear(null, null);
    }

    private @NonNull CompletableFuture<Integer> clear(@Nullable UUID id, @Nullable String type) {
        val service = getSpawners();
        val result = new CompletableFuture<Integer>();
        removals.add(result);
        result.whenComplete((count, error) -> removals.remove(result));
        try {
            Bukkit.getAsyncScheduler().runNow(plugin, ignored -> {
                try {
                    if (service != spawners || !plugin.isEnabled()) throw new IllegalStateException("NOT_LOADED");
                    val batch = service.getActiveMobs().invalidate(id, type);
                    int count = 0;
                    for (val mob : batch.targets()) {
                        // 大批量清除错开执行，避免同一刻集中处理所有实体离开世界的回调。
                        discard(mob, 1 + count++ / 128);
                    }
                    service.getEncounters().cleared(batch.released(), id == null && type == null);
                    result.complete(count);
                } catch (SQLException | RuntimeException failure) {
                    result.completeExceptionally(failure);
                }
            });
        } catch (RuntimeException failure) {
            result.completeExceptionally(failure);
        }
        return result;
    }

    private void discard(@NonNull Mob mob, long delay) {
        mob.getScheduler().runDelayed(plugin, task -> {
            if (!mob.isValid()) return;
            mob.eject();
            mob.remove();
        }, null, delay);
    }

    public @Nullable NeigeMob handle(@NonNull Entity entity) {
        if (!(entity instanceof Mob)) return null;
        if (!Bukkit.isOwnedByCurrentRegion(entity)) throw new IllegalStateException("FOREIGN_REGION");
        return NmsAccess.handle(entity);
    }

    static @NonNull String base(@NonNull Entity entity) {
        return entity.getType().getKey().getKey().replace('_', '-');
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void damage(@NonNull EntityDamageEvent event) {
        val victim = event.getEntity();
        CombatChange attack = null;
        if (event instanceof EntityDamageByEntityEvent hit) {
            val source = MobEvents.attacker(hit);
            if (source instanceof Mob && Bukkit.isOwnedByCurrentRegion(source)) {
                val attacker = find(source);
                if (attacker != null) {
                    attack = attacker.intercept("before-attack", victim.getUniqueId(), event.getDamage(), event, null);
                    if (attack != null) {
                        if (attack.isCancelled()) {
                            event.setCancelled(true);
                            return;
                        }
                        if (event.getDamage() != attack.getAmount()) event.setDamage(attack.getAmount());
                    }
                }
            }
        }
        val instance = find(victim);
        if (instance == null) return;
        val hit = instance.intercept("before-damage", null, event.getDamage(), event, attack);
        if (hit == null) return;
        if (hit.isCancelled()) {
            event.setCancelled(true);
            return;
        }
        if (event.getDamage() != hit.getAmount()) event.setDamage(hit.getAmount());
        if (hit.getFloor() <= 0) return;
        double limit = instance.getMob().getHealth() - hit.getFloor();
        if (limit <= 0) event.setCancelled(true);
        else if (event.getFinalDamage() > limit) {
            // 保留护甲、抗性和吸收已算出的各项减免，只扣除超出血线的部分。
            event.setDamage(EntityDamageEvent.DamageModifier.BASE, event.getDamage() - event.getFinalDamage() + limit);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void heal(@NonNull EntityRegainHealthEvent event) {
        val instance = find(event.getEntity());
        if (instance == null) return;
        val change = instance.intercept("before-heal", null, event.getAmount(), null, null);
        if (change == null) return;
        if (change.isCancelled()) event.setCancelled(true);
        else event.setAmount(change.getAmount());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void dying(@NonNull EntityDeathEvent event) {
        val instance = find(event.getEntity());
        if (instance == null || getSpawners().getActiveMobs().pending(instance.getSnapshot().getUuid())) return;
        val change = instance.intercept("dying", null, 0, null, null);
        if (change == null || change.getRevive() <= 0) return;
        event.setReviveHealth(change.getRevive());
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(@NonNull EntityDeathEvent event) {
        val entity = event.getEntity();
        if (!(entity instanceof Mob) || !entity.getPersistentDataContainer().has(MobInstance.KEY)) return;
        val id = entity.getUniqueId();
        if (getSpawners().getActiveMobs().pending(id)) return;
        try {
            val instance = find(entity);
            if (instance == null) {
                val encoded = entity.getPersistentDataContainer().get(MobInstance.KEY, PersistentDataType.BYTE_ARRAY);
                if (encoded == null) return;
                MobSnapshot.decode(id, encoded);
            }
            if (!deaths.record(id)) return;
            getSpawners().removed(id, true, true);
            if (instance == null) return;
            instance.finishDamage();
            val definitions = plugin.getDefinitions().getActive();
            if (definitions != null) {
                val definition = definitions.getMobs().get(instance.getSnapshot().getType());
                if (definition != null) MobItems.drop(plugin, event, instance, definition, definitions.getDropTables());
            }
        } catch (SQLException | IllegalArgumentException failure) {
            plugin.getLogger().log(Level.SEVERE, "守卫死亡记录写入失败 " + id, failure);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onAdd(@NonNull EntityAddToWorldEvent event) {
        if (!(event.getEntity() instanceof Mob entity)) return;
        val instance = NmsAccess.find(entity);
        if (instance == null) prepare(entity, false);
        else if (getSpawners().getActiveMobs().add(entity, instance.getSnapshot())) getSpawners().loaded(entity);
        else discard(entity, 1);
    }

    @EventHandler
    public void disabled(@NonNull PluginDisableEvent event) {
        SkillExtensions.release(event.getPlugin());
        attributes.release(event.getPlugin());
        navigation.release(event.getPlugin());
        goals.release(event.getPlugin());
    }

    @EventHandler
    public void onRemove(@NonNull EntityRemoveFromWorldEvent event) {
        if (event.getEntity() instanceof org.bukkit.entity.LivingEntity living) targetEffects.retire(living);
        if (!(event.getEntity() instanceof Mob entity)) return;
        val instance = NmsAccess.find(entity);
        if (instance != null || entity.getPersistentDataContainer().has(MobInstance.KEY)) {
            getSpawners().getActiveMobs().remove(entity.getUniqueId(), entity);
        }
        if (instance != null) {
            instance.retire();
            getSpawners().removed(entity.getUniqueId(), NmsAccess.destroyed(entity), false);
        }
    }

    private void prepare(@NonNull Mob old, boolean alreadyLoaded) {
        if (NmsAccess.find(old) != null) return;
        val data = old.getPersistentDataContainer();
        if (!data.has(MobInstance.KEY)) return;
        val id = old.getUniqueId();
        try {
            val bytes = data.get(MobInstance.KEY, PersistentDataType.BYTE_ARRAY);
            if (bytes == null) throw new IllegalArgumentException("MISSING_DATA");
            val saved = MobSnapshot.decode(id, bytes);
            val service = getSpawners();
            service.getLedger().identify(saved);
            if (!service.getActiveMobs().add(old, saved) || deaths.contains(id)) {
                service.removed(id, true, false);
                discard(old, 1);
                return;
            }
            if (data.has(MobInstance.TEMPORARY_VEHICLE_KEY, PersistentDataType.BYTE)) {
                // 等世界完成乘客树插入。临时载具定义可能已经删除，骑手仍应正常恢复。
                discard(old, 1);
                return;
            }
            val definitions = plugin.getDefinitions().getActive();
            if (definitions == null || !definitions.getMobs().containsKey(saved.getType())) {
                throw new IllegalArgumentException("UNKNOWN_MOB " + saved.getType());
            }
            // Folia 在实体调度器接手之前可能已经进行一次日照判断。
            if (old instanceof Zombie zombie && base(old).equals("zombie")
                    && definitions.getMobs().get(saved.getType()).getType().equals("zombie")) {
                zombie.setShouldBurnInDay(false);
            }
            if (alreadyLoaded) restore(old, saved);
            else old.getScheduler().run(plugin, task -> restore(old, saved), null);
        } catch (RuntimeException | SQLException failure) {
            plugin.getLogger().log(Level.SEVERE, "守卫数据校验失败 " + id + " " + failure.getMessage(), failure);
        }
    }

    private void restore(@NonNull Mob old, @NonNull MobSnapshot saved) {
        val id = saved.getUuid();
        if (!old.isValid() || old.isDead() || !old.getUniqueId().equals(id) || find(old) != null) return;
        try {
            val active = getSpawners().getActiveMobs();
            if (active.pending(id)) return;
            val definitions = plugin.getDefinitions().getActive();
            val rule = definitions == null ? null : definitions.getMobs().get(saved.getType());
            if (rule == null || !base(old).equals(rule.getType())) {
                plugin.getLogger().warning("BASE_MISMATCH " + id + " " + base(old) + " " + saved.getType());
                return;
            }
            val guard = NmsAccess.copy(old, rule.getType(), saved);
            guard.getInstance().configure(rule, true, null);
            guard.getInstance().prepareAttributes(attributes);
            val replacement = guard.getMob();
            if (!id.equals(replacement.getUniqueId())) throw new IllegalStateException("UUID_MISMATCH");
            val vehicle = old.getVehicle();
            val passengers = old.getPassengers();
            if (!active.replace(id, old, replacement)) return;
            try {
                old.remove();
                if (!NmsAccess.insert(guard, true)) throw new IllegalStateException("INSERT_FAILED");
            } catch (RuntimeException failure) {
                active.remove(id, replacement);
                throw failure;
            }
            guard.getInstance().syncAttributes(attributes);
            guard.getInstance().reconnectParent();
            if (vehicle != null && !vehicle.addPassenger(replacement)) {
                plugin.getLogger().warning("VEHICLE_REJECTED " + id);
            }
            for (val passenger : passengers) {
                if (!replacement.addPassenger(passenger)) plugin.getLogger().warning("PASSENGER_REJECTED " + id);
            }
        } catch (RuntimeException failure) {
            plugin.getLogger().log(Level.SEVERE, "守卫恢复失败 " + id + " " + failure.getMessage(), failure);
        }
    }

    @Override
    public void close() {
        removals.forEach(future -> future.completeExceptionally(new IllegalStateException("NOT_LOADED")));
        HandlerList.unregisterAll(this);
        HandlerList.unregisterAll(events);
        attributes.release(null);
        navigation.release(null);
        goals.release(null);
        if (spawners != null) {
            try {
                spawners.close();
            } catch (SQLException failure) {
                plugin.getLogger().log(Level.SEVERE, "关闭刷怪记录失败", failure);
            }
            spawners = null;
        }
        if (deaths == null) return;
        try {
            deaths.close();
        } catch (SQLException failure) {
            plugin.getLogger().log(Level.SEVERE, "关闭守卫死亡记录失败", failure);
        } finally {
            deaths = null;
        }
    }
}
