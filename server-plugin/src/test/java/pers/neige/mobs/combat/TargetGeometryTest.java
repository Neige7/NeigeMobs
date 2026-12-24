package pers.neige.mobs.combat;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.NonNull;
import lombok.val;
import org.junit.jupiter.api.Test;
import pers.neige.mobs.definition.DefinitionCompiler;
import pers.neige.mobs.definition.DefinitionSet.Rule;

class TargetGeometryTest {
    private static final @NonNull CombatPoint CENTER = new CombatPoint(UUID.randomUUID(), 4, 6, 8);
    private static final @NonNull CombatPoint EAST = new CombatPoint(CENTER.getWorld(), 1, 0, 0);

    @Test
    void shapesUseActualRadiusAndDirection() {
        assertNull(TargetGeometry.direction(CENTER, CENTER));
        assertNull(TargetGeometry.direction(CENTER, new CombatPoint(UUID.randomUUID(), 0, 0, 0)));
        assertEquals(EAST, TargetGeometry.direction(CENTER, CENTER.offset(2, 0, 0)));
        assertFalse(TargetGeometry.contains("line", CENTER, CENTER.offset(-3, 0, 0), EAST, 9, 1));
        assertFalse(TargetGeometry.contains("line", CENTER, CENTER.offset(3, 2, 0), EAST, 13, 1));
        assertTrue(TargetGeometry.contains("line", CENTER, CENTER.offset(3, 1, 0), EAST, 10, 1));
        assertFalse(TargetGeometry.contains("cone", CENTER, CENTER.offset(0, 2, 0), EAST, 4, .5));
        for (int i = 0; i < 4; i++) {
            assertEquals(16, CENTER.distanceSquared(point("sphere", i)), 1e-8);
            assertEquals(16, CENTER.distanceSquared(point("ring", i)), 1e-8);
            assertEquals(CENTER.offset(i + 1, 0, 0), point("line", i));
            val edge = point("rectangle", i);
            assertTrue(Math.abs(edge.getX() - CENTER.getX()) == 4 || Math.abs(edge.getZ() - CENTER.getZ()) == 2);
            for (val shape : List.of("disc", "cone")) {
                val at = point(shape, i);
                double dist = CENTER.distanceSquared(at);
                assertTrue(dist >= 4 - 1e-8 && dist <= 16 + 1e-8);
                if (shape.equals("cone")) assertTrue(at.getX() >= CENTER.getX());
            }
        }
        assertEquals(4 * Math.cos(Math.PI / 4), point("arc", 0).getX() - CENTER.getX(), 1e-8);
    }

    private static @NonNull CombatPoint point(@NonNull String shape, int index) {
        val rule = new Rule("formation", Map.of("shape", shape, "points", 4, "radius", 4,
                "inner-radius", 2, "angle", 90, "half-width", 2), List.of(), null, List.of(), List.of(), "test");
        return TargetGeometry.point(rule, CENTER, EAST, index);
    }

    @Test
    void cornersAndOriginRespectHalfOpenBlocksIncludingNegativeAxes() {
        val definition = DefinitionCompiler.compile(Map.of("mobs/box.yml", """
                # 测试生物。
                test:box:
                  # 底模。
                  type: cow
                  # 技能绑定。
                  skills:
                    # 受伤时。
                    - trigger: hurt
                      # 中断技能。
                      type: cancel
                      # 对比两种取点方式与反序角点。
                      conditions:
                        # 三轴反序。
                        - {type: cuboid, params: {x1: 2, y1: 2, z1: 2, x2: -2, y2: -2, z2: -2}}
                        # 使用所在方块。
                        - {type: origin-location, params: {x: -2, y: 3, z: -1}}
                        # 使用精确坐标。
                        - {type: origin-location, params: {x: -1.25, y: 3.5, z: -0.25, exact: true}}
                """), Map.of());
        val rules = definition.getDefinitions().getMobs().get("test:box").getActions().get(0).getConditions();
        val low = new CombatPoint(CENTER.getWorld(), -2, -2, -2);
        assertTrue(TargetGeometry.inside(rules.get(0), low, null));
        assertFalse(TargetGeometry.inside(rules.get(0), low.offset(4, 0, 0), null));
        assertTrue(TargetGeometry.inside(rules.get(0), CENTER.offset(-2, -2, -2), CENTER));
        assertFalse(TargetGeometry.inside(rules.get(0), CENTER.offset(0, 2, 0), CENTER));
        val point = new CombatPoint(CENTER.getWorld(), -1.25, 3.5, -.25);
        assertTrue(TargetGeometry.originMatches(rules.get(1), point));
        assertTrue(TargetGeometry.originMatches(rules.get(2), point));
        assertTrue(TargetGeometry.originMatches(rules.get(1), point.offset(.125, 0, 0)));
        assertFalse(TargetGeometry.originMatches(rules.get(2), point.offset(.125, 0, 0)));
        assertFalse(TargetGeometry.originMatches(rules.get(1), point.offset(0, 0, .25)));
    }

