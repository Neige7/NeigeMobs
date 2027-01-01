package pers.neige.mobs.script;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.experimental.UtilityClass;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.definition.DefinitionSet.Rule;

/** 附属在启用时注册，关闭时释放注册句柄。预演必须由附属显式声明支持。 */
@UtilityClass
public class SkillExtensions {
    private static final @NonNull Map<String, Entry> ENTRIES = new ConcurrentHashMap<>();
    private record Entry(@NonNull Object owner, @NonNull String description, boolean preview,
                         @Nullable Handler text, @Nullable MapHandler map) {}

    @FunctionalInterface
    public interface Handler {
        void run(@NonNull Context context);

        /** 定义发布前校验原始参数和已声明的输入名。此时可能尚未启用附属，禁止执行技能。 */
        default void validate(@Nullable String argument, @NonNull Set<String> inputs) {}
    }

    /** 接收定义编译时生成的只读参数树。省略 argument 时传空表。 */
    @FunctionalInterface
    public interface MapHandler {
        void run(@NonNull Context context, @NonNull Map<String, Object> argument);

        default void validate(@NonNull Map<String, Object> argument, @NonNull Set<String> inputs) {}
    }

    @RequiredArgsConstructor
    public static final class Context {
        @Getter private final @NonNull JsonObject input;
        @Getter private final @Nullable String argument;
        @Getter private final boolean preview;
        private final @NonNull JsonObject response = new JsonObject();
        private final @NonNull JsonArray actions = new JsonArray();

        public void test(boolean result) {
            response.addProperty("result", result);
        }

        public void select(@NonNull List<UUID> targets) {
            if (targets.size() > 128) throw new IllegalArgumentException("TARGET_LIMIT");
            val result = new JsonArray();
            for (val id : targets) result.add(id.toString());
            response.add("result", result);
        }

        public void position(double x, double y, double z) {
            val result = new JsonArray();
            result.add(x);
            result.add(y);
            result.add(z);
            response.add("result", result);
        }

        public void submit(@NonNull String name, @Nullable String target, @Nullable Number value) {
            if (actions.size() >= 64) throw new IllegalArgumentException("ACTION_LIMIT");
            val row = new JsonArray();
            row.add(name);
            row.add(target);
            row.add(value);
            actions.add(row);
        }
    }

    public static @NonNull AutoCloseable register(@NonNull Object owner, @NonNull String category, @NonNull String id,
                                                   @NonNull String description, boolean preview, @NonNull Handler handler) {
        return install(category, id, new Entry(owner, description, preview, handler, null));
    }

    public static @NonNull AutoCloseable registerMap(@NonNull Object owner, @NonNull String category, @NonNull String id,
                                                      @NonNull String description, boolean preview, @NonNull MapHandler handler) {
        return install(category, id, new Entry(owner, description, preview, null, handler));
    }

    private static @NonNull AutoCloseable install(@NonNull String category, @NonNull String id, @NonNull Entry entry) {
        if (!List.of("action", "selector", "condition", "filter").contains(category)
                || !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) throw new IllegalArgumentException("EXTENSION_ID");
        val key = category + "/" + id;
        if (ENTRIES.putIfAbsent(key, entry) != null) throw new IllegalArgumentException("DUPLICATE_EXTENSION " + key);
        return () -> ENTRIES.computeIfPresent(key, (k, old) -> old == entry ? null : old);
    }

    public static void release(@NonNull Object owner) {
        ENTRIES.entrySet().removeIf(entry -> entry.getValue().owner == owner);
    }

    public static boolean contains(@NonNull String category, @NonNull String id) {
        return ENTRIES.containsKey(category + "/" + id);
    }

    /** 未注册返回 null。其余返回本次注册的身份检查，供整批校验完成后复核。 */
    public static @Nullable BooleanSupplier validate(@NonNull String category, @NonNull String id, @Nullable String argument,
                                                     @NonNull Set<String> inputs) {
        return validateArgument(category, id, argument, inputs);
    }

    public static @Nullable BooleanSupplier validateArgument(@NonNull String category, @NonNull String id, @Nullable Object argument,
                                                             @NonNull Set<String> inputs) {
        val key = category + "/" + id;
        val entry = ENTRIES.get(key);
        if (entry == null) return null;
        if (entry.map != null) entry.map.validate(mapArgument(argument), Set.copyOf(inputs));
        else entry.text.validate(textArgument(argument), Set.copyOf(inputs));
        return () -> ENTRIES.get(key) == entry;
    }

    @SuppressWarnings("unchecked")
    private static @NonNull Map<String, Object> mapArgument(@Nullable Object argument) {
        if (argument == null) return Map.of();
        if (argument instanceof Map<?, ?> map) return (Map<String, Object>) map;
        throw new IllegalArgumentException("params.argument 需要 YAML 映射");
    }

    private static @Nullable String textArgument(@Nullable Object argument) {
        if (argument == null || argument instanceof String) return (String) argument;
        throw new IllegalArgumentException("params.argument 需要字符串");
    }

    public static @NonNull JsonArray describe() {
        val list = new JsonArray();
        ENTRIES.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            val row = new JsonObject();
            row.addProperty("key", entry.getKey());
            row.addProperty("description", entry.getValue().description);
            row.addProperty("preview", entry.getValue().preview);
            row.addProperty("argument", entry.getValue().map == null ? "text" : "map");
            list.add(row);
        });
        return list;
    }

    static @NonNull JsonObject execute(@NonNull Rule node, @NonNull JsonObject input, boolean preview) {
        val key = node.text("category") + "/" + node.text("id");
        val entry = ENTRIES.get(key);
        if (entry == null || preview && !entry.preview) {
            throw new UnsupportedOperationException("UNVERIFIED_EXTENSION " + key + " " + node.getSource());
        }
        val argument = node.getParams().get("argument");
        val context = new Context(input.deepCopy(), entry.map == null ? textArgument(argument) : null, preview);
        if (entry.map != null) entry.map.run(context, mapArgument(argument));
        else entry.text.run(context);
        if (ENTRIES.get(key) != entry) throw new IllegalStateException("STALE_EXTENSION " + key);
        val response = context.response;
        response.addProperty("type", response.has("result") ? "value" : "undefined");
        response.add("actions", context.actions);
        return response;
    }
}
