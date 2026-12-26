package pers.neige.mobs.event;

import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.bukkit.Location;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.Nullable;
import pers.neige.neigeitems.event.CancellableEvent;

/** Before creation on the destination owner. Cancellation rejects this attempt and releases its reservation. */
@Getter
@RequiredArgsConstructor(access = lombok.AccessLevel.PRIVATE)
public final class NeigeMobSpawnEvent extends CancellableEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @NonNull String mobId;
    private final @NonNull Location location;
    private final @NonNull Reason reason;
    private final @Nullable String spawnerId;

    public enum Reason { DIRECT, SUMMON, SPAWNER, NATURAL, ENCOUNTER }

    private double level;

    public NeigeMobSpawnEvent(@NonNull String mobId, @NonNull Location at, @NonNull Reason reason,
                              @Nullable String spawnerId, double level) {
        this(mobId, at.clone(), reason, spawnerId);
        setLevel(level);
    }

    public @NonNull Location getLocation() { return location.clone(); }

    public void setLevel(double level) {
        if (!Double.isFinite(level) || level <= 0 || level > Float.MAX_VALUE) throw new IllegalArgumentException("INVALID_LEVEL");
        this.level = level;
    }

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
