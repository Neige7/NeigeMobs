package pers.neige.mobs.event;

import java.util.UUID;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.entity.MobInstance;
import pers.neige.neigeitems.event.CancellableEvent;

/** On receipt of a queued signal, before updating the last signal and running bindings. */
@Getter
@RequiredArgsConstructor
public final class NeigeMobSignalEvent extends CancellableEvent implements MobEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @NonNull MobInstance instance;
    private final @NonNull String signal;
    private final @Nullable UUID senderId;

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
