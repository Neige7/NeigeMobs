package pers.neige.mobs.combat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.NonNull;
import lombok.val;
import org.junit.jupiter.api.Test;
import pers.neige.mobs.definition.DefinitionCompiler;

import static org.junit.jupiter.api.Assertions.*;

class CombatChangeTest {
    @Test
    void cancellationIsStickyAndStopsByDefault() {
        for (val stop : List.of("", ", params: {stop: true}", ", params: {stop: false}")) {
            val result = DefinitionCompiler.compile(Map.of("mobs/test.yml", """
                    # 同一事件中取消后再检查后续行为。
                    test:guard:
                      # 基础物种。
                      type: cow
                      # 结算动作。
                      skills:
                        # 默认停止，可显式继续。
                        - {trigger: before-heal, type: cancel-event%s}
                        # 一个无关的动作不应结束继续分派。
                        - {trigger: before-heal, type: modify-amount, params: {mode: add, value: 1}}
                        # 只有取消后且读数正确才会命中。
                        - trigger: before-heal
                          # 加三点。
                          type: modify-amount
                          # 修正方式。
                          params: {mode: add, value: 3}
                          # 校验初值与当前值。
                          conditions:
                            # 取消状态仍然存在。
                            - type: event-cancelled
                            # 不可变的原始治疗量。
                            - {type: event-amount, params: {source: original, comparison: eq, value: 5}}
                            # 当前治疗量。
                            - {type: event-amount, params: {comparison: eq, value: 6}}
                    """.formatted(stop)), Map.of());
            val definitions = result.getDefinitions();
            assertNotNull(definitions, result.getReport()::toString);
            val change = new CombatChange(null, 5);
            val skills = new HurtSkills(new HurtSkills.Actor() {
                public int phase() { return 1; }
                public void setPhase(int phase) { fail(); }
                public boolean valid(@NonNull UUID id) { return true; }
                public void damage(@NonNull UUID id, double amount) { fail(); }
            });
            skills.dispatch(definitions, definitions.getMobs().get("test:guard").getActions(), "before-heal", null, null,
                    8, 8, 10, null, 0, change);
            assertTrue(change.isCancelled());
            assertEquals(stop.contains("false") ? 9 : 5, change.getAmount());
        }
    }

    @Test
    void settlementChecksCrossSkillCallsAndTypedInputs() {
        val skill = """
                # 只有结算上下文能读取事件量。
                test:gate:
                  # 终止本次分派。
                  type: cancel
                  # 伤害原始值与进入当前回调时的减免结果比较。
                  conditions:
                    # 比较两个输入。
                    - type: compare-inputs
                      # 不小于。
                      params: {comparison: ge}
                      # 结算输入。
                      inputs:
                        # 结算原始值。
                        left: {type: event-amount, params: {source: original}}
                        # 已扣减伤的快照。
                        right: {type: event-amount, params: {source: incoming-final}}
                """;
        for (val event : List.of("before-attack", "before-damage", "before-heal", "dying", "hurt", "spawn")) {
            val result = DefinitionCompiler.compile(Map.of("skills/test.yml", skill, "mobs/test.yml",
                    "test:guard: {type: cow, skills: [{trigger: " + event + ", type: cast, params: {skill: test:gate}}]}"), Map.of());
            assertEquals(List.of("before-attack", "before-damage").contains(event), result.getDefinitions() != null,
                    result.getReport()::toString);
        }
        val malformed = DefinitionCompiler.compile(Map.of("skills/test.yml",
                skill.replace("type: event-amount, params: {source: original}", "type: event-cancelled")), Map.of());
        assertTrue(malformed.getReport().toString().contains("INPUT_TYPE"), malformed.getReport()::toString);
    }

    @Test
    void validatesMultiplierTagsAndSkillIds() {
        for (val invalid : List.of("type: damage, params: {amount: 10, multiplier: 2}, selector: {type: caster}",
                "type: damage, params: {amount: attack-damage, multiplier: -1}, selector: {type: caster}",
                "type: damage, params: {amount: base-attack-damage, unit: health-percent}, selector: {type: caster}",
                "type: projectile, params: {range: 4, mode: ray, multiplier: 1}, selector: {type: caster}, actions: [{type: cancel}]",
                "type: cancel, conditions: [{type: skill-exists, params: {skill: oops}}]",
                "type: cancel, conditions: [{type: event-cancelled}]",
                "type: cancel, conditions: [{type: damage-tag, params: {tag: fire}}]")) {
            val report = DefinitionCompiler.checkNode("action", "hurt", "{" + invalid + "}", null);
            assertEquals("failed", report.get("status").getAsString(), invalid);
        }
        assertEquals("failed", DefinitionCompiler.checkNode("action", "before-heal",
                "type: tag-damage\nparams: {tag: fire}", null).get("status").getAsString());
        assertEquals("failed", DefinitionCompiler.checkNode("condition", "before-heal",
                "type: event-amount\nparams: {comparison: gt, value: 1, source: incoming-final}", null).get("status").getAsString());
        assertEquals("passed", DefinitionCompiler.checkNode("condition", "hurt",
                "type: skill-exists\nparams: {skill: optional:missing, equals: false}", null).get("status").getAsString());
    }
}