    @Test
    void chunkPointsKeepBlockOffsetsAcrossZero() {
        val origin = new CombatPoint(CENTER.getWorld(), -16.25, 3.5, -.25);
        val points = new HashSet<CombatPoint>();
        for (int i = 0; i < 25; i++) points.add(TargetGeometry.chunkPoint(origin, 2, i));
        assertEquals(25, points.size());
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
            assertTrue(points.contains(new CombatPoint(CENTER.getWorld(), -17 + 16 * x, 3, -1 + 16 * z)));
        }
    }

    @Test
    void positionTestsRequireSinglePointsAndValidCoordinates() {
        val test = "type: distance-to\nparams: {comparison: le, value: 3}\nselector: ";
        val valid = "{type: location, params: {x: -100, y: 160, z: 3}}";
        assertEquals("passed", DefinitionCompiler.checkNode("condition", "timer", test + valid, null).get("status").getAsString());
        for (val bad : List.of("{type: trigger}", "{type: position, params: {center: world-spawn, anchor: eyes}}",
                "{type: position, params: {center: caster-spawn, predict-ticks: 1}}",
                "{type: location, params: {x: 30000001, y: 160, z: 3}}", "{type: location, params: {x: 1, y: 2}}",
                "{type: chunk-positions, params: {chunk-radius: 1}}")) {
            assertEquals("failed", DefinitionCompiler.checkNode("filter", "hurt", test + bad, null).get("status").getAsString(), bad);
        }
        assertTrue(DefinitionCompiler.checkNode("action", "hurt", "type: damage\nparams: {amount: 1}\nselector: " + valid, null)
                .toString().contains("TARGET_TYPE"));
        for (val bad : List.of("type: origin-location\nparams: {x: 1.25, y: 0, z: 3}",
                "type: cuboid\nparams: {x1: 1, y1: 2, z1: 3, x2: 1, y2: 5, z2: 4}",
                "type: bounding-box-overlap\nparams: {forward: 33}")) {
            assertEquals("failed", DefinitionCompiler.checkNode("condition", "hurt", bad, null).get("status").getAsString(), bad);
        }
        for (val radius : List.of(3, -1, .5)) {
            assertEquals("failed", DefinitionCompiler.checkNode("selector", "hurt",
                    "type: chunk-positions\nparams: {chunk-radius: " + radius + "}", null).get("status").getAsString());
        }
    }

    @Test
    void invalidShapesAndContextsAreRejected() {
        val ring = """
                # 范围选择。
                type: nearby
                # 参数。
                params:
                  # 环形。
                  shape: ring
                  # 外半径。
                  radius: 4
                  # 内半径。
                  inner-radius: 5
                """;
        assertTrue(DefinitionCompiler.checkNode("selector", "hurt", ring, null).toString().contains("OUT_OF_RANGE"));
        assertTrue(DefinitionCompiler.checkNode("selector", "hurt", ring.replace("ring", "sphere"), null)
                .toString().contains("UNUSED_PARAMETER"));
        val line = ring.replace("ring", "line").replace("inner-radius: 5", "direction: trigger");
        assertTrue(DefinitionCompiler.checkNode("selector", "timer", line, null).toString().contains("EVENT_MISMATCH"));
        val move = """
                # 走向单点。
                type: move-to
                # 故意给出多点。
                selector:
                  # 阵列。
                  type: formation
                  # 参数。
                  params:
                    # 圆周。
                    shape: ring
                    # 半径。
                    radius: 3
                    # 点数。
                    points: 4
                """;
        assertTrue(DefinitionCompiler.checkNode("action", "hurt", move, null).toString().contains("TARGET_TYPE"));
    }
}
