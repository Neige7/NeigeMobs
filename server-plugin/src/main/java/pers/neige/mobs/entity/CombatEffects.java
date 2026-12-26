package pers.neige.mobs.entity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.UUID;
import java.util.logging.Level;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Frog;
import org.bukkit.entity.LivingEntity;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.event.NeigeMobAuraEvent;
import pers.neige.mobs.event.NeigeMobProjectileHitEvent;
import pers.neige.mobs.event.NeigeMobSkillHitEvent;
import pers.neige.mobs.event.NeigeMobSpawnEvent;
import pers.neige.mobs.combat.CombatPoint;
import pers.neige.mobs.definition.DefinitionSet;
import pers.neige.mobs.definition.DefinitionSet.Rule;

/** 仅在有任务时订阅实体刻。所有回调都在所属实体的区域内执行。 */
@RequiredArgsConstructor
final class CombatEffects {
    private final @NonNull MobInstance owner;
    private final @NonNull NeigeMobsPlugin plugin;
    private final @NonNull List<Effect> jobs = new ArrayList<>();
    private final @NonNull HitWindow immunity = new HitWindow();
    private @Nullable Effect tongue;
    private boolean scheduled;
    private boolean removed;

    @FunctionalInterface
    private interface Step {
        boolean advance(int age);
    }

    @RequiredArgsConstructor
    private static final class Effect {
        final @NonNull DefinitionSet generation;
        final @NonNull Rule rule;
        final @NonNull Step step;
        final @NonNull Runnable cleanup;
        @Nullable Runnable onEnd;
        boolean ending;
        int age;
        boolean stopped;

        boolean active() {
            return !stopped && (!(cleanup instanceof TargetEffects.Modifier modifier) || !modifier.cancelled);
        }

        boolean aura(@Nullable String name, @Nullable String tag) {
            if (stopped || ending || !rule.getType().equals("aura")) return false;
            if (tag == null) return rule.text("id").equals(name);
            return rule.getParams().get("tags") instanceof java.util.Set<?> tags && tags.contains(tag);
        }

        void stop() {
            if (stopped) return;
            stopped = true;
            cleanup.run();
        }
    }

    int size() {
        int count = 0;
        for (val job : jobs) if (job.active()) count++;
        return count;
    }

    void remove() {
        removed = true;
        for (val job : jobs) job.stop();
    }

    int stacks(@NonNull Rule query) {
        int count = 0;
        val active = plugin.getDefinitions().getActive();
        val name = (String) query.getParams().get("id");
        val tag = (String) query.getParams().get("tag");
        for (val job : jobs) if (job.generation == active && job.aura(name, tag)) count++;
        return count;
    }

    void dispel(@Nullable String name, @Nullable String tag, int limit) {
        val active = plugin.getDefinitions().getActive();
        for (int i = 0, n = jobs.size(); i < n; i++) {
            val job = jobs.get(i);
            if (!job.aura(name, tag)) continue;
            if (job.generation != active) {
                job.stop();
                continue;
            }
            finish(job);
            if (--limit == 0) break;
        }
    }

    private void finish(@NonNull Effect job) {
        if (job.stopped) return;
        job.stop();
        val callback = job.onEnd;
        if (callback == null || removed || job.generation != plugin.getDefinitions().getActive()) return;
        // 即时回收该层，结束动作复用下一实体刻的有效性检查，避免驱散期间重入。
        val pending = new Effect(job.generation, job.rule, age -> {
            callback.run();
            return false;
        }, () -> {});
        pending.ending = true;
        add(pending);
    }

    private void check(@NonNull DefinitionSet generation) {
        check(generation, null);
    }

    private void check(@NonNull DefinitionSet generation, @Nullable TargetEffects.Modifier replacing) {
        owner.checkOwner();
        if (removed || plugin.getDefinitions().getActive() != generation) throw new IllegalStateException("STALE_CAST");
        if (jobs.size() >= 64 && size() >= 64
                && (replacing == null || jobs.stream().noneMatch(job -> job.cleanup == replacing))) {
            throw new IllegalStateException("EFFECT_LIMIT");
        }
    }

