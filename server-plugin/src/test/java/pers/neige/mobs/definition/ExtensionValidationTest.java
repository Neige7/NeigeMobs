package pers.neige.mobs.definition;

import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.NonNull;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pers.neige.mobs.script.ScriptCall;
import pers.neige.mobs.script.SkillExtensions;
import static org.junit.jupiter.api.Assertions.*;

class ExtensionValidationTest {
    private static final @NonNull String NODE = """
            # 仅检查扩展参数。
            type: extension
            # 传给附属的输入。
            inputs:
              # 固定加成。
              boost: {type: literal, params: {value: 2}}
              # 次数。
              count: {type: literal, params: {value: 3}}
            # 扩展配置。
            params:
              # 本测试注册的动作。
              id: test:validate
            """;
    private static final @NonNull String RAW = "  value=<inputs.boost>  ";
    private static final @NonNull String INVALID = NODE + "  # 保留两端空格。\n  argument: '" + RAW + "'\n";

    @Test
    void lambdaStillRegistersAndClosedHandlersAreUnverified() throws Exception {
        val node = INVALID.replace("test:validate", "test:legacy-validator");
        assertEquals("unverified", DefinitionCompiler.checkNode("action", "hurt", node, null).get("status").getAsString());
        try (val ignored = SkillExtensions.register(this, "action", "test:legacy-validator", "旧式扩展", false,
                context -> fail("检查不能执行动作"))) {
            assertEquals("passed", DefinitionCompiler.checkNode("action", "hurt", node, null).get("status").getAsString());
        }
        assertEquals("unverified", DefinitionCompiler.checkNode("action", "hurt", node, null).get("status").getAsString());
    }

    private static void rejected(@NonNull JsonObject report, @NonNull String path) {
        assertEquals("failed", report.get("status").getAsString(), report::toString);
        val issues = report.getAsJsonArray("diagnostics");
        assertEquals(1, issues.size(), report::toString);
        val issue = issues.get(0).getAsJsonObject();
        assertEquals("EXTENSION_ARGUMENT", issue.get("code").getAsString(), report::toString);
        assertEquals(path, issue.get("path").getAsString());
    }

    @Test
    void mapArgumentsStayTypedAndReadOnlyAcrossValidationAndExecution(@TempDir @NonNull Path root) throws Exception {
        val yaml = NODE + """
                  # 嵌套参数。
                  argument:
                    # 保留超过双精度整数范围的值。
                    id: 9007199254740993
                    # 是否启用。
                    enabled: true
                    # 属性值。
                    values:
                      # 小数比例。
                      攻击力: 0.25
                    # 分号和等号均属于文本。
                    names: ['a;b=c']
                """;
        val seen = new ArrayList<Map<String, Object>>();
        val handler = new SkillExtensions.MapHandler() {
            @Override public void validate(@NonNull Map<String, Object> argument, @NonNull Set<String> inputs) {
                assertEquals(Set.of("boost", "count"), inputs);
                if (argument.isEmpty()) throw new IllegalArgumentException("缺少参数");
                assertEquals(Map.of("id", 9007199254740993L, "enabled", true, "values", Map.of("攻击力", .25),
                        "names", List.of("a;b=c")), argument);
                assertThrows(UnsupportedOperationException.class, argument::clear);
                assertThrows(UnsupportedOperationException.class, () -> ((Map<?, ?>) argument.get("values")).clear());
                assertThrows(UnsupportedOperationException.class, () -> ((List<?>) argument.get("names")).clear());
                seen.add(argument);
            }
            @Override public void run(SkillExtensions.@NonNull Context context, @NonNull Map<String, Object> argument) {
                assertSame(seen.get(0), argument);
                assertNull(context.getArgument());
                seen.add(argument);
            }
        };
        val store = new DefinitionStore(root, Map.of());
        try (val ignored = SkillExtensions.registerMap(this, "action", "test:validate", "映射扩展", true, handler)) {
            rejected(DefinitionCompiler.checkNode("action", "hurt", INVALID, null), "params.argument");
            rejected(DefinitionCompiler.checkNode("action", "hurt", NODE, null), "params.id");
            val file = Files.createDirectories(root.resolve("skills")).resolve("map.yml");
            Files.writeString(file, "# 检查发布和执行。\ntest:skill:\n" + yaml.indent(2));
            assertTrue(store.reload().get("applied").getAsBoolean());
            assertEquals(1, seen.size());
            val rule = store.getActive().getSkills().get("test:skill");
            new ScriptCall(rule, new JsonObject(), true);
            new ScriptCall(rule, new JsonObject(), false);
            assertEquals(3, seen.size());
        }
        try (val ignored = SkillExtensions.register(this, "action", "test:validate", "文本扩展", true,
                context -> fail("不应执行类型不匹配的处理器"))) {
            rejected(DefinitionCompiler.checkNode("action", "hurt", yaml, null), "params.argument");
            assertThrows(IllegalArgumentException.class, () ->
                    new ScriptCall(store.getActive().getSkills().get("test:skill"), new JsonObject(), false));
        }
    }

