package pers.neige.mobs.event;

import lombok.Getter;
import lombok.NonNull;
import org.bukkit.event.HandlerList;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import pers.neige.mobs.entity.MobInstance;

@Getter
public final class NeigeMobHealEvent extends MobAmountEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @NonNull EntityRegainHealthEvent.RegainReason cause;

    public NeigeMobHealEvent(@NonNull MobInstance instance, double amount,
                              @NonNull EntityRegainHealthEvent.RegainReason cause) {
        super(instance, amount);
        this.cause = cause;
    }

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
