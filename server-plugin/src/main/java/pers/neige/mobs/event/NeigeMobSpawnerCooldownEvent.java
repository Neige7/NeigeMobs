package pers.neige.mobs.event;

import java.util.UUID;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.bukkit.event.HandlerList;
import pers.neige.neigeitems.event.BasicEvent;

/** Committed cooldown requested by this death. Other deaths can extend the deadline. */
@Getter
@RequiredArgsConstructor
public final class NeigeMobSpawnerCooldownEvent extends BasicEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @NonNull UUID worldId;
    private final @NonNull String spawnerId;
    private final @NonNull UUID mobUuid;
    private final long expiresAtMillis;

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
