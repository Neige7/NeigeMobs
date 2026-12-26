package pers.neige.mobs.entity;

import java.util.UUID;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.event.NeigeMobVariableChangeEvent;
import pers.neige.mobs.definition.DefinitionSet.Rule;
import pers.neige.mobs.variable.Variables;

/** 所有读写在当前实体所属区域完成。内置阶段直接使用旧快照字段，只有一份值。 */
@RequiredArgsConstructor(access = lombok.AccessLevel.PACKAGE)
public final class MobVariables implements Variables {
    public static final @NonNull String PHASE = "neigemobs:phase";
    private static final @NonNull NamespacedKey KEY = new NamespacedKey("neigemobs", "variables");
    private final @NonNull MobInstance mob;
    private final @NonNull UUID session;
    private @Nullable NumberTable table;

    @lombok.Value
    public static class Value {
        public static final int TEXT_LIMIT = 4096;
        @NonNull String type;
        double number;
        @Nullable String text;
        boolean flag;
        @NonNull String lifetime;
        long expiresAt;

        public Value(double number, @NonNull String lifetime, long expiresAt) {
            if (!Double.isFinite(number)) throw new IllegalArgumentException("INVALID_NUMBER");
            this.type = "number";
            this.number = number;
            this.text = null;
            this.flag = false;
            this.lifetime = lifetime;
            this.expiresAt = expiresAt;
        }

        public static boolean validText(@NonNull String text) {
            return text.length() <= TEXT_LIMIT && text.indexOf('\u0000') < 0
                    && java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(text);
        }

        public Value(@NonNull String text, @NonNull String lifetime, long expiresAt) {
            if (!validText(text)) throw new IllegalArgumentException("INVALID_TEXT");
            this.type = "text";
            this.number = 0;
            this.text = text;
            this.flag = false;
            this.lifetime = lifetime;
            this.expiresAt = expiresAt;
        }

        public Value(boolean flag, @NonNull String lifetime, long expiresAt) {
            this.type = "boolean";
            this.number = 0;
            this.text = null;
            this.flag = flag;
            this.lifetime = lifetime;
            this.expiresAt = expiresAt;
        }

        public @NonNull Object getValue() {
            return switch (type) {
                case "number" -> number;
                case "text" -> text;
                case "boolean" -> flag;
                default -> throw new IllegalStateException("UNKNOWN_VARIABLE_TYPE " + type);
            };
        }

        public boolean expired(long now) {
            return expiresAt != 0 && now >= expiresAt;
        }

        public boolean matches(@Nullable Object expected) {
            if (expected instanceof Number value) return "number".equals(type) && number == value.doubleValue();
            return getValue().equals(expected);
        }

        public static @NonNull Value of(@NonNull Rule rule, @NonNull Object value, long now) {
            val ttl = (Long) rule.getParams().get("ttl");
            long deadline = ttl == null ? 0 : Math.addExact(now, ttl);
            val lifetime = rule.text("lifetime");
            if ("number".equals(rule.getType()) && value instanceof Number n) return new Value(n.doubleValue(), lifetime, deadline);
            if ("text".equals(rule.getType()) && value instanceof String text) return new Value(text, lifetime, deadline);
            if ("boolean".equals(rule.getType()) && value instanceof Boolean flag) return new Value(flag, lifetime, deadline);
            throw new IllegalArgumentException("WRONG_VARIABLE_TYPE " + rule.getType());
        }
    }

    void load() {
        val data = mob.getMob().getPersistentDataContainer();
        if (!data.has(KEY)) return;
        val bytes = data.get(KEY, PersistentDataType.BYTE_ARRAY);
        if (bytes == null) throw new IllegalArgumentException("MISSING_VARIABLE_DATA");
        table = NumberTable.decode(bytes, mob.getSnapshot().getUuid(), session, System.currentTimeMillis());
    }

    void save() {
        if (table == null || !table.isDirty()) return;
        val bytes = table.encode(mob.getSnapshot().getUuid(), session, System.currentTimeMillis());
        val data = mob.getMob().getPersistentDataContainer();
        if (bytes == null) data.remove(KEY);
        else data.set(KEY, PersistentDataType.BYTE_ARRAY, bytes);
        table.saved();
    }

    public @Nullable Value get(@NonNull String name) {
        mob.checkReadable();
        if (PHASE.equals(name)) return new Value(mob.getSnapshot().getPhase(), "persistent", 0);
        val rule = definition(name);
        return read(name, rule, System.currentTimeMillis());
    }

    @Override
    public @Nullable Object getValue(@NonNull String name) {
        val value = get(name);
        return value == null ? null : value.getValue();
    }

    public double getOrDefault(@NonNull String name) {
        mob.checkReadable();
        if (PHASE.equals(name)) return mob.getSnapshot().getPhase();
        val rule = definition(name);
        requireType(rule, "number");
        val value = read(name, rule, System.currentTimeMillis());
        return value == null ? rule.number("default") : value.getNumber();
    }

