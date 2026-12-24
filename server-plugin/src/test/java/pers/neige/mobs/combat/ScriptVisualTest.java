package pers.neige.mobs.combat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.NonNull;
import lombok.val;
import org.junit.jupiter.api.Test;
import pers.neige.mobs.definition.DefinitionCompiler;
import pers.neige.mobs.script.ScriptCall;
import static org.junit.jupiter.api.Assertions.*;

class ScriptVisualTest {
    private static final @NonNull CombatPoint ORIGIN = new CombatPoint(UUID.randomUUID(), 10, 20, 30);

    private static @NonNull List<ScriptCall.Command> commands(@NonNull String code) {
        val result = DefinitionCompiler.compile(Map.of("mobs/test.yml", """
                # 演示施法者。
                test:fx:
                  # 底模。
                  type: cow
                  # 使用受限 JS。
                  skills:
                    # 受击时执行。
                    - trigger: hurt
                      # 脚本动作。
                      type: js
                      # 测试内容。
                      params:
                        # 前面的命令也必须等后续命令通过检查才会返回。
                        content: |-
                          (function() {
                            ctx.setPhase(2);
                """ + code.indent(12) + "          })()"), Map.of());
        val definitions = result.getDefinitions();
        assertNotNull(definitions, result.getReport()::toString);
        val input = new JsonObject();
        val point = new JsonArray();
        point.add(ORIGIN.getX());
        point.add(ORIGIN.getY());
        point.add(ORIGIN.getZ());
        input.add("origin", point);
        val call = new ScriptCall(definitions.getMobs().get("test:fx").getActions().get(0), input, false);
        return call.commands(definitions, ORIGIN, (kind, id) -> switch (kind) {
            case "particle" -> id.equals("minecraft:heart") ? id : null;
            case "sound" -> id.equals("minecraft:block.amethyst_block.hit") ? id : null;
            default -> throw new AssertionError(kind);
        });
    }

    @Test
    void pointAndOptionsBelongToThisCast() {
        val result = commands("""
                ctx.particle('minecraft:heart', ctx.offset(32, -1, 2), 8, 0.1, 0.2, 0.3);
                ctx.sound('minecraft:block.amethyst_block.hit', ctx.origin);
                """);
        assertEquals(3, result.size());
        val particle = result.get(1).rule();
        assertEquals(ORIGIN.offset(32, -1, 2), particle.getParams().get("point"));
        assertEquals(8, particle.number("count"));
        assertEquals(.1, particle.number("horizontal"));
        assertEquals(.2, particle.number("vertical"));
        assertEquals(.3, particle.number("speed"));
        val sound = result.get(2).rule();
        assertEquals(ORIGIN, sound.getParams().get("point"));
        assertEquals(1, sound.number("volume"));
        assertEquals(1, sound.number("pitch"));
    }

    @Test
    void malformedEffectsRejectTheWholeBatch() {
        for (val code : List.of("ctx.particle('minecraft:missing', ctx.origin)",
                "ctx.particle('minecraft:heart', ctx.offset(33,0,0))",
                "ctx.particle('minecraft:heart', [10,20])",
                "ctx.particle('minecraft:heart', ctx.origin, 1.5)",
                "ctx.particle('minecraft:heart', ctx.origin, 129)",
                "ctx.particle('minecraft:heart', ctx.origin, 1, -1)",
                "ctx.particle('minecraft:heart', ctx.origin, 1, 1, 1, 1, 1)",
                "ctx.sound('minecraft:block.amethyst_block.hit', ctx.origin, 1, 3)",
                "ctx.sound('minecraft:block.amethyst_block.hit', ctx.origin, 0/0)",
                "ctx.sound('other:block.fake', ctx.origin)")) {
            val error = assertThrows(IllegalArgumentException.class, () -> commands(code));
            assertTrue(error.getMessage().contains("JS_RESULT mobs/test.yml:"), error::getMessage);
        }
    }
}
