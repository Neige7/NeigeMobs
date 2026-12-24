package pers.neige.mobs.variable;

import lombok.NonNull;
import org.jetbrains.annotations.Nullable;

/** 在保留数值快捷方法的同时提供文本和布尔标量。 */
public interface Variables extends Numbers {
    @Nullable Object getValue(@NonNull String name);

    @Nullable Object getValueOrDefault(@NonNull String name);

    void setValue(@NonNull String name, @NonNull Object value);

    boolean compareAndSetValue(@NonNull String name, @Nullable Object expected, @NonNull Object value);
}
