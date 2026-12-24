package pers.neige.mobs.entity;

import java.util.Locale;
import java.util.UUID;
import lombok.NonNull;
import lombok.val;
import org.bukkit.Bukkit;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Bee;
import org.bukkit.entity.Cat;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Goat;
import org.bukkit.entity.Horse;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Llama;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Parrot;
import org.bukkit.entity.Player;
import org.bukkit.entity.Raider;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.Sittable;
import org.bukkit.entity.Slime;
import org.bukkit.entity.Steerable;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.TropicalFish;
import org.bukkit.entity.Wolf;
import org.jetbrains.annotations.Nullable;

/** 只读取已在本区解析的对象。缺少的数值或文本不参与比较。 */
final class EntityFacts {
    private EntityFacts() {}

    static boolean state(@NonNull Mob caster, @NonNull LivingEntity entity, @NonNull String key) {
        return switch (key) {
            case "caster" -> entity == caster;
            case "player" -> entity instanceof Player;
            case "monster" -> entity instanceof Monster;
            case "managed" -> NmsAccess.find(entity) != null;
            case "visible" -> caster.hasLineOfSight(entity);
            case "has-target" -> entity instanceof Mob mob && mob.getTarget() != null;
            case "has-parent" -> parent(entity) != null;
            case "parent-alive" -> parentAlive(entity);
            case "has-owner" -> owner(entity) != null;
            case "parent" -> entity.getUniqueId().equals(parent(caster));
            case "owner" -> entity.getUniqueId().equals(owner(caster));
            case "child" -> caster.getUniqueId().equals(parent(entity));
            case "sibling" -> entity != caster && parent(caster) != null && parent(caster).equals(parent(entity));
            case "mounted" -> entity.isInsideVehicle();
            case "has-passenger" -> !entity.isEmpty();
            case "has-ai" -> entity.hasAI();
            case "has-gravity" -> entity.hasGravity();
            case "invulnerable" -> entity.isInvulnerable();
            case "on-ground" -> entity.isOnGround();
            case "in-liquid" -> entity.getLocation().getBlock().isLiquid();
            case "in-water" -> entity.isInWater();
            case "moving" -> entity.getVelocity().lengthSquared() > 1e-6;
            case "burning" -> entity.getFireTicks() > 0;
            case "frozen" -> entity.isFrozen();
            case "leashed" -> entity.isLeashed();
            case "gliding" -> entity.isGliding();
            case "climbing" -> entity.isClimbing();
            case "sleeping" -> entity.isSleeping();
            case "swimming" -> entity.isSwimming();
            case "baby" -> entity instanceof Ageable child && !child.isAdult();
            case "tamed" -> entity instanceof Tameable pet && pet.isTamed();
            case "sitting" -> entity instanceof Sittable pet && pet.isSitting();
            case "angry" -> entity instanceof Wolf wolf && wolf.isAngry();
            case "saddled" -> saddled(entity);
            case "goat-horn" -> entity instanceof Goat goat && (goat.hasLeftHorn() || goat.hasRightHorn());
            case "projectile-hittable" -> NmsAccess.projectileHittable(entity);
            case "sheared" -> entity instanceof Sheep sheep && sheep.isSheared();
            case "charged" -> entity instanceof Creeper creeper && creeper.isPowered();
            case "primed" -> entity instanceof Creeper creeper && creeper.isIgnited();
            case "raider-leader" -> entity instanceof Raider raider && raider.isPatrolLeader();
            case "raider-can-join" -> entity instanceof Raider raider && raider.isCanJoinRaid();
            case "pollinated" -> entity instanceof Bee bee && bee.hasNectar();
            case "sprinting" -> entity instanceof Player player && player.isSprinting();
            case "crouching" -> entity instanceof Player player && player.isSneaking();
            case "blocking" -> entity instanceof Player player && player.isBlocking();
            case "using-item" -> entity.isHandRaised();
            case "using-spyglass" -> entity instanceof Player player && player.isHandRaised()
                    && player.getActiveItem().getType() == org.bukkit.Material.SPYGLASS;
            case "flying" -> entity instanceof Player player && player.isFlying();
            case "survival" -> entity instanceof Player player && player.getGameMode() == org.bukkit.GameMode.SURVIVAL;
            case "offhand" -> entity.getEquipment() != null && !entity.getEquipment().getItemInOffHand().getType().isAir();
            case "day" -> entity.getWorld().isDayTime();
            case "night" -> !entity.getWorld().isDayTime();
            case "raining" -> entity.getWorld().hasStorm();
            case "sunny" -> !entity.getWorld().hasStorm();
            case "thundering" -> entity.getWorld().isThundering();
            default -> throw new IllegalArgumentException(key);
        };
    }

