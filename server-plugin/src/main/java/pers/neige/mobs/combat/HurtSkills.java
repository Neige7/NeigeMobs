package pers.neige.mobs.combat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.definition.DefinitionSet;
import pers.neige.mobs.definition.DefinitionSet.Rule;
import pers.neige.mobs.definition.DynamicValue;
import pers.neige.mobs.entity.MobVariables;
import pers.neige.mobs.script.ScriptCall;
import pers.neige.mobs.script.ScriptProgram;
import pers.neige.mobs.script.ScriptProgram.ContextReads;
import pers.neige.mobs.variable.VariableSet;
import pers.neige.mobs.entity.MobInstance;
import pers.neige.mobs.event.NeigeMobSkillCastEvent;
import pers.neige.mobs.event.NeigeMobSkillCastEndEvent;
import pers.neige.mobs.event.NeigeMobSkillTargetEvent;
import pers.neige.mobs.event.NeigeMobThreatChangeEvent;
import pers.neige.mobs.event.NeigeMobTriggerEvent;
import pers.neige.mobs.variable.Numbers;
import pers.neige.mobs.variable.Variables;
import pers.neige.neigeitems.action.ActionContext;

/** 一只实体一张仇恨表。只保留 UUID，卸载时随实例释放。 */
@RequiredArgsConstructor
public final class HurtSkills {
    public interface Actor {
        default @Nullable MobInstance instance() { return null; }
        default boolean live() { return false; }
        default @Nullable org.bukkit.entity.Player localPlayer(@NonNull UUID id) { return null; }
        int phase();
        void setPhase(int phase);
        default double level() { return 1.0; }
        default void setLevel(@NonNull String mode, double value) { throw missing(); }
        default void setStance(@NonNull UUID id, @NonNull String value) { throw missing(); }
        default void present(@NonNull Rule rule) { throw missing(); }
        default void present(@NonNull Rule rule, @NonNull String text) { present(rule); }
        default @Nullable Object effectType(@NonNull String kind, @NonNull String id) { throw missing(); }
        default void effect(@NonNull DefinitionSet generation, @NonNull Rule rule, @NonNull List<UUID> selected) { throw missing(); }
        default void barCreate(@NonNull Rule rule) { throw missing(); }
        default void barSet(@NonNull Rule rule) { throw missing(); }
        default void barRemove(@NonNull Rule rule) { throw missing(); }
        default @Nullable Object input(@NonNull Rule rule, @NonNull UUID id) { throw missing(); }
        boolean valid(@NonNull UUID id);
        void damage(@NonNull UUID target, double amount);
        default double health(@NonNull UUID id, boolean maximum) { throw missing(); }
        default void clearPath() { throw missing(); }
        default double damageAmount(@NonNull Rule rule) {
            if (rule.getParams().get("amount") instanceof Number amount) return amount.doubleValue();
            throw missing();
        }
        default @NonNull UUID caster() { return new UUID(0, 0); }
        default @Nullable UUID currentTarget() { throw missing(); }
        default boolean lineOfSight(@NonNull UUID id) { return true; }
        default boolean hostile(@NonNull UUID id) { return true; }
        default @Nullable UUID parent() { return null; }
        default @Nullable UUID owner() { return null; }
        default @NonNull List<UUID> children() { return List.of(); }
        default void signal(@NonNull DefinitionSet definitions, @NonNull UUID id, @NonNull String name) { throw missing(); }
        default boolean activate(@NonNull Rule rule) { throw missing(); }
        default boolean consume(@NonNull Rule rule) { throw missing(); }
        default void await(@NonNull DefinitionSet definitions, @NonNull Rule rule,
                           @NonNull java.util.function.IntPredicate pending) { throw missing(); }
        default @Nullable CombatPoint position(@NonNull UUID id) { return null; }
        default @Nullable CombatPoint spawnPoint(boolean worldSpawn) { throw missing(); }
        default boolean inWorld(@NonNull String name) { throw missing(); }
        default @Nullable Boolean seesOrigin(@NonNull UUID id, @NonNull CombatPoint origin) { throw missing(); }
        default @Nullable CombatPoint spawner(@NonNull DefinitionSet definitions, @NonNull String id) { return null; }
        default @NonNull String controlSpawner(@NonNull DefinitionSet definitions, @NonNull Rule rule) { throw missing(); }
        default @Nullable CombatPoint predict(@NonNull UUID id, boolean eyes, int ticks) { throw missing(); }
        default @Nullable CombatPoint floor(@NonNull CombatPoint point) { throw missing(); }
        default @NonNull CombatPoint facing() { throw missing(); }
        default @NonNull List<UUID> related(@NonNull String relation) { throw missing(); }
        default boolean filter(@NonNull Rule rule, @NonNull UUID id) { throw missing(); }
        default double metric(@NonNull Rule rule, @NonNull UUID id) { throw missing(); }
        default @NonNull Collection<UUID> nearby(@NonNull CombatPoint center, double radius) { throw missing(); }
        default boolean player(@NonNull UUID id) { throw missing(); }
        default void target(@Nullable UUID id) { throw missing(); }
        default void dismount() { throw missing(); }
        default void ejectPassengers() { throw missing(); }
        default void remount() { throw missing(); }
        default void setParent(@NonNull UUID id) { throw missing(); }
        default void setOwner(@NonNull UUID id) { throw missing(); }
        default void setLeashHolder(@NonNull UUID id, boolean remove) { throw missing(); }
        default void removeOwner() { throw missing(); }
        default void remove(@NonNull UUID id) { throw missing(); }
        default void teleport(@NonNull CombatPoint point) { throw missing(); }
        default void patrol(@NonNull UUID id, @NonNull CombatPoint point) { throw missing(); }
        default void swap(@NonNull UUID id) { throw missing(); }
        default void suicide() { throw missing(); }
        default void stun(@NonNull DefinitionSet definitions, @NonNull UUID id, @NonNull Rule rule) { throw missing(); }
        default void equip(@NonNull Rule rule) { throw missing(); }
        default void taunt(@NonNull UUID id) { throw missing(); }
        default void move(@NonNull CombatPoint point, double speed) { throw missing(); }
        default void move(@NonNull CombatPoint point, double speed, @NonNull String navigator) { move(point, speed); }
        default void schedule(@NonNull DefinitionSet definitions, @NonNull Rule rule, @NonNull Runnable action) { throw missing(); }
        default void schedule(@NonNull DefinitionSet definitions, @NonNull Rule rule, @NonNull Runnable action,
                              @NonNull Runnable end) { throw missing(); }
        default void dispel(@NonNull String name) { throw missing(); }
        default void summon(@NonNull DefinitionSet definitions, @NonNull Rule rule, @NonNull CombatPoint at) { throw missing(); }
        default void summon(@NonNull DefinitionSet definitions, @NonNull Rule rule, @NonNull CombatPoint at, @Nullable UUID owner) {
            summon(definitions, rule, at);
        }
        default void shoot(@NonNull DefinitionSet definitions, @NonNull Rule rule, @NonNull UUID id) { throw missing(); }
        default void affect(@NonNull UUID id, @NonNull Rule rule) { throw missing(); }
        default @NonNull VariableSet castVariables() { throw missing(); }
        default @Nullable Numbers variables(@NonNull String scope, @Nullable UUID trigger, @Nullable String spawner) { throw missing(); }