    @Test
    void rejectsAHandlerReplacedDuringAnotherValidation() throws Exception {
        val original = new Object();
        val next = new Object();
        val swap = new SkillExtensions.Handler() {
            @Override public void run(SkillExtensions.@NonNull Context context) { fail("校验不能执行动作"); }
            @Override public void validate(@Nullable String argument, @NonNull Set<String> inputs) {
                SkillExtensions.release(original);
                SkillExtensions.register(next, "action", "test:first", "新处理器", false, context -> {});
            }
        };
        try (val first = SkillExtensions.register(original, "action", "test:first", "原处理器", false, context -> {});
             val second = SkillExtensions.register(this, "action", "test:second", "更换前一项", false, swap)) {
            val report = DefinitionCompiler.checkNode("action", "hurt", """
                    # 按声明顺序检查两个处理器。
                    type: sequence
                    # 第二项会更换第一项的注册。
                    actions:
                      # 首个扩展。
                      - type: extension
                        # 指向原处理器。
                        params: {id: 'test:first'}
                      # 再检查另一扩展。
                      - type: extension
                        # 触发替换。
                        params: {id: 'test:second'}
                    """, null);
            assertEquals("failed", report.get("status").getAsString(), report::toString);
            val error = report.getAsJsonArray("diagnostics").get(0).getAsJsonObject();
            assertEquals("EXTENSION_VALIDATOR", error.get("code").getAsString(), report::toString);
            assertEquals("actions[0].params.id", error.get("path").getAsString());
        } finally {
            SkillExtensions.release(next);
        }
    }

    @Test
    void validatesAtPublicationAndKeepsActiveDefinitionsOnFailure(@TempDir @NonNull Path root) throws Exception {
        val seen = new ArrayList<@Nullable String>();
        val handler = new SkillExtensions.Handler() {
            @Override public void run(SkillExtensions.@NonNull Context context) { fail("校验不能执行动作"); }
            @Override public void validate(@Nullable String argument, @NonNull Set<String> inputs) {
                seen.add(argument);
                assertEquals(Set.of("boost", "count"), inputs);
                assertThrows(UnsupportedOperationException.class, () -> inputs.remove("boost"));
                if (!"ok".equals(argument)) throw new IllegalArgumentException("参数应为 ok");
            }
        };
        try (val ignored = SkillExtensions.register(this, "action", "test:validate", "校验动作", false, handler)) {
            rejected(DefinitionCompiler.checkNode("action", "hurt", NODE, null), "params.id");
            rejected(DefinitionCompiler.checkNode("action", "hurt", INVALID, null), "params.argument");
            assertEquals(Arrays.asList(null, RAW), seen);
            seen.clear();

            val file = Files.createDirectories(root.resolve("skills")).resolve("test.yml");
            val skill = "# 测试重载的独立技能。\ntest:skill:\n" + INVALID.indent(2);
            Files.writeString(file, skill.replace(RAW, "ok"));
            val store = new DefinitionStore(root, Map.of());
            assertTrue(store.reload().get("applied").getAsBoolean());
            val active = store.getActive();
            assertNotNull(active);
            Files.writeString(file, skill);
            val sync = store.reload();
            assertEquals(List.of("ok", RAW), seen);
            assertSame(active, store.getActive());

            seen.clear();
            val worker = new ArrayDeque<Runnable>();
            val owner = new ArrayDeque<Runnable>();
            val pending = store.reloadAsync(worker::add, owner::add);
            worker.remove().run();
            assertTrue(seen.isEmpty(), "后台读取时不得调用附属");
            assertFalse(pending.isDone());
            owner.remove().run();
            assertEquals(List.of(RAW), seen);
            assertTrue(pending.isDone());
            assertSame(active, store.getActive());
            for (val report : List.of(sync, pending.join())) {
                rejected(report, "test:skill.params.argument");
                assertFalse(report.get("applied").getAsBoolean());
                assertEquals(active.getRevision(), report.get("active-revision").getAsString());
            }
        }
    }
}