    static double metric(@NonNull MobInstance instance, @NonNull LivingEntity entity, @NonNull String key) {
        val caster = instance.getMob();
        return switch (key) {
            case "health" -> entity.getHealth();
            case "max-health" -> entity.getMaxHealth();
            case "health-percent" -> entity.getHealth() * 100 / entity.getMaxHealth();
            case "absorption" -> entity.getAbsorptionAmount();
            case "distance" -> caster.getLocation().distance(entity.getLocation());
            case "distance-squared" -> caster.getLocation().distanceSquared(entity.getLocation());
            case "temperature" -> entity.getLocation().getBlock().getTemperature();
            case "farmland-moisture" -> entity.getLocation().subtract(0, .01, 0).getBlock().getBlockData()
                    instanceof org.bukkit.block.data.type.Farmland land ? land.getMoisture() : Double.NaN;
            case "attack-cooldown" -> entity instanceof Player player ? player.getAttackCooldown() : Double.NaN;
            case "x" -> entity.getLocation().getX();
            case "y" -> entity.getLocation().getY();
            case "altitude" -> altitude(entity.getLocation());
            case "z" -> entity.getLocation().getZ();
            case "block-x" -> entity.getLocation().getBlockX();
            case "block-y" -> entity.getLocation().getBlockY();
            case "block-z" -> entity.getLocation().getBlockZ();
            case "x-diff" -> entity.getLocation().getX() - caster.getLocation().getX();
            case "y-diff" -> entity.getLocation().getY() - caster.getLocation().getY();
            case "z-diff" -> entity.getLocation().getZ() - caster.getLocation().getZ();
            case "yaw" -> entity.getLocation().getYaw();
            case "pitch" -> entity.getLocation().getPitch();
            case "view-angle" -> viewAngle(caster, entity);
            case "age-ticks" -> entity.getTicksLived();
            case "velocity" -> entity.getVelocity().length();
            case "motion-x" -> entity.getVelocity().getX();
            case "motion-y" -> entity.getVelocity().getY();
            case "motion-z" -> entity.getVelocity().getZ();
            case "forward-speed" -> entity.getLocation().getDirection().dot(entity.getVelocity());
            case "fall-distance" -> entity.getFallDistance();
            case "world-time" -> entity.getWorld().getTime();
            case "moon-phase" -> Math.floorMod(Math.floorDiv(entity.getWorld().getFullTime(), 24000L), 8);
            case "light" -> entity.getLocation().getBlock().getLightLevel();
            case "block-light" -> entity.getLocation().getBlock().getLightFromBlocks();
            case "sky-light" -> entity.getLocation().getBlock().getLightFromSky();
            case "experience-level" -> entity instanceof Player player ? player.getLevel() : Double.NaN;
            case "experience-progress" -> entity instanceof Player player ? player.getExp() : Double.NaN;
            case "player-kills" -> entity instanceof Player player ? player.getStatistic(org.bukkit.Statistic.PLAYER_KILLS) : Double.NaN;
            case "food-level" -> entity instanceof Player player ? player.getFoodLevel() : Double.NaN;
            case "saturation" -> entity instanceof Player player ? player.getSaturation() : Double.NaN;
            case "size" -> entity instanceof Slime slime ? slime.getSize() : Double.NaN;
            case "level" -> {
                val managed = NmsAccess.find(entity);
                yield managed == null ? Double.NaN : managed.getLevel();
            }
            case "spawner-players" -> {
                val managed = NmsAccess.find(entity);
                val point = managed == null ? null : managed.getSpawnPoint();
                yield point == null ? Double.NaN : pers.neige.mobs.NeigeMobsPlugin.getInstance().getMobs()
                        .getSpawners().players(point, entity.getWorld());
            }
            case "threat" -> instance.threat(entity.getUniqueId());
            case "contribution" -> instance.contribution(entity.getUniqueId());
            default -> throw new IllegalArgumentException(key);
        };
    }

    static double altitude(@NonNull org.bukkit.Location location) {
        val world = location.getWorld();
        int min = Math.max(world.getMinHeight(), location.getBlockY() - 128);
        for (int y = Math.min(location.getBlockY(), world.getMaxHeight() - 1); y >= min; y--) {
            if (!world.getBlockAt(location.getBlockX(), y, location.getBlockZ()).isPassable()) return location.getY() - y;
        }
        return Double.NaN;
    }

