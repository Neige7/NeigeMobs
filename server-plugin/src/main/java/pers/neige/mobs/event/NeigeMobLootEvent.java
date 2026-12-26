package pers.neige.mobs.event;

import java.util.UUID;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.entity.MobInstance;
import pers.neige.neigeitems.event.CancellableEvent;

/** One allocated NM reward, before delivery. A null item ID denotes public experience. */
@Getter
@RequiredArgsConstructor
public final class NeigeMobLootEvent extends CancellableEvent implements MobEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @NonNull MobInstance instance;
    private final @Nullable String itemId;
    private final @Nullable UUID recipientId;
    private final int originalAmount;

    private int amount;

    public int getAmount() { return amount == 0 ? originalAmount : amount; }

    public void setAmount(int value) {
        if (value < 1 || value > (itemId == null ? Short.MAX_VALUE : 64)) throw new IllegalArgumentException("INVALID_AMOUNT");
        amount = value;
    }

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