        private static @NonNull UnsupportedOperationException missing() {
            return new UnsupportedOperationException("UNVERIFIED_CONTEXT");
        }
    }

    private final @NonNull Actor actor;
    private @NonNull CombatScores threat = new CombatScores();
    private final @NonNull CombatScores contribution = new CombatScores();
    private boolean threatFromDamage = true;
    private boolean decayUnreachable;
    private double maxThreatDistance = 40;
    private int dropUnreachableTicks = 200;
    private int unreachableTicks;
    private @Nullable UUID unreachableTarget;
    private boolean running;

    public double threat(@NonNull UUID id) {
        return threat.get(id);
    }

    public double contribution(@NonNull UUID id) {
        return contribution.get(id);
    }

    public double forceThreat(@NonNull UUID id) {
        return changeThreat(id, "top", 0);
    }

    // 召唤物可能跨区域共享仇恨。只在锁内捕获前后值，附属回调必须离开锁后执行。
    private double changeThreat(@NonNull UUID id, @NonNull String mode, double value) {
        val mob = actor.instance();
        if (mob == null || !NeigeMobThreatChangeEvent.hasListeners()) return updateThreat(id, mode, value);
        double before, after;
        synchronized (threat) {
            before = threat.get(id);
            after = updateThreat(id, mode, value);
        }
        if (before != after) new NeigeMobThreatChangeEvent(mob, id, before, after).call();
        return after;
    }

    private double updateThreat(@NonNull UUID id, @NonNull String mode, double value) {
        return switch (mode) {
            case "top" -> threat.top(id);
            case "add" -> threat.change(id, value, true);
            case "set" -> threat.change(id, value, false);
            case "remove", "reset" -> threat.change(id, 0, false);
            case "multiply" -> threat.scale(id, value);
            case "divide" -> threat.divide(id, value);
            default -> throw new IllegalArgumentException("UNKNOWN_THREAT_MODE " + mode);
        };
    }

    private void clearThreat() {
        val mob = actor.instance();
        if (mob == null || !NeigeMobThreatChangeEvent.hasListeners()) {
            threat.clear();
            return;
        }
        java.util.Map<UUID, Double> removed;
        synchronized (threat) {
            removed = threat.snapshot();
            threat.clear();
        }
        removed.forEach((id, score) -> new NeigeMobThreatChangeEvent(mob, id, score, 0).call());
    }

    public @NonNull java.util.Map<UUID, Double> contributions() {
        return contribution.snapshot();
    }

    public void lethal(@NonNull UUID id, double health) {
        if (health > 0 && !actor.caster().equals(id)) contribution.change(id, health, true);
    }

    public void inheritThreat(@NonNull HurtSkills parent, boolean shared) {
        if (shared && threat == parent.threat) return;
        threat = shared ? parent.threat : parent.threat.copy();
        unreachableTicks = 0;
    }

    public void configureThreat(boolean fromDamage, boolean decay, double maxDistance, int dropTicks) {
        if (!Double.isFinite(maxDistance) || maxDistance <= 0 || dropTicks <= 0) {
            throw new IllegalArgumentException("INVALID_THREAT_POLICY");
        }
        threatFromDamage = fromDamage;
        decayUnreachable = decay;
        maxThreatDistance = maxDistance;
        dropUnreachableTicks = dropTicks;
        unreachableTicks = 0;
    }

    public void tickThreat() {
        if (!decayUnreachable || threat.size() == 0) {
            unreachableTicks = 0;
            return;
        }
        val id = actor.currentTarget();
        if (id == null || threat.get(id) == 0) {
            unreachableTicks = 0;
            return;
        }
        if (!id.equals(unreachableTarget)) {
            unreachableTarget = id;
            unreachableTicks = 0;
        }
        val valid = actor.valid(id);
        if (!valid || !actor.hostile(id)) {
            if (!valid) changeThreat(id, "remove", 0);
            unreachableTicks = 0;
            actor.target(highest());
            return;
        }
        val from = actor.position(actor.caster());
        val to = actor.position(id);
        boolean unreachable = from == null || to == null
                || from.distanceSquared(to) > maxThreatDistance * maxThreatDistance
                || !actor.lineOfSight(id);
        if (!unreachable) {
            unreachableTicks = 0;
            return;
        }
        if (++unreachableTicks >= dropUnreachableTicks) changeThreat(id, "remove", 0);
        else if (changeThreat(id, "multiply", .96) > 0) return;
        unreachableTicks = 0;
        actor.target(highest());
    }

    public @Nullable UUID highest() {
        return threat.highest(id -> !id.equals(actor.caster()) && actor.valid(id) && actor.hostile(id));
    }

    public @Nullable UUID highest(@NonNull Predicate<UUID> eligible) {
        return threat.highest(id -> actor.hostile(id) && eligible.test(id));
    }

    public boolean cast(@NonNull DefinitionSet definitions, @NonNull String id, @Nullable UUID trigger,
                        double health, double max) {
        if (running || !definitions.getApiSkills().contains(id)) return false;
        running = true;
        try (val cast = new Cast(definitions, trigger, health, health, max, null,
                actor.position(actor.caster()), "api", null, null)) {
            return cast.named(id, 0);
        } finally {
            running = false;
        }
    }

    public void hurt(@NonNull DefinitionSet definitions, @NonNull String type, @Nullable UUID attacker,
                     double before, double after, double max, @Nullable JsonArray trace) {
        if (after <= 0 || after >= before || max <= 0) return;
        val mob = definitions.getMobs().get(type);
        if (mob == null) return;
        if (attacker != null && actor.valid(attacker) && !attacker.equals(actor.caster())) {
            if (threatFromDamage && actor.hostile(attacker)) changeThreat(attacker, "add", before - after);
            contribution.change(attacker, before - after, true);
        }
        dispatch(definitions, mob.getActions(), "hurt", null, attacker, before, after, max, trace, 0);
    }

    public void dispatch(@NonNull DefinitionSet definitions, @NonNull List<Rule> bindings, @NonNull String event,
                         @Nullable String signal, @Nullable UUID sender, double before, double after, double max,
                         @Nullable JsonArray trace, int age) {
        dispatch(definitions, bindings, event, signal, sender, before, after, max, trace, age, null);
    }

