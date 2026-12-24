package pers.neige.mobs.entity;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.function.DoubleSupplier;
import java.util.logging.Level;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.Nullable;

/** NMS 保留基础值、修饰符、同步集合和序列化。只在覆盖时接管最终值的惰性计算。 */
@RequiredArgsConstructor
final class AttributeSlot {
    private final @NonNull MobInstance owner;
    final @NonNull String name;
    private final @NonNull Runnable invalidate;
    private final @NonNull DoubleSupplier vanilla;
    private @Nullable AttributeOverrides.Binding binding;
    private boolean dirty = true;
    private boolean computing;
    private boolean reported;
    private double cached;

    void bind(@Nullable AttributeOverrides.Binding next) {
        if (next == binding) return;
        binding = next;
        reported = false;
        invalidate.run();
    }

    void mark() {
        dirty = true;
    }

    void refresh() {
        if (computing) throw new IllegalStateException("RECURSIVE_ATTRIBUTE " + name);
        invalidate.run();
    }

    double read(double base) {
        val handler = binding == null ? null : binding.calculator;
        if (handler == null) return vanilla.getAsDouble();
        if (computing) throw new IllegalStateException("RECURSIVE_ATTRIBUTE " + name);
        if (!dirty) return cached;
        computing = true;
        dirty = false;
        try {
            owner.checkOwner();
            double value = handler.calculate(owner, name, base, vanilla);
            if (!Double.isFinite(value)) throw new IllegalArgumentException("NON_FINITE_VALUE");
            cached = value;
        } catch (RuntimeException failure) {
            cached = vanilla.getAsDouble();
            if (!reported) {
                reported = true;
                Bukkit.getLogger().log(Level.WARNING, "[NeigeMobs] 属性回退 " + owner.getSnapshot().getType()
                        + " " + name, failure);
            }
        } finally {
            computing = false;
        }
        return cached;
    }

    // 两个目标版本的属性容器都只有一个 Map 字段。按结构定位，避免依赖混淆字段名。
    static @NonNull Field instances(@NonNull Class<?> type) {
        Field result = null;
        for (val field : type.getDeclaredFields()) {
            if (field.getType() != Map.class || java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
            if (result != null) throw new IllegalStateException("AMBIGUOUS_ATTRIBUTE_MAP");
            result = field;
        }
        if (result == null || !result.trySetAccessible()) throw new IllegalStateException("NO_ATTRIBUTE_MAP");
        return result;
    }

    @SuppressWarnings("unchecked")
    static void replace(@NonNull Field field, @NonNull Object map, @NonNull Object key,
                        @NonNull Object old, @NonNull Object next) {
        try {
            val values = (Map<Object, Object>) field.get(map);
            if (!values.replace(key, old, next)) throw new IllegalStateException("ATTRIBUTE_REPLACED");
        } catch (IllegalAccessException error) {
            throw new IllegalStateException("NO_ATTRIBUTE_MAP", error);
        }
    }
}
