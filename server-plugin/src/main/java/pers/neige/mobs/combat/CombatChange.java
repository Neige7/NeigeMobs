package pers.neige.mobs.combat;

import java.util.HashSet;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NonNull;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.definition.DefinitionSet.Rule;

/** 本次同步结算的候选值。不能持有实体、事件或延迟回调。 */
@Getter
public final class CombatChange {
    private final @Nullable String cause;
    private final double original;
    private final double incomingFinal;
    @Getter(AccessLevel.NONE) private @Nullable Set<String> tags;
    private double amount;
    private double floor;
    private double revive;
    private boolean cancelled;

    public CombatChange(@Nullable String cause, double amount) {
        this(cause, amount, amount, null);
    }

    public CombatChange(@Nullable String cause, double amount, double incomingFinal, @Nullable CombatChange attack) {
        this.cause = cause;
        this.amount = amount;
        this.original = attack == null ? amount : attack.original;
        this.incomingFinal = incomingFinal;
        this.tags = attack == null ? null : attack.tags;
    }

    double amount(@NonNull Rule rule) {
        return switch (rule.text("source")) {
            case "original" -> original;
            case "incoming-final" -> incomingFinal;
            default -> amount;
        };
    }

    boolean hasTag(@NonNull String tag) {
        return tags != null && tags.contains(tag);
    }

    void apply(@NonNull Rule rule, double max) {
        switch (rule.getType()) {
            case "cancel-event" -> cancelled = true;
            case "tag-damage" -> {
                if (tags == null) tags = new HashSet<>();
                tags.add(rule.text("tag"));
            }
            case "modify-amount" -> {
                double value = rule.number("value");
                double result = switch (rule.text("mode")) {
                    case "set" -> value;
                    case "add" -> amount + value;
                    case "multiply" -> amount * value;
                    default -> throw new IllegalArgumentException(rule.getSource());
                };
                if (!Double.isFinite(result) || result > Float.MAX_VALUE) throw new IllegalArgumentException(rule.getSource());
                amount = Math.max(0, result);
            }
            case "health-floor" -> floor = Math.max(floor, health(rule, max));
            case "revive" -> revive = health(rule, max);
            default -> throw new IllegalArgumentException(rule.getSource());
        }
    }

    private static double health(@NonNull Rule rule, double max) {
        double value = rule.number("value");
        return Math.min(max, rule.text("unit").equals("percent") ? max * value / 100 : value);
    }
}
