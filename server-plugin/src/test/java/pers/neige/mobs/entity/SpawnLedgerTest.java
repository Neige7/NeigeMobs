package pers.neige.mobs.entity;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import lombok.NonNull;
import lombok.val;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pers.neige.mobs.common.MobSnapshot;
import pers.neige.mobs.definition.DefinitionCompiler;
import static org.junit.jupiter.api.Assertions.*;

class SpawnLedgerTest {
    @Test
    void onlyCountPlayersForScalingOrConditionsThatCanReadThem() {
        val compiled = DefinitionCompiler.compile(Map.of("mobs/z.yml", "test:z: {type: zombie}",
                "spawners/test.yml", """
                # 没有条件或加成。
                test:plain: {type: fixed, params: {mob: test:z, world: w, x: 0, y: 0, z: 0}}
                # 没有脚本时也必须计入等级加成。
                test:scaled: {type: area, params: {mob: test:z, world: w, x: 0, y: 0, z: 0, radius: 3, level-per-player: 1}}
                # 只读生成等级，字符串中的上下文字段不参与统计。
                test:level:
                  # 自然替换规则。
                  type: natural
                  # 匹配两格。
                  params: {mob: test:z, world: w, x: 0, y: 0, z: 0, radius: 2}
                  # 两个条件均不读取人数。
                  conditions:
                    # 常量条件。
                    - {type: js, params: {content: 'true'}}
                    # 文本里的 players 和 isPlayer 都不等于读取人数。
                    - {type: js, params: {content: 'ctx.spawnLevel > 0 && ctx.spawner !== "ctx.players" && !ctx.isPlayer'}}
                # 另一条件的备用分支可能需要人数。
                test:players:
                  # 固定刷新点。
                  type: fixed
                  # 采用默认等级。
                  params: {mob: test:z, world: w, x: 0, y: 0, z: 0}
                  # 遍历所有条件。
                  conditions:
                    # 第一项不需要人数。
                    - {type: js, params: {content: 'ctx.capacity > 0'}}
                    # 第二项使用条件分支。
                    - {type: js, params: {content: 'ctx.spawnLevel > 1 ? true : ctx.players === 0'}}
                # 完整 Java 脚本可以动态访问。
                test:trusted: {type: fixed, params: {mob: test:z, world: w, x: 0, y: 0, z: 0}, conditions: [{type: js, params: {mode: java, content: 'ctx["players"] === 0'}}]}
                # 附属条件接收完整快照。
                test:extension: {type: fixed, params: {mob: test:z, world: w, x: 0, y: 0, z: 0}, conditions: [{type: extension, params: {id: test:check}}]}
                """), Map.of());
        val definitions = compiled.getDefinitions();
        assertNotNull(definitions, compiled.getReport()::toString);
        val points = definitions.getSpawners();
        assertFalse(SpawnService.needsPlayerCount(points.get("test:plain")));
        assertFalse(SpawnService.needsPlayerCount(points.get("test:level")));
        assertTrue(SpawnService.needsPlayerCount(points.get("test:scaled")));
        assertTrue(SpawnService.needsPlayerCount(points.get("test:players")));
        assertTrue(SpawnService.needsPlayerCount(points.get("test:trusted")));
        assertTrue(SpawnService.needsPlayerCount(points.get("test:extension")));
    }

    @Test
    void boundsSpawnerLineageAndRejectsIndirectRecursion() {
        val initial = java.util.List.of("test:a");
        val second = SpawnService.extend(initial, "test:b");
        assertNotNull(second);
        assertNull(SpawnService.extend(second, "test:a"));
        assertNull(SpawnService.extend(initial, "test:a"));
        assertNull(SpawnService.extend(java.util.List.of("a", "b", "c", "d", "e", "f", "g", "h"), "i"));
        assertEquals(java.util.List.of("test:a"), initial);
    }

