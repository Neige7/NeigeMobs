package pers.neige.mobs.script;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.regex.Pattern;
import lombok.NonNull;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.combat.CombatPoint;
import pers.neige.mobs.definition.DefinitionSet;
import pers.neige.mobs.definition.DefinitionSet.Rule;
import pers.neige.mobs.entity.MobVariables;

/** 每次调用单独持有输入和返回值。只允许引用本次上下文已公开的实体。 */
public final class ScriptCall {
    private static final @NonNull Pattern EFFECT_ID = Pattern.compile("minecraft:[a-z0-9._-]{1,118}");
    public record Command(@NonNull Rule rule, @Nullable UUID target, @Nullable String skillId) {
        public Command(@NonNull Rule rule, @Nullable UUID target) { this(rule, target, null); }
    }

    private final @NonNull String location;
    private final @NonNull JsonObject response;
    private final @NonNull JsonObject input;
    private final @NonNull Set<String> casts;

    public ScriptCall(@NonNull Rule node, @NonNull JsonObject input, boolean preview) {
        this.input = input;
        if (node.getType().equals("extension")) {
            casts = Set.of();
            location = node.getSource();
            response = SkillExtensions.execute(node, input, preview);
        } else {
            val program = (ScriptProgram) node.getParams().get("program");
            casts = program.getCasts().keySet();
            location = program.getLocation();
            response = program.execute(input, preview);
        }
    }

    private @NonNull IllegalArgumentException invalid(@NonNull String expected, @Nullable JsonElement actual) {
        val type = actual == null ? "undefined" : actual.isJsonNull() ? "null" : actual.isJsonArray() ? "array" :
                actual.isJsonObject() ? "object" : actual.getAsJsonPrimitive().isBoolean() ? "boolean" :
                actual.getAsJsonPrimitive().isNumber() ? "number" : "string";
        return new IllegalArgumentException("JS_RESULT " + location + " expected=" + expected + " actual=" + type);
    }

    private @NonNull JsonElement read() {
        if (response.getAsJsonArray("actions").size() != 0) throw new IllegalArgumentException("JS_READ_ONLY " + location);
        val result = response.get("result");
        if (result == null) throw invalid("value", null);
        return result;
    }

