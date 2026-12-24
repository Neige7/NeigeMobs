package pers.neige.mobs.entity;

import com.destroystokyo.paper.entity.ai.PaperCustomGoal;
import lombok.NonNull;
import lombok.experimental.UtilityClass;
import lombok.val;
import net.minecraft.world.entity.ai.goal.PathfinderGoalSelector;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.entity.EntityInsentient;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.entity.EntityLiving;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.craftbukkit.v1_20_R1.CraftWorld;
import org.bukkit.craftbukkit.v1_20_R1.entity.CraftEntity;
import org.bukkit.entity.Entity;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.common.MobSnapshot;

@UtilityClass
class NmsAccess {
    static @Nullable org.bukkit.Particle particle(@NonNull String key) {
        // 1.20.1 的 Bukkit 粒子枚举尚未实现 Keyed，借助本平台映射解析原版键。
        val type = net.minecraft.core.registries.BuiltInRegistries.k.b(new net.minecraft.resources.MinecraftKey(key));
        return type.map(org.bukkit.craftbukkit.v1_20_R1.CraftParticle::toBukkit).orElse(null);
    }

    static final @NonNull Attribute SPEED = Attribute.GENERIC_MOVEMENT_SPEED;

    static void absorption(@NonNull org.bukkit.entity.LivingEntity entity, double amount) {
        entity.setAbsorptionAmount(Math.min(Float.MAX_VALUE, amount));
    }

    static @Nullable NeigeMob handle(@NonNull Entity entity) {
        return ((CraftEntity) entity).getHandle() instanceof NeigeMob mob ? mob : null;
    }

    static @Nullable MobInstance find(@NonNull Entity entity) {
        val mob = handle(entity);
        return mob == null ? null : mob.getInstance();
    }

    static boolean canAttack(@NonNull Entity from, @NonNull Entity target) {
        return ((EntityLiving) ((CraftEntity) from).getHandle()).c(
                (EntityLiving) ((CraftEntity) target).getHandle());
    }

    static double distanceSquared(@NonNull Entity from, @NonNull Entity to) {
        return ((CraftEntity) from).getHandle().f(((CraftEntity) to).getHandle());
    }

    static void pose(@NonNull Entity entity, @NonNull String name) {
        ((CraftEntity) entity).getHandle().b(net.minecraft.world.entity.EntityPose.valueOf(name));
    }

    static boolean projectileHittable(@NonNull Entity entity) {
        return ((CraftEntity) entity).getHandle().bn();
    }

    static void releaseItem(@NonNull org.bukkit.entity.LivingEntity entity) {
        ((EntityLiving) ((CraftEntity) entity).getHandle()).fn();
    }

    static void tongueTarget(@NonNull org.bukkit.entity.Frog frog, @NonNull org.bukkit.entity.LivingEntity target) {
        val brain = ((EntityLiving) ((CraftEntity) frog).getHandle()).dK();
        brain.a(MemoryModuleType.o, (EntityLiving) ((CraftEntity) target).getHandle());
        brain.b(MemoryModuleType.Z);
    }

    static void clearTongueTarget(@NonNull org.bukkit.entity.Frog frog, @NonNull java.util.UUID id) {
        val brain = ((EntityLiving) ((CraftEntity) frog).getHandle()).dK();
        val target = brain.c(MemoryModuleType.o).orElse(null);
        if (target != null && target.ct().equals(id)) brain.b(MemoryModuleType.o);
    }

    // 1.20.1 尚无快乐恶魂和挽具。
    static boolean harnessed(@NonNull Entity entity) { return false; }

    static void harness(@NonNull Entity entity, boolean value) {}

    static void catType(@NonNull org.bukkit.entity.Cat cat, @NonNull String name) {
        cat.setCatType(org.bukkit.entity.Cat.Type.valueOf(name));
    }

    private static @NonNull PathType terrain(@NonNull String name) {
        return switch (name) {
            case "water" -> PathType.j;
            case "water-border" -> PathType.k;
            case "lava" -> PathType.i;
            case "fire" -> PathType.o;
            case "near-fire" -> PathType.n;
            case "danger" -> PathType.q;
            case "near-danger" -> PathType.p;
            case "rail" -> PathType.l;
            case "fence" -> PathType.h;
            case "leaves" -> PathType.v;
            case "powder-snow" -> PathType.f;
            case "sticky-honey" -> PathType.w;
            default -> throw new IllegalArgumentException("UNKNOWN_TERRAIN " + name);
        };
    }

    static void cost(@NonNull Entity entity, @NonNull String name, float value) {
        ((EntityInsentient) ((CraftEntity) entity).getHandle()).a(terrain(name), value);
    }

    static float cost(@NonNull Entity entity, @NonNull String name) {
        return ((EntityInsentient) ((CraftEntity) entity).getHandle()).a(terrain(name));
    }

    static @NonNull Runnable suspendGoals(@NonNull Entity entity) {
        val mob = (EntityInsentient) ((CraftEntity) entity).getHandle();
        val actions = suspend(mob.bO);
        val targets = suspend(mob.bP);
        return () -> {
            actions.run();
            targets.run();
        };
    }

    private static @NonNull Runnable suspend(@NonNull PathfinderGoalSelector selector) {
        val original = selector.b().stream()
                .filter(entry -> !(entry.k() instanceof PaperCustomGoal<?>)).toList();
        for (val entry : original) selector.a(entry.k());
        return () -> {
            for (val entry : original) selector.a(entry.i(), entry.k());
        };
    }

    static boolean destroyed(@NonNull Entity entity) {
        val reason = ((CraftEntity) entity).getHandle().dE();
        return reason == net.minecraft.world.entity.Entity.RemovalReason.a
                || reason == net.minecraft.world.entity.Entity.RemovalReason.b;
    }

    static @NonNull NeigeMob create(@NonNull Location at, @NonNull String base, @NonNull String type, double maxHealth) {
        val level = ((CraftWorld) at.getWorld()).getHandle();
        val guard = MobFactory.create(base, level, type, null);
        ((EntityInsentient) guard).b(at.getX(), at.getY(), at.getZ(), at.getYaw(), at.getPitch());
        val entity = guard.getMob();
        val health = entity.getAttribute(Attribute.GENERIC_MAX_HEALTH);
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
        val mob = (EntityInsentient) guard;
        mob.g(source.f(new NBTTagCompound()));
        mob.a_(saved.getUuid());
        guard.getInstance().getVariables().load();
        guard.getInstance().save();
        return guard;
    }

    static boolean insert(@NonNull NeigeMob guard, boolean restoring) {
        val level = ((CraftWorld) guard.getMob().getWorld()).getHandle();
        val mob = (EntityInsentient) guard;
        // 与原版跨世界重建一致，恢复不触发新生物的 CreatureSpawnEvent。
        return restoring ? level.addWithUUID(mob, null) : level.addFreshEntity(mob, SpawnReason.CUSTOM);
    }
}