    @Test
    void verifiesSpawnerActionReferencesAndKind() {
        val files = new java.util.HashMap<String, String>();
        files.put("mobs/z.yml", "test:z: {type: zombie}");
        files.put("spawners/test.yml", """
                # 默认停用的手动刷新点。
                test:fixed: {type: fixed, params: {mob: test:z, world: w, x: 0, y: 0, z: 0, activation: manual, active: false}}
                # 自然替换只能启停。
                test:replace: {type: natural, params: {mob: test:z, world: w, x: 0, y: 0, z: 0, radius: 2}}
                """);
        files.put("skills/operate.yml", """
                # 主动激活一个点位。
                test:activate: {type: activate-spawner, params: {spawner: test:fixed}}
                # 关闭自然规则。
                test:disable: {type: set-spawner-active, params: {spawner: test:replace, value: false}}
                # 选定中心。
                test:move: {type: teleport, selector: {type: spawner, params: {spawner: test:fixed}}}
                """);
        val valid = DefinitionCompiler.compile(files, Map.of());
        assertNotNull(valid.getDefinitions(), valid.getReport()::toString);
        files.put("skills/operate.yml", """
                # 禁止主动调用自然点。
                test:activate: {type: activate-spawner, params: {spawner: test:replace}}
                # 拒绝不存在的点位。
                test:disable: {type: set-spawner-active, params: {spawner: test:missing, value: false}}
                # 实体动作不能使用刷怪点坐标。
                test:remove: {type: remove, selector: {type: spawner, params: {spawner: test:fixed}}}
                """);
        val invalid = DefinitionCompiler.compile(files, Map.of()).getReport().toString();
        assertTrue(invalid.contains("INVALID_POINT") && invalid.contains("UNKNOWN_REFERENCE") && invalid.contains("TARGET_TYPE"), invalid);
    }

    @Test
    void onlyOnePointCanReserveTheLastSlotAcrossRecovery(@TempDir @NonNull Path folder) throws Exception {
        val world = UUID.randomUUID();
        val camp = new SpawnLedger.Key(world, "test:camp");
        val elite = UUID.randomUUID();
        val regular = UUID.randomUUID();
        val point = new SpawnLedger.Key(world, "test:elite");
        try (val deaths = new DeathLedger(folder); val ledger = new SpawnLedger(folder)) {
            ledger.reserve(new SpawnLedger.Slot(point, camp, 6), 10, 0).confirm(new MobSnapshot(regular, "test:a", 1));
            ledger.reserve(new SpawnLedger.Slot(point, camp, 3), 10, 0).confirm(new MobSnapshot(elite, "test:b", 1));
            ledger.loaded(elite, false);
            ledger.loaded(elite, false);
            val gate = new CountDownLatch(1);
            val pool = Executors.newFixedThreadPool(2);
            try {
                val jobs = new ArrayList<Future<SpawnLedger.Reservation>>();
                for (int i = 0; i < 2; i++) {
                    val slot = new SpawnLedger.Slot(new SpawnLedger.Key(world, "test:gate" + i), camp, 1);
                    jobs.add(pool.submit(() -> {
                        gate.await();
                        return ledger.reserve(slot, 10, 0);
                    }));
                }
                gate.countDown();
                val a = jobs.get(0).get(5, TimeUnit.SECONDS);
                val b = jobs.get(1).get(5, TimeUnit.SECONDS);
                assertTrue((a == null) != (b == null));
                val winner = a == null ? b : a;
                assertEquals(new SpawnLedger.Usage(1, 6, 3), ledger.usage(camp));
                ledger.loaded(elite, true);
                assertEquals(new SpawnLedger.Usage(1, 9, 0), ledger.usage(camp));
                winner.close();
                winner.close();
                assertThrows(IllegalStateException.class, () -> winner.confirm(new MobSnapshot(UUID.randomUUID(), "test:a", 1)));
                assertEquals(9, ledger.usage(camp).total());
                assertTrue(deaths.record(regular));
            } finally {
                pool.shutdownNow();
            }
        }
        try (val ledger = new SpawnLedger(folder)) {
            assertEquals(new SpawnLedger.Usage(0, 0, 3), ledger.usage(camp));
            assertTrue(ledger.release(elite, System.currentTimeMillis() + 60000));
            assertFalse(ledger.release(elite, 0));
        }
        try (val ledger = new SpawnLedger(folder)) {
            assertEquals(0, ledger.usage(camp).total());
            assertTrue(ledger.cooling(point, System.currentTimeMillis()));
            assertFalse(ledger.cooling(point, Long.MAX_VALUE));
        }
    }

