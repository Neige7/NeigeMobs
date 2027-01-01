package pers.neige.mobs.definition;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import lombok.NonNull;
import lombok.Value;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.Tag;
import pers.neige.mobs.definition.DefinitionSet.Rule;
import pers.neige.mobs.definition.YamlSource.At;
import pers.neige.mobs.entity.MobTypes;
import pers.neige.mobs.entity.MobVariables;
import pers.neige.neigeitems.libs.nashorn.api.tree.Diagnostic;
import pers.neige.neigeitems.libs.nashorn.api.tree.Parser;
import pers.neige.mobs.script.ScriptProgram;
import pers.neige.mobs.script.SkillExtensions;

/** 单次编译持有所有诊断。先登记名字，再校验内容，不运行配置中的脚本。 */
public final class DefinitionCompiler {
    static final @NonNull List<String> OPTIONS = List.of("gravity", "silent", "glowing", "collidable",
            "can-pick-up-items", "invulnerable", "persistent", "remove-when-far-away", "ai-enabled", "aware",
            "can-float", "can-open-doors", "can-pass-doors");
    static final @NonNull List<String> TERRAIN = List.of("water", "water-border", "lava", "fire", "near-fire",
            "danger", "near-danger", "rail", "fence", "leaves", "powder-snow", "sticky-honey");
    public static final @NonNull Map<String, String> DIRS = Map.of(
            "mobs", "mob", "skills", "action", "variables", "variable", "spawners", "spawner", "drop-tables", "drop-table");
    private static final @NonNull Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private final @NonNull JsonArray issues = new JsonArray();
    private final @NonNull Map<String, Map<String, At>> names = new TreeMap<>();
    private final @NonNull Map<String, List<SkillCall>> calls = new LinkedHashMap<>();
    static final @NonNull List<String> EVENTS = List.of("hurt", "spawn", "load", "timer", "signal", "death", "child-death",
            "before-attack", "before-damage", "before-heal", "dying", "spawn-or-load", "attack", "combat",
            "enter-combat", "drop-combat", "kill", "kill-player", "healed", "target-change", "targeted",
            "interact", "shoot", "skill-hit", "projectile-throw", "projectile-hit", "projectile-land", "bow-hit", "trident-hit",
            "trident-throw", "teleport", "effect-apply", "effect-remove", "mount", "dismount", "dismounted",
            "item-pickup", "item-drop", "prime", "explode", "creeper-charge", "tame", "breed", "sheared",
            "ready", "portal", "thrown-by-mechanic");
    static final @NonNull List<String> SENDERS = List.of("api", "hurt", "signal", "death", "before-attack", "before-damage", "dying",
            "attack", "combat", "enter-combat", "kill", "kill-player", "target-change", "targeted", "interact", "shoot",
            "skill-hit", "projectile-hit", "bow-hit", "trident-hit", "mount", "dismount", "dismounted", "tame", "breed", "sheared",
            "portal", "thrown-by-mechanic");
    static final @NonNull List<String> CHANGES = List.of("before-attack", "before-damage", "before-heal");
    static final @NonNull List<String> INTERCEPT_ACTIONS = List.of("sequence", "cast", "cancel", "modify-amount",
            "cancel-event", "tag-damage", "health-floor", "revive", "bar-create", "bar-set", "bar-remove", "set-faction", "set-stance");
    static final @NonNull List<String> DEATH_ACTIONS = List.of("sequence", "cast", "signal", "damage", "heal", "attribute", "attribute-modifier",
            "speed", "velocity", "bar-create", "bar-set", "bar-remove", "set-faction", "set-stance", "cancel");
    private record Context(@NonNull String name, boolean selected) {}
    private record CallContext(@NonNull String id, @NonNull String event, boolean selected) {}
    private record SkillCall(@NonNull String id, @NonNull At at, int offset) {
        void issue(@NonNull String code, @NonNull String reason) {
            if (offset >= 0) at.scriptReference(code, reason, offset);
            else if (code.equals("UNVERIFIED")) at.unverified(reason);
            else at.error(code, reason);
        }
    }
    private final @NonNull Map<Context, List<SkillCall>> eventCalls = new LinkedHashMap<>();
    private int selectionDepth;
    private final @NonNull Map<String, Predicate<String>> external;
    private final @NonNull List<Runnable> lookups = new ArrayList<>();
    private final @NonNull List<Runnable> extensionChecks = new ArrayList<>();
    private final @Nullable DefinitionSet live;
    private boolean standalone;
    private final @NonNull ScriptProgram.Factory scripts = new ScriptProgram.Factory();
    private final @NonNull List<String> javaNodes = new ArrayList<>();
    private final @NonNull Map<List<String>, Integer> capacities = new HashMap<>();

    @Value
    public static class Result {
        @Nullable DefinitionSet definitions;
        @NonNull JsonObject report;
    }

    private DefinitionCompiler(@NonNull Map<String, Predicate<String>> external, @Nullable DefinitionSet live) {
        this.external = external;
        this.live = live;
        for (val dir : DIRS.keySet()) names.put(dir, new LinkedHashMap<>());
    }

    public static @NonNull Result compile(@NonNull Map<String, String> files,
                                          @NonNull Map<String, Predicate<String>> external) {
        return prepare(files, external).get();
    }

    static @NonNull Supplier<Result> prepare(@NonNull Map<String, String> files,
                                             @NonNull Map<String, Predicate<String>> external) {
        return new DefinitionCompiler(external, null).build(new TreeMap<>(files));
    }

    public static @NonNull JsonObject checkNode(@NonNull String category, @NonNull String event,
                                               @NonNull String source, @Nullable DefinitionSet live) {
        return checkNode(category, event, source, live, Map.of());
    }

    static @NonNull JsonObject checkNode(@NonNull String category, @NonNull String event, @NonNull String source,
                                        @Nullable DefinitionSet live, @NonNull Map<String, Predicate<String>> external) {
        val compiler = new DefinitionCompiler(external, live);
        compiler.standalone = live == null;
        val at = new YamlSource("fragment.yml", source, compiler.issues).parse();
        if (at != null) {
            val rule = compiler.rule(at, category, event, null, false);
            if (live != null && rule != null && rule.getParams().containsKey("drops") && !compiler.failed()) {
                compiler.dropSize(rule, live.getDropTables(), new HashMap<>(), new HashSet<>(), at);
            }
        }
        if (live != null) compiler.checkEventCalls(live.getSkills());
        val report = compiler.report(revision(Map.of("fragment.yml", source)));
        if (live != null) report.addProperty("base-revision", live.getRevision());
        return report;
    }

    private static boolean validId(@NonNull At at, @NonNull String id, boolean variable) {
        int limit = variable ? 64 : 128;
        if (id.length() <= limit && ID.matcher(id).matches()) return true;
        at.error("INVALID_ID", "需要 namespace:name 格式的 ID，含命名空间和冒号最多 " + limit + " 个字符");
        return false;
    }

    private @NonNull Supplier<Result> build(@NonNull Map<String, String> files) {
        val version = revision(files);
        for (val file : files.entrySet()) {
            val dir = file.getKey().split("/", 2)[0];
            val source = new YamlSource(file.getKey(), file.getValue(), issues);
            val root = source.parse();
            if (root == null) continue;
            if (!names.containsKey(dir)) {
                root.error("UNKNOWN_DIRECTORY", "需要目录 " + DIRS.keySet());
                continue;
            }
            root.fields().forEach((id, at) -> {
                if (dir.equals("variables") && id.equals("neigemobs:phase")) at.error("RESERVED_ID", "内置阶段不可重定义");
                validId(at, id, dir.equals("variables"));
                val previous = names.get(dir).putIfAbsent(id, at);
                if (previous != null) at.error("DUPLICATE_ID", "重复定义，首次出现在 " + previous.source());
            });
        }
        val compiled = new HashMap<String, Map<String, Rule>>();
        names.forEach((dir, entries) -> {
            val output = new LinkedHashMap<String, Rule>();
            entries.forEach((id, at) -> {
                val parsed = rule(at, DIRS.get(dir), "hurt", dir.equals("skills") ? id : null, false);
                if (parsed != null && dir.equals("spawners") && parsed.getParams().containsKey("world")
                        && parsed.getParams().containsKey("capacity")) {
                    val group = (String) parsed.getParams().getOrDefault("group", id);
                    int capacity = (int) parsed.number("capacity");
                    val other = capacities.putIfAbsent(List.of(parsed.text("world"), group), capacity);
                    if (other != null && other != capacity) at.error("GROUP_CAPACITY", "同组容量应一致 " + group);
                }
                if (parsed != null) output.put(id, parsed);
            });
            compiled.put(dir, Map.copyOf(output));
        });
        val done = new HashMap<String, Integer>();
        for (val id : calls.keySet()) visit(id, new HashSet<>(), done);
        checkEventCalls(compiled.get("skills"));
        val tables = compiled.get("drop-tables");
        val sizes = new HashMap<String, Integer>();
        for (val dir : List.of("drop-tables", "mobs")) {
            for (val entry : compiled.get(dir).entrySet()) {
                if (!entry.getValue().getParams().containsKey("drops")) continue;
                if (failed()) break;
                dropSize(entry.getValue(), tables, sizes, new HashSet<>(), names.get(dir).get(entry.getKey()));
            }
        }
        val counts = new JsonObject();
        compiled.forEach((key, rules) -> counts.addProperty(key, rules.size()));
        val definitions = new DefinitionSet(version, compiled.get("mobs"), compiled.get("skills"),
                compiled.get("variables"), compiled.get("spawners"), tables);
        if (!failed()) {
            definitions.getSpawnIndex();
            definitions.getApiSkills();
        }
        return () -> {
            val report = report(version);
            report.add("counts", counts);
            return new Result("failed".equals(report.get("status").getAsString()) ? null : definitions, report);
        };
    }

