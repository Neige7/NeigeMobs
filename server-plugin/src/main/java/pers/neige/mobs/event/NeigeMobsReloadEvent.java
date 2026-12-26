package pers.neige.mobs.event;

import lombok.NonNull;
import org.bukkit.event.HandlerList;
import pers.neige.neigeitems.event.CancellableEvent;

/** On the requesting thread before submitting an asynchronous reload. */
public final class NeigeMobsReloadEvent extends CancellableEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
