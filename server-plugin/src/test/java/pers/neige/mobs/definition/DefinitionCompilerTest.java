package pers.neige.mobs.definition;

import java.util.List;
import java.util.Map;
import lombok.val;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DefinitionCompilerTest {
    @Test
    void checksEvaluatorFieldsWithoutGivingPreviewsServerAccess() {
        val text = """
                test:actor:
                  type: cow
                  skills:
                    - trigger: hurt
                      type: choose
                      actions:
                        - type: damage
                          weight: '<phase>'
                          inputs:
                            bonus: {type: literal, params: {value: 2}}
                          params: {amount: 'js: global.level + global.inputs.get("bonus")'}
                          conditions:
                            - {type: chance, params: {probability: '<phase>'}}
                          selector: {type: nearby, params: {radius: '<level>'}}
                        - type: set-name
                          weight: 0
                          params: {message: 'Level <level>'}
                    - trigger: hurt
                      type: set-value
                      params: {variable: 'test:label', value: 'js: global.event'}
                """;
        val result = DefinitionCompiler.compile(Map.of("mobs/test.yml", text, "variables/label.yml",
                "test:label: {type: text, params: {scope: mob, lifetime: instance}}"), Map.of());
        assertNotNull(result.getDefinitions(), result.getReport()::toString);
        assertEquals("unverified", result.getReport().get("status").getAsString());
        assertEquals(6, result.getReport().getAsJsonArray("full-java-access").size());
        val preview = pers.neige.mobs.combat.HalfHealth.preview(result.getDefinitions(), "test:actor");
        assertEquals("unverified", preview.get("status").getAsString(), preview::toString);
        assertTrue(preview.toString().contains("UNVERIFIED_EVALUATOR"));
    }

    @Test
    void keepsInputTypesAndStructuralChecksForEvaluators() {
        val left = "{type: evaluator, params: {kind: number, value: '<level>'}}";
        val compare = "type: compare-inputs\nparams: {comparison: eq}\ninputs: {left: " + left +
                ", right: {type: literal, params: {value: 5}}}";
        val report = DefinitionCompiler.checkNode("condition", "hurt", compare, null);
        assertEquals("unverified", report.get("status").getAsString(), report::toString);
        val wrong = DefinitionCompiler.checkNode("condition", "hurt", compare.replace("kind: number", "kind: text"), null);
        assertTrue(wrong.toString().contains("INPUT_TYPE"), wrong::toString);
        val weighted = DefinitionCompiler.checkNode("action", "hurt",
                "type: choose\nactions: [{type: set-phase, weight: '<input-priority>', " +
                        "inputs: {priority: " + left + "}, params: {phase: 2}}]", null);
        assertEquals("unverified", weighted.get("status").getAsString(), weighted::toString);
        assertEquals(2, weighted.getAsJsonArray("full-java-access").size());
        for (val invalid : List.of("type: cast\nparams: {skill: '<level>'}",
                "type: set-value\nparams: {variable: 'test:label', value: 'js: ('}",
                "type: sequence\nactions: [{type: clear-target, weight: 1}]",
                "type: choose\nparams: {weights: [1]}\nactions: [{type: clear-target, weight: 2}]",
                "type: set-phase\nparams: {phase: 'raw: 1.5'}")) {
            assertEquals("failed", DefinitionCompiler.checkNode("action", "hurt", invalid, null).get("status").getAsString(), invalid);
        }
    }

    @Test
    void verifiesStanceTemplatesAndSignalPatternsAtCompileTime() {
        for (val pattern : List.of("[", "x".repeat(129))) {
            val report = DefinitionCompiler.checkNode("filter", "hurt",
                    "type: last-signal\nparams: {pattern: '" + pattern + "'}", null);
            assertEquals("failed", report.get("status").getAsString());
            assertTrue(report.toString().contains("params.pattern"), report::toString);
        }
        val bad = DefinitionCompiler.checkNode("action", "hurt",
                "type: set-stance\nparams: {message: '{missing}'}\nselector: {type: caster}\n"
                        + "inputs: {label: {type: text, params: {property: stance}}}", null);
        assertTrue(bad.toString().contains("INPUT_REFERENCE"), bad::toString);
        val valid = DefinitionCompiler.checkNode("condition", "hurt",
                "type: last-signal\nparams: {subject: trigger, pattern: 'guard-(left|right)'}", null);
        assertEquals("passed", valid.get("status").getAsString(), valid::toString);
    }

    @Test
    void compareInputsRejectsWrongArityTypeAndSubjectBeforePublishing() {
        val text = "{type: literal, params: {value: '5'}}";
        val number = "{type: metric, params: {property: health}}";
        val flag = "{type: state, params: {property: managed}}";
        for (val bad : List.of("eq}, inputs: {left: " + number + "}",
                "eq}, inputs: {left: " + number + ", right: " + text + "}",
                "lt}, inputs: {left: " + flag + ", right: " + flag + "}",
                "contains}, inputs: {left: " + number + ", right: " + number + "}",
                "empty}, inputs: {left: " + flag + "}",
                "empty}, inputs: {left: " + text + ", right: " + text + "}",
                "empty}, inputs: {left: {type: text, params: {subject: candidate, property: name}}}")) {
            val report = DefinitionCompiler.checkNode("condition", "hurt",
                    "type: compare-inputs\nparams: {comparison: " + bad, null);
            assertEquals("failed", report.get("status").getAsString(), bad);
        }
        val result = DefinitionCompiler.compile(Map.of("variables/text.yml", """
                # 文本变量不能和数字比较。
                test:label: {type: text, params: {scope: mob, lifetime: persistent}}
                """, "skills/check.yml", """
                # 仅用于检查配置。
                test:check:
                  # 停止技能。
                  type: cancel
                  # 检查声明类型。
                  conditions:
                    # 比较两个输入。
                    - type: compare-inputs
                      # 比较符。
                      params: {comparison: eq}
                      # 两个操作数。
                      inputs:
                        # 文本。
                        left: {type: variable, params: {variable: test:label}}
                        # 数值。
                        right: {type: literal, params: {value: 5}}
                """), Map.of());
        assertNull(result.getDefinitions());
        assertTrue(result.getReport().toString().contains("INPUT_TYPE"), result.getReport()::toString);
    }

    @Test
    void rejectsUnpairedSurrogatesInTextDefaultsAndScalarAssignments() {
        val result = DefinitionCompiler.compile(Map.of("variables/text.yml", """
                # 怪物持久文本的默认值含单独的高代理项。
                test:label: {type: text, params: {scope: mob, lifetime: persistent, default: "\\uD800"}}
                """, "skills/assign.yml", """
                # 结构化动作写入单独的低代理项。
                test:assign: {type: set-value, params: {variable: test:label, value: "\\uDC00"}}
                """), Map.of());
        val report = result.getReport().toString();
        assertNull(result.getDefinitions(), report);
        assertTrue(report.contains("INVALID_TEXT") && report.contains("INVALID_SCALAR"), report);
        val valid = DefinitionCompiler.checkNode("variable", "any",
                "type: text\nparams: {scope: mob, lifetime: persistent, default: \"\\uD83D\\uDE00\"}", null);
        assertEquals("passed", valid.get("status").getAsString(), valid::toString);
    }

    @Test
    void rejectsInvalidTypedWritesAndInvalidNumericOperationsBeforePublishing() {
        for (val action : List.of(
                "type: set-value, params: {variable: test:label, value: true}",
                "type: set-value, params: {variable: test:flag, value: yes}",
                "type: add-variable, params: {variable: test:flag, value: 3}",
                "type: threat, params: {mode: divide, value: 0}, selector: {type: trigger}")) {
            val result = DefinitionCompiler.compile(Map.of("variables/data.yml", """
                    test:label: {type: text, params: {scope: mob, lifetime: persistent}}
                    test:flag: {type: boolean, params: {scope: mob, lifetime: persistent}}
                    """, "mobs/test.yml", "test:mob: {type: zombie, skills: [{trigger: hurt, " + action + "}]}"), Map.of());
            assertNull(result.getDefinitions(), action);
            assertTrue(result.getReport().toString().contains("mobs/test.yml"));
        }
    }

    @Test
    void aiNodesCheckControlAndTriggerContext() {
        val plan = """
                # 原版基类。
                type: cow
                # 替换策略。
                ai:
                  # 追加至已有行为。
                  type: append
                  # 目标列表。
                  goals:
                    # 自定义移动目标。
                    - type: behavior
                      # 调度参数。
                      params:
                        # 同时占用移动与视线。
                        control: move-look
                        # 最高优先级。
                        priority: 0
                      # 停止时动作。
                      on-stop:
                        # 伤害动作。
                        - type: damage
                          # 伤害参数。
                          params:
                            # 伤害量。
                            amount: 1
                          # 施法对象。
                          selector:
                            # 当前目标。
                            type: current-target
                """;
        assertEquals("passed", DefinitionCompiler.checkNode("mob", "hurt", plan, null).get("status").getAsString());
        for (val change : Map.of("move-look", "foo", "priority: 0", "priority: 256", "current-target", "trigger",
                "on-stop", "on-stopp").entrySet()) {
            val bad = DefinitionCompiler.checkNode("mob", "hurt", plan.replace(change.getKey(), change.getValue()), null);
            assertEquals("failed", bad.get("status").getAsString(), bad::toString);
            assertTrue(bad.toString().contains("ai.goals"), bad::toString);
        }
        assertTrue(DefinitionCompiler.checkNode("goal", "hurt", "type: behavior", null).toString().contains("EMPTY_BEHAVIOR"));
        assertTrue(NodeCatalog.describe("goal", "behavior").toString().contains("on-start"));
    }

    @Test
    void compilesLevelStateAndRejectsInvalidOperations() {
        val mob = DefinitionCompiler.checkNode("mob", "hurt", """
                type: zombie
                params:
                  level: 4
                skills:
                  - trigger: hurt
                    type: set-level
                    params:
                      mode: add
                      value: 1
                """, null);
        assertEquals("passed", mob.get("status").getAsString(), mob::toString);
        val action = DefinitionCompiler.checkNode("action", "hurt", """
                type: set-level
                params:
                  mode: divide
                  value: 2
                """, null);
        assertEquals("passed", action.get("status").getAsString(), action::toString);
        val invalid = DefinitionCompiler.checkNode("action", "hurt", """
                type: set-level
                params:
                  mode: reset
                  value: 2
                """, null);
        assertEquals("failed", invalid.get("status").getAsString(), invalid::toString);
    }

    @Test
    void compilesPerLevelAttributeModifiers() {
        val valid = DefinitionCompiler.checkNode("mob", "hurt", """
                type: zombie
                params:
                  level: 4
                  attributes:
                    attack-damage: 10
                  level-modifiers:
                    max-health: 5
                    attack-damage: 2
                """, null);
        assertEquals("passed", valid.get("status").getAsString(), valid::toString);
        val invalid = DefinitionCompiler.checkNode("mob", "hurt", """
                type: zombie
                params:
                  level-modifiers:
                    unknown-attribute: 2
                """, null);
        assertEquals("failed", invalid.get("status").getAsString(), invalid::toString);
        assertTrue(invalid.toString().contains("UNKNOWN_FIELD"), invalid::toString);
    }

    @Test
    void rejectsOverflowOfBasePlusLevelIncrement() {
        val result = DefinitionCompiler.checkNode("mob", "hurt", """
                # 受测怪物。
                type: zombie
                # 属性参数。
                params:
                  # 加成一次。
                  level: 2
                  # 有限的初始属性。
                  attributes:
                    # 单独可表示。
                    attack-damage: 1.0e+308
                  # 每级增加量。
                  level-modifiers:
                    # 与初始属性相加后溢出。
                    attack-damage: 1.0e+308
                """, null);
        assertTrue(result.toString().contains("INVALID_LEVEL_ATTRIBUTE"), result::toString);
        assertTrue(result.toString().contains("params.level-modifiers.attack-damage"), result::toString);
    }

    @Test
    void compilesThreatTablePolicy() {
        val valid = DefinitionCompiler.checkNode("mob", "hurt", """
                type: zombie
                params:
                  threat-use-damage-taken: true
                  threat-decay-unreachable: true
                  threat-max-distance: 40
                  threat-drop-ticks: 20
                """, null);
        assertEquals("passed", valid.get("status").getAsString(), valid::toString);
        val invalid = DefinitionCompiler.checkNode("mob", "hurt", """
                type: zombie
                params:
                  threat-max-distance: 0
                """, null);
        assertEquals("failed", invalid.get("status").getAsString(), invalid::toString);
        assertTrue(invalid.toString().contains("INVALID_NUMBER"), invalid::toString);
    }

    @Test
    void compilesFactionAndRejectsBlankFaction() {
        val valid = DefinitionCompiler.checkNode("mob", "hurt", """
                type: zombie
                params:
                  faction: guard
                """, null);
        assertEquals("passed", valid.get("status").getAsString(), valid::toString);
        val invalid = DefinitionCompiler.checkNode("mob", "hurt", """
                type: zombie
                params:
                  faction: ""
                """, null);
        assertEquals("failed", invalid.get("status").getAsString(), invalid::toString);
        assertTrue(invalid.toString().contains("EXPECTED_STRING"), invalid::toString);
    }

    @Test
    void compilesAttributeModifiersAndRejectsUnknownOperation() {
        val valid = DefinitionCompiler.checkNode("action", "hurt", """
                type: attribute-modifier
                params:
                  name: armor
                  operation: add-number
                  id: sample:armor
                  amount: 3
                  duration: 20
                selector:
                  type: caster
                """, null);
        assertEquals("passed", valid.get("status").getAsString(), valid::toString);
        val invalid = DefinitionCompiler.checkNode("action", "hurt", """
                type: attribute-modifier
                params:
                  name: armor
                  operation: replace
                  id: sample:armor
                  amount: 3
                selector:
                  type: caster
                """, null);
        assertEquals("failed", invalid.get("status").getAsString(), invalid::toString);
        assertTrue(invalid.toString().contains("INVALID_OPTION"), invalid::toString);
    }

    @Test
    void distinguishesBlankIdentifiersFromTextValues() {
        val blank = DefinitionCompiler.checkNode("action", "hurt", "type: bar-remove\nparams: {id: ''}", null);
        assertEquals("failed", blank.get("status").getAsString());
        val empty = DefinitionCompiler.checkNode("variable", "any",
                "type: text\nparams: {scope: world, lifetime: instance, default: ''}", null);
        assertEquals("passed", empty.get("status").getAsString(), empty::toString);
    }

    @Test
    void compilesFactionConditionAndFilter() {
        for (val category : List.of("condition", "filter")) {
            val result = DefinitionCompiler.checkNode(category, "hurt", """
                    type: faction
                    params:
                      name: guard
                      equals: false
                    """, null);
            assertEquals("passed", result.get("status").getAsString(), result::toString);
        }
    }

    @Test
    void compilesSameFactionConditionAndFilter() {
        val condition = DefinitionCompiler.checkNode("condition", "hurt", """
                type: same-faction
                params:
                  subject: trigger
                  equals: false
                """, null);
        assertEquals("passed", condition.get("status").getAsString(), condition::toString);
        val filter = DefinitionCompiler.checkNode("filter", "hurt", """
                type: same-faction
                params:
                  equals: true
                """, null);
        assertEquals("passed", filter.get("status").getAsString(), filter::toString);
    }

    @Test
    void compilesBossBarActionsAndRejectsUnknownStyle() {
        val create = DefinitionCompiler.checkNode("action", "spawn", """
                type: bar-create
                params:
                  id: main
                  title: Guardian
                  progress: 0.75
                  color: red
                  style: notched-6
                  visible: true
                """, null);
        assertEquals("passed", create.get("status").getAsString(), create::toString);
        val update = DefinitionCompiler.checkNode("action", "hurt", """
                type: bar-set
                params:
                  id: main
                  progress: 0.5
                """, null);
        assertEquals("passed", update.get("status").getAsString(), update::toString);
        val remove = DefinitionCompiler.checkNode("action", "death", """
                type: bar-remove
                params:
                  id: main
                """, null);
        assertEquals("passed", remove.get("status").getAsString(), remove::toString);
        val invalid = DefinitionCompiler.checkNode("action", "spawn", """
                type: bar-create
                params:
                  id: main
                  title: Guardian
                  style: notched-9
                """, null);
        assertEquals("failed", invalid.get("status").getAsString(), invalid::toString);
        assertTrue(invalid.toString().contains("INVALID_OPTION"), invalid::toString);
    }

    @Test
    void compilesDynamicFactionActionAndRequiresNameWhenSetting() {
        val set = DefinitionCompiler.checkNode("action", "signal", """
                type: set-faction
                params:
                  name: raider
                selector:
                  type: caster
                """, null);
        assertEquals("passed", set.get("status").getAsString(), set::toString);
        val clear = DefinitionCompiler.checkNode("action", "signal", """
                type: set-faction
                params:
                  mode: clear
                selector:
                  type: caster
                """, null);
        assertEquals("passed", clear.get("status").getAsString(), clear::toString);
        val missing = DefinitionCompiler.checkNode("action", "signal", """
                type: set-faction
                selector:
                  type: caster
                """, null);
        assertEquals("failed", missing.get("status").getAsString(), missing::toString);
    }

    @Test
    void compilesFactionTextInput() {
        val input = DefinitionCompiler.checkNode("input", "hurt", """
                type: text
                params:
                  subject: caster
                  property: faction
                """, null);
        assertEquals("passed", input.get("status").getAsString(), input::toString);
    }

    @Test
    void compilesMountActionsWithExplicitLifetime() {
        val valid = DefinitionCompiler.checkNode("action", "hurt", """
                type: mount
                params:
                  mob: test:vehicle
                  duration: 40
                  mode: replace
                """, null);
        assertEquals("unverified", valid.get("status").getAsString(), valid::toString);
        val target = DefinitionCompiler.checkNode("action", "hurt", """
                type: mount-target
                selector:
                  type: trigger
                """, null);
        assertEquals("passed", target.get("status").getAsString(), target::toString);
        val missing = DefinitionCompiler.checkNode("action", "hurt", """
                type: summon-passenger
                params:
                  mob: test:vehicle
                """, null);
        assertEquals("failed", missing.get("status").getAsString(), missing::toString);
    }

    @Test
    void compilesDynamicParentAndOwnerActions() {
        for (val type : List.of("set-parent", "set-owner")) {
            val result = DefinitionCompiler.checkNode("action", "hurt", """
                    type: %s
                    selector:
                      type: trigger
                    """.formatted(type), null);
            assertEquals("passed", result.get("status").getAsString(), result::toString);
        }
        val remove = DefinitionCompiler.checkNode("action", "hurt", "type: remove-owner", null);
        assertEquals("passed", remove.get("status").getAsString(), remove::toString);
    }

    @Test
    void aiNodesCoverLocationAndLivingTargetGoals() {
        val plan = """
                type: wolf
                ai:
                  type: replace
                  goals:
                    - type: nearest-living
                      params:
                        radius: 12
                    - type: go-to-location
                      params:
                        x: 4.5
                        y: 160
                        z: 8.5
                    - type: follow-path
                      params:
                        points:
                          - {x: 4, y: 160, z: 8}
                          - {x: 6, y: 160, z: 8}
                        loop: false
                """;
        assertEquals("passed", DefinitionCompiler.checkNode("mob", "hurt", plan, null).get("status").getAsString());
        val missing = DefinitionCompiler.checkNode("mob", "hurt", plan.replace("z: 8.5", "zoo: 8.5"), null);
        assertEquals("failed", missing.get("status").getAsString(), missing::toString);
        assertTrue(missing.toString().contains("UNKNOWN_FIELD"), missing::toString);
        assertTrue(NodeCatalog.describe("goal", "go-to-location").toString().contains("coordinate"));
    }

    @Test
    void nearbyAiReusesCandidateFiltersWithoutAnEventSender() {
        val goal = """
                # 攻击可到达的村民。
                type: nearest-living
                # 选敌要求。
                params:
                  # 不检查视线。
                  must-see: false
                  # 检查路径终点。
                  must-reach: true
                # 候选逐个判断。
                filters:
                  # 只选村民。
                  - type: entity-type
                    # 原版物种。
                    params: {name: villager}
                  # 两个实际血量比较。
                  - type: compare-inputs
                    # 候选血量更低。
                    params: {comparison: lt}
                    # 数值来源。
                    inputs:
                      # 候选实体。
                      left: {type: metric, params: {subject: candidate, property: health}}
                      # 自身。
                      right: {type: metric, params: {property: health}}
                """;
        val flee = goal.replace("nearest-living", "flee-nearby").replace("must-see: false", "distance: 16")
                .replace("must-reach: true", "safe-speed: 1");
        for (val valid : List.of(goal, flee, goal.replace("villager", "iron-golem"),
                flee.replace("villager", "wolf"), flee.replace("villager", "iron-golem"))) {
            val report = DefinitionCompiler.checkNode("goal", "ai", valid, null);
            assertEquals("passed", report.get("status").getAsString(), report::toString);
        }
        for (val invalid : List.of(goal.replace("candidate", "trigger"), goal.replace("candidate", "selected"),
                goal.replace("must-see: false", "must-see: 0"), flee.replace("safe-speed: 1", "safe-speed: -1"),
                flee.replace("safe-speed: 1", "stop-distance: 15"), flee.replace("flee-nearby", "flee"))) {
            val report = DefinitionCompiler.checkNode("goal", "ai", invalid, null);
            assertEquals("failed", report.get("status").getAsString(), report::toString);
        }
    }

    @Test
    void nearbyGoalsKeepSightAndFleeDefaults() {
        val result = DefinitionCompiler.compile(Map.of("mobs/test.yml", """
                # 按最近距离筛选。
                test:watcher:
                  # 受管物种。
                  type: wolf
                  # AI 配置。
                  ai:
                    # 只运行自定义目标。
                    type: replace
                    # 候选搜索。
                    goals:
                      # 保留最近玩家的默认条件。
                      - type: nearest-player
                      # 逃离附近可攻击的生物。
                      - type: flee-nearby
                        # 省略停止距离。
                        params: {distance: 16}
                      # 独立注视。
                      - type: look-at-player
                """), Map.of());
        assertNotNull(result.getDefinitions(), result.getReport()::toString);
        val ai = (DefinitionSet.Rule) result.getDefinitions().getMobs().get("test:watcher").getParams().get("ai");
        val goals = ai.getActions();
        assertEquals(true, goals.get(0).getParams().get("must-see"));
        assertEquals(false, goals.get(0).getParams().get("must-reach"));
        assertEquals(16, goals.get(1).number("stop-distance"));
        assertEquals(1.2, goals.get(1).number("speed"));
        assertEquals(1, goals.get(1).number("safe-speed"));
        assertEquals(5, goals.get(2).number("radius"));
    }

    @Test
    void compilesFleeAndRandomStrollGoals() {
        val result = DefinitionCompiler.compile(Map.of("mobs/test.yml", """
                test:movement:
                  type: wolf
                  ai:
                    type: replace
                    goals:
                      - type: flee
                        params:
                          distance: 8
                          stop-distance: 12
                      - type: random-stroll
                        params:
                          radius: 4
                """), Map.of());
        assertNotNull(result.getDefinitions(), result.getReport()::toString);
    }

    @Test
    void fleeRejectsAnExplicitStopInsideItsStartRange() {
        val goal = "type: flee\nparams:\n  distance: 14\n";
        for (val stop : List.of("", "  stop-distance: 14", "  stop-distance: 16")) {
            val report = DefinitionCompiler.checkNode("goal", "ai", goal + stop, null);
            assertEquals("passed", report.get("status").getAsString(), report::toString);
        }
        val result = DefinitionCompiler.compile(Map.of("mobs/flee.yml", """
                # 逃离行为的兼容配置。
                test:wolf:
                  # 原版类型。
                  type: wolf
                  # 逃离当前目标。
                  ai:
                    # 保留其他行为。
                    type: append
                    # 测试省略停止距离。
                    goals:
                      # 超过默认安全距离。
                      - type: flee
                        # 触发参数。
                        params:
                          # 距离单位为格。
                          distance: 14
                """), Map.of());
        val ai = (DefinitionSet.Rule) result.getDefinitions().getMobs().get("test:wolf").getParams().get("ai");
        assertEquals(14, ai.getActions().get(0).number("stop-distance"));
        for (val stop : List.of(0, 12)) {
            val report = DefinitionCompiler.checkNode("goal", "ai", goal + "  stop-distance: " + stop, null);
            assertEquals("failed", report.get("status").getAsString(), report::toString);
            assertTrue(report.toString().contains("params.stop-distance"), report::toString);
        }
        val follow = DefinitionCompiler.checkNode("goal", "ai", "type: follow-owner\nparams:\n  stop-distance: 0", null);
        assertEquals("passed", follow.get("status").getAsString(), follow::toString);
    }

    @Test
    void compilesFactionTargetGoalsAndRequiresSpecificName() {
        val valid = DefinitionCompiler.checkNode("goal", "hurt", """
                type: nearest-specific-faction-monsters
                params:
                  name: raider
                """, null);
        assertEquals("passed", valid.get("status").getAsString(), valid::toString);
        val other = DefinitionCompiler.checkNode("goal", "hurt", "type: nearest-other-faction", null);
        assertEquals("passed", other.get("status").getAsString(), other::toString);
        val missing = DefinitionCompiler.checkNode("goal", "hurt", "type: nearest-specific-faction", null);
        assertEquals("failed", missing.get("status").getAsString(), missing::toString);
        assertTrue(missing.toString().contains("MISSING_FIELD"), missing::toString);
    }

    @Test
    void compilesRelationTargetGoals() {
        for (val type : List.of("hurt-by-target", "owner-target", "owner-hurt-by", "parent-hurt-by")) {
            val result = DefinitionCompiler.checkNode("goal", "hurt", "type: " + type, null);
            assertEquals("passed", result.get("status").getAsString(), result::toString);
        }
    }

    @Test
    void compilesPoseAndGlidingActions() {
        for (val node : List.of("type: set-gliding\nparams:\n  value: true",
                "type: set-pose\nparams:\n  pose: fall-flying")) {
            val result = DefinitionCompiler.checkNode("action", "hurt", node + "\nselector:\n  type: trigger", null);
            assertEquals("passed", result.get("status").getAsString(), result::toString);
        }
    }

    @Test
    void compilesFlyingAction() {
        val result = DefinitionCompiler.checkNode("action", "hurt", """
                type: set-flying
                params:
                  value: true
                selector:
                  type: trigger
                """, null);
        assertEquals("passed", result.get("status").getAsString(), result::toString);
    }

    @Test
    void compilesMobColorAction() {
        val result = DefinitionCompiler.checkNode("action", "hurt", """
                type: set-mob-color
                params:
                  color: red
                selector:
                  type: trigger
                """, null);
        assertEquals("passed", result.get("status").getAsString(), result::toString);
    }

    @Test
    void checksSpeciesActionTargetsAndFlags() {
        for (val node : List.of("type: goat-ram\nselector: {type: trigger}",
                "type: set-tongue-target\nselector: {type: trigger}",
                "type: stop-using-item\nselector: {type: caster}",
                "type: flag\nparams: {property: saddled, value: true}\nselector: {type: trigger}",
                "type: flag\nparams: {property: raider-can-join, value: false}\nselector: {type: caster}",
                "type: flag\nparams: {property: raider-leader, value: true}\nselector: {type: caster}",
                "type: set-raider-patrol\nparams: {subject: trigger}\nselector: {type: position}")) {
            val result = DefinitionCompiler.checkNode("action", "hurt", node, null);
            assertEquals("passed", result.get("status").getAsString(), result::toString);
        }
        for (val node : List.of("type: goat-ram\nselector: {type: position}",
                "type: set-tongue-target", "type: set-raider-patrol\nselector: {type: trigger}",
                "type: set-raider-patrol\nparams: {subject: selected}\nselector: {type: position}",
                "type: flag\nparams: {property: saddled, value: toggle}\nselector: {type: trigger}")) {
            val result = DefinitionCompiler.checkNode("action", "hurt", node, null);
            assertEquals("failed", result.get("status").getAsString(), result::toString);
        }
    }

    @Test
    void compilesRemoveAction() {
        val result = DefinitionCompiler.checkNode("action", "hurt", """
                type: remove
                selector:
                  type: trigger
                """, null);
        assertEquals("passed", result.get("status").getAsString(), result::toString);
    }

    @Test
    void compilesSittingAndPathfindingActions() {
        for (val state : List.of("true", "false", "'true'", "'false'")) {
            val result = DefinitionCompiler.checkNode("action", "hurt",
                    "type: toggle-sitting\nparams: {state: " + state + "}\nselector: {type: trigger}", null);
            assertEquals("passed", result.get("status").getAsString(), result::toString);
        }
        for (val node : List.of("""
                type: toggle-sitting
                params:
                  state: toggle
                selector:
                  type: trigger
                """, """
                type: set-pathfinding-malus
                params:
                  terrain: water
                  value: 2.5
                selector:
                  type: caster
                """)) {
            val result = DefinitionCompiler.checkNode("action", "hurt", node, null);
            assertEquals("passed", result.get("status").getAsString(), result::toString);
        }
    }

    @Test
    void compilesLeashHolderAction() {
        val result = DefinitionCompiler.checkNode("action", "hurt", """
                type: set-leash-holder
                params:
                  remove: false
                selector:
                  type: trigger
                """, null);
        assertEquals("passed", result.get("status").getAsString(), result::toString);
    }

    @Test
    void aiCannotIndirectlyUseHurtOnlySkills() {
        val files = Map.of("mobs/test.yml", """
                # 测试猎犬。
                test:wolf:
                  # 原版物种。
                  type: wolf
                  # 行为配置。
                  ai:
                    # 追加模式。
                    type: append
                    # 行为列表。
                    goals:
                      # 自定义行为。
                      - type: behavior
                        # 周期动作。
                        actions:
                          # 调用外部技能。
                          - type: cast
                            # 调用参数。
                            params:
                              # 技能 ID。
                              skill: test:cast
                """, "skills/test.yml", """
                # 第一层引用。
                test:cast:
                  # 调用技能。
                  type: cast
                  # 调用参数。
                  params:
                    # 第二层技能。
                    skill: test:target
                # 依赖受伤事件的目标。
                test:target:
                  # 修改仇恨目标。
                  type: set-target
                  # 目标来源。
                  selector:
                    # 受伤触发者。
                    type: trigger
                """);
        val report = DefinitionCompiler.compile(files, Map.of()).getReport();
        assertTrue(report.toString().contains("EVENT_MISMATCH"), report::toString);
        val valid = DefinitionCompiler.compile(Map.of("mobs/test.yml", files.get("mobs/test.yml"),
                "skills/test.yml", files.get("skills/test.yml").replace("type: trigger", "type: highest-threat")), Map.of());
        assertNotNull(valid.getDefinitions(), valid.getReport()::toString);
    }

    @Test
    void rejectsUnsendablePresentationsBeforeActivation() {
        val warning = DefinitionCompiler.checkNode("action", "hurt", "type: warn\nparams:\n  message: "
                + "雷".repeat(257), null);
        assertTrue(warning.toString().contains("INVALID_TEXT"));
        val models = DefinitionCompiler.checkNode("mob", "any",
                "type: zombie\nparams:\n  phase-models:\n    '0': guardian", null);
        assertTrue(models.toString().contains("INVALID_PHASE"), models::toString);
    }

    @Test
    void describesAndSuggestsARealField() {
        val report = DefinitionCompiler.checkNode("action", "hurt", """
                type: damage
                params:
                  amount: 5
                seletor:
                  type: highest-threat
                """, null);
        val issue = report.getAsJsonArray("diagnostics").get(0).getAsJsonObject();
        assertEquals("UNKNOWN_FIELD", issue.get("code").getAsString());
        assertEquals("seletor", issue.get("path").getAsString());
        assertEquals(4, issue.get("line").getAsInt());
        assertEquals(1, issue.get("column").getAsInt());
        assertTrue(issue.get("message").getAsString().contains("selector"));
        assertTrue(NodeCatalog.describe("action", "damage").toString().contains("amount"));
    }

    @Test
    void aggregatesInvalidDefinitionsAcrossFiles() {
        val result = DefinitionCompiler.compile(Map.of("skills/a.yml", """
                test:a:
                  type: cast
                  params:
                    skill: test:b
                test:b:
                  type: cast
                  params:
                    skill: test:a
                """, "mobs/b.yml", """
                test:guard:
                  type: zombie
                  type: zombie
                  skills:
                    - trigger: hurt
                      type: cast
                      params:
                        skill: missing:id
                """, "spawners/c.yml", """
                test:camp:
                  type: fixed
                  params:
                    mob: test:guard
                    world: world
                    x: 0
                    y: 70
                    z: .inf
                """), Map.of());
        assertNull(result.getDefinitions());
        for (val code : new String[]{"DUPLICATE_KEY", "UNKNOWN_REFERENCE", "CYCLIC_SKILL", "INVALID_NUMBER"}) {
            assertTrue(result.getReport().toString().contains(code), result.getReport().toString());
        }
        assertFalse(result.getReport().toString().contains("找不到 mob"));
    }

    @Test
    void parsesOnlyAndReportsScriptLine() {
        val valid = DefinitionCompiler.checkNode("condition", "hurt", """
                type: js
                params:
                  content: |-
                    (function() {
                        const limit = 50;
                        throw new Error('must never run');
                    })()
                """, null);
        assertEquals("passed", valid.get("status").getAsString(), valid.toString());
        val broken = DefinitionCompiler.checkNode("condition", "hurt", """
                type: js
                params:
                  content: |-
                    (function() {
                        return 5 + ;
                    })()
                """, null);
        val error = broken.getAsJsonArray("diagnostics").get(0).getAsJsonObject();
        assertEquals("JS_SYNTAX", error.get("code").getAsString());
        assertEquals(5, error.get("line").getAsInt(), error.toString());
        assertEquals(20, error.get("column").getAsInt(), error.toString());
    }

    @Test
    void handlesUnboundFragmentsAndChecksCachedCallDepth() {
        val unknown = DefinitionCompiler.checkNode("action", "hurt", "type: cast\nparams: {skill: test:cast}", null);
        assertEquals("unverified", unknown.get("status").getAsString());
        val chain = new StringBuilder("test:s0: {type: set-phase, params: {phase: 1}}\n");
        for (int i = 1; i <= 64; i++) {
            chain.append("test:s").append(i).append(": {type: cast, params: {skill: test:s").append(i - 1).append("}}\n");
        }
        val result = DefinitionCompiler.compile(Map.of("skills/a.yml", chain.toString()), Map.of());
        assertTrue(result.getReport().toString().contains("CALL_DEPTH"));
    }

    @Test
    void compilesVariableUnitsAndRejectsInvalidLifetimesAndPhaseCollision() {
        val result = DefinitionCompiler.compile(Map.of("variables/cooldown.yml", """
                test:cooldown:
                  type: number
                  params: {scope: mob, lifetime: session, ttl: 30s}
                """), Map.of());
        val variable = result.getDefinitions().getVariables().get("test:cooldown");
        assertEquals(30000, variable.number("ttl"));
        assertEquals(0, variable.number("default"));
        val invalid = DefinitionCompiler.compile(Map.of("variables/errors.yml", """
                neigemobs:phase:
                  type: number
                  params: {scope: cast, lifetime: persistent, ttl: 30, storage: shared}
                """), Map.of());
        assertNull(invalid.getDefinitions());
        for (val code : new String[]{"RESERVED_ID", "INVALID_DURATION", "INVALID_STORAGE", "INVALID_LIFETIME"}) {
            assertTrue(invalid.getReport().toString().contains(code), invalid.getReport().toString());
        }
    }

    @Test
    void checksTriggerContextThroughNestedSkills() {
        val caller = """
                # 测试怪物。
                sample:boss:
                  # 原版类型。
                  type: cow
                  # 事件绑定。
                  skills:
                    # 入口事件。
                    - trigger: signal
                      # 名称。
                      signal: alert
                      # 共用技能。
                      type: cast
                      # 调用参数。
                      params:
                        # 技能编号。
                        skill: sample:start
                """;
        val skills = """
                # 入口。
                sample:start:
                  # 间接调用。
                  type: cast
                  # 调用参数。
                  params:
                    # 技能编号。
                    skill: sample:end
                # 最终目标。
                sample:end:
                  # 选择发信者。
                  type: set-target
                  # 选择器。
                  selector:
                    # 事件来源。
                    type: trigger
                """;
        val ok = DefinitionCompiler.compile(Map.of("mobs/test.yml", caller, "skills/test.yml", skills), Map.of());
        assertNotNull(ok.getDefinitions(), ok.getReport()::toString);
        for (val event : List.of("death", "timer", "spawn", "load", "child-death")) {
            val invalid = caller.replace("trigger: signal", "trigger: " + event)
                    .replace("signal: alert", event.equals("timer") ? "interval: 5" : "");
            val result = DefinitionCompiler.compile(Map.of("mobs/test.yml", invalid, "skills/test.yml", skills), Map.of());
            assertTrue(result.getReport().toString().contains("EVENT_MISMATCH"), () -> event + result.getReport());
        }
    }

    @Test
    void onlySynchronousBindingsMayModifyEvents() {
        val caller = """
                # 测试怪物。
                sample:boss:
                  # 原版底模。
                  type: cow
                  # 事件绑定。
                  skills:
                    # 受击前。
                    - trigger: before-damage
                      # 引用独立技能。
                      type: cast
                      # 调用参数。
                      params:
                        # 技能编号。
                        skill: sample:start
                """;
        val skill = """
                # 间接引用。
                sample:start:
                  # 调用其他技能。
                  type: cast
                  # 技能参数。
                  params:
                    # 最终技能。
                    skill: sample:end
                # 锁血。
                sample:end:
                  # 生命下限。
                  type: health-floor
                  # 下限参数。
                  params:
                    # 按百分比。
                    unit: percent
                    # 保留一半。
                    value: 50
                """;
        val good = DefinitionCompiler.compile(Map.of("mobs/test.yml", caller, "skills/test.yml", skill), Map.of());
        assertNotNull(good.getDefinitions(), good.getReport()::toString);
        for (val event : List.of("hurt", "death", "dying", "before-attack", "before-heal", "spawn")) {
            val bad = DefinitionCompiler.compile(Map.of("mobs/test.yml", caller.replace("before-damage", event),
                    "skills/test.yml", skill), Map.of());
            assertTrue(bad.getReport().toString().contains("EVENT_MISMATCH"), bad.getReport()::toString);
        }
        val delayed = """
                # 延迟。
                type: delay
                # 时间参数。
                params:
                  # 下一刻。
                  ticks: 1
                # 子动作。
                actions:
                  # 错误地延迟取消。
                  - type: cancel-event
                """;
        for (val event : List.of("before-damage", "hurt", "ai")) {
            val report = DefinitionCompiler.checkNode("action", event, delayed, good.getDefinitions());
            assertTrue(report.toString().contains("EVENT_MISMATCH"), report::toString);
        }
        val over = DefinitionCompiler.compile(Map.of("mobs/test.yml", caller, "skills/test.yml", skill.replace("50", "101")), Map.of());
        assertTrue(over.getReport().toString().contains("OUT_OF_RANGE"), over.getReport()::toString);
        val reserved = DefinitionCompiler.checkNode("action", "hurt", """
                # 不允许删除阶段变量。
                type: remove-variable
                # 变量参数。
                params:
                  # 内置阶段。
                  variable: neigemobs:phase
                """, good.getDefinitions());
        assertTrue(reserved.toString().contains("RESERVED_ID"), reserved::toString);
    }

    @Test
    void nestedConditionsRequireTheOriginalEvent() {
        val caller = """
                # 测试施法者。
                sample:source:
                  # 物种。
                  type: cow
                  # 技能引用。
                  skills:
                    # 来源有效。
                    - trigger: hurt
                      # 间接调用。
                      type: cast
                      # 调用参数。
                      params:
                        # 技能名称。
                        skill: sample:gate
                """;
        val gate = """
                # 含嵌套条件的技能。
                sample:gate:
                  # 中止。
                  type: cancel
                  # 条件。
                  conditions:
                    # 取任意。
                    - type: any
                      # 嵌套列表。
                      conditions:
                        # 判断来源。
                        - type: state
                          # 参数。
                          params:
                            # 触发者。
                            subject: trigger
                            # 是否玩家。
                            property: player
                """;
        val ok = DefinitionCompiler.compile(Map.of("mobs/test.yml", caller, "skills/test.yml", gate), Map.of());
        assertNotNull(ok.getDefinitions(), ok.getReport()::toString);
        val bad = DefinitionCompiler.compile(Map.of("mobs/test.yml", caller.replace("hurt", "load"),
                "skills/test.yml", gate), Map.of());
        assertTrue(bad.getReport().toString().contains("EVENT_MISMATCH"), bad.getReport()::toString);
        val empty = DefinitionCompiler.checkNode("condition", "hurt", """
                # 空组。
                type: none
                # 不能给空数组。
                conditions: []
                """, null);
        assertTrue(empty.toString().contains("EMPTY_CONDITIONS"), empty::toString);
        val probability = DefinitionCompiler.checkNode("condition", "hurt", """
                # 概率条件。
                type: chance
                # 参数。
                params:
                  # 不允许直接填百分数。
                  probability: 50
                """, null);
        assertTrue(probability.toString().contains("INVALID_NUMBER"), probability::toString);
    }

    @Test
    void inputNamesAndTemplatesAreCheckedBeforeExecution() {
        val badName = DefinitionCompiler.checkNode("action", "hurt", """
                type: warn
                params: {message: '{missing}'}
                inputs: {bad_name: {type: context, params: {property: event}}}
                """, null);
        assertTrue(badName.toString().contains("INPUT_NAME"), badName::toString);
        val badReference = DefinitionCompiler.checkNode("action", "hurt", """
                type: warn
                params: {message: '{missing}'}
                inputs: {name: {type: context, params: {property: event}}}
                """, null);
        assertTrue(badReference.toString().contains("INPUT_REFERENCE"), badReference::toString);
        val badRandom = DefinitionCompiler.checkNode("input", "hurt", """
                type: random
                params: {kind: integer, min: 2, max: 2}
                """, null);
        assertTrue(badRandom.toString().contains("INPUT_RANGE"), badRandom::toString);
    }

    @Test
    void textTemplateOnlySubstitutesDeclaredNames() {
        val template = TextTemplate.compile("A {name} B {empty}", java.util.Set.of("name", "empty"));
        assertEquals("A unit-{hp} B ", template.render(Map.of("name", "unit-{hp}", "empty", "")));
        assertThrows(IllegalArgumentException.class, () -> TextTemplate.compile("{missing}", java.util.Set.of("name")));
    }

    @Test
    void checksWaitConditionsAndTimeoutCallsInTheInvokingEvent() {
        val skills = """
                # 等待阶段。
                test:await:
                  # 等待器。
                  type: wait-until
                  # 等待参数。
                  params:
                    # 最大等待时长。
                    timeout: 10
                  # 等待条件。
                  until:
                    # 检查阶段。
                    - type: phase
                      # 阶段参数。
                      params:
                        # 第二阶段。
                        equals: 2
                  # 成功动作。
                  actions:
                    # 清空目标。
                    - type: clear-target
                  # 超时动作。
                  on-timeout:
                    # 对事件发送者施放。
                    - type: swing
                      # 动作目标。
                      selector:
                        # 事件发送者。
                        type: trigger
                """;
        val mob = """
                # 没有来源的事件。
                test:mob:
                  # 类型。
                  type: cow
                  # 事件。
                  skills:
                    # 首次召唤。
                    - trigger: spawn
                      # 调用等待。
                      type: cast
                      # 调用参数。
                      params:
                        # 被调用的技能。
                        skill: test:await
                """;
        val bad = DefinitionCompiler.compile(Map.of("skills/test.yml", skills, "mobs/test.yml", mob), Map.of());
        assertTrue(bad.getReport().toString().contains("EVENT_MISMATCH"), bad.getReport()::toString);
        val missing = DefinitionCompiler.checkNode("condition", "hurt",
                "type: skill-state\nparams: {property: charges, comparison: eq, value: 2}", null);
        assertTrue(missing.toString().contains("params.skill"), missing::toString);
        val invalid = DefinitionCompiler.compile(Map.of("skills/test.yml", skills + """
                # 引用普通技能。
                test:other:
                  # 恢复层数。
                  type: add-charges
                  # 技能参数。
                  params:
                    # 此技能没有声明充能。
                    skill: test:await
                    # 补充一层。
                    amount: 1
                  # 发放对象。
                  selector:
                    # 自己。
                    type: caster
                """), Map.of());
        assertTrue(invalid.getReport().toString().contains("UNKNOWN_CHARGES"), invalid.getReport()::toString);
    }

    @Test
    void projectileUsesVictimContextEvenIfTheCasterHasNoTrigger() {
        val shot = """
                # 施法者面向追击目标发射。
                type: projectile
                # 射线参数。
                params:
                  # 直接命中。
                  mode: ray
                  # 最大射程。
                  range: 10
                # 原始瞄准对象。
                selector:
                  # 当前敌人。
                  type: current-target
                # 实际命中后执行。
                actions:
                  # 执行动作。
                  - type: swing
                    # 被击中者。
                    selector:
                      # 有命中上下文。
                      type: trigger
                """;
        for (val subject : java.util.List.of("trigger", "selected")) {
            val good = DefinitionCompiler.checkNode("action", "spawn", shot.replace("trigger", subject), null);
            assertEquals("passed", good.get("status").getAsString(), good::toString);
        }
        for (val change : Map.of("mode: homing", "params.speed", "mode: ray\n  speed: 2", "UNUSED_PARAMETER",
                "mode: ray\n  jump-radius: 2", "UNUSED_PARAMETER", "mode: ray\n  jumps: 9", "INVALID_NUMBER").entrySet()) {
            val bad = DefinitionCompiler.checkNode("action", "spawn", shot.replace("mode: ray", change.getKey()), null);
            assertTrue(bad.toString().contains(change.getValue()), bad::toString);
        }
        val empty = DefinitionCompiler.checkNode("action", "spawn", shot.substring(0, shot.indexOf("actions:")), null);
        assertTrue(empty.toString().contains("EMPTY_IMPACT"), empty::toString);
    }

    @Test
    void selectionScopeFollowsCallsAndStopsAtTheClosingAction() {
        val skills = """
                # 转发一次。
                test:route:
                  # 独立节点。
                  type: cast
                  # 调用参数。
                  params:
                    # 依赖目标的子技能。
                    skill: test:chosen
                # 只能在已选中的作用域内使用。
                test:chosen:
                  # 对目标挥臂。
                  type: swing
                  # 外层传入。
                  selector:
                    # 整个列表。
                    type: selected
                """;
        val mob = """
                # 检查作用域。
                test:caller:
                  # 生物。
                  type: cow
                  # 入口。
                  skills:
                    # 收到伤害。
                    - trigger: hurt
                      # 捕获触发者。
                      type: with-targets
                      # 目标。
                      selector:
                        # 伤害来源。
                        type: trigger
                      # 内层调用。
                      actions:
                        # 执行带目标的技能。
                        - type: cast
                          # 参数。
                          params:
                            # 传递目标。
                            skill: test:route
                """;
        val ok = DefinitionCompiler.compile(Map.of("skills/s.yml", skills, "mobs/m.yml", mob), Map.of());
        assertNotNull(ok.getDefinitions(), ok.getReport()::toString);
        val bad = DefinitionCompiler.compile(Map.of("skills/s.yml", skills, "mobs/m.yml", mob + """
                    # 同一事件在作用域外调用。
                    - trigger: hurt
                      # 无目标调用。
                      type: cast
                      # 调用参数。
                      params:
                        # 已在带目标时检查过的技能。
                        skill: test:route
                """), Map.of());
        assertTrue(bad.getReport().toString().contains("EVENT_MISMATCH"), bad.getReport()::toString);
        val direct = DefinitionCompiler.checkNode("action", "hurt", "type: swing\nselector: {type: selected}", null);
        assertTrue(direct.toString().contains("NO_SELECTION"), direct::toString);
    }

    @Test
    void weightedChoicesRequirePositiveMatchingWeightsAndChildren() {
        val choice = "type: choose\nparams: {weights: [1, 3]}\nactions: [{type: clear-target}, {type: clear-path}]";
        assertEquals("passed", DefinitionCompiler.checkNode("action", "hurt", choice, null).get("status").getAsString());
        for (val test : Map.of("1", "WEIGHT_COUNT", "1, 0", "INVALID_NUMBER", "1, .inf", "INVALID_NUMBER").entrySet()) {
            val rejected = DefinitionCompiler.checkNode("action", "hurt", choice.replace("1, 3", test.getKey()), null);
            assertTrue(rejected.toString().contains(test.getValue()), rejected::toString);
        }
        val empty = DefinitionCompiler.checkNode("action", "hurt", "type: first-match\nactions: []", null);
        assertTrue(empty.toString().contains("INVALID_BRANCH_COUNT"), empty::toString);
    }

    @Test
    void rejectsInconsistentActionParameters() {
        for (val spec : Map.of(
                "damage|amount: attack-damage, unit: health-percent", "INVALID_UNIT",
                "rotate|mode: set", "INVALID_ROTATION",
                "rotate|mode: copy-caster, pitch: 25", "INVALID_ROTATION",
                "absorption|mode: set, amount: -10", "INVALID_NUMBER",
                "impulse|direction: up, horizontal: true, speed: 0.4", "INVALID_DIRECTION",
                "impulse|direction: toward, notify-thrown: true, speed: 1", "UNUSED_PARAMETER",
                "impulse|direction: away, apply-to: caster, notify-thrown: false, speed: 1", "UNUSED_PARAMETER",
                "entity-ticks|property: fire, ticks: 1.5", "INVALID_NUMBER",
                "potion|effect: speed", "INVALID_ID",
                "potion|effect: minecraft:speed, mode: remove, duration: 20", "UNUSED_PARAMETER"
        ).entrySet()) {
            val node = spec.getKey();
            val result = DefinitionCompiler.checkNode("action", "hurt", "type: " + node.substring(0, node.indexOf('|'))
                    + "\nparams: {" + node.substring(node.indexOf('|') + 1) + "}\nselector: {type: trigger}", null);
            assertTrue(result.toString().contains(spec.getValue()), result::toString);
        }
    }

    @Test
    void readyHasNoSender() {
        val result = DefinitionCompiler.checkNode("selector", "ready", "type: trigger", null);
        assertTrue(result.toString().contains("EVENT_MISMATCH"), result::toString);
    }

    @Test
    void missingCatalogIsNotSuccessAndContextIsChecked() {
        val result = DefinitionCompiler.compile(Map.of("mobs/guard.yml",
                "test:guardian:\n  type: zombie\n  params: {model: guardian}"), Map.of());
        assertEquals("unverified", result.getReport().get("status").getAsString());
        assertNotNull(result.getDefinitions());
        val check = DefinitionCompiler.checkNode("condition", "spawn",
                "type: health-crossing\nparams: {percent: 50}", result.getDefinitions());
        assertTrue(check.toString().contains("EVENT_MISMATCH"));
    }
}
