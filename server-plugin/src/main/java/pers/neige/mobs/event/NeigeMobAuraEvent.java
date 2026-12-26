package pers.neige.mobs.event;

import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.bukkit.event.HandlerList;
import pers.neige.mobs.entity.MobInstance;
import pers.neige.neigeitems.event.BasicEvent;

/** One transition per aura layer. STOP includes expiration, replacement, dispel and cleanup. */
@Getter
@RequiredArgsConstructor
public final class NeigeMobAuraEvent extends BasicEvent implements MobEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @NonNull MobInstance instance;
    private final @NonNull String auraId;
    private final @NonNull Stage stage;

    public enum Stage { START, STOP }

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