    private void add(@NonNull Effect effect) {
        jobs.add(effect);
        if (scheduled) return;
        val task = owner.getMob().getScheduler().runAtFixedRate(plugin, handle -> {
            tick();
            if (jobs.isEmpty()) {
                handle.cancel();
                scheduled = false;
            }
        }, null, 1, 1);
        if (task == null) {
            remove();
            throw new IllegalStateException("RETIRED_ENTITY");
        }
        scheduled = true;
    }

    private void tick() {
        // 本刻新建的任务从下一刻开始，光环可以在自己的回调里被撤销。
        for (int i = 0, n = jobs.size(); i < n; i++) {
            val job = jobs.get(i);
            if (!job.active()) continue;
            try {
                if (removed || job.generation != plugin.getDefinitions().getActive() || !owner.getMob().isValid()
                        || owner.getMob().isDead() || NmsAccess.find(owner.getMob()) != owner) job.stop();
                else if (!job.step.advance(++job.age)) finish(job);
            } catch (RuntimeException error) {
                job.stop();
                plugin.getLogger().log(Level.WARNING, "延时技能失败 " + job.rule.getSource(), error);
            }
        }
        jobs.removeIf(job -> !job.active());
    }

    void await(@NonNull DefinitionSet generation, @NonNull Rule rule, @NonNull java.util.function.IntPredicate pending) {
        check(generation);
        int interval = (int) rule.number("interval"), timeout = (int) rule.number("timeout");
        int depth = owner.encounter().hops;
        add(new Effect(generation, rule, age -> {
            if (age < timeout && age % interval != 0) return true;
            return owner.encounter().continueStep(depth, () -> pending.test(age));
        }, () -> {}));
    }

    void schedule(@NonNull DefinitionSet generation, @NonNull Rule rule, @NonNull Runnable pulse, @Nullable Runnable end) {
        check(generation);
        if (rule.getType().equals("delay")) {
            int delay = (int) rule.number("ticks");
            add(new Effect(generation, rule, age -> {
                if (age < delay) return true;
                pulse.run();
                return false;
            }, () -> {}));
            return;
        }
        val name = rule.text("id");
        int stacks = 0;
        for (int i = jobs.size() - 1; i >= 0; i--) {
            val old = jobs.get(i);
            if (old.aura(name, null) && ++stacks >= rule.number("max-stacks")) old.stop();
        }
        val speed = owner.getMob().getAttribute(NmsAccess.SPEED);
        val factor = rule.number("speed-multiplier");
        val modifier = factor == 1 ? null : new AttributeModifier("neigemobs-aura", factor - 1,
                AttributeModifier.Operation.MULTIPLY_SCALAR_1);
        if (modifier != null) speed.addTransientModifier(modifier);
        int interval = (int) rule.number("interval"), duration = (int) rule.number("duration");
        val aura = new Effect(generation, rule, age -> {
            if (age % interval == 0) pulse.run();
            return age < duration;
        }, () -> {
            // 附属可能在光环期间首次接管本属性，此时旧 Bukkit 包装对象指向原来的 NMS 实例。
            if (modifier != null) owner.getMob().getAttribute(NmsAccess.SPEED).removeModifier(modifier);
            if (NeigeMobAuraEvent.hasListeners()) new NeigeMobAuraEvent(owner, name, NeigeMobAuraEvent.Stage.STOP).call();
        });
        aura.onEnd = end;
        add(aura);
        if (NeigeMobAuraEvent.hasListeners()) new NeigeMobAuraEvent(owner, name, NeigeMobAuraEvent.Stage.START).call();
    }

