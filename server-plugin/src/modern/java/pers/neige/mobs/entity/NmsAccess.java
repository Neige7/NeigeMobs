package pers.neige.mobs.entity;

import com.destroystokyo.paper.entity.ai.PaperCustomGoal;
import lombok.NonNull;
import lombok.experimental.UtilityClass;
import lombok.val;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.entity.LivingEntity;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.Entity;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.common.MobSnapshot;

@UtilityClass
class NmsAccess {
    static @Nullable org.bukkit.Particle particle(@NonNull String key) {
        return org.bukkit.Registry.PARTICLE_TYPE.get(NamespacedKey.fromString(key));
    }

    static final @NonNull Attribute SPEED = Attribute.MOVEMENT_SPEED;
    static final @NonNull NamespacedKey SHIELD = new NamespacedKey("neigemobs", "shield");

    static void absorption(@NonNull org.bukkit.entity.LivingEntity entity, double amount) {
        amount = Math.min(Float.MAX_VALUE, amount);
        val cap = entity.getAttribute(Attribute.MAX_ABSORPTION);
        if (cap != null) {
            if (cap.getModifier(SHIELD) != null) cap.removeModifier(SHIELD);
            double extra = amount - cap.getValue();
            if (extra > 0) cap.addTransientModifier(new AttributeModifier(SHIELD, extra, AttributeModifier.Operation.ADD_NUMBER));
        }
        entity.setAbsorptionAmount(amount);
    }

    static @Nullable NeigeMob handle(@NonNull Entity entity) {
        return ((CraftEntity) entity).getHandle() instanceof NeigeMob mob ? mob : null;
    }

    static @Nullable MobInstance find(@NonNull Entity entity) {
        val mob = handle(entity);
        return mob == null ? null : mob.getInstance();
    }

    static boolean canAttack(@NonNull Entity from, @NonNull Entity target) {
        return ((LivingEntity) ((CraftEntity) from).getHandle()).canAttack(
                (LivingEntity) ((CraftEntity) target).getHandle());
    }

    static double distanceSquared(@NonNull Entity from, @NonNull Entity to) {
        return ((CraftEntity) from).getHandle().distanceToSqr(((CraftEntity) to).getHandle());
    }

    static void pose(@NonNull Entity entity, @NonNull String name) {
        ((CraftEntity) entity).getHandle().setPose(net.minecraft.world.entity.Pose.valueOf(name));
    }

    static boolean projectileHittable(@NonNull Entity entity) {
        return ((CraftEntity) entity).getHandle().canBeHitByProjectile();
    }

    static void releaseItem(@NonNull org.bukkit.entity.LivingEntity entity) {
        ((LivingEntity) ((CraftEntity) entity).getHandle()).releaseUsingItem();
    }

    static void tongueTarget(@NonNull org.bukkit.entity.Frog frog, @NonNull org.bukkit.entity.LivingEntity target) {
        val brain = ((LivingEntity) ((CraftEntity) frog).getHandle()).getBrain();
        brain.setMemory(MemoryModuleType.ATTACK_TARGET, (LivingEntity) ((CraftEntity) target).getHandle());
        brain.eraseMemory(MemoryModuleType.UNREACHABLE_TONGUE_TARGETS);
    }