    public void dispatch(@NonNull DefinitionSet definitions, @NonNull List<Rule> bindings, @NonNull String event,
                         @Nullable String signal, @Nullable UUID sender, double before, double after, double max,
                         @Nullable JsonArray trace, int age, @Nullable CombatChange change) {
        if (bindings.isEmpty() || running && change == null && !"death".equals(event)) return;
        boolean previous = running;
        running = true;
        Cast cast = null;
        try {
            for (val rule : bindings) {
                val trigger = rule.getParams().getOrDefault("trigger", "hurt");
                if (!event.equals(trigger)
                        && !("combat".equals(trigger) && (event.equals("attack") || event.equals("hurt")))
                        && !("spawn-or-load".equals(trigger) && (event.equals("spawn") || event.equals("load")))) continue;
                if (signal != null && !signal.equals(rule.getParams().get("event-signal"))) continue;
                if ("timer".equals(event) && age % (int) rule.number("event-interval") != 0) continue;
                if (cast == null && actor.instance() != null && NeigeMobTriggerEvent.hasListeners()
                        && !new NeigeMobTriggerEvent(actor.instance(), event, sender, signal).call()) return;
                if (cast == null) cast = new Cast(definitions, sender, before, after, max, trace,
                        actor.position(actor.caster()), event, signal, change);
                cast.apply(rule, 0);
            }
        } finally {
            if (cast != null) cast.close();
            running = previous;
        }
    }

    public void impact(@NonNull DefinitionSet definitions, @NonNull Rule rule, @NonNull UUID victim,
                       @NonNull CombatPoint point, double health, double max) {
        if (running || rule.getActions().isEmpty()) return;
        running = true;
        try (val cast = new Cast(definitions, victim, health, health, max, null, point, "skill-hit", null, null)) {
            cast.selected = List.of(victim);
            for (val child : rule.getActions()) cast.apply(child, 0);
        } finally {
            running = false;
        }
    }

    /** AI 没有受伤触发者，不增加仇恨和贡献。每次回调独立释放施法变量。 */
    public boolean ai(@NonNull DefinitionSet definitions, @NonNull List<Rule> conditions,
                      @NonNull List<Rule> actions, double health, double max) {
        if (running || health <= 0) return false;
        if (conditions.isEmpty() && actions.isEmpty()) return true;
        running = true;
        try (val cast = new Cast(definitions, null, health, health, max, null, actor.position(actor.caster()), "ai", null, null)) {
            if (!cast.matches(conditions)) return false;
            for (val action : actions) cast.apply(action, 0);
            return true;
        } finally {
            running = false;
        }
    }

    /** 同一次 AI 搜索的所有候选共享只在本次调用中有效的过滤器上下文。 */
    public @Nullable UUID aiTarget(@NonNull DefinitionSet definitions, @NonNull Rule goal,
                                   double health, double max, @NonNull Function<Predicate<UUID>, UUID> search) {
        if (running || health <= 0) return null;
        running = true;
        try (val cast = new Cast(definitions, null, health, health, max, null, actor.position(actor.caster()), "ai", null, null)) {
            return search.apply(id -> cast.matches(goal, id));
        } finally {
            running = false;
        }
    }

    private @NonNull Runnable delayed(@NonNull DefinitionSet definitions, @NonNull List<Rule> actions, @Nullable UUID attacker,
                                      double before, double after, double max, @Nullable CombatPoint origin,
                                      @NonNull String event, @Nullable String signal, @NonNull List<UUID> selected) {
        return () -> {
            if (running) return;
            running = true;
            try (val cast = new Cast(definitions, attacker, before, after, max, null, origin, event, signal, null)) {
                if (!selected.isEmpty()) {
                    cast.selected = selected.stream().filter(actor::valid).toList();
                    if (cast.selected.isEmpty()) return;
                }
                for (val child : actions) cast.apply(child, 0);
            } finally {
                running = false;
            }
        };
    }

    private @NonNull java.util.function.IntPredicate waiting(@NonNull DefinitionSet definitions, @NonNull Rule rule,
            @Nullable UUID attacker, double before, double after, double max, @Nullable CombatPoint origin,
            @NonNull String event, @Nullable String signal, @NonNull List<UUID> selected) {
        int timeout = (int) rule.number("timeout");
        return age -> {
            if (running) return false;
            running = true;
            try (val cast = new Cast(definitions, attacker, before, after, max, null, origin, event, signal, null)) {
                if (!selected.isEmpty()) {
                    cast.selected = selected.stream().filter(actor::valid).toList();
                    if (cast.selected.isEmpty()) return false;
                }
                boolean ready = cast.matches(rule.section("until"));
                if (!ready && age < timeout) return true;
                for (val child : ready ? rule.getActions() : rule.section("on-timeout")) cast.apply(child, 0);
                return false;
            } finally {
                running = false;
            }
        };
    }

    @RequiredArgsConstructor
    private final class Cast implements AutoCloseable {
        private final @NonNull DefinitionSet definitions;
        private final @Nullable UUID attacker;
        private final double before;
        private final double after;
        private final double max;
        private final @Nullable JsonArray trace;
        private final @Nullable CombatPoint origin;
        private final @NonNull String event;
        private final @Nullable String signal;
        private final @Nullable CombatChange change;
        private @Nullable VariableSet local;
        private @NonNull List<UUID> selected = List.of();
        private int remaining = 1024;
        private boolean cancelled;

        public void close() {
            if (local != null) local.close();
        }

        private @Nullable Numbers variables(@NonNull Rule rule) {
            if (MobVariables.PHASE.equals(rule.text("variable"))) throw new IllegalArgumentException("REQUIRED_PHASE");
            val scope = definitions.getVariables().get(rule.text("variable")).text("scope");
            if (!scope.equals("cast")) return actor.variables(scope, attacker, (String) rule.getParams().get("spawner"));
            if (local == null) local = actor.castVariables();
            return local;
        }

        // 附属提供的 Actor 可以只实现数值接口。
        private @Nullable Object valueOrDefault(@NonNull Numbers values, @NonNull String key) {
            return values instanceof Variables typed ? typed.getValueOrDefault(key) : values.getOrDefault(key);
        }

        private boolean compare(@NonNull Rule condition) {
            if (condition.text("variable").equals("neigemobs:phase")) return compare(condition, actor.phase());
            val numbers = variables(condition);
            if (numbers == null) return false;
            return compare(condition, numbers.getOrDefault(condition.text("variable")));
        }

        private boolean compare(@NonNull Rule condition, double actual) {
            return compare(condition, actual, condition.number("value"));
        }

        private boolean compare(@NonNull Rule condition, double actual, double expected) {
            if (!Double.isFinite(actual) || !Double.isFinite(expected)) return false;
            return switch (condition.text("comparison")) {
                case "eq" -> actual == expected;
                case "ne" -> actual != expected;
                case "le" -> actual <= expected;
                case "lt" -> actual < expected;
                case "ge" -> actual >= expected;
                case "gt" -> actual > expected;
                default -> throw unsupported(condition);
            };
        }

        private boolean compareInputs(@NonNull Rule rule, @Nullable UUID candidate) {
            val left = read(rule.inputs().get("left"), candidate);
            val op = rule.text("comparison");
            if ("empty".equals(op)) return left == null || "".equals(left);
            if ("not-empty".equals(op)) return left instanceof String text && !text.isEmpty();
            if (left == null) return false;
            val right = read(rule.inputs().get("right"), candidate);
            if ("contains".equals(op)) return left instanceof String a && right instanceof String b && a.contains(b);
            if (left instanceof Number a && right instanceof Number b) return compare(rule, a.doubleValue(), b.doubleValue());
            if (left instanceof String a && right instanceof String b) return compare(rule, a.compareTo(b), 0);
            return left instanceof Boolean && right instanceof Boolean && ("eq".equals(op) == left.equals(right));
        }

