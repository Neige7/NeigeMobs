package pers.neige.mobs.entity;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.definition.DefinitionSet.Rule;

/** 附属注册的逻辑 AI 目标。回调始终在实体所属区域线程执行。 */
public final class MobGoals {
    @FunctionalInterface
    public interface Handler {
        void run(@NonNull Context context);
    }

    @RequiredArgsConstructor
    public static final class Context {
        @Getter private final @NonNull MobInstance mob;
        @Getter private final @NonNull Rule rule;

        public @Nullable String getArgument() {
            return rule.getParams().get("argument") instanceof String value ? value : null;
        }
    }

    @RequiredArgsConstructor
    private static final class Entry {
        final @NonNull Plugin plugin;
        final @NonNull String description;
        final @NonNull Handler handler;
    }

    private final @NonNull Map<String, Entry> entries = new ConcurrentHashMap<>();

    public @NonNull AutoCloseable register(@NonNull Plugin plugin, @NonNull String id,
                                           @NonNull String description, @NonNull Handler handler) {
        if (!plugin.isEnabled()) throw new IllegalStateException("PLUGIN_DISABLED");
        if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) throw new IllegalArgumentException("INVALID_ID " + id);
        val entry = new Entry(plugin, description, handler);
        if (entries.putIfAbsent(id, entry) != null) throw new IllegalArgumentException("GOAL_TAKEN " + id);
        return () -> entries.remove(id, entry);
    }

    public boolean contains(@NonNull String id) {
        val entry = entries.get(id);
        return entry != null && entry.plugin.isEnabled();
    }

    public @NonNull JsonArray describe() {
        val result = new JsonArray();
        entries.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            val row = new JsonObject();
            row.addProperty("id", entry.getKey());
            row.addProperty("description", entry.getValue().description);
            result.add(row);
        });
        return result;
    }

    void execute(@NonNull MobInstance mob, @NonNull Rule rule) {
        val id = rule.text("id");
        val entry = entries.get(id);
        // 另一区域可在本次目标检查与执行之间注销附属。
        if (entry == null || !entry.plugin.isEnabled()) return;
        entry.handler.run(new Context(mob, rule));
    }

    void release(@Nullable Plugin plugin) {
        entries.entrySet().removeIf(entry -> plugin == null || entry.getValue().plugin == plugin);
    }
}
