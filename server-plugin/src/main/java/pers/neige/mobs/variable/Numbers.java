package pers.neige.mobs.variable;

import lombok.NonNull;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.entity.MobVariables.Value;

/** null 只表示没有有效值。不可用的归属会抛出带原因的异常。 */
public interface Numbers {
    @Nullable Value get(@NonNull String name);
    double getOrDefault(@NonNull String name);
    void set(@NonNull String name, double value);
    double add(@NonNull String name, double delta);
    boolean compareAndSet(@NonNull String name, @Nullable Double expected, double value);
    boolean remove(@NonNull String name);
}
