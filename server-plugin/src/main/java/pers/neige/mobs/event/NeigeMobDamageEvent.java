package pers.neige.mobs.event;

import java.util.UUID;
import lombok.Getter;
import lombok.NonNull;
import org.bukkit.event.HandlerList;
import org.bukkit.event.entity.EntityDamageEvent;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.entity.MobInstance;

@Getter
public final class NeigeMobDamageEvent extends MobAmountEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @Nullable UUID attackerId;
    private final @NonNull EntityDamageEvent.DamageCause cause;

    public NeigeMobDamageEvent(@NonNull MobInstance instance, @Nullable UUID attackerId, double amount,
                              @NonNull EntityDamageEvent.DamageCause cause) {
        super(instance, amount);
        this.attackerId = attackerId;
        this.cause = cause;
    }

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