    // 概率不参与上界计算。共享子表按每次引用计入，单抽表只取最重分支。
    private int dropSize(@NonNull Rule root, @NonNull Map<String, Rule> tables, @NonNull Map<String, Integer> sizes,
                         @NonNull Set<String> path, @NonNull At source) {
        int total = 0;
        for (val entry : root.section("drops")) {
            int size = 1;
            if (entry.getType().equals("table")) {
                val id = entry.text("table");
                if (!path.add(id)) {
                    source.error("CYCLIC_DROP_TABLE", "掉落表循环引用 " + id + "，位置 " + entry.getSource());
                    return 0;
                }
                if (path.size() > 64) {
                    source.error("DROP_LIMIT", "掉落表引用超过 64 层，位置 " + entry.getSource());
                    return 0;
                }
                if (!sizes.containsKey(id)) {
                    sizes.put(id, dropSize(tables.get(id), tables, sizes, path, source));
                }
                size += sizes.get(id);
                path.remove(id);
            }
            total = root.getType().equals("weighted") ? Math.max(total, size) : total + size;
            if (total > 64) {
                source.error("DROP_LIMIT", "含子表一次最多处理 64 项掉落，位置 " + entry.getSource());
                return 0;
            }
        }
        return total;
    }

    private void registerCall(@NonNull SkillCall call, @Nullable String owner, @NonNull String event) {
        val id = call.id();
        if (id.length() > 128 || !ID.matcher(id).matches()) {
            call.issue("INVALID_ID", "需要 namespace:name 格式的技能 ID");
        } else if (standalone) {
            call.issue("UNVERIFIED", "片段未指定有效配置，未验证 skill " + id);
        } else if (!(live == null ? names.get("skills").containsKey(id) : live.getSkills().containsKey(id))) {
            call.issue("UNKNOWN_REFERENCE", "找不到 skill " + id);
        } else if (owner == null) {
            eventCalls.computeIfAbsent(new Context(event, selectionDepth > 0), ignored -> new ArrayList<>()).add(call);
        } else calls.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(call);
    }

    static @NonNull Set<String> apiSkills(@NonNull Map<String, Rule> skills) {
        val checked = new HashMap<CallContext, Boolean>();
        val ids = new HashSet<String>();
        for (val id : skills.keySet()) if (!incompatibleSkill(id, "api", false, skills, checked)) ids.add(id);
        return Set.copyOf(ids);
    }

    private void checkEventCalls(@NonNull Map<String, Rule> skills) {
        if (eventCalls.isEmpty() || failed()) return;
        val checked = new HashMap<CallContext, Boolean>();
        eventCalls.forEach((context, calls) -> {
            val event = context.name();
            for (val call : calls) {
                if (incompatibleSkill(call.id(), event, context.selected(), skills, checked)) {
                    call.issue("EVENT_MISMATCH", event + " 无法执行技能 " + call.id() + "，请核对事件、施法者状态与 with-targets 作用域");
                }
            }
        });
    }

    private static boolean compatible(@NonNull String category, @NonNull String type, @NonNull String event) {
        if (category.equals("action")) {
            if (event.equals("death") && !DEATH_ACTIONS.contains(type)) return false;
            if ((CHANGES.contains(event) || event.equals("dying")) && !INTERCEPT_ACTIONS.contains(type)) return false;
        }
        val spec = NodeCatalog.find(category, type);
        return switch (spec.getEvent()) {
            case "any" -> true;
            case "sender" -> SENDERS.contains(event);
            case "change" -> CHANGES.contains(event);
            case "hit" -> event.equals("before-attack") || event.equals("before-damage");
            default -> spec.getEvent().equals(event);
        };
    }

    private static boolean invalidContext(@NonNull Rule rule, @NonNull String event, boolean selected) {
        if (event.equals("before-heal") && rule.getType().equals("event-amount")
                && "incoming-final".equals(rule.getParams().get("source"))) return true;
        val selector = rule.getSelector();
        for (val input : rule.inputs().values()) {
            if (!compatible("input", input.getType(), event) || invalidContext(input, event, selected)) return true;
        }
        if (selector != null && invalidContext(selector, event, selected)) return true;
        for (val filter : rule.getFilters()) if (invalidContext(filter, event, selected)) return true;
        if (!selected && ("selected".equals(rule.getParams().get("subject"))
                || selector != null && ("selected".equals(selector.getType())
                || "selected".equals(selector.getParams().get("center"))
                || "selected".equals(selector.getParams().get("direction"))))) return true;
        if (!SENDERS.contains(event) && ("trigger".equals(rule.getParams().get("owner"))
                || "trigger".equals(rule.getParams().get("subject"))
                || selector != null && ("trigger".equals(selector.getType())
                || "trigger".equals(selector.getParams().get("center"))
                || "trigger".equals(selector.getParams().get("direction"))))) return true;
        for (val condition : rule.getConditions()) {
            if (!compatible("condition", condition.getType(), event) || invalidContext(condition, event, selected)) return true;
        }
        for (val condition : rule.section("until")) {
            if (!compatible("condition", condition.getType(), event) || invalidContext(condition, event, selected)) return true;
        }
        return false;
    }

    // 独立技能按实际调用者的事件校验整个引用链。
    private static boolean incompatible(@NonNull Rule rule, @NonNull String event, boolean selected,
                                        @NonNull Map<String, Rule> skills, @NonNull Map<CallContext, Boolean> checked) {
        if (!compatible("action", rule.getType(), event) || invalidContext(rule, event, selected)) return true;
        boolean impact = rule.getType().equals("projectile");
        boolean nested = selected || rule.getType().equals("with-targets") || impact;
        for (val child : rule.getActions()) if (incompatible(child, impact ? "skill-hit" : event, nested, skills, checked)) return true;
        for (val child : rule.section("on-timeout")) if (incompatible(child, event, selected, skills, checked)) return true;
        if (rule.getType().equals("aura")) {
            for (val child : rule.section("on-start")) if (incompatible(child, event, selected, skills, checked)) return true;
            for (val child : rule.section("on-end")) if (incompatible(child, event, selected, skills, checked)) return true;
        }
        if ("cast".equals(rule.getType())) return incompatibleSkill(rule.text("skill"), event, selected, skills, checked);
        if (rule.getParams().get("program") instanceof ScriptProgram program) {
            for (val id : program.getCasts().keySet()) if (incompatibleSkill(id, event, selected, skills, checked)) return true;
        }
        return false;
    }

    private static boolean incompatibleSkill(@NonNull String id, @NonNull String event, boolean selected,
                                             @NonNull Map<String, Rule> skills, @NonNull Map<CallContext, Boolean> checked) {
        val ref = new CallContext(id, event, selected);
        if (!checked.containsKey(ref)) checked.put(ref, incompatible(skills.get(id), event, selected, skills, checked));
        return checked.get(ref);
    }

    private int visit(@NonNull String id, @NonNull Set<String> stack, @NonNull Map<String, Integer> done) {
        val known = done.get(id);
        if (known != null) return known;
        stack.add(id);
        int depth = 1;
        for (val edge : calls.getOrDefault(id, List.of())) {
            val ref = edge.id();
            if (stack.contains(ref)) edge.issue("CYCLIC_SKILL", "技能循环引用 " + ref);
            else if (stack.size() >= 64) edge.issue("CALL_DEPTH", "技能引用超过 64 层");
            else {
                int child = visit(ref, stack, done);
                if (child >= 64) edge.issue("CALL_DEPTH", "技能引用超过 64 层");
                depth = Math.max(depth, child + 1);
            }
        }
        stack.remove(id);
        done.put(id, depth);
        return depth;
    }

