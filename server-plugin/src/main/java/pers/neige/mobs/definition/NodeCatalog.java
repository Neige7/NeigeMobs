package pers.neige.mobs.definition;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.NonNull;
import lombok.Value;
import lombok.experimental.UtilityClass;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.entity.MobTypes;
import pers.neige.mobs.script.ScriptProgram;
import pers.neige.mobs.script.SkillExtensions;

/** 同一张表用于发现、补全和编译。只有声明的字段才允许出现。 */
@UtilityClass
public class NodeCatalog {
    private static final @NonNull Gson JSON = new GsonBuilder().serializeNulls().create();
    private static final @NonNull Map<String, Spec> SPECS = new LinkedHashMap<>();
    static final @NonNull List<String> SLOTS = List.of("main-hand", "off-hand", "head", "chest", "legs", "feet");

    @Value
    public static class Parameter {
        @NonNull String name;
        @NonNull String kind;
        @NonNull String unit;
        @Nullable Object defaultValue;
        boolean required;
    }

    @Value
    public static class Spec {
        @NonNull String category;
        @NonNull String type;
        @NonNull String description;
        @NonNull String returns;
        @NonNull String event;
        @NonNull List<String> fields;
        @NonNull List<String> requiredFields;
        @NonNull List<Parameter> parameters;
    }

