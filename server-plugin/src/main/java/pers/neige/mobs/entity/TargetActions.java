package pers.neige.mobs.entity;

import lombok.NonNull;
import lombok.val;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Cat;
import org.bukkit.entity.Goat;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Llama;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Parrot;
import org.bukkit.entity.Player;
import org.bukkit.entity.Raider;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.Sittable;
import org.bukkit.entity.Steerable;
import org.bukkit.entity.TropicalFish;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import pers.neige.mobs.definition.DefinitionSet.Rule;

final class TargetActions {
    private TargetActions() {}

    static double amount(@NonNull LivingEntity target, @NonNull Rule rule) {
        return convert(target, rule, rule.number("amount"));
    }

    private static double convert(@NonNull LivingEntity target, @NonNull Rule rule, double value) {
        return switch ((String) rule.getParams().getOrDefault("unit", "points")) {
            case "health-percent" -> value * target.getHealth() / 100;
            case "max-health-percent" -> value * target.getMaxHealth() / 100;
            default -> value;
        };
    }

    static void apply(@NonNull LivingEntity caster, @NonNull LivingEntity target, @NonNull Rule rule) {
        switch (rule.getType()) {
            case "set-health" -> target.setHealth(Math.min(target.getMaxHealth(), amount(target, rule)));
            case "absorption" -> {
                double base = "add".equals(rule.text("mode")) ? target.getAbsorptionAmount() : 0;
                double limit = rule.getParams().get("limit") instanceof Number value
                        ? Math.max(base, convert(target, rule, value.doubleValue())) : Float.MAX_VALUE;
                NmsAccess.absorption(target, Math.max(0, Math.min(limit, base + amount(target, rule))));
            }
            case "impulse" -> {
                if ("caster".equals(rule.text("apply-to"))) impulse(caster, target, rule);
                else {
                    impulse(target, caster, rule);
                    if ("away".equals(rule.text("direction")) && Boolean.TRUE.equals(rule.getParams().get("notify-thrown"))) {
                        MobEvents.notify(target, "thrown-by-mechanic", caster);
                    }
                }
            }
            case "rotate" -> {
                if (!(target instanceof Player)) rotate(target, caster, rule);
            }
            case "swing" -> {
                if ("main".equals(rule.text("hand"))) target.swingMainHand();
                else target.swingOffHand();
            }
            case "tag" -> {
                if ("add".equals(rule.text("mode"))) target.addScoreboardTag(rule.text("name"));
                else target.removeScoreboardTag(rule.text("name"));
            }
            case "flag" -> {
                boolean value = (boolean) rule.getParams().get("value");
                switch (rule.text("property")) {
                    case "ai" -> { if (target instanceof Mob mob) mob.setAI(value); }
                    case "aware" -> { if (target instanceof Mob mob) mob.setAware(value); }
                    case "silent" -> target.setSilent(value);
                    case "glowing" -> target.setGlowing(value);
                    case "collidable" -> target.setCollidable(value);
                    case "invulnerable" -> target.setInvulnerable(value);
                    case "gravity" -> target.setGravity(value);
                    case "pickup" -> target.setCanPickupItems(value);
                    case "raider-leader" -> { if (target instanceof Raider raider) raider.setPatrolLeader(value); }
                    case "raider-can-join" -> { if (target instanceof Raider raider) raider.setCanJoinRaid(value); }
                    case "saddled" -> {
                        if (EntityFacts.saddled(target) == value) return;
                        if (target instanceof Steerable mount) mount.setSaddle(value);
                        else if (target instanceof Horse horse) horse.getInventory().setSaddle(
                                value ? new org.bukkit.inventory.ItemStack(org.bukkit.Material.SADDLE) : null);
                        else NmsAccess.harness(target, value);
                    }
                }
            }
            case "set-gliding" -> target.setGliding((Boolean) rule.getParams().get("value"));
            case "set-flying" -> {
                if (target instanceof Player player) {
                    boolean value = (Boolean) rule.getParams().get("value");
                    player.setAllowFlight(value);
                    player.setFlying(value);
                }
            }
            case "set-pose" -> NmsAccess.pose(target, switch (rule.text("pose")) {
                case "sneaking" -> "CROUCHING";
                case "long-jump" -> "LONG_JUMPING";
                default -> rule.text("pose").toUpperCase(java.util.Locale.ROOT).replace('-', '_');
            });
            case "set-mob-color" -> color(target, rule.text("color"));
            case "goat-ram" -> { if (caster instanceof Goat goat) goat.ram(target); }
            case "stop-using-item" -> { if (target.isHandRaised()) NmsAccess.releaseItem(target); }
            case "toggle-sitting" -> {
                if (target instanceof Sittable sittable) {
                    boolean next = switch (rule.text("state")) {
                        case "true" -> true;
                        case "false" -> false;
                        default -> !sittable.isSitting();
                    };
                    sittable.setSitting(next);
                }
            }
            case "entity-ticks" -> {
                int ticks = (int) rule.number("ticks");
                switch (rule.text("property")) {
                    case "fire" -> target.setFireTicks(ticks);
                    case "freeze" -> target.setFreezeTicks(ticks);
                    case "immunity" -> target.setNoDamageTicks(ticks);
                }
            }
            case "potion" -> {
                val effect = PotionEffectType.getByKey(NamespacedKey.fromString(rule.text("effect")));
                if (effect == null) return;
                if ("remove".equals(rule.text("mode"))) target.removePotionEffect(effect);
                else target.addPotionEffect(new PotionEffect(effect, (int) rule.number("duration"),
                        (int) rule.number("level") - 1, false, (boolean) rule.getParams().get("particles"),
                        (boolean) rule.getParams().get("icon")));
            }
            case "clear-potions" -> {
                for (val effect : target.getActivePotionEffects()) target.removePotionEffect(effect.getType());
            }
            default -> throw new UnsupportedOperationException(rule.getSource());
        }
    }

