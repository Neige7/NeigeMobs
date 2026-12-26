package pers.neige.mobs.variable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.Getter;
import lombok.NonNull;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.definition.DefinitionSet;
import pers.neige.mobs.definition.DefinitionSet.Rule;
import pers.neige.mobs.entity.MobVariables.Value;
import pers.neige.mobs.event.NeigeMobsVariableChangeEvent;

/** 一个活动归属对应一个句柄。复合操作在本归属内串行，不把数据库操作放进临界区。 */
public final class VariableSet implements Variables, AutoCloseable {
    public enum State { NOT_LOADED, BUSY, READY, SAVE_FAILED, LOCK_LOST, STALE }

    @Getter private final @NonNull String scope;
    private final @NonNull String owner;
    private final @Nullable UUID ownerId;
    private final @Nullable String spawnerId;
    private final @NonNull Supplier<DefinitionSet> definitions;
    private final @NonNull Map<String, Value> stored;
    private final @NonNull Map<String, Value> instance = new HashMap<>();
    @Getter private volatile @NonNull State state = State.READY;

    VariableSet(@NonNull String scope, @NonNull String owner, @NonNull Supplier<DefinitionSet> definitions,
                @NonNull Map<String, Value> stored) {
        this(scope, owner, definitions, stored, null, null);
    }

    VariableSet(@NonNull String scope, @NonNull String owner, @NonNull Supplier<DefinitionSet> definitions,
                @NonNull Map<String, Value> stored, @Nullable UUID ownerId, @Nullable String spawnerId) {
        this.scope = scope;
        this.owner = owner;
        this.ownerId = ownerId;
        this.spawnerId = spawnerId;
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

    // 保留一次写入的两个不可变值，退出临界区再调用附属。施法局部量不对外分派。
    private void changed(@NonNull String name, @Nullable Value old, @Nullable Value next) {
        if (scope.equals("cast") || !NeigeMobsVariableChangeEvent.hasListeners()) return;
        val value = next == null ? null : next.getValue();
        if (old != null && old.matches(value)) return;
        new NeigeMobsVariableChangeEvent(scope, ownerId, spawnerId, name, old == null ? null : old.getValue(), value).call();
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

    public void set(@NonNull String name, double number) {
        put(name, number, true, false, null);
    }

    @Override
    public void setValue(@NonNull String name, @NonNull Object value) {
        put(name, value, false, false, null);
    }

    public double add(@NonNull String name, double delta) {
        Value last, next;
        synchronized (this) {
            val rule = rule(name);
            requireType(rule, "number");
            val key = key(name, rule);
            long now = System.currentTimeMillis();
            last = read(key, rule, now);
            next = Value.of(rule, (last == null ? rule.number("default") : last.getNumber()) + delta, now);
            map(rule).put(key, next);
        }
        changed(name, last, next);
        return next.getNumber();
    }

    public boolean compareAndSet(@NonNull String name, @Nullable Double expected, double number) {
        return put(name, number, true, true, expected);
    }

    @Override
    public boolean compareAndSetValue(@NonNull String name, @Nullable Object expected, @NonNull Object value) {
        return put(name, value, false, true, expected);
    }

    private boolean put(@NonNull String name, @NonNull Object value, boolean numeric, boolean compare, @Nullable Object expected) {
        Value last, next;
        synchronized (this) {
            val rule = rule(name);
            if (numeric) requireType(rule, "number");
            val key = key(name, rule);
            long now = System.currentTimeMillis();
            last = read(key, rule, now);
            if (compare && (last == null ? expected != null : !last.matches(expected))) return false;
            next = Value.of(rule, value, now);
            map(rule).put(key, next);
        }
        changed(name, last, next);
        return true;
    }

    public boolean remove(@NonNull String name) {
        Value last;
        synchronized (this) {
            val rule = rule(name);
            val key = key(name, rule);
            last = read(key, rule, System.currentTimeMillis());
            if (last == null || map(rule).remove(key) == null) return false;
        }
        changed(name, last, null);
        return true;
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