        private @Nullable UUID subject(@NonNull Rule rule, @Nullable UUID candidate) {
            return switch (rule.text("subject")) {
                case "trigger" -> attacker;
                case "current-target" -> actor.currentTarget();
                case "selected" -> firstSelected();
                case "parent" -> actor.parent();
                case "owner" -> actor.owner();
                case "highest-threat" -> highest();
                case "candidate" -> candidate;
                default -> actor.caster();
            };
        }

        private @NonNull ActionContext context(@NonNull Rule rule, @Nullable UUID candidate) {
            if (!actor.live()) throw new UnsupportedOperationException("UNVERIFIED_EVALUATOR " + rule.getSource());
            val values = new java.util.HashMap<String, Object>();
            values.put("healthBefore", before);
            values.put("healthAfter", after);
            values.put("maxHealth", max);
            if (signal != null) values.put("signalName", signal);
            if (change != null) values.put("eventAmount", change.getAmount());
            if (candidate != null) values.put("candidate", candidate.toString());
            if (!selected.isEmpty()) values.put("selected", selected.get(0).toString());
            if (!rule.inputs().isEmpty()) {
                val inputs = new java.util.HashMap<String, Object>();
                rule.inputs().forEach((name, input) -> {
                    val value = read(input, candidate);
                    inputs.put(name, value);
                    if (value != null) values.put("input-" + name, value);
                });
                values.put("inputs", inputs);
            }
            val id = candidate == null ? attacker : candidate;
            return DynamicValue.context(id == null ? null : actor.localPlayer(id), actor.caster(), attacker,
                    event, actor.level(), actor.phase(), values);
        }

        private @NonNull Rule resolve(@NonNull Rule rule, @Nullable UUID candidate) {
            return rule.getParams().containsKey("dynamic") ? DynamicValue.resolve(rule, context(rule, candidate)) : rule;
        }

        private @Nullable Object read(@NonNull Rule rule, @Nullable UUID candidate) {
            if (rule.getType().equals("evaluator")) return resolve(rule, candidate).getParams().get("value");
            if (rule.getType().equals("literal")) return rule.getParams().get("value");
            if (rule.getType().equals("event-amount")) return change.amount(rule);
            if (rule.getType().equals("event-cancelled")) return change.isCancelled();
            if (rule.getType().equals("context")) return switch (rule.text("property")) {
                case "event" -> event;
                case "signal" -> signal;
                case "phase" -> actor.phase();
                case "level" -> actor.level();
                case "threat-count" -> threat.size();
                case "target-count" -> selected.stream().filter(actor::valid).count();
                case "origin-x" -> origin == null ? null : origin.getX();
                case "origin-y" -> origin == null ? null : origin.getY();
                case "origin-z" -> origin == null ? null : origin.getZ();
                case "origin-world" -> origin == null ? null : origin.getWorld().toString();
                case "epoch-seconds" -> System.currentTimeMillis() / 1000L;
                default -> throw unsupported(rule);
            };
            if (rule.getType().equals("random")) {
                val random = java.util.concurrent.ThreadLocalRandom.current();
                return switch (rule.text("kind")) {
                    case "integer" -> random.nextInt((int) rule.number("min"), (int) rule.number("max") + 1);
                    case "decimal" -> random.nextDouble(rule.number("min"), rule.number("max"));
                    default -> UUID.randomUUID().toString();
                };
            }
            val id = subject(rule, candidate);
            if (rule.getType().equals("variable") && !"neigemobs:phase".equals(rule.text("variable"))) {
                val key = rule.text("variable");
                val scope = definitions.getVariables().get(key).text("scope");
                if (!scope.equals("mob") && !scope.equals("player")) {
                    val values = variables(rule);
                    return values == null ? null : valueOrDefault(values, key);
                }
                if (scope.equals("player")) {
                    val values = id == null ? null : actor.variables(scope, id, null);
                    return values == null ? null : valueOrDefault(values, key);
                }
            }
            if (id == null || !actor.valid(id)) return null;
            if (rule.getType().equals("metric") || rule.getType().equals("aura-stacks")
                    || rule.getType().equals("skill-state") || rule.getType().equals("enchantment-level")) {
                double value = actor.metric(rule, id);
                return Double.isFinite(value) ? value : null;
            }
            return actor.input(rule, id);
        }

        private @Nullable Object input(@NonNull Rule node, @NonNull String name, @NonNull Rule field, @Nullable UUID candidate) {
            return node.getParams().get("resolved-inputs") instanceof Map<?, ?> inputs
                    ? inputs.get(name) : read(field, candidate);
        }

        private @NonNull String message(@NonNull Rule rule) {
            if (!(rule.getParams().get("template") instanceof pers.neige.mobs.definition.TextTemplate template)) {
                return rule.text("message");
            }
            val values = new java.util.HashMap<String, Object>();
            rule.inputs().forEach((name, field) -> values.put(name, input(rule, name, field, null)));
            val result = template.render(values);
            if (result.isBlank() || result.length() > 256 || result.chars().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("INVALID_RENDERED_TEXT " + rule.getSource());
            }
            return result;
        }

        private @NonNull ScriptCall script(@NonNull Rule node, @Nullable UUID target) {
            val reads = node.getType().equals("js")
                    ? ((ScriptProgram) node.getParams().get("program")).getContextReads() : ContextReads.ALL;
            return script(node, target, reads);
        }

        private @NonNull ScriptCall script(@NonNull Rule node, @Nullable UUID target, @NonNull ContextReads reads) {
            val input = new JsonObject();
            if (!node.inputs().isEmpty()) {
                val fields = new JsonObject();
                node.inputs().forEach((key, field) -> {
                    val value = input(node, key, field, target);
                    if (value instanceof Number n) fields.addProperty(key, n);
                    else if (value instanceof Boolean flag) fields.addProperty(key, flag);
                    else fields.addProperty(key, (String) value);
                });
                input.add("inputs", fields);
            }
            input.addProperty("caster", actor.caster().toString());
            input.addProperty("event", event);
            input.addProperty("signalName", signal);
            if (change != null) {
                input.addProperty("eventAmount", change.getAmount());
                input.addProperty("damageCause", change.getCause());
            }
            if (reads.parent()) input.addProperty("parent", Objects.toString(actor.parent(), null));
            if (reads.owner()) input.addProperty("owner", Objects.toString(actor.owner(), null));
            if (reads.children()) {
                val children = actor.children();
                if (!children.isEmpty()) {
                    val ids = new JsonArray();
                    for (val id : children) ids.add(id.toString());
                    input.add("children", ids);
                }
            }
            input.addProperty("trigger", attacker == null ? null : attacker.toString());
            input.addProperty("target", target == null ? null : target.toString());
            if (reads.selection()) {
                if (!selected.isEmpty()) {
                    val ids = new JsonArray();
                    for (val id : selected) if (actor.valid(id)) ids.add(id.toString());
                    input.add("targets", ids);
                    if (ids.size() > 0) input.add("selected", ids.get(0));
                    input.addProperty("targetCount", ids.size());
                } else input.addProperty("targetCount", 0);
                if (!input.has("selected")) input.add("selected", com.google.gson.JsonNull.INSTANCE);
            }
            if (reads.highestThreat()) input.addProperty("highestThreat", Objects.toString(highest(), null));
            if (reads.currentTarget()) input.addProperty("currentTarget", Objects.toString(actor.currentTarget(), null));
            input.addProperty("phase", actor.phase());
            input.addProperty("level", actor.level());
            if (reads.player()) input.addProperty("isPlayer", target != null && actor.player(target));
            input.addProperty("healthBefore", before);
            input.addProperty("healthAfter", after);
            input.addProperty("maxHealth", max);
            if (origin != null) {
                val point = new JsonArray();
                point.add(origin.getX());
                point.add(origin.getY());
                point.add(origin.getZ());
                input.add("origin", point);
            }
            return new ScriptCall(node, input, !actor.live());
        }

