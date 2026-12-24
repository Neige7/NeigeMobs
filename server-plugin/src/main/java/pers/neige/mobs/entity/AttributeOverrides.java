package pers.neige.mobs.entity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleSupplier;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

/** 按怪物定义和属性独占注册。处理器只在实体所属区域的首次脏读被调用。 */
public final class AttributeOverrides {
    @FunctionalInterface
    public interface Calculator {
        double calculate(@NonNull MobInstance mob, @NonNull String name, double base, @NonNull DoubleSupplier vanilla);
    }

    @RequiredArgsConstructor
    static final class Binding {
        final @NonNull String name;
        volatile @Nullable Calculator calculator;
        @Nullable Plugin plugin;

        void release() {
            calculator = null;
            plugin = null;
        }
    }

    private final @NonNull Map<String, Map<String, Binding>> handlers = new HashMap<>();
    @Getter private volatile long generation;

    public synchronized @NonNull AutoCloseable register(@NonNull Plugin plugin, @NonNull String type,
                                                        @NonNull String name, @NonNull Calculator calculator) {
        if (!plugin.isEnabled()) throw new IllegalStateException("PLUGIN_DISABLED");
        if (!MobTypes.ATTRIBUTES.contains(name)) throw new IllegalArgumentException("UNKNOWN_ATTRIBUTE " + name);
        val group = handlers.computeIfAbsent(type, ignored -> new HashMap<>());
        val entry = new Binding(name);
        if (group.putIfAbsent(name, entry) != null) throw new IllegalArgumentException("ATTRIBUTE_TAKEN " + type + " " + name);
        entry.plugin = plugin;
        entry.calculator = calculator;
        generation++;
        return () -> unregister(type, entry);
    }

    private synchronized void unregister(@NonNull String type, @NonNull Binding entry) {
        val group = handlers.get(type);
        if (group == null || !group.remove(entry.name, entry)) return;
        entry.release();
        if (group.isEmpty()) handlers.remove(type);
        generation++;
    }

    synchronized void release(@Nullable Plugin plugin) {
        for (val type : new ArrayList<>(handlers.keySet())) {
            for (val entry : List.copyOf(handlers.get(type).values())) {
                if (plugin == null || plugin == entry.plugin) unregister(type, entry);
            }
        }
    }

    synchronized @NonNull List<Binding> bindings(@NonNull String type) {
        val group = handlers.get(type);
        return group == null ? List.of() : List.copyOf(group.values());
    }
}
