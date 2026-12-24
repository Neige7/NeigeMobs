package pers.neige.mobs.definition;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.Getter;
import lombok.NonNull;
import lombok.val;

/** 纯配置索引。与定义同生存期，构建时不接触世界或区块。 */
@Getter
public final class SpawnIndex {
    public record ChunkKey(@NonNull String world, int x, int z) {}
    private final @NonNull Map<ChunkKey, List<String>> anchors;
    private final @NonNull Map<ChunkKey, List<String>> natural;

    SpawnIndex(@NonNull Map<String, DefinitionSet.Rule> rules) {
        val timed = new HashMap<ChunkKey, List<String>>();
        val nearby = new HashMap<ChunkKey, List<String>>();
        for (val id : rules.keySet().stream().sorted().toList()) {
            val rule = rules.get(id);
            if (rule.getType().equals("encounter")) continue;
            val world = rule.text("world");
            int cx = (int) Math.floor(rule.number("x")) >> 4, cz = (int) Math.floor(rule.number("z")) >> 4;
            if (rule.getType().equals("natural")) {
                int reach = (int) Math.ceil(rule.number("radius") / 16);
                for (int x = cx - reach; x <= cx + reach; x++) {
                    for (int z = cz - reach; z <= cz + reach; z++) {
                        nearby.computeIfAbsent(new ChunkKey(world, x, z), key -> new ArrayList<>()).add(id);
                    }
                }
            } else if (!rule.text("activation").equals("manual")) {
                timed.computeIfAbsent(new ChunkKey(world, cx, cz), key -> new ArrayList<>()).add(id);
            }
        }
        timed.replaceAll((key, ids) -> List.copyOf(ids));
        nearby.replaceAll((key, ids) -> List.copyOf(ids));
        anchors = java.util.Collections.unmodifiableMap(timed);
        natural = java.util.Collections.unmodifiableMap(nearby);
    }
}
