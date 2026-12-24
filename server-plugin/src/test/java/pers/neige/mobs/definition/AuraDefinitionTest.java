package pers.neige.mobs.definition;

import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.val;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AuraDefinitionTest {
    @Test
    void normalizesOnlyTagsAndValidatesTheWholeQuery() {
        val result = DefinitionCompiler.compile(Map.of("skills/aura.yml", """
                # 多标签匹配。
                test:cold:
                  # 限时自施。
                  type: aura
                  # 固定层名、标签和时长。
                  params: {id: Chill, tags: [' Ice ', North], duration: 12}
                  # 只在已有该标签时执行。
                  conditions:
                    # 查询标签忽略大小写。
                    - {type: aura-stacks, params: {tag: ICE, comparison: gt, value: 0}}
                """), Map.of());
        assertNotNull(result.getDefinitions(), result.getReport()::toString);
        val rule = result.getDefinitions().getSkills().get("test:cold");
        assertEquals(Set.of("ice", "north"), rule.getParams().get("tags"));
        assertEquals("Chill", rule.text("id"));
        assertEquals("ice", rule.getConditions().get(0).text("tag"));
        for (val params : List.of("id: test, tag: ice", "tag: ' '", "id: ''")) {
            val report = DefinitionCompiler.checkNode("input", "hurt", "type: aura-stacks\nparams: {" + params + "}", null);
            assertEquals("failed", report.get("status").getAsString(), params);
        }
        assertEquals("failed", DefinitionCompiler.checkNode("input", "hurt", "type: aura-stacks", null).get("status").getAsString());
    }

    @Test
    void rejectsInvalidHooksTagsAndLimits() {
        for (val invalid : List.of("params: {id: x, duration: 1, tags: [AbC, ' abc ']}", "params: {id: x, duration: 1, tags: []}",
                "params: {id: x, duration: 1, tags: fire}", "params: {id: x, duration: 1, tags: [true]}",
                "params: {id: x, duration: 1, tags: [' ']}", "params: {id: x, duration: 1}\non-start: []",
                "params: {id: x, duration: 1}\non-end: [{type: cancel-event}]")) {
            val report = DefinitionCompiler.checkNode("action", "hurt", "type: aura\n" + invalid, null);
            assertEquals("failed", report.get("status").getAsString(), invalid);
        }
        for (val limit : List.of("0", "0.5", "-1")) {
            val report = DefinitionCompiler.checkNode("action", "hurt", "type: dispel\nparams: {tag: ice, limit: "
                    + limit + "}\nselector: {type: caster}", null);
            assertTrue(report.toString().contains("INVALID_NUMBER"), report::toString);
        }
        for (val invalid : List.of("", "\nparams: {id: frost, tag: ice}", "\nparams: {tag: ice}\nfilters: [{type: alive}]")) {
            val report = DefinitionCompiler.checkNode("action", "hurt", "type: dispel" + invalid, null);
            assertEquals("failed", report.get("status").getAsString(), invalid);
        }
    }

    @Test
    void checksEventContextAndSkillReferencesInsideHooks() {
        for (val hook : List.of("on-start", "on-end")) {
            val skill = "test:chill: {type: aura, params: {id: cold, duration: 5}, " + hook
                    + ": [{type: damage, params: {amount: 2}, selector: {type: trigger}}]}";
            for (val event : List.of("spawn", "hurt")) {
                val result = DefinitionCompiler.compile(Map.of("skills/a.yml", skill, "mobs/a.yml",
                        "test:a: {type: cow, skills: [{trigger: " + event + ", type: cast, params: {skill: test:chill}}]}"), Map.of());
                assertEquals(event.equals("hurt"), result.getDefinitions() != null, result.getReport()::toString);
            }
            val cycle = DefinitionCompiler.compile(Map.of("skills/a.yml",
                    "test:chill: {type: aura, params: {id: cold, duration: 5}, " + hook
                            + ": [{type: cast, params: {skill: test:chill}}]}"), Map.of());
            assertTrue(cycle.getReport().toString().contains("CYCLIC_SKILL"), cycle.getReport()::toString);
        }
    }
}
