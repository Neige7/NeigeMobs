package pers.neige.mobs.entity;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import java.nio.ByteBuffer;
import java.sql.SQLException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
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
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.combat.CombatChange;
import pers.neige.mobs.common.MobSnapshot;
import pers.neige.mobs.event.NeigeMobAttackEvent;
import pers.neige.mobs.event.NeigeMobDamageEvent;
import pers.neige.mobs.event.NeigeMobDeathEvent;
import pers.neige.mobs.event.NeigeMobDeathSettledEvent;
import pers.neige.mobs.event.NeigeMobDyingEvent;
import pers.neige.mobs.event.NeigeMobHealEvent;
import pers.neige.mobs.event.NeigeMobInteractEvent;
import pers.neige.mobs.event.NeigeMobRemoveEvent;
import pers.neige.mobs.event.NeigeMobSpawnEvent;
import pers.neige.mobs.event.NeigeMobsClearEvent;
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
    private static final @NonNull NamespacedKey PAUSED = new NamespacedKey("neigemobs", "paused");
    private volatile @Nullable SpawnService spawners;
    private final @NonNull Set<CompletableFuture<Integer>> removals = ConcurrentHashMap.newKeySet();

    public @NonNull SpawnService getSpawners() {
        val service = spawners;
        if (service == null) throw new IllegalStateException("NOT_LOADED");
        return service;
    }

    public void start() {
        start(false);
    }

    public boolean isLedgerReady() {
        val service = spawners;
        return service != null && service.getLedger().writer.ready();
    }

    public @NonNull CompletableFuture<Void> ledgerStarted() {
        return getSpawners().getLedger().writer.started.thenApplyAsync(ignored -> null);
    }

    public @NonNull com.google.gson.JsonObject ledgerStatus() {
        return getSpawners().getLedger().writer.status();
    }

    public void start(boolean existing) {
        spawners = new SpawnService(plugin, existing);
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getPluginManager().registerEvents(events, plugin);
        // POSTWORLD 时出生点可能早已载入。此后只在实体进入世界时处理。
        for (val world : Bukkit.getWorlds()) {
            for (val mob : world.getEntitiesByClass(Mob.class)) {
                mob.getScheduler().run(plugin, task -> prepare(mob), null);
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
        return spawn(type, at, level, null, null, NeigeMobSpawnEvent.Reason.DIRECT, null);
    }

    @Nullable MobInstance spawn(@NonNull String type, @NonNull Location at, @Nullable Double level,
                                @Nullable SpawnLedger.Reservation reservation, @Nullable Encounters.Ticket ticket,
                                NeigeMobSpawnEvent.@NonNull Reason reason, @Nullable String spawnerId) {
        if (!isLedgerReady() || getSpawners().getLedger().writer.atCapacity()) return null;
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
        if (NeigeMobSpawnEvent.hasListeners()) {
            val event = new NeigeMobSpawnEvent(type, at, reason, spawnerId, level == null ? definition.number("level") : level);
            if (!event.call() || !plugin.isEnabled() || plugin.getDefinitions().getActive() != definitions
                    || !at.isWorldLoaded() || !Bukkit.isOwnedByCurrentRegion(at)
                    || !world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) return null;
            level = event.getLevel();
        }
        val guard = NmsAccess.create(at, definition.getType(), type, definition.number("max-health"));
        guard.getInstance().configure(definition, false, level);
        guard.getInstance().prepareAttributes(attributes);
        MobItems.equip(guard.getMob(), definition);
        if (!NmsAccess.insert(guard, false)) return null;
        val instance = guard.getInstance();
        val service = getSpawners();
        val active = service.getActiveMobs();
        val snapshot = instance.getSnapshot();
        val mob = guard.getMob();
        try {
            synchronized (active) {
                if (!active.owns(snapshot.getUuid(), mob)) return null;
                instance.register(service.getEncounters().birth(snapshot, reservation, ticket));
            }
        } catch (IllegalStateException failure) {
            active.remove(snapshot.getUuid(), mob);
            mob.remove();
            if ("LEDGER_BUSY".equals(failure.getMessage()) || "LEDGER_CAPACITY".equals(failure.getMessage()) || !isLedgerReady()) return null;
            throw failure;
        }
        instance.spawnReason(reason);
        instance.syncAttributes(attributes);
        return instance;
    }

    public @Nullable MobInstance find(@NonNull Entity entity) {
        val mob = handle(entity);
        return mob == null ? null : mob.getInstance();
    }

    /** 仅复制索引里的 UUID，不在锁内读取 Bukkit 对象或执行附属回调。 */
    public @NonNull Set<UUID> activeIds(@Nullable String type) {
        return getSpawners().getActiveMobs().ids(type);
    }

    /** 返回是否成功调度。执行前可能已经卸载、移除、进入死亡流程或更换了实体。 */
    public boolean runIfReady(@NonNull Plugin owner, @NonNull UUID id,
                              @NonNull Consumer<MobInstance> action) {
        val active = getSpawners().getActiveMobs();
        val entity = active.tracked(id);
        return entity != null && entity.getScheduler().run(owner, task -> {
            if (!plugin.isEnabled() || !entity.isValid() || entity.isDead() || !active.owns(id, entity)) return;
            val instance = find(entity);
            if (instance != null && instance.isReady()) action.accept(instance);
        }, null) != null;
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
                    service.getActiveMobs().invalidate(service.getEncounters(), id, type)
                            .thenCompose(batch -> batch.committed().thenApplyAsync(ok -> {
                                if (!ok) throw new IllegalStateException("LEGACY_UUID_LIMIT");
                                if (service != spawners || !plugin.isEnabled()) throw new IllegalStateException("NOT_LOADED");
                                int count = 0;
                                for (val mob : batch.targets()) discard(mob, 1 + count++ / 128);
                                return count;
                            })).whenComplete((count, error) -> {
                                if (error != null) result.completeExceptionally(error);
                                else {
                                    result.complete(count);
                                    if (plugin.isEnabled() && NeigeMobsClearEvent.hasListeners()) {
                                        Bukkit.getGlobalRegionScheduler().execute(plugin, () -> new NeigeMobsClearEvent(id, type, count).call());
                                    }
                                }
                            });
                } catch (RuntimeException failure) {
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

    private boolean protectedMob(@NonNull Entity entity) {
        if (!(entity instanceof Mob) || !entity.getPersistentDataContainer().has(MobInstance.KEY)) return false;
        val instance = find(entity);
        return instance == null || !instance.isReady();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void protect(@NonNull EntityDamageEvent event) {
        if (protectedMob(event.getEntity())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void interact(@NonNull PlayerInteractEntityEvent event) {
        if (protectedMob(event.getRightClicked())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void beforeInteract(@NonNull PlayerInteractEntityEvent event) {
        if (!NeigeMobInteractEvent.hasListeners() || event.getHand() != org.bukkit.inventory.EquipmentSlot.HAND
                || !Bukkit.isOwnedByCurrentRegion(event.getRightClicked())) return;
        val instance = find(event.getRightClicked());
        if (instance != null && !new NeigeMobInteractEvent(instance, event.getPlayer()).call()) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void capture(@NonNull EntityDeathEvent event) {
        val entity = event.getEntity();
        if (!(entity instanceof Mob) || !entity.getPersistentDataContainer().has(MobInstance.KEY)) return;
        val instance = find(entity);
        if (instance == null || !instance.capture(event)) event.setCancelled(true);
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
                    if (NeigeMobAttackEvent.hasListeners()) {
                        val hook = new NeigeMobAttackEvent(attacker, victim.getUniqueId(), event.getDamage(), event.getCause());
                        if (!hook.call()) {
                            event.setCancelled(true);
                            return;
                        }
                        if (hook.getAmount() != event.getDamage()) event.setDamage(hook.getAmount());
                    }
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
        if (NeigeMobDamageEvent.hasListeners()) {
            val hook = new NeigeMobDamageEvent(instance, instance.getIncoming(), event.getDamage(), event.getCause());
            if (!hook.call() || !instance.isReady()) {
                event.setCancelled(true);
                return;
            }
            if (hook.getAmount() != event.getDamage()) event.setDamage(hook.getAmount());
        }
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
        if (protectedMob(event.getEntity())) {
            event.setCancelled(true);
            return;
        }
        val instance = find(event.getEntity());
        if (instance == null) return;
        if (NeigeMobHealEvent.hasListeners()) {
            val hook = new NeigeMobHealEvent(instance, event.getAmount(), event.getRegainReason());
            if (!hook.call() || !instance.isReady()) {
                event.setCancelled(true);
                return;
            }
            if (hook.getAmount() != event.getAmount()) event.setAmount(hook.getAmount());
        }
        val change = instance.intercept("before-heal", null, event.getAmount(), null, null);
        if (change == null) return;
        if (change.isCancelled()) event.setCancelled(true);
        else event.setAmount(change.getAmount());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void dying(@NonNull EntityDeathEvent event) {
        val instance = find(event.getEntity());
        if (instance == null) return;
        if (NeigeMobDyingEvent.hasListeners()) {
            val hook = new NeigeMobDyingEvent(instance, instance.getIncoming());
            if (!hook.call()) {
                event.setReviveHealth(Math.min(hook.getReviveHealth(), instance.getMob().getMaxHealth()));
                event.setCancelled(true);
                return;
            }
        }
        val change = instance.intercept("dying", null, 0, null, null);
        if (change == null || change.getRevive() <= 0) return;
        event.setReviveHealth(change.getRevive());
        event.setCancelled(true);
    }

    void claim(@NonNull MobInstance instance, @NonNull Consumer<UUID> resume) {
        val mob = instance.getMob();
        val snapshot = instance.getSnapshot();
        val id = snapshot.getUuid();
        val service = getSpawners();
        val active = service.getActiveMobs();
        val op = UUID.randomUUID();
        CompletableFuture<Boolean> commit;
        try {
            commit = active.claim(mob, snapshot, op);
        } catch (IllegalStateException busy) {
            val registration = instance.getRegistration();
            if (isLedgerReady()) mob.getScheduler().runDelayed(plugin, task -> {
                if (instance.getRegistration() == registration && active.owns(id, mob)) claim(instance, resume);
            }, null, 2);
            return;
        }
        if (commit == null) return;
        commit.whenCompleteAsync((won, failure) -> {
            if (!op.equals(active.operation(id))) return;
            // 调度器退役也可能只是卸载。在进入原版死亡前只能撤销预留，真正销毁由 onRemove 处理。
            Runnable cancel = () -> active.resolve(id, op, () -> service.getLedger().writer.ready()
                    ? service.getLedger().cancel(id, op) : CompletableFuture.completedFuture(false));
            if (failure != null || !won || spawners != service || !isLedgerReady()) {
                cancel.run();
                return;
            }
            try {
                if (mob.getScheduler().run(plugin, task -> {
                    if (!op.equals(active.operation(id))) return;
                    if (spawners != service || !isLedgerReady() || !mob.isValid() || !active.owns(id, mob)
                            || find(mob) != instance) cancel.run();
                    else resume.accept(op);
                }, cancel) == null) cancel.run();
            } catch (RuntimeException unavailable) {
                cancel.run();
                throw unavailable;
            }
        });
    }

    void cancel(@NonNull MobInstance instance, @NonNull UUID op, @NonNull Runnable thaw) {
        val id = instance.getSnapshot().getUuid();
        val registration = instance.getRegistration();
        val service = getSpawners();
        val active = service.getActiveMobs();
        val commit = active.resolve(id, op, () -> service.getLedger().cancel(id, op));
        if (commit == null) return;
        commit.thenAcceptAsync(ok -> {
            if (ok && isLedgerReady()) instance.getMob().getScheduler().run(plugin, task -> {
                if (instance.getRegistration() == registration && active.owns(id, instance.getMob())) thaw.run();
            }, null);
        });
    }

    void settle(@NonNull MobInstance instance, @NonNull UUID op, @Nullable EntityDeathEvent event) {
        val id = instance.getSnapshot().getUuid();
        val service = getSpawners();
        val active = service.getActiveMobs();
        val commit = active.resolve(id, op, () -> {
            active.remove(id, instance.getMob());
            return service.removed(id, op, event != null && !event.isCancelled());
        });
        if (commit == null) return;
        if (event == null || event.isCancelled()) return;
        val snapshot = instance.getSnapshot();
        val killer = instance.getIncoming();
        val spawner = instance.getSpawnerId();
        val at = event.getEntity().getLocation();
        try {
            instance.finishDamage();
            events.killed(event);
        } catch (RuntimeException failure) {
            plugin.getLogger().log(Level.SEVERE, "怪物死亡动作执行失败 " + id, failure);
        }
        val notify = NeigeMobDeathSettledEvent.hasListeners();
        val scores = notify || NeigeMobDeathEvent.hasListeners() ? instance.contributions() : java.util.Map.<UUID, Double>of();
        if (NeigeMobDeathEvent.hasListeners()) new NeigeMobDeathEvent(instance, op, killer, scores).call();
        val definitions = plugin.getDefinitions().getActive();
        val definition = definitions == null ? null : definitions.getMobs().get(snapshot.getType());
        Runnable plan = null;
        try {
            if (definition != null) plan = MobItems.plan(plugin, event, instance, definition, definitions.getDropTables(), at);
        } catch (RuntimeException failure) {
            plugin.getLogger().log(Level.SEVERE, "怪物掉落计算失败 " + id, failure);
        }
        if (!notify && plan == null) return;
        val drop = plan;
        val world = at.getWorld().getUID();
        commit.thenAcceptAsync(ok -> {
            if (!ok || !plugin.isEnabled()) return;
            Bukkit.getRegionScheduler().run(plugin, at, task -> {
                if (notify) new NeigeMobDeathSettledEvent(snapshot, op, killer, scores, spawner,
                        world, at.getX(), at.getY(), at.getZ()).call();
                if (drop != null) drop.run();
            });
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onAdd(@NonNull EntityAddToWorldEvent event) {
        if (!(event.getEntity() instanceof Mob entity)) return;
        val instance = NmsAccess.find(entity);
        if (instance == null || instance.isDetached()) prepare(entity);
        else if (getSpawners().getActiveMobs().add(entity, instance.getSnapshot(), instance)) getSpawners().loaded(entity);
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
        if (instance == null && !entity.getPersistentDataContainer().has(MobInstance.KEY)) return;
        val id = entity.getUniqueId();
        val service = getSpawners();
        val active = service.getActiveMobs();
        boolean destroyed = NmsAccess.destroyed(entity);
        synchronized (active) {
            if (active.remove(id, entity) && isLedgerReady() && (instance == null || !instance.isResuming())) {
                val op = active.operation(id);
                if (op != null) {
                    active.resolve(id, op, () -> destroyed ? service.removed(id, op, false) : service.getLedger().cancel(id, op));
                } else if (destroyed) service.removed(id, null, false);
                if (!destroyed) service.getLedger().loaded(id, false);
            }
        }
        if (instance != null) {
            instance.retire();
            if (NeigeMobRemoveEvent.hasListeners()) {
                new NeigeMobRemoveEvent(instance.getSnapshot(), instance.removalReason(destroyed)).call();
            }
        }
    }

    private void prepare(@NonNull Mob old) {
        val instance = NmsAccess.find(old);
        if (instance != null && !instance.isDetached()) return;
        val data = old.getPersistentDataContainer();
        if (!data.has(MobInstance.KEY)) return;
        // 等待期间也可能保存、卸载，保留原来的 AI 和无敌状态供替换实例还原。
        if (instance == null) {
            if (!data.has(PAUSED)) data.set(PAUSED, PersistentDataType.BYTE,
                    (byte) ((old.isAware() ? 1 : 0) | (old.isInvulnerable() ? 2 : 0)));
            old.setAware(false);
            old.setInvulnerable(true);
        }
        if (!isLedgerReady()) {
            ledgerStarted().thenRunAsync(() -> {
                if (isLedgerReady()) old.getScheduler().run(plugin, task -> prepare(old), null);
            });
            return;
        }
        val id = old.getUniqueId();
        try {
            val bytes = data.get(MobInstance.KEY, PersistentDataType.BYTE_ARRAY);
            if (bytes == null) throw new IllegalArgumentException("MISSING_DATA");
            val saved = MobSnapshot.decode(id, bytes);
            val service = getSpawners();
            val active = service.getActiveMobs();
            if (!active.add(old, saved, instance)) {
                if (!service.getLedger().current(saved)) {
                    // 等到先入队的清除提交。失败时保持隔离，不能提前删掉原版实体。
                    val ledger = service.getLedger();
                    val commit = ledger.slot(id) == null ? ledger.rotation()
                            : service.getEncounters().clear(id, null);
                    commit.thenRunAsync(() -> {
                        if (isLedgerReady()) discard(old, 1);
                    });
                }
                return;
            }
            val definitions = plugin.getDefinitions().getActive();
            // Folia 在实体调度器接手之前可能已经进行一次日照判断。
            if (old instanceof Zombie zombie && base(old).equals("zombie") && definitions != null
                    && definitions.getMobs().containsKey(saved.getType())
                    && definitions.getMobs().get(saved.getType()).getType().equals("zombie")) {
                zombie.setShouldBurnInDay(false);
            }
            CompletableFuture<Boolean> checked;
            try {
                checked = service.getLedger().restore(saved, instance == null && ByteBuffer.wrap(bytes).getInt() < 4);
                if (instance != null) instance.register(checked);
            } catch (IllegalStateException busy) {
                if (isLedgerReady()) old.getScheduler().runDelayed(plugin, task -> prepare(old), null, 2);
                return;
            }
            checked.thenAcceptAsync(allow -> {
                if (!isLedgerReady()) return;
                old.getScheduler().run(plugin, task -> {
                    if (service != spawners || !isLedgerReady() || !active.owns(id, old)
                            || instance != null && instance.getRegistration() != checked) return;
                    if (!allow) {
                        active.remove(id, old);
                        discard(old, 1);
                    } else if (old.getPersistentDataContainer().has(MobInstance.TEMPORARY_VEHICLE_KEY, PersistentDataType.BYTE)) {
                        discard(old, 1);
                    } else if (instance != null) service.loaded(old);
                    else restore(old, saved);
                }, null);
            });
        } catch (RuntimeException failure) {
            plugin.getLogger().log(Level.SEVERE, "守卫数据校验失败 " + id + " " + failure.getMessage(), failure);
        }
    }

    private void restore(@NonNull Mob old, @NonNull MobSnapshot saved) {
        val id = saved.getUuid();
        if (!old.isValid() || old.isDead() || !old.getUniqueId().equals(id) || find(old) != null) return;
        try {
            val active = getSpawners().getActiveMobs();
            if (!active.owns(id, old)) return;
            val definitions = plugin.getDefinitions().getActive();
            val rule = definitions == null ? null : definitions.getMobs().get(saved.getType());
            if (rule == null || !base(old).equals(rule.getType())) {
                plugin.getLogger().warning("BASE_MISMATCH " + id + " " + base(old) + " " + saved.getType());
                return;
            }
            val guard = NmsAccess.copy(old, rule.getType(), saved);
            val replacement = guard.getMob();
            val data = replacement.getPersistentDataContainer();
            val flags = data.getOrDefault(PAUSED, PersistentDataType.BYTE, (byte) 1);
            replacement.setAware((flags & 1) != 0);
            replacement.setInvulnerable((flags & 2) != 0);
            data.remove(PAUSED);
            guard.getInstance().register(CompletableFuture.completedFuture(true));
            guard.getInstance().configure(rule, true, null);
            guard.getInstance().prepareAttributes(attributes);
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
    }
}