    void tongue(@NonNull Frog frog, @NonNull LivingEntity target, @NonNull Rule rule) {
        val generation = plugin.getDefinitions().getActive();
        check(generation);
        if (tongue != null) tongue.stop();
        val id = target.getUniqueId();
        NmsAccess.tongueTarget(frog, target);
        frog.setTongueTarget(target);
        NmsAccess.pose(frog, "USING_TONGUE");
        tongue = new Effect(generation, rule, age -> {
            val victim = frog.getWorld().getEntity(id);
            return age < 10 && victim != null && Bukkit.isOwnedByCurrentRegion(victim) && victim.isValid() && !victim.isDead();
        }, () -> {
            tongue = null;
            if (!Bukkit.isOwnedByCurrentRegion(frog) || !frog.isValid() || NmsAccess.find(frog) != owner) return;
            NmsAccess.clearTongueTarget(frog, id);
            val current = frog.getTongueTarget();
            if (current != null && !current.getUniqueId().equals(id)) return;
            frog.setTongueTarget(null);
            if (frog.getPose() == org.bukkit.entity.Pose.USING_TONGUE) NmsAccess.pose(frog, "STANDING");
        });
        add(tongue);
    }

    void modifier(@NonNull LivingEntity target, @NonNull Rule rule) {
        int duration = (int) rule.number("duration");
        val generation = plugin.getDefinitions().getActive();
        val cleanup = plugin.getMobs().targetEffects.modifier(target, rule,
                duration > 0 ? previous -> check(generation, previous) : null);
        if (cleanup != null) add(new Effect(generation, rule, age -> age < duration, cleanup));
    }

    void stun(@NonNull DefinitionSet generation, @NonNull Rule rule, @NonNull LivingEntity target) {
        check(generation);
        int duration = (int) rule.number("duration");
        boolean freezePosition = Boolean.TRUE.equals(rule.getParams().get("freeze-position"));
        boolean freezeFacing = Boolean.TRUE.equals(rule.getParams().get("freeze-facing"));
        val anchor = target.getLocation();
        val cleanup = plugin.getMobs().targetEffects.stun(target, rule);
        add(new Effect(generation, rule, age -> {
            if (!Bukkit.isOwnedByCurrentRegion(target) || !target.isValid() || target.isDead()
                    || target.getWorld() != anchor.getWorld()) return false;
            target.setVelocity(new Vector());
            if (freezePosition && Bukkit.isOwnedByCurrentRegion(anchor)) {
                val at = anchor.clone();
                if (!freezeFacing) {
                    val current = target.getLocation();
                    at.setYaw(current.getYaw());
                    at.setPitch(current.getPitch());
                }
                if (!at.equals(target.getLocation())) target.teleportAsync(at);
            } else if (freezeFacing) {
                target.setRotation(anchor.getYaw(), anchor.getPitch());
            }
            return age < duration;
        }, cleanup));
    }

