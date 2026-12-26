package pers.neige.mobs.event;

import java.util.UUID;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.bukkit.event.HandlerList;
import pers.neige.mobs.entity.MobInstance;
import pers.neige.neigeitems.event.BasicEvent;

/** The managed attacker killed a living entity. Victim ID is a snapshot, not a live target. */
@Getter
@RequiredArgsConstructor
public final class NeigeMobKillEvent extends BasicEvent implements MobEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @NonNull MobInstance instance;
    private final @NonNull UUID victimId;
    private final boolean player;

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
