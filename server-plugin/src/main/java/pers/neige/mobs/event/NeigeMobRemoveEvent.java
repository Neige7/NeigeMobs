package pers.neige.mobs.event;

import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.bukkit.event.HandlerList;
import pers.neige.mobs.common.MobSnapshot;
import pers.neige.neigeitems.event.BasicEvent;

/** Leaving the world. The snapshot remains usable after the entity retires. */
@Getter
@RequiredArgsConstructor
public final class NeigeMobRemoveEvent extends BasicEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @NonNull MobSnapshot snapshot;
    private final @NonNull Reason reason;

    public enum Reason { UNLOAD, DESPAWN, CLEAR, DEATH }

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