    public boolean test() {
        val value = read();
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) throw invalid("boolean", value);
        return value.getAsBoolean();
    }

    private @NonNull UUID entity(@NonNull JsonElement value) {
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
            for (val key : List.of("caster", "trigger", "target", "highestThreat", "currentTarget", "parent", "owner")) {
                if (value.equals(input.get(key))) return UUID.fromString(value.getAsString());
            }
            if (input.has("children") && input.getAsJsonArray("children").contains(value)) return UUID.fromString(value.getAsString());
            if (input.has("targets") && input.getAsJsonArray("targets").contains(value)) return UUID.fromString(value.getAsString());
        }
        throw invalid("context-entity", value);
    }

    public @NonNull List<UUID> targets() {
        val value = read();
        if (!value.isJsonArray() || value.getAsJsonArray().size() > 128) throw invalid("entity-array[0..128]", value);
        val ids = new LinkedHashSet<UUID>();
        for (val entry : value.getAsJsonArray()) {
            if (!entry.isJsonNull()) ids.add(entity(entry));
        }
        return List.copyOf(ids);
    }

    private double number(@NonNull JsonElement value) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()
                || !Double.isFinite(value.getAsDouble())) throw invalid("finite-number", value);
        return value.getAsDouble();
    }

    private @NonNull Object scalar(@NonNull JsonElement value) {
        if (!value.isJsonPrimitive()) throw invalid("scalar", value);
        val primitive = value.getAsJsonPrimitive();
        if (primitive.isBoolean()) return primitive.getAsBoolean();
        if (primitive.isNumber()) return number(value);
        val text = value.getAsString();
        if (primitive.isString() && MobVariables.Value.validText(text)) return text;
        throw invalid("scalar", value);
    }

    public @NonNull CombatPoint point(@NonNull CombatPoint origin) {
        return point(origin, read());
    }

    private @NonNull CombatPoint point(@NonNull CombatPoint origin, @NonNull JsonElement value) {
        if (!value.isJsonArray() || value.getAsJsonArray().size() != 3) throw invalid("position[x,y,z]", value);
        val coords = value.getAsJsonArray();
        val point = new CombatPoint(origin.getWorld(), number(coords.get(0)), number(coords.get(1)), number(coords.get(2)));
        if (Math.abs(point.getX() - origin.getX()) > 32 || Math.abs(point.getY() - origin.getY()) > 32
                || Math.abs(point.getZ() - origin.getZ()) > 32) throw invalid("offset[-32,32]", value);
        return point;
    }

    public @NonNull List<Command> commands(@NonNull DefinitionSet definitions) {
        return commands(definitions, null, (kind, key) -> null);
    }

    private double option(@NonNull JsonArray args, int index, @NonNull String name, double fallback, double min, double max) {
        if (index >= args.size()) return fallback;
        double n = number(args.get(index));
        if (n < min || n > max) throw invalid(name + "[" + min + "," + max + "]", args.get(index));
        return n;
    }

    public @NonNull List<Command> commands(@NonNull DefinitionSet definitions, @Nullable CombatPoint origin,
                                           @NonNull BiFunction<String, String, Object> effectType) {
        if (!"undefined".equals(response.get("type").getAsString())) throw invalid("void", response.get("result"));
        val commands = new ArrayList<Command>();
        val actions = response.getAsJsonArray("actions");
        if (actions.size() > 64) throw invalid("actions[0..64]", actions);
        for (val entry : actions) {
            if (!entry.isJsonArray() || entry.getAsJsonArray().size() != 3) throw invalid("command", entry);
            val parts = entry.getAsJsonArray();
            val name = parts.get(0).getAsString();
            val target = parts.get(1);
            val value = parts.get(2);
            UUID id = null;
            Map<String, Object> params;
            switch (name) {
                case "cancel" -> params = Map.of();
                case "cast" -> {
                    if (!target.isJsonNull() || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                            || !casts.contains(value.getAsString())) throw invalid("declared-skill", value);
                    val skill = definitions.getSkills().get(value.getAsString());
                    if (skill == null) throw invalid("known-skill", value);
                    // 直接把本代的已编译节点交还当前 Cast，不另建施法上下文或重置预算。
                    commands.add(new Command(skill, null, value.getAsString()));
                    continue;
                }
                case "particle", "sound" -> {
                    boolean particle = name.equals("particle");
                    if (!target.isJsonPrimitive() || !target.getAsJsonPrimitive().isString()) throw invalid(name + "-id", target);
                    val key = target.getAsString();
                    if (!EFFECT_ID.matcher(key).matches()
                            || !particle && key.startsWith("minecraft:music")) throw invalid(name + "-id", target);
                    if (origin == null || !value.isJsonArray()) throw invalid(name + "-point", value);
                    val args = value.getAsJsonArray();
                    if (args.size() < 1 || args.size() > (particle ? 5 : 3)) throw invalid(name + "-arguments", args);
                    val at = point(origin, args.get(0));
                    val options = new java.util.HashMap<String, Object>();
                    options.put("point", at);
                    if (particle) {
                        double count = option(args, 1, "count", 1, 1, 128);
                        if (count != Math.rint(count)) throw invalid("integer-count", args.get(1));
                        options.put("count", count);
                        options.put("horizontal", option(args, 2, "horizontal", 0, 0, 32));
                        options.put("vertical", option(args, 3, "vertical", 0, 0, 32));
                        options.put("speed", option(args, 4, "speed", 0, 0, 4));
                    } else {
                        options.put("volume", option(args, 1, "volume", 1, 0, 4));
                        options.put("pitch", option(args, 2, "pitch", 1, .5, 2));
                    }
                    val type = effectType.apply(name, key);
                    if (type == null) throw invalid("supported-" + name + " " + key, target);
                    options.put("effect", type);
                    params = Map.copyOf(options);
                }
                case "signal" -> {
                    if (target.isJsonNull()) continue;
                    id = entity(target);
                    if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) throw invalid("signal", value);
                    val text = value.getAsString();
                    if (text.isBlank() || text.length() > 128 || text.chars().anyMatch(Character::isISOControl)) {
                        throw invalid("signal", value);
                    }
                    params = Map.of("name", text);
                }
                case "set-phase" -> {
                    double phase = number(value);
                    if (phase < 1 || phase > Integer.MAX_VALUE || Math.rint(phase) != phase) throw invalid("phase", value);
                    params = Map.of("phase", phase);
                }
                case "set-level" -> {
                    double level = number(value);
                    if (level <= 0 || level > Float.MAX_VALUE) throw invalid("positive-level", value);
                    params = Map.of("mode", "set", "value", level);
                }
                case "add-variable", "set-variable", "remove-variable" -> {
                    if (!target.isJsonPrimitive() || !target.getAsJsonPrimitive().isString()) throw invalid("variable-id", target);
                    val variable = target.getAsString();
                    val rule = definitions.getVariables().get(variable);
                    if (rule == null || rule.text("scope").equals("spawner")) throw invalid("declared-non-spawner", target);
                    if (!name.equals("remove-variable") && !rule.getType().equals("number")) throw invalid("variable-number", target);
                    params = name.equals("remove-variable") ? Map.of("variable", variable)
                            : Map.of("variable", variable, "value", number(value));
                }
                case "set-value" -> {
                    if (!target.isJsonPrimitive() || !target.getAsJsonPrimitive().isString()) throw invalid("variable-id", target);
                    val variable = target.getAsString();
                    val rule = definitions.getVariables().get(variable);
                    if (rule == null || rule.text("scope").equals("spawner")) throw invalid("declared-non-spawner", target);
                    val scalar = scalar(value);
                    val type = rule.getType();
                    if (type.equals("number") && !(scalar instanceof Number)
                            || type.equals("text") && !(scalar instanceof String)
                            || type.equals("boolean") && !(scalar instanceof Boolean)) {
                        throw invalid("variable-" + type, value);
                    }
                    params = Map.of("variable", variable, "value", scalar);
                }
                case "damage", "heal", "threat", "set-target" -> {
                    if (target.isJsonNull()) continue;
                    id = entity(target);
                    if (name.equals("set-target")) params = Map.of();
                    else if (name.equals("threat")) params = Map.of("mode", "add", "value", number(value));
                    else {
                        double amount = number(value);
                        if (amount < Float.MIN_VALUE || amount > Float.MAX_VALUE) throw invalid("positive", value);
                        params = Map.of("amount", amount, "distribution", "each");
                    }
                }
                default -> throw invalid("known-action", parts.get(0));
            }
            commands.add(new Command(new Rule(name, params, List.of(), null, List.of(), List.of(), location), id));
        }
        return commands;
    }
}
