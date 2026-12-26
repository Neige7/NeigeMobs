package pers.neige.mobs.event;

import java.util.UUID;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.Nullable;
import pers.neige.neigeitems.event.BasicEvent;

/** One global notification after an administrative clear commits and removal tasks are submitted. Both selectors null means all. */
@Getter
@RequiredArgsConstructor
public final class NeigeMobsClearEvent extends BasicEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @Nullable UUID uuid;
    private final @Nullable String mobId;
    private final int matchedActive;

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