        private boolean fact(@NonNull Rule rule, @Nullable UUID id) {
            if (id == null || !actor.valid(id)) return false;
            if (rule.getType().equals("origin-visible")) {
                return origin != null && rule.getParams().get("equals").equals(actor.seesOrigin(id, origin));
            }
            if (rule.getType().equals("distance-to") || rule.getType().equals("cuboid")) {
                val target = actor.position(id);
                if (target == null) return false;
                if (rule.getType().equals("distance-to")) {
                    val at = point(rule.getSelector());
                    return at != null && compare(rule, Math.sqrt(at.distanceSquared(target)));
                }
                boolean relative = Boolean.TRUE.equals(rule.getParams().get("relative"));
                val from = relative ? actor.position(actor.caster()) : null;
                if (relative && (from == null || !from.getWorld().equals(target.getWorld()))) return false;
                return TargetGeometry.inside(rule, target, from) == Boolean.TRUE.equals(rule.getParams().get("equals"));
            }
            if (rule.getType().equals("metric") || rule.getType().equals("aura-stacks")
                    || rule.getType().equals("skill-state") || rule.getType().equals("enchantment-level")) {
                return compare(rule, actor.metric(rule, id));
            }
            return actor.filter(rule, id);
        }

        private boolean variableSet(@NonNull Rule rule) {
            val id = rule.text("variable");
            boolean expected = Boolean.TRUE.equals(rule.getParams().get("equals"));
            if (id.equals("neigemobs:phase")) return expected;
            val values = variables(rule);
            return values != null && (values.get(id) != null) == expected;
        }

        private boolean variableValue(@NonNull Rule rule) {
            if (MobVariables.PHASE.equals(rule.text("variable"))) {
                return rule.getParams().get("value") instanceof Number && compare(rule, actor.phase());
            }
            val values = variables(rule);
            if (values == null) return false;
            val actual = valueOrDefault(values, rule.text("variable"));
            val expected = rule.getParams().get("value");
            boolean equal = actual instanceof Number left && expected instanceof Number right
                    ? left.doubleValue() == right.doubleValue() : Objects.equals(actual, expected);
            return "eq".equals(rule.text("comparison")) == equal;
        }

        private boolean matches(@NonNull List<Rule> conditions) {
            return matches(conditions, true);
        }

        private boolean matches(@NonNull List<Rule> conditions, boolean all) {
            for (val source : conditions) {
                val condition = resolve(source, null);
                boolean pass = switch (condition.getType()) {
                    case "all" -> matches(condition.getConditions(), true);
                    case "any" -> matches(condition.getConditions(), false);
                    case "none" -> !matches(condition.getConditions(), false);
                    case "chance" -> java.util.concurrent.ThreadLocalRandom.current().nextDouble() < condition.number("probability");
                    case "origin-location" -> origin != null && TargetGeometry.originMatches(condition, origin);
                    case "distance-to", "cuboid", "bounding-box-overlap", "origin-visible" -> fact(condition, subject(condition, null));
                    case "target-count" -> compare(condition, select(condition).size());
                    case "variable-set" -> variableSet(condition);
                    case "compare-inputs" -> compareInputs(condition, null);
                    case "state", "metric", "match", "last-signal", "faction", "same-faction", "aura-stacks", "skill-state",
                            "wearing", "enchantment-level" -> fact(condition, subject(condition, null));
                    case "phase" -> actor.phase() == condition.number("equals");
                    case "child-count" -> compare(condition, actor.children().size());
                    case "in-combat" -> Boolean.valueOf(highest() != null).equals(condition.getParams().get("equals"));
                    case "variable" -> compare(condition);
                    case "variable-value" -> variableValue(condition);
                    case "event-amount" -> compare(condition, change.amount(condition));
                    case "event-cancelled" -> change.isCancelled() == Boolean.TRUE.equals(condition.getParams().get("equals"));
                    case "damage-tag" -> change.hasTag(condition.text("tag")) == Boolean.TRUE.equals(condition.getParams().get("equals"));
                    case "skill-exists" -> definitions.getSkills().containsKey(condition.text("skill")) == Boolean.TRUE.equals(condition.getParams().get("equals"));
                    case "damage-cause" -> condition.text("cause").equals(change.getCause());
                    case "js", "extension" -> script(condition, null).test();
                    case "health-crossing" -> {
                        double limit = max * condition.number("percent") / 100;
                        yield condition.text("comparison").equals("le") ? before > limit && after <= limit
                                : before >= limit && after < limit;
                    }
                    default -> throw unsupported(condition);
                };
                record(condition, pass);
                if (pass != all) return pass;
            }
            return all;
        }

        private void apply(@NonNull Rule rule, int depth) {
            apply(rule, depth, false, null);
        }

        private void apply(@NonNull Rule binding, int depth, boolean matched, @Nullable ActionContext choice) {
            apply(binding, depth, matched, choice, null);
        }

        private boolean named(@NonNull String id, int depth) {
            return apply(definitions.getSkills().get(id), depth, false, null, id);
        }

        private boolean apply(@NonNull Rule binding, int depth, boolean matched, @Nullable ActionContext choice,
                              @Nullable String skillId) {
            if (cancelled) return false;
            if (--remaining < 0 || depth > 128) throw new IllegalStateException("SKILL_LIMIT " + binding.getSource());
            if (!matched && !matches(binding.getConditions())) return false;
            val mob = skillId == null ? null : actor.instance();
            if (mob != null && NeigeMobSkillCastEvent.hasListeners()) {
                if (!new NeigeMobSkillCastEvent(mob, skillId, event, attacker).call()) return false;
                if (!event.equals("dying") && !event.equals("death") && !mob.isReady()) return false;
            }
            if (binding.getParams().containsKey("cooldown-ticks") && !actor.activate(binding)) return false;
            val rule = choice == null ? resolve(binding, null) : DynamicValue.resolve(binding, choice);
            if (rule.getType().equals("charges") && !actor.consume(rule)) return false;
            execute(rule, depth);
            if (mob != null && NeigeMobSkillCastEndEvent.hasListeners()) {
                new NeigeMobSkillCastEndEvent(mob, skillId, event, attacker).call();
            }
            return true;
        }