    @Override
    public @Nullable Object getValueOrDefault(@NonNull String name) {
        mob.checkReadable();
        if (PHASE.equals(name)) return mob.getSnapshot().getPhase();
        val rule = definition(name);
        val value = read(name, rule, System.currentTimeMillis());
        return value == null ? rule.getParams().get("default") : value.getValue();
    }

    public void set(@NonNull String name, double number) {
        mob.checkOwner();
        if (PHASE.equals(name)) {
            if (number < 1 || number > Integer.MAX_VALUE || Math.rint(number) != number) {
                throw new IllegalArgumentException("INVALID_PHASE");
            }
            mob.setPhase((int) number);
            return;
        }
        val rule = definition(name);
        requireType(rule, "number");
        write(name, rule, number, System.currentTimeMillis());
    }

    @Override
    public void setValue(@NonNull String name, @NonNull Object value) {
        mob.checkOwner();
        if (PHASE.equals(name)) throw new IllegalArgumentException("REQUIRED_PHASE");
        write(name, definition(name), value, System.currentTimeMillis());
    }

    private void write(@NonNull String name, @NonNull Rule rule, @NonNull Object value, long now) {
        val item = Value.of(rule, value, now);
        val notify = NeigeMobVariableChangeEvent.hasListeners();
        val old = notify ? read(name, rule, now) : null;
        if (table == null) table = new NumberTable();
        table.put(name, item, now);
        if (notify && (old == null || !old.matches(item.getValue()))) {
            new NeigeMobVariableChangeEvent(mob, name, old == null ? null : old.getValue(), item.getValue()).call();
        }
    }

    public double add(@NonNull String name, double delta) {
        mob.checkOwner();
        if (PHASE.equals(name)) {
            set(name, mob.getSnapshot().getPhase() + delta);
            return mob.getSnapshot().getPhase();
        }
        val rule = definition(name);
        requireType(rule, "number");
        long now = System.currentTimeMillis();
        val value = read(name, rule, now);
        double result = (value == null ? rule.number("default") : value.getNumber()) + delta;
        write(name, rule, result, now);
        return result;
    }

    public boolean compareAndSet(@NonNull String name, @Nullable Double expected, double number) {
        mob.checkOwner();
        if (PHASE.equals(name)) {
            if (expected == null || mob.getSnapshot().getPhase() != expected) return false;
            set(name, number);
            return true;
        }
        val rule = definition(name);
        requireType(rule, "number");
        long now = System.currentTimeMillis();
        val current = read(name, rule, now);
        if (current == null ? expected != null : expected == null || current.getNumber() != expected) return false;
        write(name, rule, number, now);
        return true;
    }

    @Override
    public boolean compareAndSetValue(@NonNull String name, @Nullable Object expected, @NonNull Object value) {
        mob.checkOwner();
        if (PHASE.equals(name)) throw new IllegalArgumentException("REQUIRED_PHASE");
        val rule = definition(name);
        long now = System.currentTimeMillis();
        val current = read(name, rule, now);
        if (current == null ? expected != null : !current.matches(expected)) return false;
        write(name, rule, value, now);
        return true;
    }

    public boolean remove(@NonNull String name) {
        mob.checkOwner();
        if (PHASE.equals(name)) throw new IllegalArgumentException("REQUIRED_PHASE");
        val old = read(name, definition(name), System.currentTimeMillis());
        if (old == null || !table.remove(name)) return false;
        if (NeigeMobVariableChangeEvent.hasListeners()) new NeigeMobVariableChangeEvent(mob, name, old.getValue(), null).call();
        return true;
    }

    private @Nullable Value read(@NonNull String name, @NonNull Rule rule, long now) {
        if (table == null) return null;
        val old = table.get(name, now);
        return old != null && old.getType().equals(rule.getType()) && old.getLifetime().equals(rule.text("lifetime")) ? old : null;
    }

    private @NonNull Rule definition(@NonNull String name) {
        val plugin = NeigeMobsPlugin.getInstance();
        if (plugin == null || !plugin.getSessionId().equals(session)) throw new IllegalStateException("STALE_SESSION");
        val active = plugin.getDefinitions().getActive();
        if (active == null) throw new IllegalStateException("NO_ACTIVE_CONFIG");
        val rule = active.getVariables().get(name);
        if (rule == null) throw new IllegalArgumentException("UNKNOWN_VARIABLE " + name);
        if (!rule.text("scope").equals("mob")) throw new IllegalArgumentException("WRONG_SCOPE " + name);
        return rule;
    }

    private static void requireType(@NonNull Rule rule, @NonNull String type) {
        if (!type.equals(rule.getType())) throw new IllegalArgumentException("WRONG_VARIABLE_TYPE " + rule.getType());
    }
}