    void summon(@NonNull DefinitionSet generation, @NonNull Rule rule, @NonNull Location at, @Nullable UUID master) {
        check(generation);
        val family = owner.encounter();
        val link = family.reserve(master, Boolean.TRUE.equals(rule.getParams().get("protect-parent")));
        if (link == null) return;
        MobInstance child = null;
        try {
            child = plugin.getMobs().spawn(rule.text("mob"), at, null, null, null, NeigeMobSpawnEvent.Reason.SUMMON, null);
        } finally {
            if (child == null) link.release();
        }
        if (child == null) return;
        child.spawnerChain(owner.spawnerChain());
        family.attach(child, link);
        val entity = child.getMob();
        val id = entity.getUniqueId();
        val store = plugin.getDefinitions();
        int duration = (int) rule.number("duration");
        try {
            // 不保存载具也会丢掉整棵乘客树。载具随骑手写入，由恢复流程在读档时拆除。
            if (rule.getType().equals("mount")) {
                entity.getPersistentDataContainer().set(MobInstance.TEMPORARY_VEHICLE_KEY, PersistentDataType.BYTE, (byte) 1);
                entity.setPersistent(true);
            } else entity.setPersistent(false);
            child.saveRelations();
            if (rule.getType().equals("mount") && !mount(entity, owner.getMob(), rule.text("mode"))
                    || rule.getType().equals("summon-passenger") && !mount(owner.getMob(), entity, rule.text("mode"))) {
                family.detach(id, link, generation);
                entity.remove();
                return;
            }
            val mode = rule.text("threat");
            if (!mode.equals("empty")) child.inheritThreat(owner, mode.equals("share"));
            // 动态改父体不应立即删除临时召唤物，也不能让它逃过原定的寿命。
            val expired = new java.util.concurrent.atomic.AtomicBoolean();
            val task = entity.getScheduler().runAtFixedRate(plugin, handle -> {
                if (link.died || expired.get() || generation != store.getActive()) {
                    handle.cancel();
                    if (!entity.isDead()) entity.remove();
                }
            }, () -> expired.set(true), 1, 1);
            if (task == null) throw new IllegalStateException("RETIRED_SUMMON");
            add(new Effect(generation, rule, age -> !link.died && !expired.get() && age < duration, () -> {
                expired.set(true);
                family.detach(id, link, generation);
            }));
        } catch (RuntimeException failure) {
            family.detach(id, link, generation);
            entity.remove();
            throw failure;
        }
    }

    private static boolean mount(@NonNull org.bukkit.entity.Entity vehicle, @NonNull org.bukkit.entity.Entity passenger,
                              @NonNull String mode) {
        if ("replace".equals(mode)) vehicle.eject();
        else if ("set".equals(mode) && !vehicle.getPassengers().isEmpty()) return false;
        return vehicle.addPassenger(passenger);
    }

    void shoot(@NonNull DefinitionSet generation, @NonNull Rule rule, @NonNull LivingEntity target) {
        check(generation);
        val shot = new Shot(generation, rule, target);
        if (shot.direction.lengthSquared() > 0) add(new Effect(generation, rule, shot::advance, () -> {}));
    }

    private final class Shot {
        private final @NonNull DefinitionSet generation;
        private final @NonNull Rule rule;
        private final @NonNull Location from = owner.getMob().getEyeLocation();
        private final @NonNull Vector direction = new Vector();
        private final int depth = owner.encounter().hops;
        private final boolean homing;
        private final double speed;
        private final @Nullable HashSet<UUID> hitIds;
        private @NonNull UUID target;
        private double remaining;
        private int jumps;
        private boolean connected;

        Shot(@NonNull DefinitionSet generation, @NonNull Rule rule, @NonNull LivingEntity target) {
            this.generation = generation;
            this.rule = rule;
            this.target = target.getUniqueId();
            homing = rule.text("mode").equals("homing");
            remaining = rule.number("range");
            speed = rule.text("mode").equals("ray") ? remaining : rule.number("speed");
            jumps = (int) rule.number("jumps");
            hitIds = jumps == 0 ? null : new HashSet<>();
            aim(target);
        }

        private boolean aim(@NonNull LivingEntity entity) {
            direction.copy(entity.getBoundingBox().getCenter()).subtract(from.toVector());
            if (direction.lengthSquared() < 1.0E-12) {
                direction.zero();
                return false;
            }
            direction.normalize();
            return true;
        }

        private boolean eligible(@NonNull org.bukkit.entity.Entity entity) {
            return entity != owner.getMob() && entity instanceof LivingEntity && Bukkit.isOwnedByCurrentRegion(entity)
                    && entity.isValid() && !entity.isDead() && (hitIds == null || !hitIds.contains(entity.getUniqueId()));
        }

