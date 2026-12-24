package pers.neige.mobs.combat;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import lombok.NonNull;
import lombok.val;
import org.junit.jupiter.api.Test;
import pers.neige.mobs.definition.DefinitionCompiler;
import pers.neige.mobs.definition.NodeCatalog;
import pers.neige.mobs.script.ScriptProgram;
import pers.neige.mobs.script.SkillExtensions;
import static org.junit.jupiter.api.Assertions.*;

class ScriptBattleTest {
    @Test
    void malformedVariableTextRejectsTheWholeCommandList() {
        val result = DefinitionCompiler.compile(Map.of("variables/text.yml", """
                # 怪物的持久文本。
                test:label: {type: text, params: {scope: mob, lifetime: persistent}}
                """, "mobs/script.yml", """
                # 半血预演用怪物。
                test:boss:
                  # 基础物种。
                  type: zombie
                  # 验证脚本批量提交。
                  skills:
                    # 第一次受伤时触发。
                    - trigger: hurt
                      # 受限脚本。
                      type: js
                      # 脚本参数。
                      params:
                        # 非法文本应让前面的改阶段命令一并失效。
                        content: |-
                          (function() {
                            ctx.setPhase(2);
                            ctx.setValue("test:label", "\\uD800");
                          })()
                """), Map.of());
        assertNotNull(result.getDefinitions(), result.getReport()::toString);
        val preview = HalfHealth.preview(result.getDefinitions(), "test:boss");
        val step = preview.getAsJsonArray("steps").get(0).getAsJsonObject();
        assertTrue(step.getAsJsonArray("trace").isEmpty(), step::toString);
        assertTrue(step.get("reason").getAsString().contains("expected=scalar"), step::toString);
    }

    @Test
    void javaExtensionUsesTheSameActionsAndCannotSurviveUnregistration() throws Exception {
        val owner = new Object();
        val input = Map.of("mobs/guard.yml", """
                test:boss:
                  type: zombie
                  skills:
                    - trigger: hurt
                      type: extension
                      params:
                        id: test:counter
                        argument: "8"
                """);
        try (val ignored = SkillExtensions.register(owner, "action", "test:counter", "按仇恨反击", true, context -> {
            val state = context.getInput();
            if (state.get("phase").getAsInt() == 1 && state.get("healthAfter").getAsDouble() <= 50) {
                context.submit("set-phase", null, 2);
                context.submit("damage", state.get("highestThreat").getAsString(), Integer.valueOf(context.getArgument()));
            }
        })) {
            assertTrue(NodeCatalog.describe("action", "extension").toString().contains("test:counter"));
            val compiled = DefinitionCompiler.compile(input, Map.of());
            assertEquals("passed", compiled.getReport().get("status").getAsString());
            assertEquals("passed", HalfHealth.preview(compiled.getDefinitions(), "test:boss").get("status").getAsString());
            SkillExtensions.release(owner);
            assertEquals("unverified", HalfHealth.preview(compiled.getDefinitions(), "test:boss").get("status").getAsString());
        }
        assertFalse(SkillExtensions.contains("action", "test:counter"));
    }

    private static @NonNull DefinitionCompiler.Result compile(@NonNull String code) {
        return DefinitionCompiler.compile(Map.of("mobs/script.yml", """
                test:boss:
                  type: zombie
                  skills:
                    - trigger: hurt
                      type: js
                      params:
                        content: |-
                """ + code.indent(10)), Map.of());
    }

    @Test
    void apiRejectsHostAccessAndLoopsBeforeExecution() {
        for (val code : new String[]{"Java.type('java.lang.Math')", "ctx.getClass()", "ctx.caster.getClass()",
                "(function() { while (true) {} })()", "ctx['phase']", "load('example')"}) {
            val result = compile(code);
            assertNull(result.getDefinitions(), code);
            assertTrue(result.getReport().toString().contains("JS_ACCESS"), result.getReport().toString());
        }
    }

