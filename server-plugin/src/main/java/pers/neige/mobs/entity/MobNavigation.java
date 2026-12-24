package pers.neige.mobs.entity;

import java.util.concurrent.ConcurrentHashMap;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

/** 回调始终在实体所在区域执行。实现可自行选路、提交下一段原版路径或控制移动。 */
public final class MobNavigation {
    @FunctionalInterface
    public interface Navigator {
        boolean move(@NonNull MobInstance mob, @NonNull Location destination, double speed);

        default void stop(@NonNull MobInstance mob) {}
    }

    @RequiredArgsConstructor
    private static final class Entry {
        final @NonNull Plugin plugin;
        final @NonNull Navigator navigator;
    }

    private final @NonNull ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();

    public @NonNull AutoCloseable register(@NonNull Plugin plugin, @NonNull String id, @NonNull Navigator navigator) {
        if (!plugin.isEnabled()) throw new IllegalStateException("PLUGIN_DISABLED");
        if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) throw new IllegalArgumentException("INVALID_ID " + id);
        val entry = new Entry(plugin, navigator);
        if (entries.putIfAbsent(id, entry) != null) throw new IllegalArgumentException("NAVIGATOR_TAKEN " + id);
        return () -> entries.remove(id, entry);
    }

    void release(@Nullable Plugin plugin) {
        entries.values().removeIf(entry -> plugin == null || entry.plugin == plugin);
    }

    public boolean contains(@NonNull String id) {
        return "vanilla".equals(id) || find(id) != null;
    }

    @Nullable Navigator find(@NonNull String id) {
        val entry = entries.get(id);
        return entry == null || !entry.plugin.isEnabled() ? null : entry.navigator;
    }
}