    static {
        for (val base : MobTypes.IDS) define("mob", base, "继承 NMS " + base + " 的怪物", "entity", "any", List.of("skills", "ai"),
                optional("max-health", "positive", "health", 100.0),
                optional("level", "positive", "level", 1.0),
                optional("faction", "warning", "group", null),
                optional("attributes", "attributes", "base", null),
                optional("level-modifiers", "level-modifiers", "per-level-add", null),
                optional("threat-use-damage-taken", "boolean", "threat", true),
                optional("threat-decay-unreachable", "boolean", "threat", false),
                optional("threat-max-distance", "range", "block", 40.0),
                optional("threat-drop-ticks", "ticks", "tick", 200),
                optional("options", "mob-options", "boolean-map", null),
                optional("path-costs", "path-costs", "malus", null),
                optional("model", "model", "NeigeEngine", null),
                optional("phase-models", "phase-models", "NeigeEngine", null),
                optional("item", "item", "NeigeItems/main-hand", null),
                optional("equipment", "equipment", "NeigeItems", null),
                optional("drops", "drop-list", "rewards", null));
        define("ai", "append", "与原版目标共同调度", "goals", "any", List.of("goals"));
        define("ai", "replace", "暂时移除原版选择器中的目标，保留 Brain 及物种逻辑", "goals", "any", List.of("goals"));
        val priority = optional("priority", "priority", "lower-first", 5);
        val interval = optional("interval", "ticks", "tick", 10);
        val radius = optional("radius", "radius", "block", 16);
        val conditions = List.of("conditions");
        val navigator = optional("navigator", "navigator", "id", "vanilla");
        define("goal", "parent-target", "跟随父实体选敌", "target", "any", conditions, priority, interval, radius);
        define("goal", "hurt-by-target", "锁定最近一次攻击本实体的实体", "target", "any", conditions, priority, interval, radius);
        define("goal", "owner-target", "锁定主人当前目标", "target", "any", conditions, priority, interval, radius);
        define("goal", "owner-hurt-by", "锁定最近一次攻击主人的实体", "target", "any", conditions, priority, interval, radius);
        define("goal", "parent-hurt-by", "锁定最近一次攻击父实体的实体", "target", "any", conditions, priority, interval, radius);
        val candidates = List.of("conditions", "filters");
        val see = optional("must-see", "boolean", "line-of-sight", true);
        val reach = optional("must-reach", "boolean", "path", false);
        define("goal", "nearest-player", "搜索最近生存或冒险玩家", "target", "any", candidates, priority, interval, radius, see, reach);
        define("goal", "nearest-monster", "搜索最近敌对生物", "target", "any", candidates, priority, interval, radius, see, reach);
        define("goal", "nearest-living", "搜索最近生物", "target", "any", candidates, priority, interval, radius, see, reach);
        define("goal", "nearest-other-faction", "搜索最近其他阵营实体", "target", "any", candidates, priority, interval, radius, see, reach);
        define("goal", "nearest-other-faction-monsters", "搜索最近其他阵营敌对生物", "target", "any", candidates, priority, interval, radius, see, reach);
        define("goal", "nearest-specific-faction", "搜索最近指定阵营实体", "target", "any", candidates, priority, interval, radius, see, reach,
                required("name", "warning", "group"));
        define("goal", "nearest-specific-faction-monsters", "搜索最近指定阵营敌对生物", "target", "any", candidates, priority, interval, radius, see, reach,
                required("name", "warning", "group"));
        define("goal", "follow-parent", "跟随父实体移动", "move", "any", conditions, priority, interval, navigator,
                optional("speed", "speed", "factor", 1.0), optional("stop-distance", "stop-distance", "block", 3.0));
        define("goal", "follow-owner", "跟随召唤主人移动", "move", "any", conditions, priority, interval, navigator,
                optional("speed", "speed", "factor", 1.0), optional("stop-distance", "stop-distance", "block", 3.0));
        define("goal", "go-to-location", "移动到当前世界中的固定坐标", "move", "any", conditions, priority, interval, navigator,
                required("x", "coordinate", "block"), required("y", "coordinate", "block"),
                required("z", "coordinate", "block"), optional("speed", "speed", "factor", 1.0),
                optional("tolerance", "radius", "block", 2.0), optional("control", "none|move", "exclusive", "move"));
        define("goal", "go-to-spawn", "返回实体创建或恢复时的位置", "move", "any", conditions, priority, interval, navigator,
                optional("speed", "speed", "factor", 1.0), optional("tolerance", "radius", "block", 2.0));
        define("goal", "follow-path", "依次经过配置中的路径点", "move", "any", conditions, priority, interval, navigator,
                required("points", "route", "block"), optional("speed", "speed", "factor", 1.0),
                optional("tolerance", "radius", "block", 1.25), optional("loop", "boolean", "flag", true));
        define("goal", "highest-threat", "锁定最高仇恨目标", "target", "any", conditions, priority, interval, radius,
                optional("switch-ratio", "ratio", "multiplier", 1.0));
        define("goal", "chase", "通过物种寻路器追击当前目标", "move", "any", conditions,
                priority, interval, optional("speed", "speed", "factor", 1.0), navigator,
                optional("stop-distance", "stop-distance", "block", 0));
        define("goal", "patrol", "循环走过当前世界的指定坐标", "move", "any", conditions, priority, interval, navigator,
                required("points", "route", "block"), optional("speed", "speed", "factor", 1.0),
                optional("tolerance", "radius", "block", 1.25));
        define("goal", "flee", "远离当前目标直到到达安全距离", "move", "any", conditions,
                priority, interval, navigator, optional("distance", "radius", "block", 8.0),
                optional("stop-distance", "stop-distance", "block", 12.0), optional("tolerance", "radius", "block", 1.25),
                optional("speed", "speed", "factor", 1.0));
        define("goal", "flee-nearby", "远离附近通过过滤的生物，不改写攻击目标", "move", "any", candidates,
                priority, interval, navigator, optional("distance", "radius", "block", 8.0),
                optional("stop-distance", "stop-distance", "block", 12.0), optional("tolerance", "radius", "block", 1.25),
                optional("speed", "speed", "factor", 1.2), optional("safe-speed", "speed", "factor", 1.0));
        define("goal", "random-stroll", "在当前区域随机漫步", "move", "any", conditions,
                priority, interval, navigator, optional("radius", "radius", "block", 8.0),
                optional("tolerance", "radius", "block", 1.25), optional("speed", "speed", "factor", 1.0));
        define("goal", "look", "看向当前目标", "look", "any", conditions,
                priority, optional("interval", "ticks", "tick", 2));
        define("goal", "look-at-player", "注视最近的可见非旁观玩家，不改写攻击目标", "look", "any", candidates,
                priority, optional("interval", "ticks", "tick", 2), optional("radius", "radius", "block", 5));
        define("goal", "random-look", "随机改变注视方向", "look", "any", conditions,
                priority, optional("interval", "ticks", "tick", 20));
        define("goal", "do-nothing", "占用目标控制位但不执行动作", "idle", "any", conditions, priority, interval,
                optional("control", "none|move|look|move-look|jump|target", "exclusive", "none"));
        val damage = "health|attack-damage|base-attack-damage";
        val multiplier = optional("multiplier", "positive", "factor", 1.0);
        define("goal", "melee", "对范围内可见目标发起近战伤害", "attack", "any", conditions,
                priority, optional("interval", "ticks", "tick", 20), optional("reach", "radius", "block", 2),
                optional("amount", "damage", damage, 3), multiplier);
        define("goal", "behavior", "使用条件及开始、周期、停止动作创建行为", "custom", "any",
                List.of("conditions", "on-start", "actions", "on-stop"), priority, interval,
                optional("control", "none|move|look|move-look|jump|target", "exclusive", "none"));
        define("goal", "extension", "调用已注册的 Java AI 目标", "custom", "any", conditions, priority, interval,
                required("id", "text", "namespace:name"), optional("argument", "text", "string", null),
                optional("control", "none|move|look|move-look|jump|target", "exclusive", "none"));
        val drops = required("drops", "drop-list", "rewards");
        define("drop-table", "all", "依次独立判定各项掉落", "rewards", "any", List.of(), drops);
        define("drop-table", "weighted", "按候选与 type 同级的 weight 选一项，再判定该项概率", "rewards", "any", List.of(),
                drops, optional("weights", "weights", "legacy", null));
        val chance = optional("chance", "probability", "ratio", 1.0);
        define("drop", "table", "调用指定掉落表一次", "rewards", "any", List.of(),
                required("table", "drop-table", "id"), chance);
        define("drop", "nothing", "占用一次抽取，不生成奖励", "void", "any", List.of());
        define("drop", "experience", "死亡确认后额外生成公共经验球", "experience", "any", List.of(),
                required("amount", "experience", "points"), chance);
        define("drop", "item", "死亡确认后生成 NeigeItems 物品", "item", "any", List.of(),
                required("item", "item", "NeigeItems"), optional("amount", "quantity", "items", 1),
                optional("recipient", "ground|killer|highest-contributor|contributors", "owner", "ground"), chance);
        define("action", "sequence", "顺序执行子动作", "void", "any", List.of("actions"));
        define("action", "first-match", "执行首个条件通过的子动作", "void", "any", List.of("actions"));
        define("action", "choose", "从通过条件的子动作中按各自的 weight 选一个执行", "void", "any", List.of("actions"),
                optional("weights", "weights", "legacy", null));
        define("action", "with-targets", "固定目标列表，一次执行或逐目标执行", "void", "any", List.of("selector", "filters", "actions"),
                optional("mode", "all|each", "execution", "all"));
        define("action", "cast", "调用独立技能定义", "void", "any", List.of(), required("skill", "skill", "id"));
        define("action", "set-phase", "修改施法者阶段", "void", "any", List.of(), required("phase", "integer", "index"));
        define("action", "activate-spawner", "请求启用中的刷怪点生成一批生物", "void", "any", List.of(),
                required("spawner", "spawner", "point"));
        define("action", "set-spawner-active", "临时启停刷怪点，重载后恢复配置", "void", "any", List.of(),
                required("spawner", "spawner", "point"), required("value", "boolean", "enabled"));
        define("action", "set-level", "修改施法者等级", "void", "any", List.of(),
                required("mode", "set|add|subtract|multiply|divide", "operation"), required("value", "positive", "level"));
        define("action", "set-faction", "修改目标的运行时阵营并写入实体存档", "void", "any", List.of("selector", "filters"),
                optional("mode", "set|clear", "operation", "set"), optional("name", "warning", "group", null));
        define("action", "set-stance", "设置目标受管怪物的文本姿态，独立于数字阶段与实体姿势", "void", "any",
                List.of("selector", "filters", "inputs"), required("message", "warning", "text"));
        define("action", "set-name", "设置怪物自定义名称", "void", "any", List.of("inputs"),
                required("message", "warning", "text"), optional("visible", "boolean", "flag", true));
        define("action", "warn", "向正在跟踪施法者的玩家发出预警", "void", "any", List.of("inputs"),
                required("message", "warning", "text"));
        define("action", "animate", "让正在观察施法者模型的玩家播放指定动画", "void", "any", List.of(),
                required("clip", "clip", "NeigeEngine"));
        define("action", "bar-create", "创建并显示施法者的 BossBar", "void", "any", List.of(),
                required("id", "text", "name"), required("title", "text", "text"),
                optional("progress", "probability", "ratio", 1.0),
                optional("color", "pink|blue|red|green|yellow|purple|white", "color", "red"),
                optional("style", "progress|notched-6|notched-10|notched-12|notched-20", "style", "progress"),
                optional("visible", "boolean", "flag", true));
        define("action", "bar-set", "更新施法者已有的 BossBar", "void", "any", List.of(),
                required("id", "text", "name"), optional("title", "text", "text", null),
                optional("progress", "probability", "ratio", null),
                optional("color", "pink|blue|red|green|yellow|purple|white", "color", null),
                optional("style", "progress|notched-6|notched-10|notched-12|notched-20", "style", null),
                optional("visible", "boolean", "flag", null));
        define("action", "bar-remove", "移除施法者的 BossBar", "void", "any", List.of(),
                required("id", "text", "name"));
        define("action", "cancel", "停止本次技能分派的后续动作，保留原事件", "void", "any", List.of());
        define("action", "cancel-event", "取消正在结算的伤害或治疗，默认停止分派", "void", "change", List.of(),
                optional("stop", "boolean", "flag", true));
        val damageTag = required("tag", "signal", "name");
        define("action", "tag-damage", "给当前伤害添加标签", "void", "hit", List.of(), damageTag);
        define("action", "modify-amount", "修改本次基础伤害或治疗量，最低为零", "void", "change", List.of(),
                required("mode", "set|add|multiply", "operation"), required("value", "number", "amount-or-factor"));
        define("action", "health-floor", "限制此次最终伤害，保留指定生命", "void", "before-damage", List.of(),
                required("unit", "points|percent", "unit"), required("value", "positive", "health"));
        define("action", "revive", "取消死亡并指定复活生命", "void", "dying", List.of(),
                required("unit", "points|percent", "unit"), required("value", "positive", "health"));
        val targets = List.of("selector", "filters");
        define("action", "signal", "向目标发送具名信号", "void", "any", targets, required("name", "signal", "name"));
        define("action", "remove", "移除选中的非玩家实体", "void", "any", targets);
        define("action", "swap", "与选中列表中第一个有效且非自身的实体交换位置", "void", "any", targets);
        define("action", "suicide", "让施法者进入死亡流程", "void", "any", List.of());
        val slot = required("slot", String.join("|", SLOTS), "equipment-slot");
        val slots = optional("slot", "all|" + slot.getKind(), "equipment-slot", "all");
        define("action", "equip", "使用 NeigeItems 物品替换施法者指定槽位", "void", "any", List.of(), slot,
                required("item", "item", "NeigeItems"), optional("drop-chance", "probability", "ratio", 0.0));
        define("action", "copy-equipment", "复制首个非玩家且非自身目标的非空装备到施法者，副本掉率为零",
                "void", "any", targets, slots);
        define("action", "stun", "为目标创建可回收的短期控制效果", "void", "any", targets,
                required("duration", "ticks", "tick"), optional("stop-ai", "boolean", "flag", true),
                optional("stop-gravity", "boolean", "flag", false), optional("freeze-position", "boolean", "flag", false),
                optional("freeze-facing", "boolean", "flag", false));
        val healthUnit = optional("unit", "points|health-percent|max-health-percent", "unit", "points");
        define("action", "damage", "向目标发起伤害，可在有效目标间均分", "void", "any", targets,
                required("amount", "damage", damage), multiplier, optional("distribution", "each|split", "mode", "each"), healthUnit);
        define("action", "heal", "治疗目标，尊重回血事件与生命上限", "void", "any", targets,
                required("amount", "positive", "health"), healthUnit,
                optional("overheal-percent", "positive", "max-health-percent", null));
        define("action", "set-health", "直接设置生命并限制到上限，零值会导致死亡", "void", "any", targets,
                required("amount", "nonnegative", "health"), healthUnit);
        define("action", "absorption", "设置或增减吸收生命", "void", "any", targets,
                required("mode", "set|add", "operation"), required("amount", "number", "absorption"), healthUnit,
                optional("limit", "positive", "same-unit", null));
        define("action", "impulse", "沿相对方向设置或叠加速度", "void", "any", targets,
                optional("apply-to", "target|caster", "recipient", "target"), optional("mode", "set|add", "operation", "set"),
                required("direction", "toward|away|forward|backward|left|right|up|down", "axis"),
                required("speed", "impulse", "block/tick"), optional("vertical", "velocity", "block/tick", 0),
                optional("horizontal", "boolean", "flatten", false),
                optional("notify-thrown", "boolean", "thrown-by-mechanic", true));
        define("action", "rotate", "调整目标的朝向", "void", "any", targets,
                required("mode", "set|add|face-caster|copy-caster", "operation"),
                optional("yaw", "rotation", "degrees", null), optional("pitch", "pitch", "degrees", null));
        define("action", "swing", "播放挥臂", "void", "any", targets, optional("hand", "main|off", "hand", "main"));
        define("action", "tag", "添加或移除记分板标签", "void", "any", targets,
                required("mode", "add|remove", "operation"), required("name", "signal", "tag"));
        define("action", "flag", "修改实体布尔开关", "void", "any", targets,
                required("property", "ai|gravity|silent|glowing|collidable|pickup|invulnerable|aware|saddled|raider-leader|raider-can-join", "flag"),
                required("value", "boolean", "enabled"));
        define("action", "set-gliding", "设置实体滑翔状态", "void", "any", targets,
                required("value", "boolean", "enabled"));
        define("action", "set-flying", "设置玩家允许飞行并立即进入或退出飞行", "void", "any", targets,
                required("value", "boolean", "enabled"));
        define("action", "set-pose", "设置实体姿态", "void", "any", targets,
                required("pose", java.util.Arrays.stream(org.bukkit.entity.Pose.values())
                        .map(pose -> pose == org.bukkit.entity.Pose.LONG_JUMPING ? "long-jump"
                                : pose.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'))
                        .collect(java.util.stream.Collectors.joining("|")), "pose"));
        define("action", "set-mob-color", "设置可染色生物的颜色或变体", "void", "any", targets,
                required("color", "warning", "color"));
        define("action", "goat-ram", "让山羊施法者向首个有效目标冲撞", "void", "any", targets);
        define("action", "set-tongue-target", "让青蛙施法者向首个有效目标吐舌", "void", "any", targets);
        define("action", "stop-using-item", "让选中的实体松开正在使用的物品", "void", "any", targets);
        define("action", "toggle-sitting", "设置或反转可坐下生物的坐下状态", "void", "any", targets,
                optional("state", "true|false|toggle", "state", "toggle"));
        define("action", "entity-ticks", "设置燃烧、冻结或受伤无敌的剩余刻数", "void", "any", targets,
                required("property", "fire|freeze|immunity", "state"), required("ticks", "duration-ticks", "tick"));
        define("action", "potion", "施加或移除一种药水效果", "void", "any", targets,
                required("effect", "potion-effect", "key"), optional("mode", "apply|remove", "operation", "apply"),
                optional("duration", "ticks", "tick", 100), optional("level", "quantity", "level", 1),
                optional("particles", "boolean", "flag", true), optional("icon", "boolean", "flag", true));
        define("action", "clear-potions", "移除全部药水效果", "void", "any", targets);
        define("action", "clear-threat", "仅清空仇恨表", "void", "any", List.of());
        define("action", "clear-target", "清空当前目标并停止寻路，保留仇恨", "void", "any", List.of());
        define("action", "clear-path", "仅停止当前寻路", "void", "any", List.of());
        define("action", "speed", "设置或乘算目标的移动速度基础值", "void", "any", targets,
                required("mode", "set|multiply", "operation"), required("value", "speed", "base-or-factor"));
        define("action", "set-pathfinding-malus", "设置目标 Mob 的 NMS 地形寻路代价", "void", "any", targets,
                required("terrain", String.join("|", DefinitionCompiler.TERRAIN), "terrain"), required("value", "malus", "cost"));
        define("action", "attribute", "修改受管怪物的属性基础值", "void", "any", targets,
                required("name", String.join("|", MobTypes.ATTRIBUTES), "attribute"),
                required("mode", "set|add|multiply", "operation"), required("value", "number", "base-or-factor"));
        define("action", "attribute-modifier", "给目标添加限时或持久属性修饰符", "void", "any", targets,
                required("name", String.join("|", MobTypes.ATTRIBUTES), "attribute"),
                required("operation", "add-number|add-scalar|multiply-scalar", "operation"),
                required("id", "text", "modifier-id"), required("amount", "number", "value"),
                optional("duration", "duration-ticks", "tick", 0));
        define("action", "velocity", "设置或叠加世界坐标轴速度", "void", "any", targets,
                required("mode", "set|add", "operation"), required("x", "velocity", "block/tick"),
                required("y", "velocity", "block/tick"), required("z", "velocity", "block/tick"));
        define("action", "set-target", "追击首个有效的非自身目标，不改仇恨", "void", "any", targets);
        define("action", "threat", "修改施法者对各目标的仇恨，非正值移除", "void", "any", targets,
                required("mode", "set|add|remove|multiply|divide|reset", "operation"), required("value", "number", "points"));
        define("action", "taunt", "让选中受管怪物把施法者提到仇恨最高", "void", "any", targets);
        define("action", "disengage", "清空仇恨并停止寻路和追击，保留伤害贡献", "void", "any", List.of());
        define("action", "teleport", "将施法者传送至选中的位置", "void", "any", List.of("selector"));
        define("action", "move-to", "施法者寻路至选中的位置", "void", "any", List.of("selector"),
                optional("speed", "positive", "factor", 1.0), navigator);
        define("action", "set-parent", "将施法者的直接父体改为选中的实体", "void", "any", targets);
        define("action", "set-owner", "将施法者的主人改为选中的实体", "void", "any", targets);
        define("action", "set-leash-holder", "设置或清除施法者的栓绳持有者", "void", "any", targets,
                optional("remove", "boolean", "clear", false));
        define("action", "remove-owner", "清除施法者的主人", "void", "any", List.of());
        define("action", "mount-target", "让施法者乘坐选中的实体", "void", "any", targets);
        define("action", "mount-me", "让选中的实体乘坐施法者", "void", "any", targets);
        define("action", "dismount", "让施法者离开当前载具", "void", "any", List.of());
        define("action", "eject-passengers", "移除施法者的所有直接乘客", "void", "any", List.of());
        define("action", "remount", "让施法者重新乘坐其主从子代载具", "void", "any", List.of());
        val mountOptions = List.of(required("mob", "mob", "id"), required("duration", "ticks", "tick"),
                optional("threat", "empty|copy|share", "inheritance", "empty"),
                optional("owner", "none|caster|inherit|trigger", "owner", "caster"),
                optional("mode", "add|set|replace", "passenger-mode", "set"));
        define("action", "mount", "召唤载具并让施法者乘坐", "void", "any", List.of(), mountOptions.toArray(Parameter[]::new));
        define("action", "summon-passenger", "召唤乘客并让其乘坐施法者", "void", "any", List.of(), mountOptions.toArray(Parameter[]::new));
        define("action", "delay", "等待指定刻数后执行新一轮子动作", "void", "any", List.of("actions"),
                required("ticks", "ticks", "tick"));
        define("action", "wait-until", "按间隔检查 until，成功执行 actions，超时执行 on-timeout", "void", "any",
                List.of("until", "actions", "on-timeout"), required("timeout", "ticks", "tick"), optional("interval", "ticks", "tick", 1));
        define("action", "charges", "命名技能入口，每次施放消耗一层，按周期逐层恢复", "void", "any", List.of("actions"),
                required("capacity", "quantity", "charges"), required("recharge", "ticks", "tick"));
        val clock = optional("skill", "charged-skill", "id", null);
        define("action", "set-cooldown", "设置目标怪物的命名技能冷却，省略技能表示公共冷却", "void", "any", targets,
                clock, required("ticks", "duration-ticks", "tick"));
        define("action", "add-charges", "补充目标怪物的技能层数，最多补满", "void", "any", targets,
                required("skill", "charged-skill", "id"), required("amount", "quantity", "charges"));
        val auraId = optional("id", "text", "aura", null);
        val auraTag = optional("tag", "aura-tag", "tag", null);
        define("action", "aura", "为施法者创建限时光环，可配置开始、周期与结束动作", "void", "any",
                List.of("on-start", "actions", "on-end"),
                required("id", "text", "name"), required("duration", "ticks", "tick"),
                optional("interval", "ticks", "tick", 20), optional("max-stacks", "stacks", "stack", 1),
                optional("speed-multiplier", "speed", "factor", 1.0), optional("tags", "aura-tags", "tags", null));
        define("action", "dispel", "按 id 或 tag 驱散光环，默认自身全部匹配层", "void", "any", targets,
                auraId, auraTag, optional("limit", "quantity", "layers-per-target", null));
        define("action", "summon", "在选定位置限时召唤怪物", "void", "any", List.of("selector"),
                required("mob", "mob", "id"), required("duration", "ticks", "tick"),
                optional("threat", "empty|copy|share", "inheritance", "empty"),
                optional("owner", "none|caster|inherit|trigger", "owner", "none"),
                optional("protect-parent", "boolean", "flag", false));
        define("action", "projectile", "向目标发射直线弹、追踪弹或射线，命中后可连锁并执行动作", "void", "any",
                List.of("selector", "filters", "actions"), optional("mode", "linear|homing|ray", "trajectory", "linear"),
                optional("speed", "projectile-speed", "block/tick", null), required("range", "range", "block"),
                optional("amount", "damage", damage, null), multiplier, optional("immunity", "duration", "ms|s|m|h", null),
                optional("group", "text", "immunity-key", null), optional("jumps", "stacks", "additional-hits", 0),
                optional("jump-radius", "radius", "block", 6));
        val spawner = optional("spawner", "spawner", "id", null);
        for (val operation : List.of("add", "set")) {
            define("action", operation + "-variable", "按变量归属写入，玩家取触发者", "void", "any", List.of(),
                    required("variable", "variable", "id"), required("value", "number", "value"), spawner);
        }
        define("action", "set-value", "写入文本或布尔变量，也接受数值变量", "void", "any", List.of(),
                required("variable", "variable", "id"), required("value", "scalar", "value"), spawner);
        define("action", "remove-variable", "删除变量", "void", "any", List.of(), required("variable", "variable", "id"), spawner);
        define("condition", "variable", "比较变量，缺键使用声明的默认值", "boolean", "any", List.of(),
                required("variable", "variable", "id"), required("comparison", "eq|ne|lt|le|gt|ge", "operator"),
                required("value", "number", "value"), spawner);
        define("condition", "variable-value", "比较文本或布尔变量，缺键使用声明的默认值", "boolean", "any", List.of(),
                required("variable", "variable", "id"), required("comparison", "eq|ne", "operator"),
                required("value", "scalar", "value"), spawner);
        val expected = optional("equals", "boolean", "expected", true);
        val eventSource = optional("source", "current|original|incoming-final", "snapshot", "current");
        define("condition", "event-amount", "比较结算中的伤害或治疗量，减免快照仅限伤害", "boolean", "change", List.of(),
                required("comparison", "eq|ne|lt|le|gt|ge", "operator"), required("value", "number", "amount"), eventSource);
        define("condition", "event-cancelled", "判断当前伤害或治疗是否已取消", "boolean", "change", List.of(), expected);
        define("condition", "damage-tag", "检查本次伤害的标签", "boolean", "hit", List.of(), damageTag, expected);
        define("condition", "skill-exists", "检查当前定义中是否存在指定技能", "boolean", "any", List.of(),
                required("skill", "skill-id", "id"), expected);
        define("condition", "damage-cause", "匹配原版伤害原因", "boolean", "hit", List.of(),
                required("cause", "kill|world-border|contact|entity-attack|entity-sweep-attack|projectile|suffocation|fall|fire|fire-tick"
                        + "|melting|lava|drowning|block-explosion|entity-explosion|void|lightning|suicide|starvation|poison|magic|wither"
                        + "|falling-block|thorns|dragon-breath|fly-into-wall|hot-floor|campfire|cramming|dryout|freeze|sonic-boom|custom", "cause"));
        define("condition", "health-crossing", "从高于阈值降至阈值以内", "boolean", "hurt", List.of(),
                required("percent", "percent", "%"), optional("comparison", "le|lt", "operator", "le"));
        define("condition", "phase", "判断施法者当前阶段", "boolean", "any", List.of(), required("equals", "integer", "index"));
        val subject = optional("subject", "caster|trigger|current-target|parent|owner|highest-threat|selected", "entity", "caster");
        define("action", "set-raider-patrol", "将指定袭击者的巡逻点设为选中位置所在方块", "void", "any", List.of("selector"), subject);
        val comparison = required("comparison", "eq|ne|lt|le|gt|ge", "operator");
        val state = required("property", "caster|player|monster|managed|visible|has-target|has-parent|parent-alive|has-owner|parent|owner"
                        + "|child|sibling|mounted|has-passenger|has-ai|has-gravity|invulnerable|on-ground|in-liquid"
                        + "|in-water|moving|burning|frozen|leashed|gliding|climbing|sleeping|swimming|baby|tamed|sitting"
                        + "|angry|saddled|sheared|charged|primed|raider-leader|pollinated|sprinting|crouching|blocking"
                        + "|raider-can-join|goat-horn|using-item|using-spyglass|projectile-hittable"
                        + "|flying|survival|offhand|day|night|raining|sunny|thundering", "state");
        val metric = required("property", "health|max-health|health-percent|absorption|distance|altitude|x|y|z|x-diff|y-diff|z-diff|yaw|pitch"
                        + "|block-x|block-y|block-z|view-angle|age-ticks|velocity|motion-x|motion-y|motion-z|forward-speed|fall-distance"
                        + "|world-time|moon-phase|light|block-light|sky-light|farmland-moisture|experience-level|experience-progress|level|spawner-players"
                        + "|player-kills|food-level|saturation|size|threat|contribution|distance-squared|temperature|attack-cooldown", "metric");
        val match = required("property", "world|dimension|biome|uuid|entity-type|mob-type|faction|name|game-mode|last-damage-cause|on-block"
                        + "|in-block|block-above|main-hand|off-hand|stance|last-signal|mob-color|spawner|spawn-reason|tag|permission|potion", "key");
        val number = required("value", "number", "value");
        val text = required("value", "text", "text");
        val clockProperty = optional("property", "charges|capacity|recharge|cooldown", "skill-state", "cooldown");
        val inputSubject = optional("subject", subject.getKind() + "|candidate", "entity", "caster");
        define("input", "evaluator", "用 NeigeItems Evaluator 读取动态值，仅使用可信配置", "value", "any", List.of(),
                required("kind", "number|text|boolean", "type"), required("value", "evaluator", "NeigeItems"));
        define("input", "literal", "直接读取固定数值、文本或布尔值", "value", "any", List.of(),
                required("value", "scalar", "value"));
        define("input", "metric", "读取实体数值", "number", "any", List.of(), inputSubject, metric);
        define("input", "state", "读取实体状态", "boolean", "any", List.of(), inputSubject, state);
        define("input", "text", "读取实体文本字段", "string", "any", List.of(), inputSubject,
                required("property", match.getKind().replace("|tag|permission|potion", ""), "field"));
        define("input", "event-amount", "读取结算中的伤害或治疗量，减免快照仅限伤害", "number", "change", List.of(), eventSource);
        define("input", "event-cancelled", "读取当前伤害或治疗的取消状态", "boolean", "change", List.of());
        define("input", "attribute", "读取属性值，默认计入修饰符和附属接管", "number", "any", List.of(), inputSubject,
                required("name", String.join("|", MobTypes.ATTRIBUTES), "attribute"), optional("base", "boolean", "flag", false));
        define("input", "equipment", "读取指定槽位的材质、数量或 NeigeItems 编号", "value", "any", List.of(),
                inputSubject, slot, required("property", "material|amount|item-id", "field"));
        val enchantment = required("enchantment", "enchantment", "key");
        define("input", "enchantment-level", "读取指定槽位或六槽合计的附魔等级", "number", "any",
                List.of(), inputSubject, slots, enchantment);
        val material = optional("material", "material", "key", null);
        val item = optional("item", "item", "NeigeItems", null);
        define("condition", "wearing", "检查装备槽位，material 与 item 二选一", "boolean", "any",
                List.of(), subject, slot, material, item, expected);
        define("filter", "wearing", "筛选装备槽位，material 与 item 二选一", "boolean", "any",
                List.of(), slot, material, item, expected);
        val levelComparison = optional("comparison", comparison.getKind(), "operator", "gt");
        val levelValue = optional("value", "nonnegative", "level", 0);
        define("condition", "enchantment-level", "比较指定槽位或六槽合计的附魔等级", "boolean", "any",
                List.of(), subject, slots, enchantment, levelComparison, levelValue);
        define("filter", "enchantment-level", "按指定槽位或六槽合计的附魔等级过滤", "boolean", "any",
                List.of(), slots, enchantment, levelComparison, levelValue);
        define("input", "skill-state", "读取充能和冷却", "number", "any", List.of(), inputSubject, clock, clockProperty);
        define("input", "aura-stacks", "按 id 或 tag 读取光环层数", "number", "any", List.of(), inputSubject, auraId, auraTag);
        define("input", "variable", "读取已声明的标量变量或默认值", "value", "any", List.of(), inputSubject,
                required("variable", "variable", "id"), spawner);
        define("input", "context", "读取当前技能上下文", "value", "any", List.of(), required("property",
                "event|signal|target-count|threat-count|phase|level|origin-x|origin-y|origin-z|origin-world|epoch-seconds", "context"));
        define("input", "random", "读取一次随机数或随机 UUID", "value", "any", List.of(),
                required("kind", "integer|decimal|uuid", "type"), optional("min", "coordinate", "inclusive", 0),
                optional("max", "coordinate", "bound", 1));
        for (val category : List.of("condition", "filter")) {
            define(category, "compare-inputs", "比较 inputs.left 和 inputs.right，empty 与 not-empty 只读取左侧文本",
                    "boolean", "any", List.of("inputs"), required("comparison", "eq|ne|lt|le|gt|ge|empty|not-empty|contains", "operator"));
        }
        val pattern = required("pattern", "signal-pattern", "regex");
        define("condition", "last-signal", "用正则全串匹配对象最近收到的信号", "boolean", "any", List.of(), subject, pattern);
        define("filter", "last-signal", "用正则全串匹配候选怪物最近收到的信号", "boolean", "any", List.of(), pattern);
        define("condition", "skill-state", "检查技能层数、下层恢复或冷却剩余刻数", "boolean", "any",
                List.of(), subject, clock, clockProperty, comparison, number);
        define("filter", "skill-state", "按技能状态过滤候选怪物", "boolean", "any",
                List.of(), clock, clockProperty, comparison, number);
        define("condition", "state", "按对象判断实体状态", "boolean", "any", List.of(), subject, state, expected);
        define("filter", "state", "按候选实体状态过滤", "boolean", "any", List.of(), state, expected);
        define("condition", "faction", "判断对象是否属于指定阵营", "boolean", "any", List.of(), subject,
                required("name", "text", "group"), expected);
        define("filter", "faction", "按候选实体阵营过滤", "boolean", "any", List.of(),
                required("name", "text", "group"), expected);
        val comparisonFactionSubject = optional("subject", "trigger|current-target|parent|owner|highest-threat|selected", "entity", "current-target");
        define("condition", "same-faction", "判断对象是否与施法者属于同一阵营", "boolean", "any", List.of(), comparisonFactionSubject, expected);
        define("filter", "same-faction", "按候选实体是否与施法者同阵营过滤", "boolean", "any", List.of(), expected);
        define("condition", "metric", "按对象比较实体数值", "boolean", "any", List.of(), subject, metric, comparison, number);
        define("filter", "metric", "按候选实体数值过滤", "boolean", "any", List.of(), metric, comparison, number);
        define("condition", "match", "按对象匹配文本、标签、权限或药水", "boolean", "any", List.of(), subject, match, text, expected);
        define("filter", "match", "按候选实体匹配文本、标签、权限或药水", "boolean", "any", List.of(), match, text, expected);
        define("condition", "aura-stacks", "按 id 或 tag 比较光环层数", "boolean", "any", List.of(), subject, auraId, auraTag, comparison, number);
        define("filter", "aura-stacks", "按 id 或 tag 过滤光环层数", "boolean", "any", List.of(), auraId, auraTag, comparison, number);
        define("condition", "variable-set", "判断变量是否有未过期的显式值", "boolean", "any", List.of(),
                required("variable", "variable", "id"), spawner, expected);
        define("condition", "target-count", "比较过滤和限量后的实体数", "boolean", "any",
                List.of("selector", "filters"), comparison, number);
        define("condition", "chance", "按零到一的概率通过", "boolean", "any", List.of(), required("probability", "probability", "ratio"));
        define("condition", "any", "任一子条件满足", "boolean", "any", List.of("conditions"));
        define("condition", "all", "全部子条件满足", "boolean", "any", List.of("conditions"));
        define("condition", "none", "全部子条件不满足", "boolean", "any", List.of("conditions"));
        define("condition", "in-combat", "仇恨表中是否有可用目标", "boolean", "any", List.of(),
                optional("equals", "boolean", "expected", true));
        define("condition", "child-count", "比较仍在场的直接子代数量", "boolean", "any", List.of(),
                required("comparison", "eq|ne|lt|le|gt|ge", "operator"), required("value", "count", "entities"));
        define("selector", "highest-threat", "选择最高仇恨的有效目标", "entities", "any", List.of());
        define("selector", "trigger", "选择攻击者或信号发送者", "entities", "sender", List.of());
        define("selector", "parent", "选择直接召唤者", "entities", "any", List.of());
        define("selector", "owner", "选择召唤时指定的主人", "entities", "any", List.of());
        define("selector", "children", "选择存活的直接子代", "entities", "any", List.of());
        define("selector", "selected", "取上层 with-targets 中仍有效的实体", "entities", "any", List.of());
        define("selector", "caster", "选择施法者", "entities", "any", List.of());
        define("selector", "current-target", "当前追击目标", "entities", "any", List.of());
        define("selector", "siblings", "选择父实体的其他直接子代", "entities", "any", List.of());
        define("selector", "vehicle", "选择当前乘坐的生物", "entities", "any", List.of());
        define("selector", "passengers", "选择直接乘客中的生物", "entities", "any", List.of());
        define("selector", "target-of-target", "选择当前追击目标正在追击的对象", "entities", "any", List.of());
        define("selector", "by-uuid", "选择当前世界可达的存活实体", "entities", "any", List.of(),
                required("id", "uuid", "uuid"));
        define("selector", "threat-table", "按仇恨排序或随机抽取，先过滤再限量", "entities", "any", List.of(),
                optional("order", "highest|lowest|random", "priority", "highest"), optional("limit", "limit", "entities", 128));
        val x = required("x", "coordinate", "block");
        val y = required("y", "coordinate", "block");
        val z = required("z", "coordinate", "block");
        define("condition", "origin-location", "按方块或精确坐标检查技能原点", "boolean", "any", List.of(),
                x, y, z, optional("exact", "boolean", "flag", false));
        spatial("distance-to", "比较对象脚底到单点选择器的三维距离", subject, List.of("selector"),
                comparison, required("value", "nonnegative", "block"));
        spatial("cuboid", "检查对象脚底是否位于长方体内，含下界不含上界", subject, List.of(),
                required("x1", "coordinate", "block"), required("y1", "coordinate", "block"), required("z1", "coordinate", "block"),
                required("x2", "coordinate", "block"), required("y2", "coordinate", "block"), required("z2", "coordinate", "block"),
                optional("relative", "boolean", "flag", false), expected);
        spatial("bounding-box-overlap", "比较施法者与对象的碰撞箱，可沿朝向水平偏移", subject, List.of(),
                optional("forward", "offset", "block", 0), expected);
        spatial("origin-visible", "检查对象能否看到技能原点", subject, List.of(), expected);
        val center = optional("center", "origin|caster|trigger|current-target|parent|owner|selected|world-spawn|caster-spawn", "point", "origin");
        val direction = optional("direction", "facing|trigger|current-target|selected", "axis", "facing");
        val angle = optional("angle", "angle", "degrees", 90);
        val inner = optional("inner-radius", "stop-distance", "block", 0);
        val outer = required("radius", "radius", "block");
        define("selector", "nearby", "范围内去重，过滤后按距离和 UUID 排序", "entities", "any", List.of(),
                outer, center, optional("shape", "sphere|ring|cone|line", "shape", "sphere"),
                inner, direction, angle, optional("half-width", "radius", "block", 1),
                optional("limit", "limit", "entities", 32), optional("order", "nearest|farthest", "distance", "nearest"));
        define("selector", "location", "选取当前世界的绝对坐标，可限定世界名", "position", "any", List.of(),
                x, y, z, optional("world", "text", "name", null));
        define("selector", "chunk-positions", "在附近已加载且属于本区的区块重复中心的方块坐标", "positions", "any", List.of(),
                center, required("chunk-radius", "chunk-radius", "chunk"));
        define("selector", "spawner", "获取本区域内已加载的刷怪点中心", "position", "any", List.of(),
                required("spawner", "spawner", "point"));
        define("selector", "position", "按中心、速度、朝向和世界坐标偏移取点", "position", "any", List.of(),
                center, optional("anchor", "feet|eyes|floor", "point", "feet"), optional("forward", "offset", "block", 0),
                optional("predict-ticks", "count", "tick", 0),
                optional("x", "offset", "block", 0), optional("y", "offset", "block", 0), optional("z", "offset", "block", 0));
        define("selector", "formation", "在指定中心生成一组召唤位置", "positions", "any", List.of(),
                required("shape", "ring|arc|line|sphere|disc|cone|rectangle", "shape"),
                required("points", "points", "count"), outer, center, inner, direction, angle,
                optional("half-width", "radius", "block", 1), optional("y", "offset", "block", 0));
        define("filter", "visible", "检查施法者对目标的原版视线", "boolean", "any", List.of(),
                optional("equals", "boolean", "expected", true));
        define("filter", "managed", "判断目标是否为本插件怪物", "boolean", "any", List.of(),
                optional("equals", "boolean", "expected", true));
        define("filter", "entity-type", "匹配原版实体编号", "boolean", "any", List.of(),
                required("name", "player|armor-stand|" + String.join("|", MobTypes.IDS), "key"));
        define("filter", "mob-type", "匹配本插件怪物定义", "boolean", "any", List.of(), required("mob", "mob", "id"));
        define("filter", "tag", "匹配实体记分板标签", "boolean", "any", List.of(), required("name", "text", "tag"));
        define("filter", "alive", "保留存活目标", "boolean", "any", List.of());
        define("filter", "exclude-self", "排除施法者", "boolean", "any", List.of());
        define("filter", "player", "只保留玩家", "boolean", "any", List.of());
        define("filter", "exclude-trigger", "排除触发者", "boolean", "any", List.of());
        define("variable", "number", "声明数值变量", "number", "any", List.of(),
                required("scope", "cast|mob|player|spawner|world|server", "owner"),
                required("lifetime", "instance|session|persistent", "lifetime"),
                optional("default", "number", "value", 0.0),
                optional("ttl", "duration", "ms|s|m|h", null), optional("storage", "local|shared", "backend", null));
        for (val type : List.of("text", "boolean")) {
            define("variable", type, type.equals("text") ? "声明文本变量" : "声明布尔变量", type, "any", List.of(),
                    required("scope", "cast|mob|player|spawner|world|server", "owner"),
                    required("lifetime", "instance|session|persistent", "lifetime"),
                    optional("default", type, "value", type.equals("text") ? "" : false),
                    optional("ttl", "duration", "ms|s|m|h", null), optional("storage", "local|shared", "backend", null));
        }
        for (val type : List.of("fixed", "area", "natural")) {
            val options = new ArrayList<>(List.of(optional("mob", "mob", "id", null),
                    optional("pool", "mob-pool", "id:weight", null), required("world", "text", "name"),
                    required("x", "coordinate", "block"), required("y", "coordinate", "block"), required("z", "coordinate", "block"),
                    optional("group", "text", "budget-id", null), optional("capacity", "limit", "points", 1),
                    optional("cost", "limit", "points", 1), optional("cooldown", "duration", "ms|s|m|h", null),
                    optional("leash", "range", "block", null)));
            if (!type.equals("fixed")) options.add(required("radius", "radius", "block"));
            if (!type.equals("natural")) {
                options.add(optional("activation", "nearby|always|manual", "trigger", "nearby"));
                options.add(optional("player-radius", "radius", "block", 24));
                options.add(optional("interval", "ticks", "tick", 100));
                options.add(optional("batch", "stacks", "entities", 1));
            } else options.add(optional("source", String.join("|", MobTypes.IDS), "base", "zombie"));
            options.add(optional("level", "positive", "level", null));
            options.add(optional("active", "boolean", "enabled", true));
            options.add(optional("scaling-range", "radius", "block", 32));
            options.add(optional("level-per-player", "nonnegative", "level", 0));
            options.add(optional("world-scaling", "boolean", "flag", false));
            options.add(optional("world-scale-base", "number", "level", 0.0));
            options.add(optional("world-scale-per-blocks", "positive", "blocks", null));
            options.add(optional("world-scale-below-zero", "number", "level", 0.0));
            define("spawner", type, "固定点、区域随机或自然生物替换，mob 和 pool 二选一", "spawn-request",
                    "any", List.of("conditions"), options.toArray(Parameter[]::new));
        }
        define("spawner", "encounter", "按世界、配置与队伍或房间编号组合一次遭遇", "encounter", "any", List.of(),
                required("world", "text", "name"), required("waves", "waves", "ordered"),
                optional("ambush", "spawner", "point", null), optional("reinforcement", "spawner", "point", null),
                optional("alert-high", "percent", "points", 80), optional("alert-low", "percent", "points", 40));
        define("wave", "wave", "达到普通击杀门槛且精英死亡后进入下一波", "wave", "any", List.of(),
                required("point", "spawner", "point"), optional("count", "stacks", "entities", 1),
                optional("kills", "stacks", "entities", null), optional("elite", "spawner", "point", null));
        for (val category : List.of("action", "condition", "selector", "filter")) {
            val result = switch (category) {
                case "action" -> "void";
                case "selector" -> "entities|position";
                default -> "boolean";
            };
            define(category, "js", "编译服务端 JS 表达式或 IIFE，默认仅可用上下文 API，java 模式授予完整 Java 权限", result, "any", List.of("inputs"),
                    required("content", "javascript", "source"), optional("mode", "api|java", "access", "api"));
            define(category, "extension", "调用已注册的 Java 扩展", result, "any", List.of("inputs"),
                    required("id", "text", "namespace:name"), optional("argument", "extension-argument", "text|map", null));
        }
    }

    private static void spatial(@NonNull String type, @NonNull String description, @NonNull Parameter subject,
                                @NonNull List<String> children, @NonNull Parameter... parameters) {
        val condition = new Parameter[parameters.length + 1];
        condition[0] = subject;
        System.arraycopy(parameters, 0, condition, 1, parameters.length);
        define("condition", type, description, "boolean", "any", children, condition);
        define("filter", type, description, "boolean", "any", children, parameters);
    }

    private static @NonNull Parameter required(@NonNull String name, @NonNull String kind, @NonNull String unit) {
        return new Parameter(name, kind, unit, null, true);
    }

    private static @NonNull Parameter optional(@NonNull String name, @NonNull String kind, @NonNull String unit,
                                                @Nullable Object value) {
        return new Parameter(name, kind, unit, value, false);
    }

    private static void define(@NonNull String category, @NonNull String type, @NonNull String description,
                               @NonNull String returns, @NonNull String event, @NonNull List<String> children,
                               @NonNull Parameter... parameters) {
        val fields = new ArrayList<>(List.of("type"));
        if (parameters.length > 0) fields.add("params");
        if (category.equals("action")) fields.add("conditions");
        fields.addAll(children);
        val required = new ArrayList<>(List.of("type"));
        for (val parameter : parameters) {
            if (parameter.isRequired()) {
                required.add("params");
                break;
            }
        }
        if (children.contains("selector") && !type.equals("dispel")) required.add("selector");
        if (type.equals("compare-inputs")) required.add("inputs");
        if (category.equals("condition") && children.contains("conditions")) required.add("conditions");
        if (category.equals("ai")) required.add("goals");
        if (type.equals("wait-until")) required.add("until");
        if (type.equals("wait-until") || type.equals("charges")) required.add("actions");
        if (List.of("sequence", "delay", "with-targets", "choose", "first-match").contains(type)) required.add("actions");
        SPECS.put(category + "/" + type, new Spec(category, type, description, returns, event,
                List.copyOf(fields), List.copyOf(required), List.of(parameters)));
    }

    public static @Nullable Spec find(@NonNull String category, @NonNull String type) {
        return SPECS.get(category + "/" + type);
    }

    public static @NonNull List<String> names(@Nullable String category) {
        return SPECS.values().stream().filter(it -> category == null || category.equals(it.getCategory()))
                .map(it -> category == null ? it.getCategory() : it.getType()).distinct().toList();
    }

    public static @NonNull JsonObject describe(@Nullable String category, @Nullable String type) {
        val entries = SPECS.values().stream().filter(it -> category == null || category.equals(it.getCategory()))
                .filter(it -> type == null || type.equals(it.getType())).toList();
        val result = new JsonObject();
        result.addProperty("status", entries.isEmpty() ? "failed" : "passed");
        if (entries.isEmpty()) result.addProperty("code", "UNKNOWN_NODE");
        result.add("platforms", JSON.toJsonTree(List.of("26.3-paper", "26.3-folia", "1.20.1-paper")));
        result.add("directories", JSON.toJsonTree(DefinitionCompiler.DIRS));
        result.add("equipment-slots", JSON.toJsonTree(SLOTS));
        result.add("attributes", JSON.toJsonTree(MobTypes.ATTRIBUTES));
        result.add("mob-options", JSON.toJsonTree(DefinitionCompiler.OPTIONS));
        result.add("path-costs", JSON.toJsonTree(DefinitionCompiler.TERRAIN));
        result.add("javascript", JSON.toJsonTree(ScriptProgram.describe()));
        result.add("extensions", SkillExtensions.describe());
        val plugin = NeigeMobsPlugin.getInstance();
        if (plugin != null) result.add("ai-goals", plugin.getMobs().getGoals().describe());
        result.addProperty("drop-list", "每列表最多 32 项，含引用一次最多处理 64 项。物品数量 1..64，经验 1..32767。见 describe drop 和 drop-table");
        result.addProperty("weight", "weighted.drops 和 choose.actions 的子项与 type 同级，支持 NeigeItems Evaluator。默认 1，0 跳过，不可混用 params.weights");
        result.addProperty("evaluator", "支持掉落权重、概率、数量，技能动作、条件、过滤器与选择器的运行时数值及 message、title。使用 <level>、<phase> 或 js: 表达式。仅限可信配置，预演不执行");
        result.add("limits", JSON.toJsonTree(Map.of("radius", "0 < r <= 32", "limit", "1..128", "priority", "0..255",
                "offset", "-32..32", "speed", "0..16", "velocity", "-4..4",
                "ticks", "1..1200", "stacks", "1..8", "projectile-speed", "0.25..32", "range", "0 < r <= 128")));
        val lifetimes = new LinkedHashMap<String, List<String>>();
        lifetimes.put("cast", List.of("instance"));
        for (val scope : List.of("mob", "world", "server", "spawner", "player")) {
            lifetimes.put(scope, List.of("instance", "session", "persistent"));
        }
        result.add("variable-lifetimes", JSON.toJsonTree(lifetimes));
        result.add("player-persistent-storage", JSON.toJsonTree(Map.of("default", "local", "options", List.of("local", "shared"))));
        result.add("variable-operations", JSON.toJsonTree(List.of("get", "getOrDefault", "set", "add", "compareAndSet", "remove",
                "getValue", "getValueOrDefault", "setValue", "compareAndSetValue")));
        result.add("mob-skills", JSON.toJsonTree(Map.of("category", "action", "required-trigger", DefinitionCompiler.EVENTS,
                "signal-requires", "signal", "timer-requires", "interval", "optional", List.of("cooldown-ticks"),
                "sender", DefinitionCompiler.SENDERS, "death-actions", DefinitionCompiler.DEATH_ACTIONS,
                "change", DefinitionCompiler.CHANGES, "hit", List.of("before-attack", "before-damage"),
                "intercept-actions", DefinitionCompiler.INTERCEPT_ACTIONS)));
        result.add("mob-ai", JSON.toJsonTree(Map.of("category", "ai", "goals", "goal", "max-goals", 32,
                "event", "ai", "behavior-requires-one-of", List.of("on-start", "actions", "on-stop"))));
        result.add("built-in-variables", JSON.toJsonTree(Map.of("neigemobs:phase",
                Map.of("scope", "mob", "lifetime", "persistent", "default", 1, "type", "integer"))));
        result.add("nodes", JSON.toJsonTree(entries));
        return result;
    }
}