        private void execute(@NonNull Rule rule, int depth) {
            switch (rule.getType()) {
                case "js", "extension" -> {
                    val commands = script(rule, null).commands(definitions, origin, actor::effectType);
                    for (val command : commands) {
                        if (cancelled) break;
                        if (command.skillId() != null) named(command.skillId(), depth + 1);
                        else if (command.target() == null) apply(command.rule(), depth + 1);
                        else affect(command.rule(), List.of(command.target()));
                    }
                }
                case "cancel" -> cancelled = true;
                case "particle", "sound" -> actor.effect(definitions, rule, selected);
                case "cancel-event", "modify-amount", "tag-damage", "health-floor", "revive" -> {
                    change.apply(rule, max);
                    if (rule.getType().equals("cancel-event") && !Boolean.FALSE.equals(rule.getParams().get("stop"))) cancelled = true;
                }
                case "wait-until" -> {
                    if (matches(rule.section("until"))) {
                        for (val child : rule.getActions()) apply(child, depth + 1);
                    } else actor.await(definitions, rule, waiting(definitions, rule, attacker, before, after, max, origin, event, signal, selected));
                }
                case "charges", "sequence" -> {
                    for (val child : rule.getActions()) apply(child, depth + 1);
                }
                case "with-targets" -> withTargets(rule, depth);
                case "first-match", "choose" -> branch(rule, depth);
                case "cast" -> named(rule.text("skill"), depth + 1);
                case "warn", "animate", "set-name" -> {
                    val text = rule.getType().equals("animate") ? rule.text("clip") : message(rule);
                    record(rule, text);
                    if (actor.live()) actor.present(rule, text);
                }
                case "bar-create" -> {
                    actor.barCreate(rule);
                    record(rule, true);
                }
                case "bar-set" -> {
                    actor.barSet(rule);
                    record(rule, true);
                }
                case "bar-remove" -> {
                    actor.barRemove(rule);
                    record(rule, true);
                }
                case "activate-spawner", "set-spawner-active" -> record(rule, actor.controlSpawner(definitions, rule));
                case "set-phase" -> {
                    int phase = (int) rule.number("phase");
                    actor.setPhase(phase);
                    record(rule, phase);
                }
                case "set-level" -> {
                    actor.setLevel(rule.text("mode"), rule.number("value"));
                    record(rule, actor.level());
                }
                case "add-variable", "set-variable", "remove-variable" -> {
                    val values = variables(rule);
                    if (values == null) {
                        record(rule, "no-owner");
                        return;
                    }
                    val name = rule.text("variable");
                    switch (rule.getType()) {
                        case "add-variable" -> values.add(name, rule.number("value"));
                        case "set-variable" -> values.set(name, rule.number("value"));
                        default -> values.remove(name);
                    }
                    if (trace != null) record(rule, values.get(name));
                }
                case "set-value" -> {
                    val values = variables(rule);
                    if (values == null) {
                        record(rule, "no-owner");
                        return;
                    }
                    val name = rule.text("variable");
                    val value = rule.getParams().get("value");
                    if (values instanceof Variables typed) typed.setValue(name, value);
                    else if (value instanceof Number number) values.set(name, number.doubleValue());
                    else throw new IllegalArgumentException("WRONG_VARIABLE_TYPE " + name);
                    if (trace != null) record(rule, values.get(name));
                }
                case "disengage", "clear-threat", "clear-target", "clear-path" -> {
                    if (rule.getType().equals("disengage") || rule.getType().equals("clear-threat")) clearThreat();
                    if (rule.getType().equals("disengage") || rule.getType().equals("clear-threat")) unreachableTicks = 0;
                    if (rule.getType().equals("clear-path")) actor.clearPath();
                    else if (!rule.getType().equals("clear-threat")) actor.target(null);
                    record(rule, true);
                }
                case "delay", "aura" -> {
                    val pulse = delayed(definitions, rule.getActions(), attacker, before, after, max, origin, event, signal, selected);
                    val end = rule.section("on-end");
                    if (end.isEmpty()) actor.schedule(definitions, rule, pulse);
                    else actor.schedule(definitions, rule, pulse,
                            delayed(definitions, end, attacker, before, after, max, origin, event, signal, selected));
                    for (val child : rule.section("on-start")) apply(child, depth + 1);
                }
                case "dispel" -> {
                    if (rule.getSelector() != null) affect(rule, select(rule));
                    else if (rule.getParams().containsKey("id") && !rule.getParams().containsKey("limit")) actor.dispel(rule.text("id"));
                    else affect(rule, List.of(actor.caster()));
                }
                case "mount", "summon-passenger" -> {
                    val point = actor.position(actor.caster());
                    if (point != null) actor.summon(definitions, rule, point, summonOwner(rule));
                }
                case "teleport", "set-raider-patrol" -> {
                    val point = point(rule.getSelector());
                    record(rule.getSelector(), point);
                    if (point == null) return;
                    if (rule.getType().equals("teleport")) actor.teleport(point);
                    else {
                        val id = subject(rule, null);
                        if (id != null && actor.valid(id)) actor.patrol(id, point);
                    }
                }
                case "move-to", "summon" -> {
                    if (rule.getSelector().getType().equals("formation") || rule.getSelector().getType().equals("chunk-positions")) {
                        formation(rule);
                        return;
                    }
                    val point = point(rule.getSelector());
                    record(rule.getSelector(), point);
                    if (point == null) return;
                    if (rule.getType().equals("summon")) actor.summon(definitions, rule, point, summonOwner(rule));
                    else actor.move(point, rule.number("speed"), rule.text("navigator"));
                }
                case "dismount" -> {
                    actor.dismount();
                    record(rule, true);
                }
                case "eject-passengers" -> {
                    actor.ejectPassengers();
                    record(rule, true);
                }
                case "remount" -> {
                    actor.remount();
                    record(rule, true);
                }
                case "remove-owner" -> {
                    actor.removeOwner();
                    record(rule, true);
                }
                case "equip" -> {
                    actor.equip(rule);
                    record(rule, true);
                }
                case "suicide" -> {
                    actor.suicide();
                    record(rule, true);
                }
                case "signal", "remove", "swap", "stun", "taunt", "damage", "threat", "set-target", "set-faction", "heal", "velocity", "speed", "set-pathfinding-malus", "attribute", "attribute-modifier", "projectile",
                        "set-health", "absorption", "impulse", "rotate", "swing", "tag", "flag", "set-gliding", "set-flying", "set-pose", "set-mob-color", "toggle-sitting", "entity-ticks",
                        "goat-ram", "set-tongue-target", "stop-using-item",
                        "potion", "clear-potions", "set-cooldown", "add-charges", "mount-target", "mount-me",
                        "set-parent", "set-owner", "set-leash-holder", "set-stance", "copy-equipment" -> affect(rule, select(rule));
                default -> throw unsupported(rule);
            }
        }

        private @Nullable UUID firstSelected() {
            for (val id : selected) if (actor.valid(id)) return id;
            return null;
        }

