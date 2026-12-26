package pers.neige.mobs.event;

import java.util.UUID;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.entity.MobInstance;
import pers.neige.neigeitems.event.CancellableEvent;

/** Death reservation held. Cancel to request revival before the dying bindings run. */
@Getter
@RequiredArgsConstructor
public final class NeigeMobDyingEvent extends CancellableEvent implements MobEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @NonNull MobInstance instance;
    private final @Nullable UUID killerId;

    private double reviveHealth = 1;

    public void setReviveHealth(double value) {
        if (!Double.isFinite(value) || value <= 0 || value > getEntity().getMaxHealth()) {
            throw new IllegalArgumentException("INVALID_REVIVE_HEALTH");
        }
        reviveHealth = value;
    }

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
