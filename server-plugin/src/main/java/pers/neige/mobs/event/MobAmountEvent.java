package pers.neige.mobs.event;

import lombok.Getter;
import lombok.NonNull;
import pers.neige.mobs.entity.MobInstance;
import pers.neige.neigeitems.event.CancellableEvent;

/** Changes the base amount before the corresponding YAML interception. */
@Getter
public abstract class MobAmountEvent extends CancellableEvent implements MobEvent {
    private final @NonNull MobInstance instance;
    private final double originalAmount;
    private double amount;

    protected MobAmountEvent(@NonNull MobInstance instance, double amount) {
        this.instance = instance;
        this.originalAmount = this.amount = amount;
    }

    public void setAmount(double value) {
        if (!Double.isFinite(value) || value < 0 || value > Float.MAX_VALUE) throw new IllegalArgumentException("INVALID_AMOUNT");
        amount = value;
    }
}
