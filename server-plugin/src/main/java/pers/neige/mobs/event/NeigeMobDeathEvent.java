package pers.neige.mobs.event;

import java.util.UUID;
import java.util.Map;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.entity.MobInstance;
import pers.neige.neigeitems.event.BasicEvent;

/** Vanilla death confirmed and final damage accounted for. The ledger has not necessarily committed yet. */
@Getter
@RequiredArgsConstructor
public final class NeigeMobDeathEvent extends BasicEvent implements MobEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @NonNull MobInstance instance;
    private final @NonNull UUID operationId;
    private final @Nullable UUID killerId;
    private final @NonNull Map<UUID, Double> contributions;

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