    private @Nullable Rule rule(@NonNull At at, @NonNull String category, @NonNull String event,
                                @Nullable String owner, boolean binding) {
        return rule(at, category, event, owner, binding, false, null);
    }

    private @Nullable Rule rule(@NonNull At at, @NonNull String category, @NonNull String event,
                                @Nullable String owner, boolean binding, boolean weighted, @Nullable At legacyWeight) {
        if (category.equals("goal") || category.equals("ai")) event = "ai";
        val map = at.fields();
        val field = map.get("type");
        if (field == null) {
            at.missing("type");
            return null;
        }
        val type = field.string();
        if (type == null) return null;
        val spec = NodeCatalog.find(category, type);
        if (spec == null) {
            field.error("UNKNOWN_NODE", "未知 " + category + " 节点 " + type + "，可用值 " + NodeCatalog.names(category));
            return null;
        }
        val allowed = new ArrayList<>(spec.getFields());
        val params = new LinkedHashMap<String, Object>();
        if (weighted) {
            allowed.add("weight");
            val fieldWeight = map.get("weight");
            if (fieldWeight != null && legacyWeight != null) {
                fieldWeight.error("DUPLICATE_WEIGHTS", "候选的 weight 不能与 params.weights 混用");
            }
            val weight = legacyWeight != null ? read(legacyWeight, "positive")
                    : fieldWeight != null ? numeric(fieldWeight, "nonnegative") : 1.0;
            if (weight != null) params.put("weight", weight);
        }
        if (binding) {
            allowed.add("trigger");
            allowed.add("cooldown-ticks");
            if (!map.containsKey("trigger")) at.missing("trigger");
            else {
                val trigger = map.get("trigger").string();
                if (trigger == null || !EVENTS.contains(trigger)) map.get("trigger").error("UNSUPPORTED_TRIGGER", "可用事件 " + EVENTS);
                else {
                    event = trigger;
                    params.put("trigger", event);
                }
            }
            if (event.equals("signal") || event.equals("timer")) {
                val key = event.equals("signal") ? "signal" : "interval";
                allowed.add(key);
                if (!map.containsKey(key)) at.missing(key);
                else {
                    val value = read(map.get(key), key.equals("signal") ? "signal" : "ticks");
                    if (value != null) params.put("event-" + key, value);
                }
            }
            if (map.containsKey("cooldown-ticks")) {
                val value = read(map.get("cooldown-ticks"), "ticks");
                if (value != null) params.put("cooldown-ticks", value);
            }
        }
        if (owner == null && !compatible(category, type, event)) {
            field.error("EVENT_MISMATCH", event + " 无法使用 " + type + "，"
                    + (spec.getEvent().equals("any") ? "此时仅允许 " + (event.equals("death") ? DEATH_ACTIONS : INTERCEPT_ACTIONS)
                    : "需要 " + spec.getEvent() + " 上下文"));
        }
        val section = map.get("params");
        val raw = section == null ? Map.<String, At>of() : section.fields();
        fields(raw, spec.getParameters().stream().map(NodeCatalog.Parameter::getName).toList());
        for (val param : spec.getParameters()) {
            val name = param.getName();
            val input = raw.get(name);
            if (input == null) {
                if (param.isRequired()) {
                    if (section == null) at.missing("params." + name);
                    else section.missing(name);
                } else if (param.getDefaultValue() != null) params.put(name, param.getDefaultValue());
                continue;
            }
            val kind = param.getKind();
            Object value;
            if (kind.equals("weights")) continue; // 兼容数组在编译子项时按位置读一次。
            if (kind.equals("drop-list")) {
                val drops = children(input, "drop", "death", null, false, type.equals("weighted") ? raw : null);
                if (drops.size() > 32) input.error("DROP_LIMIT", "每个掉落列表最多定义 32 项");
                if (category.equals("drop-table") && drops.isEmpty()) input.error("EMPTY_DROP_TABLE", "掉落表需要至少一项，可用 nothing 表示空结果");
                if (type.equals("weighted")) {
                    double total = 0;
                    for (val drop : drops) {
                        if (!(drop.getParams().get("weight") instanceof Number weight)) {
                            total = -1;
                            break;
                        }
                        total += weight.doubleValue();
                    }
                    if (total >= 0) params.put("total-weight", total);
                }
                value = drops;
            } else if (kind.equals("evaluator")) {
                value = params.get("kind") instanceof String target ? DynamicValue.compile(input, target, javaNodes) : null;
            } else if (kind.equals("scalar") && !type.equals("literal") && DynamicValue.expression(input)) {
                val target = variableType(params.get("variable"));
                value = DynamicValue.compile(input, target == null ? kind : target, javaNodes);
            } else if (dynamicNumber(category, type, name, kind) && (DynamicValue.expression(input)
                    || category.equals("drop") && input.node.getTag().equals(Tag.STR))) {
                val target = kind.equals("damage") ? "positive"
                        : type.equals("absorption") && "set".equals(params.get("mode")) ? "nonnegative"
                        : (type.equals("revive") || type.equals("health-floor")) && "percent".equals(params.get("unit"))
                        ? "percent" : kind;
                value = numeric(input, target);
            } else if (category.equals("action") && (name.equals("message") || name.equals("title"))
                    && DynamicValue.expression(input)) {
                value = DynamicValue.compile(input, name.equals("title") ? "title" : kind, javaNodes);
            } else {
                value = read(input, category.equals("variable") && type.equals("text") && name.equals("default")
                        ? "text-default" : kind);
            }
            if (value instanceof DynamicValue && !category.equals("drop")) params.put("dynamic", true);
            if (value != null) params.put(name, value);
        }
        if (!category.equals("input") && !allowed.contains("inputs")
                && (params.containsKey("dynamic") || category.equals("action") && params.get("weight") instanceof DynamicValue)) {
            allowed.add("inputs");
        }
        fields(map, allowed);
        if (category.equals("mob") && params.get("attributes") instanceof Map<?, ?> attributes
                && attributes.containsKey("max-health")) {
            if (raw.containsKey("max-health")) raw.get("max-health").error("DUPLICATE_ATTRIBUTE", "生命上限请只声明一次");
            params.put("max-health", attributes.get("max-health"));
        }
        if (!SENDERS.contains(event)) {
            for (val key : List.of("center", "owner", "direction", "subject")) {
                if ("trigger".equals(params.get(key))) raw.get(key).error("EVENT_MISMATCH", event + " 没有触发者");
            }
        }
        if (owner == null && event.equals("before-heal") && type.equals("event-amount") && "incoming-final".equals(params.get("source"))) {
            raw.get("source").error("EVENT_MISMATCH", "incoming-final 仅用于伤害结算");
        }
        if (type.equals("damage") && !"points".equals(params.get("unit")) && params.get("amount") instanceof String) {
            raw.get("amount").error("INVALID_UNIT", "读取攻击属性时只能使用 points");
        }
        if ((type.equals("damage") || type.equals("projectile") || type.equals("melee"))
                && raw.containsKey("multiplier") && !(params.get("amount") instanceof String)) {
            raw.get("multiplier").error("UNUSED_PARAMETER", "multiplier 仅用于按攻击属性计算的伤害");
        }
        if (type.equals("absorption") && "set".equals(params.get("mode"))
                && params.get("amount") instanceof Number amount && amount.doubleValue() < 0) {
            raw.get("amount").error("INVALID_NUMBER", "设置吸收值时需要非负数");
        }
        if (type.equals("threat") && "divide".equals(params.get("mode"))
                && params.get("value") instanceof Number value && value.doubleValue() == 0) {
            raw.get("value").error("THREAT_DIVIDE_ZERO", "仇恨除数不能为零");
        }
        if (category.equals("mob") && params.get("level-modifiers") instanceof Map<?, ?> modifiers
                && params.get("level") instanceof Number level && params.get("max-health") instanceof Number health) {
            val attributes = params.get("attributes") instanceof Map<?, ?> values ? values : Map.of();
            modifiers.forEach((key, amount) -> {
                boolean maximum = "max-health".equals(key);
                double base = maximum ? health.doubleValue() : attributes.get(key) instanceof Number value ? value.doubleValue() : 0;
                double next = base + ((Number) amount).doubleValue() * (level.doubleValue() - 1);
                if (!Double.isFinite(next) || maximum && next <= 0) {
                    raw.get("level-modifiers").fields().get(key).error("INVALID_LEVEL_ATTRIBUTE", "初始等级对应的属性无效");
                }
            });
        }
        if ((type.equals("aura-stacks") || type.equals("dispel")) && raw.containsKey("id") == raw.containsKey("tag")) {
            (section == null ? at : section).error("AURA_QUERY", "光环查询必须且只能指定 id 或 tag 中的一项");
        }
        if (type.equals("dispel") && map.containsKey("filters") && !map.containsKey("selector")) {
            at.missing("selector");
        }
        if (type.equals("set-faction")) {
            if ("set".equals(params.get("mode")) && !params.containsKey("name")) {
                if (section == null) at.missing("params.name");
                else section.missing("name");
            } else if ("clear".equals(params.get("mode")) && raw.containsKey("name")) {
                raw.get("name").error("UNUSED_PARAMETER", "clear 模式不使用 name");
            }
        }
        if (type.equals("rotate") && params.containsKey("mode")) {
            boolean axes = raw.containsKey("yaw") || raw.containsKey("pitch");
            if (axes != ("set".equals(params.get("mode")) || "add".equals(params.get("mode")))) {
                raw.get("mode").error("INVALID_ROTATION", "set 或 add 需要至少一个角度，其他模式不接受角度");
            }
        }
        if (type.equals("potion") && "remove".equals(params.get("mode"))) {
            for (val key : List.of("duration", "level", "particles", "icon")) {
                if (raw.containsKey(key)) raw.get(key).error("UNUSED_PARAMETER", "移除药水不使用 " + key);
            }
        }
        if (type.equals("impulse") && Boolean.TRUE.equals(params.get("horizontal"))
                && ("up".equals(params.get("direction")) || "down".equals(params.get("direction")))) {
            raw.get("horizontal").error("INVALID_DIRECTION", "垂直方向不能投影到水平面");
        }
        if (type.equals("impulse") && raw.containsKey("notify-thrown")
                && !("away".equals(params.get("direction")) && "target".equals(params.get("apply-to")))) {
            raw.get("notify-thrown").error("UNUSED_PARAMETER", "仅向外击飞目标时使用 notify-thrown");
        }
        if (category.equals("selector") && (type.equals("nearby") || type.equals("formation"))) {
            val shape = params.get("shape");
            if (params.get("inner-radius") instanceof Number inner && params.get("radius") instanceof Number radius
                    && inner.doubleValue() > radius.doubleValue()) {
                raw.get("inner-radius").error("OUT_OF_RANGE", "内半径不能超过外半径");
            }
            if (shape != null) for (val key : List.of("inner-radius", "half-width", "angle", "direction")) {
                if (!raw.containsKey(key)) continue;
                boolean supported = switch (key) {
                    case "inner-radius" -> type.equals("nearby") ? shape.equals("ring") : shape.equals("disc") || shape.equals("cone");
                    case "half-width" -> type.equals("nearby") ? shape.equals("line") : shape.equals("rectangle");
                    case "angle" -> shape.equals("cone") || shape.equals("arc");
                    default -> shape.equals("line") || shape.equals("cone") || shape.equals("arc");
                };
                if (!supported) raw.get(key).error("UNUSED_PARAMETER", shape + " 不使用 " + key);
            }
        }
        if (type.equals("position") && ("origin".equals(params.get("center")) || "world-spawn".equals(params.get("center"))
                || "caster-spawn".equals(params.get("center")))
                && ("eyes".equals(params.get("anchor")) || params.get("predict-ticks") instanceof Number ticks && ticks.intValue() > 0)) {
            at.error("INVALID_CENTER", "眼部和速度预测需要实体中心");
        }
        if (type.equals("origin-location") && Boolean.FALSE.equals(params.get("exact"))) {
            for (val axis : List.of("x", "y", "z")) {
                if (params.get(axis) instanceof Double value && value != Math.floor(value)) {
                    raw.get(axis).error("INVALID_NUMBER", "按方块检查时坐标必须为整数，精确坐标请设 exact: true");
                }
            }
        }
        if (type.equals("cuboid")) {
            for (val axis : List.of("x", "y", "z")) {
                if (params.get(axis + "1") instanceof Double a && params.get(axis + "2") instanceof Double b) {
                    if (a.doubleValue() == b.doubleValue()) raw.get(axis + "2").error("EMPTY_BOX", "同一轴两端坐标不能相等");
                    params.put(axis + "1", Math.min(a, b));
                    params.put(axis + "2", Math.max(a, b));
                }
            }
        }
        if ((type.equals("revive") || type.equals("health-floor")) && "percent".equals(params.get("unit"))
                && params.get("value") instanceof Number value && value.doubleValue() > 100) {
            raw.get("value").error("OUT_OF_RANGE", "百分比不能超过 100");
        }
        if (type.equals("cast") && params.get("skill") instanceof String skill) {
            registerCall(new SkillCall(skill, raw.get("skill"), -1), owner, event);
        }
        if (owner == null && selectionDepth == 0) {
            if (type.equals("selected")) field.error("NO_SELECTION", "selected 需要放入 with-targets 的 actions");
            for (val key : List.of("subject", "center", "direction")) {
                if ("selected".equals(params.get(key))) raw.get(key).error("NO_SELECTION", key + " 需要上层 with-targets");
            }
        }
        Map<String, Rule> inputs = Map.of();
        if (allowed.contains("inputs") && map.containsKey("inputs")) {
            inputs = new LinkedHashMap<>();
            val node = map.get("inputs");
            val fields = node.fields();
            if (fields.isEmpty() || fields.size() > 32) node.error("INPUT_COUNT", "需要 1 到 32 个输入");
            for (val entry : fields.entrySet()) {
                val key = entry.getKey();
                val value = entry.getValue();
                if (!key.matches("[a-z][a-z0-9-]{0,31}") || key.equals("constructor")) {
                    value.error("INPUT_NAME", "输入名应由小写字母开头，可含数字与短横线，最多 32 字符");
                    continue;
                }
                val input = rule(value, "input", event, owner, false);
                if (input == null) continue;
                if ("candidate".equals(input.getParams().get("subject")) && !category.equals("filter")) {
                    value.error("INPUT_SUBJECT", "candidate 仅用于实体过滤器");
                }
                inputs.put(key, input);
            }
            params.put("inputs", Map.copyOf(inputs));
            if (type.equals("compare-inputs") && params.get("comparison") instanceof String op) {
                boolean unary = op.equals("empty") || op.equals("not-empty");
                val operands = unary ? List.of("left") : List.of("left", "right");
                fields(fields, operands);
                for (val key : operands) if (!fields.containsKey(key)) node.missing(key);
                val left = inputType(inputs.get("left"));
                val right = inputType(inputs.get("right"));
                if (unary || op.equals("contains")) {
                    if (left != null && !"text".equals(left)) fields.get("left").error("INPUT_TYPE", op + " 需要文本输入");
                    if (!unary && right != null && !"text".equals(right)) fields.get("right").error("INPUT_TYPE", op + " 需要文本输入");
                } else if (left != null && right != null && !left.equals(right)) {
                    fields.get("right").error("INPUT_TYPE", "左右输入类型必须一致，左侧为 " + left);
                } else if (!op.equals("eq") && !op.equals("ne")
                        && ("boolean".equals(left) || "boolean".equals(right))) {
                    raw.get("comparison").error("INPUT_TYPE", "布尔值只能比较 eq 或 ne");
                }
            }
            if (params.get("message") instanceof String message) {
                try {
                    params.put("template", TextTemplate.compile(message, inputs.keySet()));
                } catch (IllegalArgumentException ex) {
                    raw.get("message").error("INPUT_REFERENCE", ex.getMessage());
                }
            }
        }
        if (category.equals("input") && type.equals("random")) {
            if ("uuid".equals(params.get("kind"))) {
                if (raw.containsKey("min") || raw.containsKey("max")) at.error("UNUSED_PARAMETER", "随机 UUID 不需要数值范围");
            } else if (params.get("min") instanceof Number min && params.get("max") instanceof Number max) {
                double low = min.doubleValue(), high = max.doubleValue();
                if (low >= high || "integer".equals(params.get("kind")) && (low != Math.rint(low) || high != Math.rint(high))) {
                    at.error("INPUT_RANGE", "min 必须小于 max，integer 需要整数端点");
                }
            }
        }
        if (type.equals("extension") && params.get("id") instanceof String extension) {
            params.put("category", category);
            if (!ID.matcher(extension).matches()) raw.get("id").error("INVALID_ID", "扩展名需要 namespace:name");
            else if (category.equals("goal")) {
                val lookup = external.get("goal");
                if (lookup == null) raw.get("id").unverified("未验证 AI 目标 " + extension);
                else lookups.add(() -> {
                    if (!lookup.test(extension)) raw.get("id").unverified("尚未注册 AI 目标 " + extension + "，对应目标暂停");
                });
            } else if (!raw.containsKey("argument") || params.containsKey("argument")) {
                val id = raw.get("id");
                val argument = params.get("argument");
                val location = raw.getOrDefault("argument", id);
                val inputNames = inputs.keySet();
                lookups.add(() -> {
                    try {
                        val current = SkillExtensions.validateArgument(category, extension, argument, inputNames);
                        if (current == null) id.unverified("尚未注册扩展 " + extension);
                        else extensionChecks.add(() -> {
                            if (!current.getAsBoolean()) id.error("EXTENSION_VALIDATOR", extension + " 在校验期间重新注册或注销");
                        });
                    } catch (IllegalArgumentException ex) {
                        location.error("EXTENSION_ARGUMENT", extension + " " + ex.getMessage());
                    } catch (RuntimeException | LinkageError ex) {
                        location.error("EXTENSION_VALIDATOR", extension + " 校验失败 " + ex.getClass().getSimpleName());
                    }
                });
            }
        }
        if (type.equals("js") && params.get("content") instanceof String source) {
            val input = raw.get("content");
            boolean trusted = "java".equals(params.get("mode"));
            if (trusted) javaNodes.add(input.source());
            int mark = issues.size();
            val tree = Parser.create("--language=es6").parse(input.source(), source, diagnostic -> {
                if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
                    input.scriptError(diagnostic.getMessage(), (int) diagnostic.getLineNumber(), (int) diagnostic.getColumnNumber());
                }
            });
            if (tree != null && issues.size() == mark) {
                try {
                    val program = scripts.compile(category, trusted, source, tree, input.fileName(), input.scriptLine(), inputs.keySet());
                    params.put("program", program);
                    for (val cast : program.getCasts().entrySet()) {
                        registerCall(new SkillCall(cast.getKey(), input, cast.getValue()), owner, event);
                    }
                } catch (javax.script.ScriptException | RuntimeException e) {
                    input.scriptError(e.toString(), scripts.getLine(), 0);
                }
            } else if (issues.size() == mark) input.scriptError("无法解析 JS", 1, 0);
        }
        if (category.equals("spawner") && !type.equals("encounter")) {
            if (raw.containsKey("mob") == raw.containsKey("pool")) at.error("MOB_OR_POOL", "应指定 mob 或 pool 中的一项");
            if (params.get("cost") instanceof Number cost && params.get("capacity") instanceof Number capacity
                    && cost.intValue() > capacity.intValue()) at.error("INVALID_COST", "单只消耗不能超过总容量");
        }
        if (!standalone && Set.of("activate-spawner", "set-spawner-active", "spawner").contains(type) && params.containsKey("spawner")) {
            checkPoint(raw.get("spawner"), null, !type.equals("activate-spawner"));
        }
        if (type.equals("wave") && params.get("count") instanceof Number count) {
            params.putIfAbsent("kills", count);
            if (((Number) params.get("kills")).intValue() > count.intValue()) at.error("WAVE_KILLS", "击杀门槛超过普通怪数量");
        }
        if (type.equals("encounter")) {
            if (params.get("alert-low") instanceof Number low && params.get("alert-high") instanceof Number high
                    && low.doubleValue() >= high.doubleValue()) at.error("ALERT_RANGE", "重新激活阈值必须小于警戒阈值");
            if (!standalone && params.get("world") instanceof String world) {
                for (val key : List.of("ambush", "reinforcement")) {
                    if (params.containsKey(key)) checkPoint(raw.get(key), world, false);
                }
                if (raw.containsKey("waves")) for (val item : raw.get("waves").entries()) {
                    val fields = item.fields().get("params");
                    if (fields == null) continue;
                    val options = fields.fields();
                    for (val key : List.of("point", "elite")) if (options.containsKey(key)) checkPoint(options.get(key), world, false);
                }
            }
        }
        if (type.equals("wearing") && raw.containsKey("material") == raw.containsKey("item")) {
            at.error("MATERIAL_OR_ITEM", "装备匹配需要在 material 与 item 中指定一项");
        }
        if (category.equals("mob") && params.containsKey("item") && params.get("equipment") instanceof Map<?, ?> slots
                && slots.containsKey("main-hand")) raw.get("item").error("DUPLICATE_SLOT", "主手已在 equipment 中定义");
        if (category.equals("variable")) {
            val scope = params.get("scope");
            val lifetime = params.get("lifetime");
            if ("cast".equals(scope) && !"instance".equals(lifetime)) at.error("INVALID_LIFETIME", "施法变量只能使用 instance");
            if (raw.containsKey("storage") && !("player".equals(scope) && "persistent".equals(lifetime))) {
                raw.get("storage").error("INVALID_STORAGE", "只有玩家持久变量能选择存储范围");
            }
            if ("player".equals(scope) && "persistent".equals(lifetime)) params.putIfAbsent("storage", "local");
        }
        if ("neigemobs:phase".equals(params.get("variable")) && !category.equals("condition") && !category.equals("input")) {
            raw.get("variable").error("RESERVED_ID", "内置阶段可作条件读取，修改请使用 set-phase");
        }
        if (!standalone && params.get("variable") instanceof String id) {
            boolean spawner;
            val declared = variableType(id);
            if (live == null) {
                val variable = names.get("variables").get(id);
                val options = variable == null ? null : variable.fields().get("params");
                val scope = options == null ? null : options.fields().get("scope");
                spawner = scope != null && "spawner".equals(scope.string());
            } else {
                val variable = live.getVariables().get(id);
                spawner = variable != null && "spawner".equals(variable.text("scope"));
            }
            if (declared != null && params.get("value") != null) {
                val value = params.get("value");
                val actual = value instanceof DynamicValue dynamic ? dynamic.getKind()
                        : value instanceof Boolean ? "boolean" : value instanceof Number ? "number" : "text";
                if (!declared.equals(actual)) raw.get("value").error("WRONG_VARIABLE_TYPE", id + " 需要 " + declared);
            }
            if (spawner && !raw.containsKey("spawner")) section.missing("spawner");
            if (!spawner && raw.containsKey("spawner")) raw.get("spawner").error("INVALID_OWNER", "仅刷怪点变量需要指定 spawner");
        }
        for (val key : spec.getRequiredFields()) {
            if (!key.equals("params") && !map.containsKey(key)) at.missing(key);
        }
        val conditions = children(map.get("conditions"), "condition", category.equals("spawner") ? "spawn" : event, owner, false);
        if (type.equals("aura")) {
            for (val key : List.of("on-start", "on-end")) {
                if (!map.containsKey(key)) continue;
                val hooks = children(map.get(key), "action", event, owner, false);
                if (hooks.isEmpty()) map.get(key).error("EMPTY_ACTIONS", key + " 需要子动作");
                else params.put(key, hooks);
            }
        }
        if (type.equals("wait-until")) {
            val until = children(map.get("until"), "condition", event, owner, false);
            if (until.isEmpty()) at.error("EMPTY_CONDITIONS", "wait-until 需要至少一个等待条件");
            params.put("until", until);
            params.put("on-timeout", children(map.get("on-timeout"), "action", event, owner, false));
        }
        if (type.equals("charges") && (owner == null || names.get("skills").get(owner) != at)) {
            field.error("CHARGES_SCOPE", "charges 只能作为 skills 目录下的独立技能入口，使用 cast 调用");
        }
        if (type.equals("skill-state") && !"cooldown".equals(params.get("property")) && !raw.containsKey("skill")) {
            at.missing("params.skill");
        }
        if (category.equals("condition") && spec.getFields().contains("conditions") && map.containsKey("conditions")
                && conditions.isEmpty()) map.get("conditions").error("EMPTY_CONDITIONS", "条件组至少需要一个子条件");
        if (category.equals("spawner") && conditions.stream().anyMatch(condition ->
                !condition.getType().equals("js") && !condition.getType().equals("extension"))) {
            map.get("conditions").error("SPAWN_CONDITION", "刷怪前置条件仅支持 js 或 extension");
        }
        if (category.equals("spawner") && conditions.stream().anyMatch(condition -> !condition.inputs().isEmpty())) {
            map.get("conditions").error("SPAWN_INPUTS", "刷新前没有施法实体，不能读取战斗输入");
        }
        val selector = map.containsKey("selector") ? rule(map.get("selector"), "selector", event, owner, false) : null;
        boolean position = type.equals("move-to") || type.equals("summon") || type.equals("teleport")
                || type.equals("distance-to") || type.equals("set-raider-patrol");
        if (selector != null) {
            boolean compatible = switch (NodeCatalog.find("selector", selector.getType()).getReturns()) {
                case "positions" -> type.equals("summon");
                case "position" -> position;
                case "entities" -> !position;
                case "entities|position" -> true;
                default -> false;
            };
            if (!compatible) map.get("selector").error("TARGET_TYPE", type + (position ? " 需要位置目标" : " 需要实体目标"));
        }
        val filters = children(map.get("filters"), "filter", event, owner, false);
        val mob = category.equals("mob");
        if (mob && map.containsKey("ai")) {
            val plan = rule(map.get("ai"), "ai", "ai", owner, false);
            if (plan != null) params.put("ai", plan);
        }
        boolean projectile = type.equals("projectile");
        boolean nested = type.equals("with-targets") || projectile;
        if (nested) selectionDepth++;
        val actions = category.equals("ai") ? children(map.get("goals"), "goal", "ai", owner, false)
                : children(map.get(mob ? "skills" : "actions"), "action", projectile ? "skill-hit" : event, owner, mob, type.equals("choose") ? raw : null);
        if (nested) selectionDepth--;
        if ((type.equals("wait-until") || type.equals("charges")) && actions.isEmpty()) {
            at.error("EMPTY_ACTIONS", type + " 需要子动作");
        }
        if (projectile) {
            if (!raw.containsKey("amount") && actions.isEmpty()) at.error("EMPTY_IMPACT", "弹体需要 amount 或命中 actions");
            if ("ray".equals(params.get("mode"))) {
                if (raw.containsKey("speed")) raw.get("speed").error("UNUSED_PARAMETER", "射线不使用飞行速度");
            } else if (!raw.containsKey("speed")) at.missing("params.speed");
            if (raw.containsKey("jump-radius") && !raw.containsKey("jumps")) {
                raw.get("jump-radius").error("UNUSED_PARAMETER", "需要指定连锁次数 jumps");
            }
        }
        if (type.equals("choose") || type.equals("first-match") || type.equals("with-targets")) {
            if (actions.isEmpty() || actions.size() > 32) at.error("INVALID_BRANCH_COUNT", "需要 1 至 32 个子动作");
        }
        if (mob) for (val action : actions) {
            val trigger = action.getParams().get("trigger");
            if (trigger != null && !"hurt".equals(trigger)) params.put("has-" + trigger, true);
            if ("combat".equals(trigger)) params.put("has-attack", true);
            if ("spawn-or-load".equals(trigger)) {
                params.put("has-spawn", true);
                params.put("has-load", true);
            }
        }
        if (category.equals("ai") && actions.size() > 32) map.get("goals").error("GOAL_LIMIT", "最多 32 个目标");
        if ((type.equals("flee") || type.equals("flee-nearby")) && params.get("distance") instanceof Number start
                && params.get("stop-distance") instanceof Number stop && stop.doubleValue() < start.doubleValue()) {
            if (raw.containsKey("stop-distance")) raw.get("stop-distance").error("INVALID_NUMBER", "逃离停止距离不能小于触发距离 distance");
            else params.put("stop-distance", start);
        }
        if (category.equals("goal") && type.equals("behavior")) {
            for (val key : List.of("on-start", "on-stop")) {
                val hooks = children(map.get(key), "action", "ai", owner, false);
                if (!hooks.isEmpty()) params.put(key, hooks);
            }
            if (actions.isEmpty() && !params.containsKey("on-start") && !params.containsKey("on-stop")) {
                at.error("EMPTY_BEHAVIOR", "至少需要一个 on-start、actions 或 on-stop 动作");
            }
        }
        return new Rule(type, Map.copyOf(params), conditions, selector, filters, actions, at.source());
    }

    private @NonNull List<Rule> children(@Nullable At at, @NonNull String category, @NonNull String event,
                                         @Nullable String owner, boolean binding) {
        return children(at, category, event, owner, binding, null);
    }

    private @NonNull List<Rule> children(@Nullable At at, @NonNull String category, @NonNull String event,
                                        @Nullable String owner, boolean binding, @Nullable Map<String, At> weighted) {
        if (at == null) return List.of();
        val entries = at.entries();
        val legacy = weighted == null ? null : weighted.get("weights");
        val weights = legacy == null ? List.<At>of() : legacy.entries();
        if (legacy != null && weights.size() != entries.size()) legacy.error("WEIGHT_COUNT", "权重数量应与候选数量一致");
        val rules = new ArrayList<Rule>();
        for (int i = 0; i < entries.size(); i++) {
            val rule = rule(entries.get(i), category, event, owner, binding, weighted != null, i < weights.size() ? weights.get(i) : null);
            if (rule != null) rules.add(rule);
        }
        return List.copyOf(rules);
    }

    private void checkPoint(@NonNull At at, @Nullable String world, boolean natural) {
        val id = at.string();
        if (id == null) return;
        String type;
        String owner;
        if (live != null) {
            val rule = live.getSpawners().get(id);
            if (rule == null) return;
            type = rule.getType();
            owner = rule.text("world");
        } else {
            val point = names.get("spawners").get(id);
            if (point == null) return;
            val options = point.fields();
            if (!options.containsKey("type") || !options.containsKey("params")) return;
            type = options.get("type").string();
            val field = options.get("params").fields().get("world");
            if (field == null) return;
            owner = field.string();
        }
        if (world != null && !world.equals(owner) || !("fixed".equals(type) || "area".equals(type) || natural && "natural".equals(type))) {
            at.error("INVALID_POINT", world != null ? "遭遇只能引用同世界的固定点或区域点"
                    : natural ? "请指定固定点、区域点或自然替换规则" : "只能主动激活固定点或区域点");
        }
    }

    private @Nullable String variableType(@Nullable Object id) {
        if ("neigemobs:phase".equals(id)) return "number";
        if (standalone || id == null) return null;
        if (live != null) {
            val rule = live.getVariables().get(id);
            return rule == null ? null : rule.getType();
        }
        val variable = names.get("variables").get(id);
        val type = variable == null ? null : variable.fields().get("type");
        return type == null ? null : type.string();
    }

    private @Nullable String inputType(@Nullable Rule input) {
        if (input == null) return null;
        return switch (input.getType()) {
            case "evaluator" -> (String) input.getParams().get("kind");
            case "literal" -> {
                val value = input.getParams().get("value");
                yield value instanceof Boolean ? "boolean" : value instanceof Number ? "number" : "text";
            }
            case "variable" -> variableType(input.getParams().get("variable"));
            case "state", "event-cancelled" -> "boolean";
            case "text" -> "text";
            case "equipment" -> "amount".equals(input.getParams().get("property")) ? "number" : "text";
            case "context" -> switch (String.valueOf(input.getParams().get("property"))) {
                case "event", "signal", "origin-world" -> "text";
                default -> "number";
            };
            case "random" -> "uuid".equals(input.getParams().get("kind")) ? "text" : "number";
            default -> "number";
        };
    }

    private static void fields(@NonNull Map<String, At> values, @NonNull List<String> allowed) {
        values.forEach((name, at) -> {
            if (!allowed.contains(name)) {
                val tip = allowed.stream().filter(field -> similar(name, field)).findFirst()
                        .map(field -> "请改为 " + field).orElse("可用字段 " + allowed);
                at.error("UNKNOWN_FIELD", "未知字段 " + name + "，" + tip);
            }
        });
    }

    private static boolean similar(@NonNull String a, @NonNull String b) {
        if (a.length() > b.length()) return similar(b, a);
        if (b.length() - a.length() > 1) return false;
        int i = 0;
        while (i < a.length() && a.charAt(i) == b.charAt(i)) i++;
        if (i == a.length()) return true;
        if (a.length() == b.length()) return a.substring(i + 1).equals(b.substring(i + 1));
        return a.substring(i).equals(b.substring(i + 1));
    }

    private static boolean dynamicNumber(@NonNull String category, @NonNull String type, @NonNull String name,
                                         @NonNull String kind) {
        if (!NUMERIC.contains(kind) && !kind.equals("damage")) return false;
        return switch (category) {
            case "drop" -> true;
            case "action" -> !type.equals("charges");
            case "selector" -> !name.equals("predict-ticks");
            case "condition", "filter" -> !type.equals("cuboid") && !type.equals("origin-location");
            default -> false;
        };
    }

    private @Nullable Object numeric(@NonNull At at, @NonNull String kind) {
        if (at.node instanceof ScalarNode scalar && scalar.getTag().equals(Tag.STR)) {
            val text = scalar.getValue();
            boolean raw = text.regionMatches(true, 0, "raw: ", 0, 5);
            if (raw || !DynamicValue.expression(at)) {
                try {
                    double value = Double.parseDouble(raw ? text.substring(5) : text);
                    if (validNumber(kind, value)) return value;
                } catch (NumberFormatException ignored) {
                    // 按原字段约束报告错误。
                }
                at.error("INVALID_NUMBER", "需要 " + kind + " 类型的有限数值");
                return null;
            }
        }
        return DynamicValue.expression(at) ? DynamicValue.compile(at, kind, javaNodes) : read(at, kind);
    }

    /** 扩展参数只编译一次。保留映射顺序和整数精度，嵌套容器也不能被回调修改。 */
    private @Nullable Object extensionValue(@NonNull At at) {
        val tag = at.node.getTag();
        if (tag.equals(Tag.MAP)) {
            val values = new LinkedHashMap<String, Object>();
            at.fields().forEach((name, node) -> values.put(name, extensionValue(node)));
            return Collections.unmodifiableMap(values);
        }
        if (tag.equals(Tag.SEQ)) return at.entries().stream().map(this::extensionValue).toList();
        if (tag.equals(Tag.INT) && at.node instanceof ScalarNode scalar) {
            try {
                return Long.parseLong(scalar.getValue());
            } catch (NumberFormatException invalid) {
                at.error("INVALID_NUMBER", "扩展整数需要十进制 long");
                return null;
            }
        }
        return read(at, "scalar");
    }

    private @Nullable Object read(@NonNull At at, @NonNull String kind) {
        if (kind.equals("extension-argument")) {
            if (at.node.getTag().equals(Tag.STR)) return read(at, "text");
            if (at.node.getTag().equals(Tag.MAP)) {
                int before = issues.size();
                val argument = extensionValue(at);
                return issues.size() == before ? argument : null;
            }
            at.error("EXTENSION_ARGUMENT", "params.argument 需要字符串或映射");
            return null;
        }
        if (kind.equals("damage")) {
            if (at.node instanceof ScalarNode s && s.getTag().equals(Tag.STR)
                    && (s.getValue().equals("attack-damage") || s.getValue().equals("base-attack-damage"))) {
                return s.getValue();
            }
            return read(at, "positive");
        }
        if (kind.equals("navigator")) {
            val name = at.string();
            if (name != null && !name.equals("vanilla")) {
                if (!ID.matcher(name).matches()) at.error("INVALID_ID", "寻路器应为 vanilla 或 namespace:name");
                else if (!external.containsKey(kind)) at.unverified("离线未验证寻路器 " + name);
                else lookups.add(() -> {
                    if (!external.get(kind).test(name)) at.unverified("尚未注册寻路器 " + name + "，对应移动暂停");
                });
            }
            return name;
        }
        if (kind.equals("path-costs")) {
            val input = at.fields();
            fields(input, TERRAIN);
            val costs = new LinkedHashMap<String, Double>();
            input.forEach((terrain, node) -> {
                val cost = (Double) read(node, "malus");
                if (cost != null) costs.put(terrain, cost);
            });
            return Map.copyOf(costs);
        }
        if (kind.equals("route")) {
            val route = new ArrayList<List<Double>>();
            val points = at.entries();
            if (points.isEmpty() || points.size() > 64) at.error("ROUTE_LENGTH", "需要 1 至 64 个路径点");
            for (val point : points) {
                val values = point.fields();
                val axes = List.of("x", "y", "z");
                fields(values, axes);
                val coords = new ArrayList<Double>();
                for (val axis : axes) {
                    if (!values.containsKey(axis)) point.missing(axis);
                    else if (read(values.get(axis), "coordinate") instanceof Double n) coords.add(n);
                }
                if (coords.size() == 3) route.add(List.copyOf(coords));
            }
            return List.copyOf(route);
        }
        if (kind.equals("attributes") || kind.equals("level-modifiers") || kind.equals("mob-options")) {
            val options = kind.equals("mob-options");
            val raw = at.fields();
            fields(raw, options ? OPTIONS : MobTypes.ATTRIBUTES);
            val values = new LinkedHashMap<String, Object>();
            raw.forEach((key, input) -> {
                val value = read(input, options ? "boolean" : kind.equals("level-modifiers") ? "number"
                        : key.equals("max-health") ? "positive" : "number");
                if (value != null) values.put(key, value);
            });
            return Map.copyOf(values);
        }
        if (kind.equals("true|false|toggle") && at.node.getTag().equals(Tag.BOOL)) {
            val state = read(at, "boolean");
            return state == null ? null : state.toString();
        }
        if (kind.equals("boolean")) {
            if (at.node instanceof ScalarNode s && s.getTag().equals(Tag.BOOL)
                    && (s.getValue().equals("true") || s.getValue().equals("false"))) return Boolean.valueOf(s.getValue());
            at.error("INVALID_BOOLEAN", "需要 true 或 false");
            return null;
        }
        if (kind.equals("aura-tag")) {
            val tag = (String) read(at, "signal");
            return tag == null ? null : tag.strip().toLowerCase(java.util.Locale.ROOT);
        }
        if (kind.equals("aura-tags")) {
            val tags = new HashSet<String>();
            val entries = at.entries();
            if (entries.isEmpty() || entries.size() > 32) at.error("AURA_TAGS", "光环标签需要 1 至 32 项");
            for (val entry : entries) {
                if (read(entry, "aura-tag") instanceof String tag && !tags.add(tag)) {
                    entry.error("DUPLICATE_TAG", "光环标签重复 " + tag);
                }
            }
            return Set.copyOf(tags);
        }
        if (kind.equals("waves")) {
            val waves = children(at, "wave", "any", null, false);
            if (waves.isEmpty() || waves.size() > 32) at.error("WAVE_COUNT", "应配置 1 至 32 波");
            return waves;
        }
        if (kind.equals("mob-pool")) {
            val raw = at.fields();
            if (raw.isEmpty() || raw.size() > 64) at.error("POOL_SIZE", "怪物池需要 1 到 64 个条目");
            val pool = new TreeMap<Integer, String>();
            int total = 0;
            for (val item : raw.entrySet()) {
                val id = item.getKey();
                val weight = (Number) read(item.getValue(), "limit");
                if (standalone) item.getValue().unverified("片段未验证怪物池 " + id);
                else if (!(live == null ? names.get("mobs") : live.getMobs()).containsKey(id)) {
                    item.getValue().error("UNKNOWN_REFERENCE", "找不到怪物 " + id);
                }
                if (weight != null) pool.put(total += weight.intValue(), id);
            }
            return java.util.Collections.unmodifiableNavigableMap(pool);
        }
        if (kind.equals("phase-models")) {
            val models = new LinkedHashMap<Integer, String>();
            at.fields().forEach((phase, value) -> {
                if (!phase.matches("[1-9][0-9]{0,9}") || Long.parseLong(phase) > Integer.MAX_VALUE) {
                    value.error("INVALID_PHASE", "阶段键需要正整数，如 '2'");
                    return;
                }
                val id = (String) read(value, "model");
                if (id != null) models.put(Integer.parseInt(phase), id);
            });
            return Map.copyOf(models);
        }
        if (kind.equals("equipment")) {
            val raw = at.fields();
            fields(raw, NodeCatalog.SLOTS);
            val items = new LinkedHashMap<String, String>();
            raw.forEach((slot, value) -> {
                val id = (String) read(value, "item");
                if (id != null) items.put(slot, id);
            });
            return Map.copyOf(items);
        }
        if (NUMERIC.contains(kind)) {
            if (at.node instanceof ScalarNode s && (s.getTag().equals(Tag.INT) || s.getTag().equals(Tag.FLOAT))) {
                try {
                    val value = Double.parseDouble(s.getValue());
                    if (validNumber(kind, value)) return value;
                } catch (NumberFormatException ignored) {
                    // 下方统一报告数值错误。
                }
            }
            at.error("INVALID_NUMBER", "需要 " + kind + " 类型的有限数值");
            return null;
        }
        if (kind.equals("duration") && !at.node.getTag().equals(Tag.STR)) {
            at.error("INVALID_DURATION", "需要正数和明确的时间单位，例如 30s");
            return null;
        }
        if (kind.equals("text-default") || kind.equals("text")) {
            if (!(at.node instanceof ScalarNode scalar) || !scalar.getTag().equals(Tag.STR)
                    || kind.equals("text") && scalar.getValue().isBlank()
                    || !MobVariables.Value.validText(scalar.getValue())) {
                at.error("INVALID_TEXT", "需要长度不超过 4096、不含 NUL 且可编码为 UTF-8 的" + (kind.equals("text") ? "非空文本" : "文本"));
                return null;
            }
            return scalar.getValue();
        }
        if (kind.equals("scalar")) {
            if (!(at.node instanceof ScalarNode scalar)) {
                at.error("INVALID_SCALAR", "需要数值、文本或布尔值");
                return null;
            }
            if (scalar.getTag().equals(Tag.BOOL)) return read(at, "boolean");
            if (scalar.getTag().equals(Tag.INT) || scalar.getTag().equals(Tag.FLOAT)) {
                try {
                    val number = Double.parseDouble(scalar.getValue());
                    if (Double.isFinite(number)) return number;
                } catch (NumberFormatException ignored) {
                    // 下方统一报告标量错误。
                }
                at.error("INVALID_SCALAR", "数值必须是有限数");
                return null;
            }
            if (scalar.getTag().equals(Tag.STR) && MobVariables.Value.validText(scalar.getValue())) return scalar.getValue();
            at.error("INVALID_SCALAR", "文本长度不能超过 4096，不能含 NUL，且必须可编码为 UTF-8");
            return null;
        }
        val value = at.string();
        if (value == null) return null;
        switch (kind) {
            case "duration" -> {
                if (!value.matches("[1-9][0-9]{0,9}(ms|s|m|h)")) {
                    at.error("INVALID_DURATION", "需要正数和明确的时间单位");
                    return null;
                }
                if (value.endsWith("ms")) return Long.parseLong(value.substring(0, value.length() - 2));
                long n = Long.parseLong(value.substring(0, value.length() - 1));
                return switch (value.charAt(value.length() - 1)) {
                    case 's' -> n * 1000;
                    case 'm' -> n * 60_000;
                    default -> n * 3_600_000;
                };
            }
            case "charged-skill" -> {
                if (!ID.matcher(value).matches()) at.error("INVALID_ID", "需要 namespace:name 格式的技能 ID");
                else if (standalone) at.unverified("未验证充能技能 " + value);
                else {
                    val entry = names.get("skills").get(value);
                    val type = entry == null ? null : entry.fields().get("type");
                    val active = live == null ? null : live.getSkills().get(value);
                    if (live == null ? type == null || !"charges".equals(type.string()) : active == null || !"charges".equals(active.getType())) {
                        at.error("UNKNOWN_CHARGES", "找不到以 charges 为入口的技能 " + value);
                    }
                }
            }
            case "skill-id", "mob", "variable", "spawner", "drop-table" -> {
                if (!validId(at, value, kind.equals("variable"))) break;
                if (kind.equals("skill-id") || kind.equals("variable") && value.equals("neigemobs:phase")) break;
                if (standalone) {
                    at.unverified("片段未指定有效配置，未验证 " + kind + " " + value);
                    break;
                }
                val dir = kind + "s";
                val found = live == null ? names.get(dir).containsKey(value)
                        : switch (kind) {
                            case "variable" -> live.getVariables().containsKey(value);
                            case "spawner" -> live.getSpawners().containsKey(value);
                            case "drop-table" -> live.getDropTables().containsKey(value);
                            default -> live.getMobs().containsKey(value);
                        };
                if (!found) at.error("UNKNOWN_REFERENCE", "找不到 " + kind + " " + value);
            }
            case "uuid" -> {
                try {
                    val id = java.util.UUID.fromString(value);
                    if (id.toString().equalsIgnoreCase(value)) return id;
                } catch (IllegalArgumentException ignored) {
                    // 统一输出配置路径。
                }
                at.error("INVALID_UUID", "需要标准 UUID");
            }
            case "signal-pattern" -> {
                if (value.length() > 128 || value.chars().anyMatch(Character::isISOControl) || !MobVariables.Value.validText(value)) {
                    at.error("INVALID_PATTERN", "信号正则应为单行文本，长度不超过 128");
                    return null;
                }
                try {
                    return Pattern.compile(value);
                } catch (java.util.regex.PatternSyntaxException error) {
                    at.error("INVALID_PATTERN", "信号正则无效 " + error.getDescription());
                    return null;
                }
            }
            case "warning", "clip", "signal" -> {
                int limit = kind.equals("warning") ? 256 : 128;
                if (value.isBlank() || value.length() > limit || value.chars().anyMatch(Character::isISOControl)
                        || !MobVariables.Value.validText(value)) {
                    at.error("INVALID_TEXT", "需要非空单行文本，长度不超过 " + limit);
                }
            }
            case "model", "item", "potion-effect", "material", "enchantment" -> {
                if (kind.equals("potion-effect") && !ID.matcher(value).matches()) {
                    at.error("INVALID_ID", "药水效果使用带命名空间的键，例如 minecraft:speed");
                    break;
                }
                if (kind.equals("enchantment") && (value.length() > 256 || !ID.matcher(value).matches())) {
                    at.error("INVALID_ID", "附魔使用带命名空间的键，例如 minecraft:unbreaking");
                    return null;
                }
                if (kind.equals("material") && (value.length() > 128 || value.startsWith("legacy-")
                        || !value.matches("[a-z0-9]+(-[a-z0-9]+)*"))) {
                    at.error("INVALID_ID", "装备材质使用当前版本的小写名称，单词间用短横线，例如 iron-helmet");
                    return null;
                }
                val lookup = external.get(kind);
                if (lookup == null) at.unverified("缺少 " + kind + " 清单，未验证 " + value);
                else lookups.add(() -> {
                    if (!lookup.test(value)) at.error("UNKNOWN_REFERENCE", "外部引用不存在 " + value);
                });
                if (kind.equals("enchantment")) return org.bukkit.NamespacedKey.fromString(value);
            }
            default -> {
                if (kind.contains("|") && !List.of(kind.split("\\|")).contains(value)) at.error("INVALID_OPTION", "允许的取值为 " + kind);
            }
        }
        return value;
    }

    static boolean validNumber(@NonNull String kind, double value) {
        return Double.isFinite(value) && switch (kind) {
            case "positive" -> value >= Float.MIN_VALUE && value <= Float.MAX_VALUE;
            case "integer" -> value >= 1 && value <= Integer.MAX_VALUE && Math.rint(value) == value;
            case "priority" -> value >= 0 && value <= 255 && Math.rint(value) == value;
            case "count" -> value >= 0 && value <= 32 && Math.rint(value) == value;
            case "ratio" -> value >= 1;
            case "malus" -> value == -1 || value >= 0 && value <= 1024;
            case "percent" -> value > 0 && value <= 100;
            case "probability" -> value >= 0 && value <= 1;
            case "nonnegative" -> value >= 0 && value <= Float.MAX_VALUE;
            case "duration-ticks" -> value >= 0 && value <= 1200 && Math.rint(value) == value;
            case "impulse" -> value > 0 && value <= 4;
            case "rotation" -> Math.abs(value) <= 360;
            case "pitch" -> Math.abs(value) <= 90;
            case "angle" -> value > 0 && value <= 360;
            case "points" -> value >= 1 && value <= 32 && Math.rint(value) == value;
            case "chunk-radius" -> value >= 0 && value <= 2 && Math.rint(value) == value;
            case "limit" -> value >= 1 && value <= 128 && Math.rint(value) == value;
            case "radius" -> value > 0 && value <= 32;
            case "stop-distance" -> value >= 0 && value <= 32;
            case "velocity" -> Math.abs(value) <= 4;
            case "speed" -> value >= 0 && value <= 16;
            case "offset" -> Math.abs(value) <= 32;
            case "ticks" -> value >= 1 && value <= 1200 && Math.rint(value) == value;
            case "stacks" -> value >= 1 && value <= 8 && Math.rint(value) == value;
            case "quantity" -> value >= 1 && value <= 64 && Math.rint(value) == value;
            case "experience" -> value >= 1 && value <= Short.MAX_VALUE && Math.rint(value) == value;
            case "coordinate" -> Math.abs(value) <= 30_000_000;
            case "projectile-speed" -> value >= 0.25 && value <= 32;
            case "range" -> value > 0 && value <= 128;
            default -> true;
        };
    }

    private static final @NonNull Set<String> NUMERIC = Set.of("integer", "positive", "number", "percent", "priority",
            "ratio", "malus", "stop-distance", "count", "points", "angle", "probability", "nonnegative",
            "duration-ticks", "impulse", "rotation", "pitch", "chunk-radius", "experience",
            "limit", "radius", "velocity", "speed", "offset", "ticks", "stacks", "projectile-speed", "range", "quantity", "coordinate");

    private boolean failed() {
        return issues.asList().stream().anyMatch(e -> e.getAsJsonObject().get("status").getAsString().equals("failed"));
    }

    private @NonNull JsonObject report(@NonNull String revision) {
        lookups.forEach(Runnable::run);
        // 后一扩展的校验也可能替换前面已经校验过的处理器。
        extensionChecks.forEach(Runnable::run);
        val report = new JsonObject();
        report.addProperty("status", failed() ? "failed" : issues.size() == 0 ? "passed" : "unverified");
        report.addProperty("revision", revision);
        report.add("diagnostics", issues);
        val access = new JsonArray();
        javaNodes.forEach(access::add);
        report.add("full-java-access", access);
        return report;
    }

    private static @NonNull String revision(@NonNull Map<String, String> files) {
        try {
            val digest = MessageDigest.getInstance("SHA-256");
            files.forEach((name, text) -> {
                digest.update(name.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                digest.update(text.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
            });
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