    @Test
    void clearsOnlyMatchingGenerationsAndSlotsAcrossRestarts(@TempDir @NonNull Path folder) throws Exception {
        val point = new SpawnLedger.Key(UUID.randomUUID(), "test:pool");
        val slot = new SpawnLedger.Slot(point, point, 1);
        val a = new MobSnapshot(UUID.randomUUID(), "test:a", 1);
        val other = new MobSnapshot(UUID.randomUUID(), "test:a", 1);
        val b = new MobSnapshot(UUID.randomUUID(), "test:b", 1);
        MobSnapshot replacement;
        try (val deaths = new DeathLedger(folder); val ledger = new SpawnLedger(folder)) {
            assertTrue(ledger.reserve(slot, 4, 0).confirm(a));
            assertTrue(ledger.reserve(slot, 4, 0).confirm(other));
            assertTrue(ledger.reserve(slot, 4, 0).confirm(b));
            ledger.loaded(a.getUuid(), false);
            ledger.loaded(other.getUuid(), false);
            assertEquals(java.util.List.of(a.getUuid()), ledger.invalidate(a.getUuid(), null));
            assertTrue(ledger.invalidate(a.getUuid(), null).isEmpty());
            assertTrue(deaths.contains(a.getUuid()));
            assertFalse(deaths.contains(other.getUuid()));
            assertEquals(new SpawnLedger.Usage(0, 1, 1), ledger.usage(point));
            try (val pending = ledger.reserve(slot, 4, 0)) {
                assertFalse(pending.confirm(a));
                assertEquals(java.util.List.of(other.getUuid()), ledger.invalidate(null, "test:a"));
                assertFalse(pending.confirm(other));
            }
            assertFalse(ledger.current(a));
            assertTrue(ledger.current(b));
            replacement = new MobSnapshot(UUID.randomUUID(), "test:a", 1, 1, ledger.generation("test:a"));
            assertTrue(ledger.reserve(slot, 4, 0).confirm(replacement));
        }
        UUID generation;
        try (val deaths = new DeathLedger(folder); val ledger = new SpawnLedger(folder)) {
            assertTrue(deaths.contains(a.getUuid()));
            assertFalse(ledger.current(other));
            assertTrue(ledger.current(replacement));
            assertEquals(new SpawnLedger.Usage(0, 0, 2), ledger.usage(point));
            try (val pending = ledger.reserve(slot, 4, 0)) {
                assertTrue(ledger.invalidate(null, null).isEmpty());
                assertNull(ledger.slot(b.getUuid()));
                assertNull(ledger.slot(replacement.getUuid()));
                assertEquals(new SpawnLedger.Usage(1, 0, 0), ledger.usage(point));
                assertFalse(pending.confirm(b));
            }
            assertFalse(ledger.current(replacement));
            generation = ledger.generation("test:a");
            assertNotEquals(MobSnapshot.INITIAL_GENERATION, generation);
            assertEquals(generation, ledger.generation("test:b"));
        }
        try (val ledger = new SpawnLedger(folder)) {
            assertEquals(0, ledger.usage(point).total());
            assertFalse(ledger.current(b));
            assertEquals(generation, ledger.generation("test:a"));
            ledger.invalidate(null, null);
            assertNotEquals(generation, ledger.generation("test:a"));
        }
    }

