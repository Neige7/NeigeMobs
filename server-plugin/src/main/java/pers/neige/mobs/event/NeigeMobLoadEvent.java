package pers.neige.mobs.event;

import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.bukkit.event.HandlerList;
import pers.neige.mobs.entity.MobInstance;
import pers.neige.neigeitems.event.BasicEvent;

/** Reactivation after checking the saved generation and life, including same-object reloads. */
@Getter
@RequiredArgsConstructor
public final class NeigeMobLoadEvent extends BasicEvent implements MobEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @NonNull MobInstance instance;

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