    @Test
    void validatesAllCommandsBeforeApplyingAnyAndReportsTheYamlLine() {
        val result = compile("""
                (function() {
                  ctx.setPhase(2);
                  return 4;
                })()
                """);
        val preview = HalfHealth.preview(result.getDefinitions(), "test:boss");
        val reason = preview.getAsJsonArray("steps").get(0).getAsJsonObject().get("reason").getAsString();
        assertTrue(reason.contains("mobs/script.yml:10") && reason.contains("expected=void actual=number"), reason);
        val valid = compile("""
                (function() {
                  const limit = ctx.maxHealth / 2;
                  if (ctx.phase === 1 && ctx.healthBefore > limit && ctx.healthAfter <= limit) {
                    ctx.setPhase(2);
                    ctx.damage(ctx.highestThreat, Math.abs(-8));
                  }
                })()
                """);
        assertNotNull(valid.getDefinitions(), valid.getReport().toString());
        assertEquals("passed", HalfHealth.preview(valid.getDefinitions(), "test:boss").get("status").getAsString());
    }

    @Test
    void reusedFunctionNeverRetainsCommandsOrParametersAfterAnError() {
        val result = compile("""
                (function() {
                  const old = ctx.phase;
                  ctx.setPhase(old + 1);
                  if (ctx.healthAfter < 0) throw new Error('bad-hit');
                  ctx.damage(ctx.trigger, ctx.phase);
                })()
                """);
        val action = result.getDefinitions().getMobs().get("test:boss").getActions().get(0);
        val program = (ScriptProgram) action.getParams().get("program");
        for (int i = 0; i < 24; i++) {
            val input = new JsonObject();
            input.addProperty("phase", i + 1);
            input.addProperty("healthAfter", i < 8 ? -1 : 10);
            input.addProperty("trigger", "target-" + i);
            if (i < 8) {
                val error = assertThrows(IllegalArgumentException.class, () -> program.execute(input, false));
                assertTrue(error.getMessage().contains("JS_RUNTIME mobs/script.yml:"));
                assertTrue(error.getMessage().contains("bad-hit"));
            } else {
                val actions = program.execute(input, i % 2 == 0).getAsJsonArray("actions");
                assertEquals(2, actions.size());
                assertEquals("target-" + i, actions.get(1).getAsJsonArray().get(1).getAsString());
                assertEquals(i + 2, actions.get(1).getAsJsonArray().get(2).getAsInt());
            }
            assertEquals(i + 1, input.get("phase").getAsInt());
        }
    }

    @Test
    void simultaneousEvaluationsDoNotShareBindings() throws Exception {
        val result = compile("(function() { const n = ctx.phase; ctx.setPhase(n + 1); })()");
        val action = result.getDefinitions().getMobs().get("test:boss").getActions().get(0);
        val program = (ScriptProgram) action.getParams().get("program");
        val pool = Executors.newFixedThreadPool(2);
        try {
            val jobs = new ArrayList<Future<Integer>>();
            for (int i = 1; i <= 20; i++) {
                int phase = i;
                jobs.add(pool.submit(() -> {
                    val input = new JsonObject();
                    input.addProperty("phase", phase);
                    return program.execute(input, true).getAsJsonArray("actions").get(0).getAsJsonArray().get(2).getAsInt();
                }));
            }
            for (int i = 0; i < jobs.size(); i++) assertEquals(i + 2, jobs.get(i).get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void apiReadsAndWritesPersistentLevel() {
        val result = compile("(function() { ctx.setLevel(ctx.level + 1); })()");
        val action = result.getDefinitions().getMobs().get("test:boss").getActions().get(0);
        val program = (ScriptProgram) action.getParams().get("program");
        val input = new JsonObject();
        input.addProperty("level", 4);
        val command = program.execute(input, false).getAsJsonArray("actions").get(0).getAsJsonArray();
        assertEquals("set-level", command.get(0).getAsString());
        assertEquals(5, command.get(2).getAsInt());
    }

    @Test
    void trustedModeIsDiscoverableAndNeverInvokedByPreview() {
        val result = DefinitionCompiler.compile(Map.of("mobs/trusted.yml", """
                test:boss:
                  type: zombie
                  skills:
                    - trigger: hurt
                      type: js
                      params:
                        mode: java
                        content: "(function() { throw new Error('must not execute'); })()"
                """), Map.of());
        assertEquals(1, result.getReport().getAsJsonArray("full-java-access").size());
        val preview = HalfHealth.preview(result.getDefinitions(), "test:boss");
        assertEquals("unverified", preview.get("status").getAsString());
        assertTrue(preview.toString().contains("JAVA_UNVERIFIED"));
    }
}
