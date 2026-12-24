package pers.neige.mobs.combat;

import java.util.concurrent.ThreadLocalRandom;
import lombok.NonNull;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.definition.DefinitionSet.Rule;

/** 朝向按一次选择计算。点阵只返回坐标，所有世界访问由实体区域执行。 */
final class TargetGeometry {
    private TargetGeometry() {}

    static boolean originMatches(@NonNull Rule rule, @NonNull CombatPoint origin) {
        boolean exact = Boolean.TRUE.equals(rule.getParams().get("exact"));
        return (exact ? origin.getX() : Math.floor(origin.getX())) == rule.number("x")
                && (exact ? origin.getY() : Math.floor(origin.getY())) == rule.number("y")
                && (exact ? origin.getZ() : Math.floor(origin.getZ())) == rule.number("z");
    }

    static boolean inside(@NonNull Rule rule, @NonNull CombatPoint target, @Nullable CombatPoint relativeTo) {
        double x = target.getX(), y = target.getY(), z = target.getZ();
        if (relativeTo != null) {
            x -= relativeTo.getX();
            y -= relativeTo.getY();
            z -= relativeTo.getZ();
        }
        return x >= rule.number("x1") && x < rule.number("x2") && y >= rule.number("y1") && y < rule.number("y2")
                && z >= rule.number("z1") && z < rule.number("z2");
    }

    static @NonNull CombatPoint chunkPoint(@NonNull CombatPoint center, int radius, int index) {
        int width = 2 * radius + 1;
        return new CombatPoint(center.getWorld(), Math.floor(center.getX()) + 16 * (index % width - radius),
                Math.floor(center.getY()), Math.floor(center.getZ()) + 16 * (index / width - radius));
    }

    static @Nullable CombatPoint direction(@NonNull CombatPoint from, @Nullable CombatPoint to) {
        if (to == null) return null;
        double length = Math.sqrt(from.distanceSquared(to));
        if (length < 1e-8 || !Double.isFinite(length)) return null;
        return new CombatPoint(from.getWorld(), (to.getX() - from.getX()) / length,
                (to.getY() - from.getY()) / length, (to.getZ() - from.getZ()) / length);
    }

    static boolean contains(@NonNull String shape, @NonNull CombatPoint from, @NonNull CombatPoint target,
                            @Nullable CombatPoint axis, double distanceSquared, double threshold) {
        if (shape.equals("sphere")) return true;
        if (shape.equals("ring")) return distanceSquared >= threshold;
        if (axis == null || distanceSquared == 0) return false;
        double along = (target.getX() - from.getX()) * axis.getX() + (target.getY() - from.getY()) * axis.getY()
                + (target.getZ() - from.getZ()) * axis.getZ();
        return shape.equals("cone") ? along + 1e-9 >= Math.sqrt(distanceSquared) * threshold
                : along >= 0 && distanceSquared - along * along <= threshold + 1e-9;
    }

    static @Nullable CombatPoint point(@NonNull Rule rule, @NonNull CombatPoint center, @Nullable CombatPoint axis, int index) {
        val shape = rule.text("shape");
        double outer = rule.number("radius");
        double inner = rule.number("inner-radius");
        int count = (int) rule.number("points");
        double fraction = (double) index / count;
        double step = count == 1 ? 0.5 : (double) index / (count - 1);
        if (shape.equals("line")) {
            if (axis == null) return null;
            double length = outer * (index + 1) / count;
            return center.offset(length * axis.getX(), length * axis.getY(), length * axis.getZ());
        }
        if (shape.equals("sphere")) {
            double dy = 1 - 2 * (index + 0.5) / count;
            double radius = Math.sqrt(1 - dy * dy);
            double angle = index * Math.PI * (3 - Math.sqrt(5));
            return center.offset(outer * radius * Math.cos(angle), outer * dy, outer * radius * Math.sin(angle));
        }
        if (shape.equals("rectangle")) {
            double half = rule.number("half-width");
            double distance = 4 * (outer + half) * fraction;
            if (distance < 2 * outer) return center.offset(distance - outer, 0, -half);
            distance -= 2 * outer;
            if (distance < 2 * half) return center.offset(outer, 0, distance - half);
            distance -= 2 * half;
            if (distance < 2 * outer) return center.offset(outer - distance, 0, half);
            return center.offset(-outer, 0, half - (distance - 2 * outer));
        }
        double angle = 2 * Math.PI * fraction;
        if (shape.equals("arc") || shape.equals("cone")) {
            if (axis == null || Math.hypot(axis.getX(), axis.getZ()) < 1e-8) return null;
            double span = Math.toRadians(rule.number("angle"));
            double t = shape.equals("cone") ? ThreadLocalRandom.current().nextDouble() : span == 2 * Math.PI ? fraction : step;
            angle = Math.atan2(axis.getZ(), axis.getX()) + (t - 0.5) * span;
        } else if (shape.equals("disc")) angle = ThreadLocalRandom.current().nextDouble() * 2 * Math.PI;
        if (shape.equals("disc") || shape.equals("cone")) {
            outer = Math.sqrt(inner * inner + ThreadLocalRandom.current().nextDouble() * (outer * outer - inner * inner));
        }
        return center.offset(Math.cos(angle) * outer, 0, Math.sin(angle) * outer);
    }
}
