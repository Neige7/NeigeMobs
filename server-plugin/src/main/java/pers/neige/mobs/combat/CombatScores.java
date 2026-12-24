package pers.neige.mobs.combat;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import lombok.NonNull;
import lombok.val;
import org.jetbrains.annotations.Nullable;

/** 只共享数值和 UUID。不同区域的召唤物可同时改变仇恨。 */
final class CombatScores {
    private final @NonNull Map<UUID, Double> values = new LinkedHashMap<>();

    synchronized double get(@NonNull UUID id) {
        return values.getOrDefault(id, 0D);
    }

    synchronized void change(@NonNull UUID id, double amount, boolean add) {
        double result = add ? get(id) + amount : amount;
        if (!Double.isFinite(result)) throw new IllegalArgumentException("SCORE_OVERFLOW");
        if (result <= 0) {
            values.remove(id);
            return;
        }
        if (values.size() == 128 && !values.containsKey(id)) values.remove(values.keySet().iterator().next());
        values.put(id, result);
    }

    synchronized double scale(@NonNull UUID id, double factor) {
        val current = values.get(id);
        if (current == null) return 0;
        double result = current * factor;
        change(id, result, false);
        return result;
    }

    synchronized void divide(@NonNull UUID id, double divisor) {
        if (divisor == 0) throw new IllegalArgumentException("THREAT_DIVIDE_ZERO");
        change(id, get(id) / divisor, false);
    }

    synchronized double top(@NonNull UUID id) {
        double current = get(id);
        double highest = 0;
        for (val entry : values.entrySet()) {
            if (!entry.getKey().equals(id)) highest = Math.max(highest, entry.getValue());
        }
        if (current > highest) return current;
        double result = Math.max(highest + 1, Math.nextUp(highest));
        if (!Double.isFinite(result)) {
            // 只下移最高处连续占用的数值，避免让原本不同的两名并列。
            double gap = highest;
            while (values.containsValue(gap)) gap = Math.nextDown(gap);
            val boundary = gap;
            values.replaceAll((key, score) -> score > boundary ? Math.nextDown(score) : score);
            result = Double.MAX_VALUE;
        }
        change(id, result, false);
        return result;
    }

    synchronized int size() {
        return values.size();
    }

    synchronized void clear() {
        values.clear();
    }

    synchronized @NonNull Map<UUID, Double> snapshot() {
        return java.util.Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    synchronized @NonNull CombatScores copy() {
        val copy = new CombatScores();
        copy.values.putAll(values);
        return copy;
    }

    synchronized @Nullable UUID highest(@NonNull Predicate<UUID> valid) {
        double best = 0;
        UUID target = null;
        for (val entry : values.entrySet()) {
            if (entry.getValue() > best && valid.test(entry.getKey())) {
                target = entry.getKey();
                best = entry.getValue();
            }
        }
        return target;
    }
}
