package pers.neige.mobs.definition;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.Tag;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.definition.DefinitionSet.Rule;
import pers.neige.mobs.definition.YamlSource.At;
import pers.neige.mobs.entity.MobVariables;
import pers.neige.neigeitems.action.ActionContext;
import pers.neige.neigeitems.action.evaluator.Evaluator;
import pers.neige.neigeitems.libs.nashorn.api.tree.Diagnostic;
import pers.neige.neigeitems.libs.nashorn.api.tree.Parser;

/** 只缓存 NI 编译结果。一次求值使用独立的上下文，绝不把玩家或变量写回定义。 */
@RequiredArgsConstructor
public final class DynamicValue {
    private static final @NonNull Set<String> TYPES = Set.of("condition", "condition-weight", "contains",
            "double-tree", "int-tree", "key", "weight");
    @Getter private final @NonNull String kind;
    private final @NonNull String source;
    private final @Nullable Evaluator<?> evaluator;

    static boolean expression(@NonNull At at) {
        if (!(at.node instanceof ScalarNode scalar)) return true;
        if (!scalar.getTag().equals(Tag.STR)) return false;
        val text = scalar.getValue();
        return text.regionMatches(true, 0, "js: ", 0, 4) || text.regionMatches(true, 0, "raw: ", 0, 5)
                || text.contains("<") && text.contains(">");
    }

    static @Nullable DynamicValue compile(@NonNull At at, @NonNull String kind, @NonNull List<String> trusted) {
        Object input = at.evaluatorInput();
        if (input == null) return null;
        if (input instanceof Map<?, ?> map) {
            val type = map.get("type");
            if (map.size() == 1 && map.get("js") instanceof String script) input = "js: " + script;
            else if (map.size() == 1 && map.get("raw") != null) input = "raw: " + map.get("raw");
            else if (type == null ? !map.containsKey("condition")
                    : !(type instanceof String name) || !TYPES.contains(name.toLowerCase(Locale.ROOT))) {
                at.error("INVALID_EVALUATOR", "未知的 NeigeItems Evaluator 类型");
                return null;
            }
        }
        if (input instanceof List<?> list && list.isEmpty()) {
            at.error("INVALID_EVALUATOR", "候选值不能为空");
            return null;
        }
        trusted.add(at.source());
        val plugin = NeigeMobsPlugin.getInstance();
        // 独立检查变量赋值片段时没有声明类型，仍须检查表达式语法并报告权限。
        val manager = plugin == null || kind.equals("scalar") ? null : plugin.getEvaluatorManager();
        try {
            if (input instanceof String s && s.regionMatches(true, 0, "js: ", 0, 4)) {
                if (s.substring(4).isBlank()) {
                    at.error("JS_SYNTAX", "求值表达式不能为空");
                    return null;
                }
                if (manager == null) {
                    Parser.create("--language=es6").parse(at.source(), s.substring(4), diagnostic -> {
                        if (diagnostic.getKind() == Diagnostic.Kind.ERROR) at.error("JS_SYNTAX", diagnostic.getMessage());
                    });
                }
            }
            if (manager == null) {
                at.unverified("NeigeItems Evaluator 需在目标服编译和求值");
                return new DynamicValue(kind, at.source(), null);
            }
            val evaluator = switch (kind) {
                case "text", "warning", "title" -> manager.createStringEvaluator(input);
                case "boolean" -> manager.createBooleanEvaluator(input);
                default -> manager.createDoubleEvaluator(input);
            };
            return new DynamicValue(kind, at.source(), evaluator);
        } catch (RuntimeException ex) {
            at.error("INVALID_EVALUATOR", "NeigeItems 编译失败 " + ex.getMessage());
            return null;
        }
    }

    public static @NonNull ActionContext context(@Nullable Player player, @NonNull UUID caster, @Nullable UUID trigger,
                                                 @NonNull String event, double level, int phase,
                                                 @NonNull Map<String, Object> values) {
        values.put("caster", caster.toString());
        if (trigger != null) values.put("trigger", trigger.toString());
        values.put("event", event);
        values.put("level", level);
        values.put("phase", phase);
        return new ActionContext(player, values, values);
    }

    public @NonNull Object get(@NonNull ActionContext context) {
        if (evaluator == null) throw new UnsupportedOperationException("UNVERIFIED_EVALUATOR " + source);
        val result = evaluator.get(context);
        if (result instanceof Number n && DefinitionCompiler.validNumber(kind, n.doubleValue())) return n.doubleValue();
        if (result instanceof Boolean flag && kind.equals("boolean")) return flag;
        if (result instanceof String text && MobVariables.Value.validText(text) && switch (kind) {
            case "text" -> true;
            case "title" -> !text.isBlank();
            case "warning" -> !text.isBlank() && text.length() <= 256 && text.chars().noneMatch(Character::isISOControl);
            default -> false;
        }) return text;
        throw new IllegalArgumentException("INVALID_EVALUATOR_RESULT " + kind + " " + source);
    }

    public double number(@NonNull ActionContext context) {
        return (double) get(context);
    }

    public static @NonNull Rule resolve(@NonNull Rule rule, @NonNull ActionContext context) {
        val values = new HashMap<>(rule.getParams());
        values.remove("dynamic");
        values.remove("weight");
        values.replaceAll((key, value) -> value instanceof DynamicValue field ? field.get(context) : value);
        if ((values.containsKey("template") || rule.getType().equals("js") || rule.getType().equals("extension"))
                && context.getGlobal().get("inputs") instanceof Map<?, ?> inputs) {
            values.put("resolved-inputs", inputs);
        }
        if (values.get("inner-radius") instanceof Number inner && values.get("radius") instanceof Number outer
                && inner.doubleValue() > outer.doubleValue()) {
            throw new IllegalArgumentException("OUT_OF_RANGE inner-radius " + rule.getSource());
        }
        if (rule.getType().equals("threat") && "divide".equals(values.get("mode")) && (double) values.get("value") == 0) {
            throw new IllegalArgumentException("THREAT_DIVIDE_ZERO " + rule.getSource());
        }
        return new Rule(rule.getType(), Map.copyOf(values), rule.getConditions(), rule.getSelector(),
                rule.getFilters(), rule.getActions(), rule.getSource());
    }
}
