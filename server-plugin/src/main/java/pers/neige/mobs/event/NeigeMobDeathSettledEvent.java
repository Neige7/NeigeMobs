package pers.neige.mobs.event;

import java.util.UUID;
import java.util.Map;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.common.MobSnapshot;
import pers.neige.neigeitems.event.BasicEvent;

/** On the death location owner after a successful commit. No replay on restart or guarantee of item delivery. */
@Getter
@RequiredArgsConstructor
public final class NeigeMobDeathSettledEvent extends BasicEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @NonNull MobSnapshot snapshot;
    private final @NonNull UUID operationId;
    private final @Nullable UUID killerId;
    private final @NonNull Map<UUID, Double> contributions;
    private final @Nullable String spawnerId;
    private final @NonNull UUID worldId;
    private final double x;
    private final double y;
    private final double z;

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
