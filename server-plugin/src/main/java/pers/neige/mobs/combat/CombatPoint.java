package pers.neige.mobs.combat;

import java.util.UUID;
import lombok.NonNull;
import lombok.Value;

@Value
public class CombatPoint {
    @NonNull UUID world;
    double x;
    double y;
    double z;

    public double distanceSquared(@NonNull CombatPoint other) {
        if (!world.equals(other.world)) return Double.POSITIVE_INFINITY;
        double dx = other.x - x, dy = other.y - y, dz = other.z - z;
        return dx * dx + dy * dy + dz * dz;
    }

    public @NonNull CombatPoint offset(double dx, double dy, double dz) {
        return new CombatPoint(world, x + dx, y + dy, z + dz);
    }
}
