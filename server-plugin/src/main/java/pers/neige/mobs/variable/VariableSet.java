package pers.neige.mobs.variable;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import lombok.Getter;
import lombok.NonNull;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.definition.DefinitionSet;
import pers.neige.mobs.definition.DefinitionSet.Rule;
import pers.neige.mobs.entity.MobVariables.Value;

/** 一个活动归属对应一个句柄。复合操作在本归属内串行，不把数据库操作放进临界区。 */
public final class VariableSet implements Variables, AutoCloseable {
    public enum State { NOT_LOADED, BUSY, READY, SAVE_FAILED, LOCK_LOST, STALE }

    @Getter private final @NonNull String scope;
    private final @NonNull String owner;
    private final @NonNull Supplier<DefinitionSet> definitions;
    private final @NonNull Map<String, Value> stored;
    private final @NonNull Map<String, Value> instance = new HashMap<>();
    @Getter private volatile @NonNull State state = State.READY;

    VariableSet(@NonNull String scope, @NonNull String owner, @NonNull Supplier<DefinitionSet> definitions,
                @NonNull Map<String, Value> stored) {
        this.scope = scope;
        this.owner = owner;
        this.definitions = definitions;
        this.stored = stored;
    }

    private @NonNull Rule rule(@NonNull String name) {
        if (state != State.READY) throw new IllegalStateException(state.name());
        val active = definitions.get();
        if (active == null) throw new IllegalStateException("NOT_LOADED");
        val rule = active.getVariables().get(name);
        if (rule == null) throw new IllegalArgumentException("UNKNOWN_VARIABLE " + name);
        if (!scope.equals(rule.text("scope"))) throw new IllegalArgumentException("WRONG_SCOPE " + name);
        return rule;
    }

    private @NonNull String key(@NonNull String name, @NonNull Rule rule) {
        return switch (rule.text("lifetime")) {
            case "instance" -> name;
            case "session" -> "s/" + owner + name;
            default -> ("shared".equals(rule.getParams().get("storage")) ? "g/" : "l/") + owner + name;
        };
    }

    private @NonNull Map<String, Value> map(@NonNull Rule rule) {
        return rule.text("lifetime").equals("instance") ? instance : stored;
    }

    private @Nullable Value read(@NonNull String key, @NonNull Rule rule, long now) {
        val map = map(rule);
        val item = map.get(key);
        if (item == null || !item.getType().equals(rule.getType())) return null;
        if (!item.expired(now)) return item;
        map.remove(key, item);
        return null;
    }

    private void write(@NonNull String key, @NonNull Rule rule, @NonNull Object value, long now) {
        map(rule).put(key, Value.of(rule, value, now));
    }

    public synchronized @Nullable Value get(@NonNull String name) {
        val rule = rule(name);
        return read(key(name, rule), rule, System.currentTimeMillis());
    }

    @Override
    public synchronized @Nullable Object getValue(@NonNull String name) {
        val value = get(name);
        return value == null ? null : value.getValue();
    }

    public synchronized double getOrDefault(@NonNull String name) {
        val rule = rule(name);
        requireType(rule, "number");
        val entry = read(key(name, rule), rule, System.currentTimeMillis());
        return entry == null ? rule.number("default") : entry.getNumber();
    }

    @Override
    public synchronized @Nullable Object getValueOrDefault(@NonNull String name) {
        val rule = rule(name);
        val entry = read(key(name, rule), rule, System.currentTimeMillis());
        return entry == null ? rule.getParams().get("default") : entry.getValue();
    }

    public synchronized void set(@NonNull String name, double number) {
        val rule = rule(name);
        requireType(rule, "number");
        write(key(name, rule), rule, number, System.currentTimeMillis());
    }

    @Override
    public synchronized void setValue(@NonNull String name, @NonNull Object value) {
        val rule = rule(name);
        write(key(name, rule), rule, value, System.currentTimeMillis());
    }

    public synchronized double add(@NonNull String name, double delta) {
        val rule = rule(name);
        requireType(rule, "number");
        val key = key(name, rule);
        long now = System.currentTimeMillis();
        val last = read(key, rule, now);
        double value = (last == null ? rule.number("default") : last.getNumber()) + delta;
        write(key, rule, value, now);
        return value;
    }

    public synchronized boolean compareAndSet(@NonNull String name, @Nullable Double expected, double number) {
        val rule = rule(name);
        requireType(rule, "number");
        val key = key(name, rule);
        long now = System.currentTimeMillis();
        val last = read(key, rule, now);
        if (last == null ? expected != null : expected == null || expected != last.getNumber()) return false;
        write(key, rule, number, now);
        return true;
    }

    @Override
    public synchronized boolean compareAndSetValue(@NonNull String name, @Nullable Object expected, @NonNull Object value) {
        val rule = rule(name);
        val key = key(name, rule);
        long now = System.currentTimeMillis();
        val last = read(key, rule, now);
        if (last == null ? expected != null : !last.matches(expected)) return false;
        write(key, rule, value, now);
        return true;
    }

    public synchronized boolean remove(@NonNull String name) {
        val rule = rule(name);
        val key = key(name, rule);
        return read(key, rule, System.currentTimeMillis()) != null && map(rule).remove(key) != null;
    }

    synchronized void transition(@NonNull State next) {
        if (state == State.STALE || state == State.LOCK_LOST) return;
        state = next;
        if (state == State.STALE || state == State.LOCK_LOST) instance.clear();
    }

    @Override
    public void close() {
        transition(State.STALE);
    }

    private static void requireType(@NonNull Rule rule, @NonNull String type) {
        if (!type.equals(rule.getType())) throw new IllegalArgumentException("WRONG_VARIABLE_TYPE " + rule.getType());
    }
}
