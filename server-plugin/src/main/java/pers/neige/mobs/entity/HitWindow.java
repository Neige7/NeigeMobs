package pers.neige.mobs.entity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.NonNull;

/** 单个施法者的命中间隔。时间取单调时钟，满额时不提前淘汰有效记录。 */
final class HitWindow {
    private record Hit(@NonNull String group, @NonNull UUID id) {}
    private final @NonNull Map<Hit, Long> expiry = new HashMap<>();

    boolean permits(@NonNull String group, @NonNull UUID id, long now) {
        if (expiry.size() >= 128) expiry.values().removeIf(until -> until <= now);
        Long until = expiry.get(new Hit(group, id));
        return until == null ? expiry.size() < 128 : now >= until;
    }

    void record(@NonNull String group, @NonNull UUID id, long now, long duration) {
        expiry.put(new Hit(group, id), now + duration);
    }
}
