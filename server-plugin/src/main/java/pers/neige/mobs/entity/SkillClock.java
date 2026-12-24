package pers.neige.mobs.entity;

import lombok.NonNull;

/** 随实体刻推进，只有使用或查询时结算恢复，不为冷却创建调度任务。 */
final class SkillClock {
    private final int maximum;
    private final int interval;
    private int charges;
    private long next;
    private long lockedUntil;

    SkillClock(int maximum, int interval) {
        this.maximum = maximum;
        this.interval = interval;
        charges = maximum;
    }

    private void update(long tick) {
        if (charges == maximum || tick < next) return;
        int gain = (int) Math.min(maximum - charges, 1 + (tick - next) / interval);
        charges += gain;
        next += (long) gain * interval;
    }

    boolean consume(long tick) {
        update(tick);
        if (tick < lockedUntil || charges == 0) return false;
        if (charges == maximum) next = tick + interval;
        charges--;
        return true;
    }

    void add(long tick, int amount) {
        update(tick);
        charges = Math.min(maximum, charges + amount);
    }

    void lock(long tick, int duration) {
        lockedUntil = tick + duration;
    }

    long read(@NonNull String property, long tick) {
        update(tick);
        return switch (property) {
            case "charges" -> charges;
            case "capacity" -> maximum;
            case "recharge" -> charges == maximum ? 0 : next - tick;
            case "cooldown" -> Math.max(Math.max(0, lockedUntil - tick), charges == 0 ? next - tick : 0);
            default -> throw new IllegalArgumentException(property);
        };
    }
}