    private static void rotate(@NonNull LivingEntity target, @NonNull LivingEntity caster, @NonNull Rule rule) {
        val at = target.getEyeLocation();
        val mode = rule.text("mode");
        if ("copy-caster".equals(mode)) {
            val from = caster.getLocation();
            target.setRotation(from.getYaw(), from.getPitch());
        } else if ("face-caster".equals(mode)) {
            val direction = caster.getEyeLocation().subtract(at).toVector();
            if (direction.lengthSquared() < 1E-12) return;
            at.setDirection(direction);
            target.setRotation(at.getYaw(), at.getPitch());
        } else {
            boolean add = mode.equals("add");
            double yaw = rule.getParams().containsKey("yaw") ? rule.number("yaw") + (add ? at.getYaw() : 0) : at.getYaw();
            double pitch = rule.getParams().containsKey("pitch") ? rule.number("pitch") + (add ? at.getPitch() : 0) : at.getPitch();
            target.setRotation((float) yaw, (float) Math.max(-90, Math.min(90, pitch)));
        }
    }

    private static void color(@NonNull LivingEntity target, @NonNull String value) {
        val color = value.toUpperCase(java.util.Locale.ROOT).replace('-', '_');
        try {
            if (target instanceof Horse horse) horse.setColor(Horse.Color.valueOf(color));
            else if (target instanceof Llama llama) llama.setColor(Llama.Color.valueOf(color));
            else if (target instanceof Parrot parrot) parrot.setVariant(Parrot.Variant.valueOf(color));
            else if (target instanceof Sheep sheep) sheep.setColor(org.bukkit.DyeColor.valueOf(color));
            else if (target instanceof Shulker shulker) shulker.setColor(org.bukkit.DyeColor.valueOf(color));
            else if (target instanceof TropicalFish fish) fish.setPattern(TropicalFish.Pattern.valueOf(color));
            else if (target instanceof Cat cat) NmsAccess.catType(cat, color);
        } catch (IllegalArgumentException failure) {
            // 旧配置里的广域染色曾直接跳过这些物种，不让不适用的变体打断后续动作。
            if (target instanceof Shulker || target instanceof TropicalFish || target instanceof Cat) return;
            throw new IllegalArgumentException("INVALID_MOB_COLOR " + value, failure);
        }
    }

    private static void impulse(@NonNull LivingEntity self, @NonNull LivingEntity other, @NonNull Rule rule) {
        val at = self.getLocation();
        val direction = rule.text("direction");
        val vector = switch (direction) {
            case "toward", "away" -> other.getLocation().subtract(at).toVector();
            case "forward", "backward" -> at.getDirection();
            case "left", "right" -> {
                double yaw = Math.toRadians(at.getYaw());
                yield new Vector(Math.cos(yaw), 0, Math.sin(yaw));
            }
            default -> new Vector(0, 1, 0);
        };
        if ((boolean) rule.getParams().get("horizontal")) vector.setY(0);
        if (vector.lengthSquared() < 1E-12) vector.zero();
        else {
            boolean reverse = switch (direction) {
                case "away", "backward", "right", "down" -> true;
                default -> false;
            };
            vector.normalize().multiply((reverse ? -1 : 1) * rule.number("speed"));
        }
        vector.setY(Math.max(-4, Math.min(4, vector.getY() + rule.number("vertical"))));
        if ("add".equals(rule.text("mode"))) vector.add(self.getVelocity());
        self.setVelocity(vector);
    }
}
