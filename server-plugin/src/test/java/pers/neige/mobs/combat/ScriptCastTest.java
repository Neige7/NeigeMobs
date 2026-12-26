package pers.neige.mobs.combat;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;
import lombok.NonNull;
import lombok.val;
import org.junit.jupiter.api.Test;
import pers.neige.mobs.definition.DefinitionCompiler;
import pers.neige.mobs.script.ScriptCall;
import pers.neige.mobs.script.SkillExtensions;
import static org.junit.jupiter.api.Assertions.*;

class ScriptCastTest {
    private static @NonNull DefinitionCompiler.Result compile(@NonNull String code, @NonNull String skills) {
        return DefinitionCompiler.compile(Map.of("skills/actions.yml", skills, "mobs/script.yml", """
                # 预演守卫。
                test:boss:
                  # 物种。
                  type: zombie
                  # 事件列表。
                  skills:
                    # 失血后执行。
                    - trigger: hurt
                      # 默认脚本。
                      type: js
                      # 脚本参数。
                      params:
                        # 按分支调用。
                        content: |-
                """ + code.indent(10)), Map.of());
    }

    @Test
    void apiCastsCheckNestedSkillsWithoutBorrowingDamageOrSelectionContext() {
        val result = DefinitionCompiler.compile(Map.of("skills/api.yml", """
                # 主动施法可传入触发者。
                test:hit: {type: damage, params: {amount: 1}, selector: {type: trigger}}
                # 允许嵌套调用。
                test:outer: {type: cast, params: {skill: test:hit}}
                # 同步伤害动作需要原始事件。
                test:cancel: {type: cancel-event}
                # 引用链不能绕过校验。
                test:indirect: {type: cast, params: {skill: test:cancel}}
                # 外部调用不提供已选列表。
                test:selected: {type: swing, selector: {type: selected}}
                # 仅濒死事件有复活上下文。
                test:revive: {type: revive, params: {unit: points, value: 1}}
                """), Map.of());
        assertNotNull(result.getDefinitions(), result.getReport()::toString);
        val ids = result.getDefinitions().getApiSkills();
        assertEquals(java.util.Set.of("test:outer", "test:hit"), ids);
        assertThrows(UnsupportedOperationException.class, () -> ids.add("test:cancel"));
    }

    @Test
    void fragmentUsesTheActiveSkillsAndKeepsExistenceChecksOptional() {
        val active = compile("ctx.cast('test:known')", "test:known: {type: cancel}").getDefinitions();
        val source = "type: js\nparams:\n  content: ctx.cast('test:known')";
        val checked = DefinitionCompiler.checkNode("action", "hurt", source, active);
        assertEquals("passed", checked.get("status").getAsString(), checked::toString);
        for (val missing : List.of("test:missing", "invalid", "a:" + "x".repeat(127))) {
            val report = DefinitionCompiler.checkNode("action", "hurt", source.replace("test:known", missing), active);
            assertTrue(report.toString().contains(missing.equals("test:missing") ? "UNKNOWN_REFERENCE" : "INVALID_ID"),
                    report::toString);
        }
        val optional = DefinitionCompiler.checkNode("condition", "hurt",
                "type: skill-exists\nparams: {skill: test:missing, equals: false}", active);
        assertEquals("passed", optional.get("status").getAsString(), optional::toString);
    }

    @Test
    void requiresOneLiteralInApiActionsAndResolvesEvenDeadBranches() {
        for (val bad : List.of("ctx.cast()", "ctx.cast(3)", "ctx.cast(ctx.signalName)",
                "ctx.cast('test:' + 'a')", "ctx.cast('test:a', ctx.selected)")) {
            val report = DefinitionCompiler.checkNode("action", "hurt", "type: js\nparams:\n  content: " + bad, null);
            assertTrue(report.toString().contains("JS_CAST"), report::toString);
        }
        val source = "type: js\nparams:\n  content: ctx.cast('test:a')";
        for (val category : List.of("condition", "selector", "filter")) {
            val report = DefinitionCompiler.checkNode(category, "hurt", source, null);
            assertTrue(report.toString().contains("JS_CAST"), report::toString);
        }
        val unchecked = DefinitionCompiler.checkNode("action", "hurt", source, null);
        assertEquals("unverified", unchecked.get("status").getAsString(), unchecked::toString);
        val bad = compile("""
                (function() {
                  if (false) {
                    ctx.cast("test:missing");
                  } else ctx.cast("test:a");
                })()
                """, "test:a: {type: cancel}");
        assertNull(bad.getDefinitions());
        val diagnostic = bad.getReport().getAsJsonArray("diagnostics").get(0).getAsJsonObject();
        assertEquals("UNKNOWN_REFERENCE", diagnostic.get("code").getAsString(), diagnostic::toString);
        assertTrue(diagnostic.get("path").getAsString().endsWith("params.content"));
        assertEquals(17, diagnostic.get("line").getAsInt(), diagnostic::toString);
        assertEquals(15, diagnostic.get("column").getAsInt(), diagnostic::toString);
    }