        private void withTargets(@NonNull Rule rule, int depth) {
            val ids = select(rule);
            if (ids.isEmpty()) return;
            val outer = selected;
            try {
                if (rule.text("mode").equals("each")) {
                    for (val id : ids) {
                        if (cancelled) break;
                        if (!actor.valid(id)) continue;
                        selected = List.of(id);
                        for (val child : rule.getActions()) apply(child, depth + 1);
                    }
                } else {
                    selected = List.copyOf(ids);
                    for (val child : rule.getActions()) apply(child, depth + 1);
                }
            } finally {
                selected = outer;
            }
        }

        private void branch(@NonNull Rule rule, int depth) {
            boolean first = rule.getType().equals("first-match");
            double total = 0;
            int choice = -1;
            ActionContext chosen = null;
            for (int i = 0; i < rule.getActions().size(); i++) {
                val child = rule.getActions().get(i);
                if (!matches(child.getConditions())) continue;
                if (first) {
                    choice = i;
                    break;
                }
                val field = child.getParams().get("weight");
                ActionContext evaluated = null;
                double weight;
                if (field instanceof DynamicValue value) {
                    evaluated = context(child, null);
                    weight = value.number(evaluated);
                } else weight = ((Number) field).doubleValue();
                if (weight == 0) continue;
                total += weight;
                if (choice == -1 || java.util.concurrent.ThreadLocalRandom.current().nextDouble(total) < weight) {
                    choice = i;
                    // 选中后复用权重已读取的输入，避免随机数或脚本再执行一次。
                    chosen = child.inputs().isEmpty() ? null : evaluated;
                }
            }
            record(rule, choice);
            if (choice >= 0) apply(rule.getActions().get(choice), depth + 1, true, chosen);
        }

        private @Nullable UUID summonOwner(@NonNull Rule rule) {
            return switch (rule.text("owner")) {
                case "caster" -> actor.caster();
                case "inherit" -> actor.owner();
                case "trigger" -> attacker;
                default -> null;
            };
        }

        private void formation(@NonNull Rule rule) {
            val selector = resolve(rule.getSelector(), null);
            val from = center(selector);
            if (from == null) return;
            boolean chunks = selector.getType().equals("chunk-positions");
            val center = chunks ? from : from.offset(0, selector.number("y"), 0);
            val axis = chunks ? null : direction(selector, from);
            val owner = summonOwner(rule);
            int radius = chunks ? (int) selector.number("chunk-radius") : 0;
            int count = chunks ? (2 * radius + 1) * (2 * radius + 1) : (int) selector.number("points");
            for (int i = 0; i < count; i++) {
                if (--remaining < 0) throw new IllegalStateException("SKILL_LIMIT " + rule.getSource());
                val at = chunks ? TargetGeometry.chunkPoint(center, radius, i) : TargetGeometry.point(selector, center, axis, i);
                if (at == null) return;
                record(selector, at);
                actor.summon(definitions, rule, at, owner);
            }
        }

        private @Nullable CombatPoint direction(@NonNull Rule rule, @NonNull CombatPoint from) {
            val shape = rule.text("shape");
            if (!shape.equals("line") && !shape.equals("cone") && !shape.equals("arc")) return null;
            val direction = rule.text("direction");
            if (direction.equals("facing")) return actor.facing();
            val id = direction.equals("trigger") ? attacker : direction.equals("selected") ? firstSelected() : actor.currentTarget();
            return id == null || !actor.valid(id) ? null : TargetGeometry.direction(from, actor.position(id));
        }

        private @Nullable CombatPoint center(@NonNull Rule rule) {
            if (rule.text("center").equals("world-spawn")) return actor.spawnPoint(true);
            if (rule.text("center").equals("caster-spawn")) return actor.spawnPoint(false);
            if (rule.text("center").equals("origin")) {
                if (origin == null) throw unsupported(rule);
                return origin;
            }
            val id = switch (rule.text("center")) {
                case "caster" -> actor.caster();
                case "trigger" -> attacker;
                case "owner" -> actor.owner();
                case "parent" -> actor.parent();
                case "current-target" -> actor.currentTarget();
                case "selected" -> firstSelected();
                default -> throw unsupported(rule);
            };
            if (id == null || !actor.valid(id)) return null;
            if (rule.getType().equals("position")) {
                boolean eyes = rule.text("anchor").equals("eyes");
                int ticks = (int) rule.number("predict-ticks");
                if (eyes || ticks > 0) return actor.predict(id, eyes, ticks);
            }
            return actor.position(id);
        }

        private @Nullable CombatPoint point(@NonNull Rule source) {
            val selector = resolve(source, null);
            if (selector.getType().equals("location")) {
                if (selector.getParams().get("world") instanceof String world && !actor.inWorld(world)) return null;
                val caster = actor.position(actor.caster());
                return caster == null ? null : new CombatPoint(caster.getWorld(), selector.number("x"), selector.number("y"), selector.number("z"));
            }
            if (selector.getType().equals("spawner")) return actor.spawner(definitions, selector.text("spawner"));
            if (selector.getType().equals("js") || selector.getType().equals("extension")) {
                if (origin == null) throw unsupported(selector);
                return script(selector, null).point(origin);
            }
            val from = center(selector);
            if (from == null) return null;
            val base = selector.text("anchor").equals("floor") ? actor.floor(from) : from;
            if (base == null) return null;
            double forward = selector.number("forward");
            val at = base.offset(selector.number("x"), selector.number("y"), selector.number("z"));
            if (forward == 0) return at;
            val facing = actor.facing();
            return at.offset(forward * facing.getX(), forward * facing.getY(), forward * facing.getZ());
        }

        private boolean matches(@NonNull Rule rule, @NonNull UUID id) {
            if (!actor.valid(id)) return false;
            for (val source : rule.getFilters()) {
                val filter = resolve(source, id);
                boolean pass = switch (filter.getType()) {
                    case "alive" -> true;
                    case "exclude-self" -> !id.equals(actor.caster());
                    case "exclude-trigger" -> !id.equals(attacker);
                    case "player" -> actor.player(id);
                    case "distance-to", "cuboid", "bounding-box-overlap", "origin-visible" -> fact(filter, id);
                    case "compare-inputs" -> compareInputs(filter, id);
                    case "visible", "managed", "entity-type", "mob-type", "tag" -> actor.filter(filter, id);
                    case "state", "metric", "match", "last-signal", "faction", "same-faction", "aura-stacks", "skill-state",
                            "wearing", "enchantment-level" -> fact(filter, id);
                    case "js", "extension" -> script(filter, id).test();
                    default -> throw unsupported(filter);
                };
                record(filter, pass);
                if (!pass) return false;
            }
            return true;
        }

        private @NonNull List<UUID> select(@NonNull Rule rule) {
            val targets = candidates(rule);
            val mob = actor.instance();
            if (mob == null || targets.isEmpty() || rule.getType().equals("target-count")
                    || !NeigeMobSkillTargetEvent.hasListeners()) return targets;
            val hook = new NeigeMobSkillTargetEvent(mob, rule.getType(), rule.getSelector().getType(), List.copyOf(targets));
            hook.call();
            return hook.selected();
        }