    static void clearTongueTarget(@NonNull org.bukkit.entity.Frog frog, @NonNull java.util.UUID id) {
        val brain = ((LivingEntity) ((CraftEntity) frog).getHandle()).getBrain();
        val target = brain.getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null);
        if (target != null && target.getUUID().equals(id)) brain.eraseMemory(MemoryModuleType.ATTACK_TARGET);
    }

    static boolean harnessed(@NonNull Entity entity) {
        return entity instanceof org.bukkit.entity.HappyGhast ghast && ghast.getEquipment() != null && org.bukkit.Tag.ITEMS_HARNESSES.isTagged(
                ghast.getEquipment().getItem(org.bukkit.inventory.EquipmentSlot.BODY).getType());
    }

    static void harness(@NonNull Entity entity, boolean value) {
        if (!(entity instanceof org.bukkit.entity.HappyGhast ghast)) return;
        val equipment = ghast.getEquipment();
        if (equipment == null) return;
        val slot = org.bukkit.inventory.EquipmentSlot.BODY;
        if (!value || equipment.getItem(slot).getType().isAir()) equipment.setItem(slot, value
                ? new org.bukkit.inventory.ItemStack(org.bukkit.Material.WHITE_HARNESS) : null);
    }

    static void catType(@NonNull org.bukkit.entity.Cat cat, @NonNull String name) {
        val type = org.bukkit.Registry.CAT_VARIANT.get(NamespacedKey.minecraft(name.toLowerCase(java.util.Locale.ROOT)));
        if (type == null) throw new IllegalArgumentException(name);
        cat.setCatType(type);
    }

    private static @NonNull PathType terrain(@NonNull String name) {
        return switch (name) {
            case "water" -> PathType.WATER;
            case "water-border" -> PathType.WATER_BORDER;
            case "lava" -> PathType.LAVA;
            case "fire" -> PathType.FIRE;
            case "near-fire" -> PathType.FIRE_IN_NEIGHBOR;
            case "danger" -> PathType.DAMAGING;
            case "near-danger" -> PathType.DAMAGING_IN_NEIGHBOR;
            case "rail" -> PathType.RAIL;
            case "fence" -> PathType.FENCE;
            case "leaves" -> PathType.LEAVES;
            case "powder-snow" -> PathType.POWDER_SNOW;
            case "sticky-honey" -> PathType.STICKY_HONEY;
            default -> throw new IllegalArgumentException("UNKNOWN_TERRAIN " + name);
        };
    }

    static void cost(@NonNull Entity entity, @NonNull String name, float value) {
        ((Mob) ((CraftEntity) entity).getHandle()).setPathfindingMalus(terrain(name), value);
    }

    static float cost(@NonNull Entity entity, @NonNull String name) {
        return ((Mob) ((CraftEntity) entity).getHandle()).getPathfindingMalus(terrain(name));
    }

    static @NonNull Runnable suspendGoals(@NonNull Entity entity) {
        val mob = (Mob) ((CraftEntity) entity).getHandle();
        val actions = suspend(mob.getGoalSelector());
        val targets = suspend(mob.targetSelector);
        return () -> {
            actions.run();
            targets.run();
        };
    }

    private static @NonNull Runnable suspend(@NonNull GoalSelector selector) {
        val original = selector.getAvailableGoals().stream()
                .filter(entry -> !(entry.getGoal() instanceof PaperCustomGoal<?>)).toList();
        for (val entry : original) selector.removeGoal(entry.getGoal());
        return () -> {
            for (val entry : original) selector.addGoal(entry.getPriority(), entry.getGoal());
        };
    }

    static boolean destroyed(@NonNull Entity entity) {
        val reason = ((CraftEntity) entity).getHandle().getRemovalReason();
        return reason != null && reason.shouldDestroy();
    }

    static @NonNull NeigeMob create(@NonNull Location at, @NonNull String base, @NonNull String type, double maxHealth) {
        val level = ((CraftWorld) at.getWorld()).getHandle();
        val guard = MobFactory.create(base, level, type, null);
        ((Mob) guard).snapTo(at.getX(), at.getY(), at.getZ(), at.getYaw(), at.getPitch());
        val entity = guard.getMob();
        val health = entity.getAttribute(Attribute.MAX_HEALTH);
        health.setBaseValue(maxHealth);
        entity.setHealth(health.getValue());
        entity.setRemoveWhenFarAway(false);
        guard.getInstance().save();
        return guard;
    }

    static @NonNull NeigeMob copy(@NonNull Entity old, @NonNull String base, @NonNull MobSnapshot saved) {
        val level = ((CraftWorld) old.getWorld()).getHandle();
        val source = ((CraftEntity) old).getHandle();
        val guard = MobFactory.create(base, level, saved.getType(), saved);
        val mob = (Mob) guard;
        val out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        source.saveWithoutId(out);
        mob.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), out.buildResult()));
        mob.setUUID(saved.getUuid());
        guard.getInstance().getVariables().load();
        guard.getInstance().save();
        return guard;
    }

    static boolean insert(@NonNull NeigeMob guard, boolean restoring) {
        val level = ((CraftWorld) guard.getMob().getWorld()).getHandle();
        val mob = (Mob) guard;
        // 与原版跨世界重建一致，恢复不触发新生物的 CreatureSpawnEvent。
        return restoring ? level.addWithUUID(mob, null) : level.addFreshEntity(mob, SpawnReason.CUSTOM);
    }
}