        boolean advance(int age) {
            val world = from.getWorld();
            if (owner.getMob().getWorld() != world || !Bukkit.isOwnedByCurrentRegion(from)) return false;
            if (homing) {
                val entity = world.getEntity(target);
                if (!(entity instanceof LivingEntity living) || !eligible(entity) || !aim(living)) return false;
            }
            double distance = Math.min(speed, remaining);
            while (distance > 0) {
                double step = Math.min(8, distance);
                val end = from.clone().add(direction.clone().multiply(step));
                if (end.getY() < world.getMinHeight() || end.getY() >= world.getMaxHeight() || !loaded(from, end)) return false;
                val hit = world.rayTrace(from, direction, step, FluidCollisionMode.NEVER, true, 0, this::eligible);
                if (hit != null) {
                    if (!(hit.getHitEntity() instanceof LivingEntity victim)) return false;
                    val at = hit.getHitPosition();
                    from.set(at.getX(), at.getY(), at.getZ());
                    owner.encounter().continuation(depth, () -> connected = impact(generation, rule, victim,
                            new CombatPoint(world.getUID(), at.getX(), at.getY(), at.getZ())));
                    return connected && !removed && hitIds != null && jumps > 0 && chain(victim.getUniqueId());
                }
                from.set(end.getX(), end.getY(), end.getZ());
                remaining -= step;
                distance -= step;
            }
            return remaining > 0;
        }

        private boolean chain(@NonNull UUID hit) {
            hitIds.add(hit);
            double radius = rule.number("jump-radius");
            val start = from.toVector();
            LivingEntity next = null;
            double best = radius * radius;
            for (val candidate : from.getWorld().getNearbyLivingEntities(from, radius)) {
                if (!eligible(candidate)) continue;
                double distance = candidate.getBoundingBox().getCenter().distanceSquared(start);
                if (distance > best || next != null && distance == best && candidate.getUniqueId().compareTo(next.getUniqueId()) > 0) continue;
                best = distance;
                next = candidate;
            }
            if (next == null || !aim(next)) return false;
            target = next.getUniqueId();
            jumps--;
            remaining = Math.min(radius, rule.number("range"));
            return true;
        }
    }

    static boolean loaded(@NonNull Location from, @NonNull Location end) {
        val world = from.getWorld();
        int ax = from.getBlockX() >> 4, az = from.getBlockZ() >> 4;
        int bx = end.getBlockX() >> 4, bz = end.getBlockZ() >> 4;
        for (int x = Math.min(ax, bx); x <= Math.max(ax, bx); x++) {
            for (int z = Math.min(az, bz); z <= Math.max(az, bz); z++) {
                if (!Bukkit.isOwnedByCurrentRegion(world, x, z) || !world.isChunkLoaded(x, z)) return false;
            }
        }
        return true;
    }

    private boolean impact(@NonNull DefinitionSet generation, @NonNull Rule rule, @NonNull LivingEntity victim, @NonNull CombatPoint at) {
        val id = victim.getUniqueId();
        val group = (String) rule.getParams().getOrDefault("group", rule.getSource());
        long now = TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
        if (!immunity.permits(group, id, now)) return false;
        if (NeigeMobProjectileHitEvent.hasListeners()) {
            val hit = new NeigeMobProjectileHitEvent(owner, id, at.getX(), at.getY(), at.getZ());
            if (!hit.call() || removed || !owner.isReady() || !victim.isValid() || victim.isDead()) return false;
        }
        if (rule.getParams().containsKey("amount")) {
            double before = victim.getHealth() + victim.getAbsorptionAmount();
            double amount = owner.damageAmount(rule);
            if (amount > 0) victim.damage(amount, owner.getMob());
            if (victim.getHealth() + victim.getAbsorptionAmount() >= before) return false;
        }
        if (rule.getParams().containsKey("immunity")) {
            immunity.record(group, id, now, (long) rule.number("immunity"));
        }
        if (!removed && plugin.getDefinitions().getActive() == generation && owner.getMob().isValid() && !owner.getMob().isDead()) {
            owner.encounter().impact(generation, rule, id, at);
            if (NeigeMobSkillHitEvent.hasListeners()) new NeigeMobSkillHitEvent(owner, id, true).call();
            return true;
        }
        return false;
    }
}