    static @Nullable String text(@NonNull LivingEntity entity, @NonNull String key) {
        return switch (key) {
            case "world" -> entity.getWorld().getName();
            case "dimension" -> key(entity.getWorld().getEnvironment());
            case "biome" -> entity.getLocation().getBlock().getBiome().getKey().toString();
            case "uuid" -> entity.getUniqueId().toString();
            case "entity-type" -> MobService.base(entity);
            case "mob-type" -> id(entity);
            case "stance", "last-signal" -> {
                val instance = NmsAccess.find(entity);
                if (instance == null) yield null;
                yield key.equals("stance") ? instance.getStance() : instance.getLastSignal();
            }
            case "mob-color" -> color(entity);
            case "spawn-reason" -> {
                val reason = entity instanceof Player ? null : entity.getEntitySpawnReason();
                yield reason == null ? null : key(reason);
            }
            case "spawner" -> {
                val managed = NmsAccess.find(entity);
                yield managed == null || managed.getSpawnPoint() == null ? null : managed.getSpawnPoint().id();
            }
            case "faction" -> {
                val instance = NmsAccess.find(entity);
                yield instance == null ? null : instance.faction();
            }
            case "name" -> entity.getName();
            case "game-mode" -> entity instanceof Player player ? key(player.getGameMode()) : null;
            case "last-damage-cause" -> entity.getLastDamageCause() == null ? null : key(entity.getLastDamageCause().getCause());
            case "on-block" -> key(entity.getLocation().subtract(0, .01, 0).getBlock().getType());
            case "in-block" -> key(entity.getLocation().getBlock().getType());
            case "block-above" -> key(entity.getLocation().add(0, entity.getHeight() + .01, 0).getBlock().getType());
            case "main-hand" -> entity.getEquipment() == null ? null : key(entity.getEquipment().getItemInMainHand().getType());
            case "off-hand" -> entity.getEquipment() == null ? null : key(entity.getEquipment().getItemInOffHand().getType());
            default -> throw new IllegalArgumentException(key);
        };
    }

    static boolean saddled(@NonNull LivingEntity entity) {
        if (entity instanceof Steerable mount) return mount.hasSaddle();
        if (entity instanceof Horse horse) {
            val saddle = horse.getInventory().getSaddle();
            return saddle != null && !saddle.getType().isAir();
        }
        return NmsAccess.harnessed(entity);
    }

    private static @Nullable String color(@NonNull LivingEntity entity) {
        if (entity instanceof Horse horse) return key(horse.getColor());
        if (entity instanceof Llama llama) return key(llama.getColor());
        if (entity instanceof Parrot parrot) return key(parrot.getVariant());
        if (entity instanceof Sheep sheep && sheep.getColor() != null) return key(sheep.getColor());
        if (entity instanceof Shulker shulker && shulker.getColor() != null) return key(shulker.getColor());
        if (entity instanceof TropicalFish fish) return key(fish.getPattern());
        if (entity instanceof Cat cat) return cat.getCatType().getKey().getKey().replace('_', '-');
        return null;
    }

    private static double viewAngle(@NonNull Mob caster, @NonNull LivingEntity entity) {
        val from = caster.getEyeLocation();
        val delta = entity.getEyeLocation().toVector().subtract(from.toVector());
        return delta.lengthSquared() == 0 ? 0 : Math.toDegrees(from.getDirection().angle(delta));
    }

    private static @Nullable String id(@NonNull LivingEntity entity) {
        val instance = NmsAccess.find(entity);
        return instance == null ? null : instance.getSnapshot().getType();
    }

    private static @Nullable UUID parent(@NonNull LivingEntity entity) {
        val instance = NmsAccess.find(entity);
        return instance == null ? null : instance.getParentId();
    }

    private static @Nullable UUID owner(@NonNull LivingEntity entity) {
        val instance = NmsAccess.find(entity);
        return instance == null ? null : instance.getOwnerId();
    }

    private static boolean parentAlive(@NonNull LivingEntity entity) {
        val id = parent(entity);
        val parent = id == null ? null : entity.getWorld().getEntity(id);
        return parent != null && Bukkit.isOwnedByCurrentRegion(parent) && parent.isValid() && !parent.isDead();
    }

    static @NonNull String key(@NonNull Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