    @Test
    void failedClearKeepsThePreviousGenerationAndCapacity(@TempDir @NonNull Path folder) throws Exception {
        val point = new SpawnLedger.Key(UUID.randomUUID(), "test:pool");
        try (val deaths = new DeathLedger(folder); val ledger = new SpawnLedger(folder);
             val db = DriverManager.getConnection("jdbc:sqlite:" + folder.resolve("deaths.sqlite"));
             val sql = db.createStatement()) {
            ledger.invalidate(null, "test:a");
            val mob = new MobSnapshot(UUID.randomUUID(), "test:a", 1, 1, ledger.generation("test:a"));
            assertTrue(ledger.reserve(new SpawnLedger.Slot(point, point, 1), 1, 0).confirm(mob));
            sql.execute("CREATE TRIGGER reject_clear BEFORE INSERT ON generations BEGIN SELECT RAISE(ABORT,'fail'); END");
            assertThrows(SQLException.class, () -> ledger.invalidate(null, null));
            assertTrue(ledger.current(mob));
            assertEquals(1, ledger.usage(point).live());
            try (val recovered = new SpawnLedger(folder)) {
                assertTrue(recovered.current(mob));
                assertEquals(1, recovered.usage(point).waiting());
            }
        }
    }

    @Test
    void preservesFixedLevelAndOnlyScalesBelowZeroAtNegativeHeight() {
        val compiled = DefinitionCompiler.compile(Map.of("mobs/z.yml", "test:z: {type: zombie, params: {level: 4}}",
                "spawners/test.yml", """
                # 小于缩放下限的固定等级。
                test:fixed: {type: fixed, params: {mob: test:z, world: w, x: 0, y: 0, z: 0, level: 0.00001}}
                # 以怪物等级为基数的负高度加成。
                test:scaled: {type: fixed, params: {mob: test:z, world: w, x: 0, y: 0, z: 0, world-scaling: true, world-scale-below-zero: 2}}
                # 独立的玩家人数加成。
                test:party: {type: fixed, params: {mob: test:z, world: w, x: 0, y: 0, z: 0, level-per-player: 1.5}}
                # 玩家缩放先于世界缩放下限。
                test:both: {type: fixed, params: {mob: test:z, world: w, x: 0, y: 0, z: 0, level: 2, level-per-player: 1.5, world-scaling: true, world-scale-base: -4}}
                """), Map.of());
        val definitions = compiled.getDefinitions();
        assertNotNull(definitions, compiled.getReport()::toString);
        val mob = definitions.getMobs().get("test:z");
        val at = new Location(null, 0, 0, 0);
        assertEquals(0.00001, SpawnService.level(mob, definitions.getSpawners().get("test:fixed"), at, 0));
        assertEquals(8.5, SpawnService.level(mob, definitions.getSpawners().get("test:party"), at, 3));
        assertEquals(1.0, SpawnService.level(mob, definitions.getSpawners().get("test:both"), at, 2));
        assertEquals(0.0001, SpawnService.level(mob, definitions.getSpawners().get("test:both"), at, 0));
        val scaled = definitions.getSpawners().get("test:scaled");
        assertEquals(4.0, SpawnService.level(mob, scaled, at, 0));
        at.setY(-0.5);
        assertEquals(6.0, SpawnService.level(mob, scaled, at, 0));
    }

    @Test
    void rejectsDisagreeingGroupLimitsInvalidWeightsAndOverpricedMonsters() {
        val report = DefinitionCompiler.compile(Map.of("mobs/z.yml", "test:z: {type: zombie}",
                "spawners/test.yml", """
                test:a: {type: fixed, params: {mob: test:z, world: w, x: 0, y: 0, z: 0, capacity: 2, group: a}}
                test:b: {type: area, params: {pool: {test:z: -2}, world: w, x: 0, y: 0, z: 0, radius: 3, cost: 3, group: a}}
                """), Map.of()).getReport().toString();
        assertTrue(report.contains("GROUP_CAPACITY") && report.contains("INVALID_NUMBER") && report.contains("INVALID_COST"), report);
    }
}