        private @NonNull List<UUID> candidates(@NonNull Rule rule) {
            val selector = resolve(rule.getSelector(), null);
            if (selector.getType().equals("nearby")) return nearby(rule, selector);
            if (selector.getType().equals("threat-table")) {
                val scores = threat.snapshot();
                val ids = new ArrayList<UUID>();
                for (val id : scores.keySet()) if (!id.equals(actor.caster()) && actor.hostile(id) && matches(rule, id)) ids.add(id);
                val order = selector.text("order");
                if (order.equals("random")) java.util.Collections.shuffle(ids, java.util.concurrent.ThreadLocalRandom.current());
                else {
                    val comparator = Comparator.<UUID>comparingDouble(scores::get);
                    ids.sort(order.equals("lowest") ? comparator : comparator.reversed());
                }
                int limit = (int) selector.number("limit");
                if (ids.size() > limit) ids.subList(limit, ids.size()).clear();
                record(selector, ids);
                return ids;
            }
            val ids = switch (selector.getType()) {
                case "children" -> actor.children();
                case "selected" -> selected;
                // 实体选择器的返回值也允许使用字面 UUID，仍按完整上下文校验。
                case "js", "extension" -> script(selector, null, ContextReads.ALL).targets();
                case "vehicle", "passengers", "siblings", "target-of-target" -> actor.related(selector.getType());
                default -> null;
            };
            if (ids != null) {
                record(selector, ids);
                return ids.stream().filter(id -> matches(rule, id)).toList();
            }
            val id = switch (selector.getType()) {
                case "highest-threat" -> highest();
                case "by-uuid" -> (UUID) selector.getParams().get("id");
                case "parent" -> actor.parent();
                case "owner" -> actor.owner();
                case "trigger" -> attacker;
                case "caster" -> actor.caster();
                case "current-target" -> actor.currentTarget();
                default -> throw unsupported(selector);
            };
            record(selector, id);
            return id != null && matches(rule, id) ? List.of(id) : List.of();
        }

        private @NonNull List<UUID> nearby(@NonNull Rule action, @NonNull Rule selector) {
            val from = center(selector);
            if (from == null) return List.of();
            record Candidate(@NonNull UUID id, double distance) {}
            double radius = selector.number("radius");
            val shape = selector.text("shape");
            val axis = direction(selector, from);
            double threshold = switch (shape) {
                case "ring" -> Math.pow(selector.number("inner-radius"), 2);
                case "line" -> Math.pow(selector.number("half-width"), 2);
                case "cone" -> Math.cos(Math.toRadians(selector.number("angle") / 2));
                default -> 0;
            };
            int limit = (int) selector.number("limit");
            val byDistance = Comparator.comparingDouble(Candidate::distance);
            val order = (selector.text("order").equals("nearest") ? byDistance : byDistance.reversed())
                    .thenComparing(Candidate::id);
            val best = new PriorityQueue<Candidate>(limit, order.reversed());
            val seen = new HashSet<UUID>();
            for (val id : actor.nearby(from, radius)) {
                if (!seen.add(id) || !actor.valid(id)) continue;
                val location = actor.position(id);
                if (location == null) continue;
                double distance = from.distanceSquared(location);
                if (distance > radius * radius || !TargetGeometry.contains(shape, from, location, axis, distance, threshold)
                        || !matches(action, id)) continue;
                val candidate = new Candidate(id, distance);
                if (best.size() == limit && order.compare(candidate, best.element()) >= 0) continue;
                if (best.size() == limit) best.remove();
                best.add(candidate);
            }
            val result = new ArrayList<UUID>(best.size());
            while (!best.isEmpty()) result.add(best.remove().id());
            java.util.Collections.reverse(result);
            record(selector, result);
            return result;
        }

        private void affect(@NonNull Rule rule, @NonNull List<UUID> targets) {
            if (targets.isEmpty()) return;
            double damage = 0;
            String stance = null;
            if ("damage".equals(rule.getType())) {
                damage = actor.damageAmount(rule);
                if (damage <= 0) return;
                if ("split".equals(rule.text("distribution"))) damage /= targets.size();
            }
            for (val id : targets) {
                if (!actor.valid(id)) continue;
                if (--remaining < 0) throw new IllegalStateException("SKILL_LIMIT " + rule.getSource());
                switch (rule.getType()) {
                    case "signal" -> actor.signal(definitions, id, rule.text("name"));
                    case "set-stance" -> {
                        if (stance == null) stance = message(rule);
                        actor.setStance(id, stance);
                        record(rule, id);
                    }
                    case "copy-equipment", "goat-ram", "set-tongue-target" -> {
                        if (id.equals(actor.caster())) continue;
                        if (rule.getType().equals("copy-equipment") && actor.player(id)) continue;
                        actor.affect(id, rule);
                        record(rule, id);
                        return;
                    }
                    case "remove" -> {
                        actor.remove(id);
                        record(rule, id);
                    }
                    case "swap" -> {
                        if (id.equals(actor.caster())) continue;
                        actor.swap(id);
                        record(rule, id);
                        return;
                    }
                    case "stun" -> {
                        actor.stun(definitions, id, rule);
                        record(rule, id);
                    }
                    case "taunt" -> {
                        actor.taunt(id);
                        record(rule, id);
                    }
                    case "projectile" -> actor.shoot(definitions, rule, id);
                    case "damage" -> {
                        val unit = rule.getParams().getOrDefault("unit", "points");
                        double amount = "points".equals(unit) ? damage :
                                Math.min(Float.MAX_VALUE, damage * actor.health(id, "max-health-percent".equals(unit)) / 100);
                        if (amount > 0) actor.damage(id, amount);
                        record(rule, amount);
                    }
                    case "set-target" -> {
                        if (id.equals(actor.caster()) || !actor.hostile(id)) continue;
                        actor.target(id);
                        record(rule, id);
                        return;
                    }
                    case "set-parent" -> {
                        actor.setParent(id);
                        record(rule, id);
                    }
                    case "set-owner" -> {
                        actor.setOwner(id);
                        record(rule, id);
                    }
                    case "set-leash-holder" -> {
                        actor.setLeashHolder(id, Boolean.TRUE.equals(rule.getParams().get("remove")));
                        record(rule, id);
                    }
                    case "threat" -> {
                        if (id.equals(actor.caster())) continue;
                        val value = rule.number("value");
                        if (!"remove".equals(rule.text("mode")) && !"reset".equals(rule.text("mode")) && !actor.hostile(id)) continue;
                        record(rule, changeThreat(id, rule.text("mode"), value));
                    }
                    default -> {
                        actor.affect(id, rule);
                        record(rule, id);
                        if (rule.getType().equals("impulse") && rule.text("apply-to").equals("caster")) return;
                    }
                }
            }
        }

        private @NonNull UnsupportedOperationException unsupported(@NonNull Rule rule) {
            return new UnsupportedOperationException("UNVERIFIED_NODE " + rule.getType() + " " + rule.getSource());
        }

        private void record(@NonNull Rule rule, @Nullable Object value) {
            if (trace == null) return;
            val row = new JsonObject();
            row.addProperty("source", rule.getSource());
            row.addProperty("node", rule.getType());
            row.addProperty("result", String.valueOf(value));
            trace.add(row);
        }
    }
}
