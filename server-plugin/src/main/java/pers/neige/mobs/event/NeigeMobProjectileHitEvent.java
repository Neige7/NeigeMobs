package pers.neige.mobs.event;

import java.util.UUID;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.bukkit.event.HandlerList;
import pers.neige.mobs.entity.MobInstance;
import pers.neige.neigeitems.event.CancellableEvent;

/** After immunity checks, before skill projectile damage and hit actions. */
@Getter
@RequiredArgsConstructor
public final class NeigeMobProjectileHitEvent extends CancellableEvent implements MobEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @NonNull MobInstance instance;
    private final @NonNull UUID targetId;
    private final double x;
    private final double y;
    private final double z;

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
