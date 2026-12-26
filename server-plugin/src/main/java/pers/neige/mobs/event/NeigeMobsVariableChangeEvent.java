package pers.neige.mobs.event;

import java.util.UUID;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.Nullable;
import pers.neige.neigeitems.event.BasicEvent;

/** In-memory write on the calling thread. Owner is the player or world UUID, or null for server scope. */
@Getter
@RequiredArgsConstructor
public final class NeigeMobsVariableChangeEvent extends BasicEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @NonNull String scope;
    private final @Nullable UUID ownerId;
    private final @Nullable String spawnerId;
    private final @NonNull String name;
    private final @Nullable Object previousValue;
    private final @Nullable Object value;

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
