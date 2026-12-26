package pers.neige.mobs.event;

import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.entity.MobInstance;
import pers.neige.neigeitems.event.BasicEvent;

/** First activation after the birth transaction succeeds. */
@Getter
@RequiredArgsConstructor
public final class NeigeMobSpawnedEvent extends BasicEvent implements MobEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @NonNull MobInstance instance;
    private final @NonNull NeigeMobSpawnEvent.Reason reason;
    private final @Nullable String spawnerId;

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