    @Test
    void nativeAndScriptEdgesShareCycleDepthAndEventValidation() {
        val loop = compile("ctx.cast('test:a')", """
                # 原生转发。
                test:a: {type: cast, params: {skill: test:b}}
                # 未执行的脚本分支也要查环。
                test:b: {type: js, params: {content: '(function() { if (false) ctx.cast("test:a"); })()'}}
                """);
        assertTrue(loop.getReport().toString().contains("CYCLIC_SKILL"), loop.getReport()::toString);
        val chain = new StringBuilder("test:s0: {type: cancel}\n");
        for (int i = 1; i < 64; i++) {
            chain.append("test:s").append(i).append(": {type: cast, params: {skill: test:s").append(i - 1).append("}}\n");
        }
        chain.append("test:a: {type: js, params: {content: 'ctx.cast(\"test:s63\")'}}\n");
        val deep = compile("ctx.cast('test:a')", chain.toString());
        assertTrue(deep.getReport().toString().contains("CALL_DEPTH"), deep.getReport()::toString);
        for (val target : List.of("test:hit: {type: cancel-event}",
                "test:hit: {type: swing, selector: {type: selected}}")) {
            val bad = compile("ctx.cast('test:route')",
                    "test:route: {type: cast, params: {skill: test:hit}}\n" + target);
            assertTrue(bad.getReport().toString().contains("EVENT_MISMATCH"), bad.getReport()::toString);
        }
    }

    @Test
    void impactAndSpawnWithSelectionDoNotShareEventValidation() {
        val result = DefinitionCompiler.compile(Map.of("mobs/actor.yml", """
                # 生成事件没有触发者。
                test:actor:
                  # 底模。
                  type: zombie
                  # 生成时先选中自己。
                  skills:
                    # 生成事件。
                    - trigger: spawn
                      # 传给引用链。
                      type: with-targets
                      # 仅自己。
                      selector: {type: caster}
                      # 调用分发技能。
                      actions:
                        # 脚本转发。
                        - {type: js, params: {content: 'ctx.cast("test:route")'}}
                """, "skills/actions.yml", """
                # 命中回调和外层都持有 selected。
                test:route:
                  # 顺序检查。
                  type: sequence
                  # 先访问有效的命中上下文。
                  actions:
                    # 命中后拥有触发者。
                    - type: projectile
                      # 射线射程。
                      params: {mode: ray, range: 10}
                      # 继承目标。
                      selector: {type: selected}
                      # 命中分支。
                      actions:
                        # 原生调用。
                        - {type: cast, params: {skill: test:hit}}
                    # 生成分支不可沿用命中上下文的验证结果。
                    - {type: js, params: {content: 'ctx.cast("test:hit")'}}
                # 作用于触发者。
                test:hit: {type: swing, selector: {type: trigger}}
                """), Map.of());
        assertNull(result.getDefinitions());
        assertTrue(result.getReport().toString().contains("EVENT_MISMATCH"), result.getReport()::toString);
    }

    @Test
    void executesEachRequestedCallOnceAndKeepsCancellationAndOrder() {
        val result = compile("""
                (function() {
                  if (ctx.phase === 1 && ctx.healthAfter <= 50) {
                    ctx.setPhase(2);
                    ctx.cast("test:hit");
                    ctx.cast("test:hit");
                    ctx.cast("test:stop");
                    ctx.setPhase(3);
                  }
                })()
                """, """
                # 两次调用各扣四点。
                test:hit:
                  # 伤害。
                  type: damage
                  # 原生伤害值。
                  params: {amount: 4}
                  # 原生目标。
                  selector: {type: highest-threat}
                  # 使用已提交的上一条命令结果。
                  conditions:
                    # 第二阶段。
                    - {type: phase, params: {equals: 2}}
                # 终止当前施法。
                test:stop: {type: cancel}
                """);
        assertNotNull(result.getDefinitions(), result.getReport()::toString);
        val preview = HalfHealth.preview(result.getDefinitions(), "test:boss");
        assertEquals("passed", preview.get("status").getAsString(), preview::toString);
    }

    @Test
    void validatesTheEntireBatchBeforeDispatchAndRejectsUndeclaredCommands() throws Exception {
        val skill = "test:hit: {type: set-phase, params: {phase: 2}}";
        val result = compile("(function() { ctx.cast('test:hit'); ctx.setPhase(-1); })()", skill);
        val preview = HalfHealth.preview(result.getDefinitions(), "test:boss");
        val first = preview.getAsJsonArray("steps").get(0).getAsJsonObject();
        assertTrue(first.getAsJsonArray("trace").isEmpty(), first::toString);
        assertTrue(first.get("reason").getAsString().contains("expected=phase"), first::toString);
        val excess = compile("(function() {" + "ctx.cast('test:hit');".repeat(65) + "})()", skill);
        val rejected = HalfHealth.preview(excess.getDefinitions(), "test:boss");
        assertTrue(rejected.toString().contains("ACTION_LIMIT"), rejected::toString);
        val trusted = DefinitionCompiler.compile(Map.of("skills/trusted.yml", skill + """

                # 完整权限脚本没有预先声明的调用目标。
                test:trusted:
                  # 显式使用 Java 模式。
                  type: js
                  # 模式与内容。
                  params:
                    # 此处不执行任何 Java 调用。
                    mode: java
                    # 尝试提交未声明的技能。
                    content: 'emit("cast", null, "test:hit")'
                """), Map.of()).getDefinitions();
        val call = new ScriptCall(trusted.getSkills().get("test:trusted"), new JsonObject(), false);
        assertThrows(IllegalArgumentException.class, () -> call.commands(trusted));
        try (val ignored = SkillExtensions.register(new Object(), "action", "test:extension", "不可临时调用技能", true,
                ctx -> ctx.submit("cast", "test:hit", null))) {
            val compiled = DefinitionCompiler.compile(Map.of("skills/test.yml", skill
                    + "\ntest:external: {type: extension, params: {id: test:extension}}"), Map.of());
            val definitions = compiled.getDefinitions();
            val request = new ScriptCall(definitions.getSkills().get("test:external"), new JsonObject(), true);
            val error = assertThrows(IllegalArgumentException.class, () -> request.commands(definitions));
            assertTrue(error.getMessage().contains("declared-skill"));
        }
    }
}
