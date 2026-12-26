package pers.neige.mobs.entity;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;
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
    private static @NonNull SpawnLedger open(@NonNull Path folder) throws Exception {
        val ledger = new SpawnLedger(folder, false, java.util.logging.Logger.getAnonymousLogger());
        ledger.writer.started.get(10, TimeUnit.SECONDS);
        return ledger;
    }

    @Test
    void adoptsOnlyOnceAndRejectsMissingOrMismatchedLives(@TempDir @NonNull Path folder) throws Exception {
        val old = new MobSnapshot(UUID.randomUUID(), "test:old", 1);
        val killed = new MobSnapshot(UUID.randomUUID(), "test:old", 1);
        val unknown = new MobSnapshot(UUID.randomUUID(), "test:old", 1);
        val path = "jdbc:sqlite:" + folder.resolve("deaths.sqlite");
        try (val db = DriverManager.getConnection(path)) {
            LedgerWriter.update(db, "CREATE TABLE deaths(hi INTEGER,lo INTEGER,PRIMARY KEY(hi,lo)) WITHOUT ROWID");
            LedgerWriter.update(db, "INSERT INTO deaths VALUES(?,?)", killed.getUuid().getMostSignificantBits(),
                    killed.getUuid().getLeastSignificantBits());
        }
        try (val ledger = open(folder)) {
            assertFalse(ledger.restore(old, false).join());
            assertFalse(ledger.restore(killed, true).join());
            assertTrue(ledger.restore(old, true).join());
            assertTrue(ledger.restore(old, true).join());
            assertFalse(ledger.restore(new MobSnapshot(old.getUuid(), "test:wrong", 1), true).join());
            assertTrue(ledger.invalidate(unknown.getUuid(), null, List.of()).join());
            val op = UUID.randomUUID();
            assertTrue(ledger.claim(old, op).join());
            assertFalse(ledger.restore(old, true).join());
            assertTrue(ledger.cancel(old.getUuid(), op).join());
            assertTrue(ledger.restore(old, false).join());
            val next = UUID.randomUUID();
            assertTrue(ledger.claim(old, next).join());
            assertTrue(ledger.finish(old.getUuid(), next, 0, null).join());
        }
        try (val ledger = open(folder)) {
            assertFalse(ledger.restore(old, true).join());
            assertFalse(ledger.restore(unknown, true).join());
            assertFalse(ledger.restore(killed, true).join());
            ledger.invalidate(null, null, List.of()).join();
            assertFalse(ledger.restore(new MobSnapshot(UUID.randomUUID(), "test:old", 1, 1, ledger.generation("test:old")), true).join());
        }
    }

    @Test
    void interruptedSettlementRollsBackCooldownAndReleasesOnlyTheClaim(@TempDir @NonNull Path folder) throws Exception {
        val key = new SpawnLedger.Key(UUID.randomUUID(), "test:point");
        val member = new MobSnapshot(UUID.randomUUID(), "test:a", 1);
        val other = new MobSnapshot(UUID.randomUUID(), "test:b", 1);
        val room = key.world() + "/" + UUID.randomUUID() + "/test:room";
        val state = new SpawnLedger.Change(room, "{\"id\":\"test:room\",\"normal\":[\"" + member.getUuid() + "\"]}", true);
        try (val ledger = open(folder)) {
            ledger.birth(other, null, null);
            ledger.birth(member, ledger.reserve(new SpawnLedger.Slot(key, key, 1), 1, 0), state).join();
            val op = UUID.randomUUID();
            assertTrue(ledger.claim(member, op).join());
            try (val db = DriverManager.getConnection("jdbc:sqlite:" + folder.resolve("deaths.sqlite"))) {
                LedgerWriter.update(db, "CREATE TRIGGER abort_progress BEFORE INSERT ON encounters WHEN NEW.state='fail' "
                        + "BEGIN SELECT RAISE(ABORT,'fail'); END");
                val commit = ledger.finish(member.getUuid(), op, Long.MAX_VALUE, new SpawnLedger.Change(room, "fail", false));
                assertThrows(java.util.concurrent.CompletionException.class, commit::join);
            }
        }
        try (val ledger = open(folder)) {
            assertFalse(ledger.restore(member, false).join());
            assertTrue(ledger.restore(other, false).join());
            assertEquals(0, ledger.usage(key).total());
            assertFalse(ledger.cooling(key, 0));
            assertTrue(ledger.owners.isEmpty());
            assertTrue(ledger.encounters.get(room).contains("\"kills\":0"));
        }
    }

    @Test
    void busyWriterDoesNotBlockCapacityOrLoseAcceptedClaims(@TempDir @NonNull Path folder) throws Exception {
        val point = new SpawnLedger.Key(UUID.randomUUID(), "test:camp");
        val slot = new SpawnLedger.Slot(point, point, 1);
        val mob = new MobSnapshot(UUID.randomUUID(), "test:a", 1);
        val op = UUID.randomUUID();
        try (val ledger = open(folder);
             val db = DriverManager.getConnection("jdbc:sqlite:" + folder.resolve("deaths.sqlite"));
             val sql = db.createStatement()) {
            ledger.birth(mob, ledger.reserve(slot, 2, 0), null).join();
            sql.execute("BEGIN IMMEDIATE");
            val claim = ledger.claim(mob, op);
            try {
                for (int i = 0; i < 11; i++) ledger.writer.submit(1 << 20, 0, false, ignored -> true);
                assertThrows(IllegalStateException.class, () -> ledger.writer.submit(2 << 20, 0, false, ignored -> true));
                assertFalse(claim.isDone());
                try (val reserved = ledger.reserve(slot, 2, 0)) {
                    assertNotNull(reserved);
                    assertEquals(new SpawnLedger.Usage(1, 1, 0), ledger.usage(point));
                }
                assertFalse(claim.isDone());
            } finally {
                sql.execute("ROLLBACK");
            }
            assertTrue(claim.get(5, TimeUnit.SECONDS));
            assertTrue(ledger.finish(mob.getUuid(), op, 0, null).join());
            assertTrue(ledger.writer.ready());
            assertEquals(0, ledger.usage(point).total());
        }
    }

    @Test
    void unloadEnqueuesCancellationBeforeTheNextLookup(@TempDir @NonNull Path folder) throws Exception {
        val mob = new MobSnapshot(UUID.randomUUID(), "test:unload", 1);
        val point = new SpawnLedger.Key(UUID.randomUUID(), "test:point");
        try (val ledger = open(folder);
             val db = DriverManager.getConnection("jdbc:sqlite:" + folder.resolve("deaths.sqlite"));
             val sql = db.createStatement()) {
            ledger.birth(mob, ledger.reserve(new SpawnLedger.Slot(point, point, 1), 1, 0), null).join();
            val op = UUID.randomUUID();
            sql.execute("BEGIN IMMEDIATE");
            val claim = ledger.claim(mob, op);
            ledger.loaded(mob.getUuid(), false);
            val cancel = ledger.cancel(mob.getUuid(), op);
            val restore = ledger.restore(mob, false);
            assertFalse(claim.isDone());
            assertFalse(cancel.isDone());
            assertFalse(restore.isDone());
            assertEquals(new SpawnLedger.Usage(0, 0, 1), ledger.usage(point));
            sql.execute("ROLLBACK");
            assertTrue(restore.get(5, TimeUnit.SECONDS));
            ledger.loaded(mob.getUuid(), true);
            assertEquals(new SpawnLedger.Usage(0, 1, 0), ledger.usage(point));
            assertEquals(0, ledger.writer.status().get("claims").getAsInt());
        }
    }

    @Test
    void reconciliationDoesNotCreditKillsOrReleaseOtherEncounterMembers() {
        val orphan = UUID.randomUUID();
        val survivor = UUID.randomUUID();
        val elite = UUID.randomUUID();
        val room = "{\"id\":\"test:room\",\"kills\":3,\"normal\":[\"" + survivor + "\",\"" + orphan + "\"],\"elite\":\"" + elite + "\"}";
        assertNull(Encounters.prune("room", room, ignored -> false));
        val change = Encounters.prune("room", room, java.util.Set.of(orphan, elite)::contains);
        assertNotNull(change);
        assertTrue(change.tracking());
        val json = com.google.gson.JsonParser.parseString(change.json()).getAsJsonObject();
        assertEquals(3, json.get("kills").getAsInt());
        assertFalse(json.has("elite"));
        assertEquals(1, json.getAsJsonArray("normal").size());
        assertEquals(survivor.toString(), json.getAsJsonArray("normal").get(0).getAsString());
        assertFalse(Encounters.prune("room", change.json(), survivor::equals).tracking());
    }

    @Test
    void concurrentBirthsCannotExceedCapacityAndClearsFreeItOnlyOnCommit(@TempDir @NonNull Path folder) throws Exception {
        val pool = Executors.newFixedThreadPool(16);
        try (val ledger = open(folder);
             val db = DriverManager.getConnection("jdbc:sqlite:" + folder.resolve("deaths.sqlite"));
             val sql = db.createStatement()) {
            val existing = new MobSnapshot(UUID.randomUUID(), "test:existing", 1);
            ledger.birth(existing, null, null).join();
            // 模拟旧登记已占用名额，只留下最后一个新生名额。
            for (int i = 1; i < LedgerWriter.LIFE_LIMIT - 1; i++) ledger.writer.adopted();
            val gate = new CountDownLatch(1);
            val futures = new ArrayList<Future<Boolean>>();
            for (int i = 0; i < 64; i++) futures.add(pool.submit(() -> {
                gate.await();
                try {
                    return ledger.birth(new MobSnapshot(UUID.randomUUID(), "test:mob", 1), null, null).join();
                } catch (IllegalStateException full) {
                    assertEquals("LEDGER_CAPACITY", full.getMessage());
                    return false;
                }
            }));
            gate.countDown();
            int won = 0;
            for (val future : futures) if (future.get(5, TimeUnit.SECONDS)) won++;
            assertEquals(1, won);
            assertTrue(ledger.restore(existing, false).join());
            sql.execute("BEGIN IMMEDIATE");
            val clear = ledger.invalidate(existing.getUuid(), null, List.of());
            val fresh = new MobSnapshot(UUID.randomUUID(), "test:fresh", 1);
            assertThrows(IllegalStateException.class, () -> ledger.birth(fresh, null, null));
            sql.execute("ROLLBACK");
            assertTrue(clear.get(5, TimeUnit.SECONDS));
            assertTrue(ledger.birth(fresh, null, null).join());
            assertEquals(LedgerWriter.LIFE_LIMIT, ledger.writer.status().get("lives").getAsInt());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void sweepsOnlyTheOldGenerationInBatches(@TempDir @NonNull Path folder) throws Exception {
        try (val ledger = open(folder)) {
            for (int i = 0; i < 1025; i++) ledger.birth(new MobSnapshot(UUID.randomUUID(), "test:old", 1), null, null);
            val keep = new MobSnapshot(UUID.randomUUID(), "test:keep", 1);
            ledger.birth(keep, null, null);
            ledger.invalidate(null, "test:old", List.of());
            val fresh = new MobSnapshot(UUID.randomUUID(), "test:old", 1, 1, ledger.generation("test:old"));
            assertTrue(ledger.birth(fresh, null, null).join());
            try (val db = DriverManager.getConnection("jdbc:sqlite:" + folder.resolve("deaths.sqlite"));
                 val sql = db.createStatement()) {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                int count;
                do {
                    try (val rows = sql.executeQuery("SELECT COUNT(*) FROM mob_lives")) {
                        assertTrue(rows.next());
                        count = rows.getInt(1);
                    }
                    if (count == 2) break;
                    Thread.sleep(10);
                } while (System.nanoTime() < deadline);
                assertEquals(2, count);
            }
            assertTrue(ledger.restore(fresh, false).join());
            assertTrue(ledger.restore(keep, false).join());
        }
    }

    @Test
    void churnKeepsOnlySurvivors(@TempDir @NonNull Path folder) throws Exception {
        val survivor = new MobSnapshot(UUID.randomUUID(), "test:survivor", 1);
        try (val ledger = open(folder)) {
            ledger.birth(survivor, null, null);
            for (int round = 0; round < 8; round++) {
                val mobs = new ArrayList<MobSnapshot>();
                for (int i = 0; i < 256; i++) {
                    val mob = new MobSnapshot(UUID.randomUUID(), "test:mob", 1);
                    mobs.add(mob);
                    ledger.birth(mob, null, null);
                }
                val pending = new ArrayList<java.util.concurrent.CompletableFuture<Boolean>>();
                val ops = new ArrayList<UUID>();
                for (val mob : mobs) {
                    val op = UUID.randomUUID();
                    ops.add(op);
                    pending.add(ledger.claim(mob, op));
                }
                pending.forEach(future -> assertTrue(future.join()));
                for (int i = 0; i < mobs.size(); i++) ledger.finish(mobs.get(i).getUuid(), ops.get(i), 0, null);
                assertTrue(ledger.restore(survivor, false).join());
            }
        }
        try (val db = DriverManager.getConnection("jdbc:sqlite:" + folder.resolve("deaths.sqlite"));
             val sql = db.createStatement();
             val rows = sql.executeQuery("SELECT (SELECT COUNT(*) FROM mob_lives), (SELECT COUNT(*) FROM deaths), "
                     + "(SELECT COUNT(*) FROM legacy_seals)")) {
            assertEquals(1, rows.getInt(1));
            assertEquals(0, rows.getInt(2));
            assertEquals(0, rows.getInt(3));
        }
    }

    @Test
    void missingAndCorruptDatabasesStayUnavailable(@TempDir @NonNull Path folder) throws Exception {
        val path = folder.resolve("deaths.sqlite");
        for (boolean missing : List.of(true, false)) {
            if (!missing) java.nio.file.Files.writeString(path, "invalid database content");
            try (val ledger = new SpawnLedger(folder, true, java.util.logging.Logger.getAnonymousLogger())) {
                assertThrows(java.util.concurrent.CompletionException.class, ledger.writer.started::join);
                assertFalse(ledger.writer.ready());
                assertEquals(missing, java.nio.file.Files.notExists(path));
            }
        }
    }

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
        try (val ledger = open(folder)) {
            ledger.birth(new MobSnapshot(regular, "test:a", 1), ledger.reserve(new SpawnLedger.Slot(point, camp, 6), 10, 0), null);
            ledger.birth(new MobSnapshot(elite, "test:b", 1), ledger.reserve(new SpawnLedger.Slot(point, camp, 3), 10, 0), null);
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
                assertThrows(IllegalStateException.class, () -> ledger.birth(new MobSnapshot(UUID.randomUUID(), "test:a", 1), winner, null));
                assertEquals(9, ledger.usage(camp).total());
                assertTrue(ledger.finish(regular, null, 0, null).join());
            } finally {
                pool.shutdownNow();
            }
        }
        try (val ledger = open(folder)) {
            assertEquals(new SpawnLedger.Usage(0, 0, 3), ledger.usage(camp));
            assertTrue(ledger.finish(elite, null, System.currentTimeMillis() + 60000, null).join());
            assertFalse(ledger.finish(elite, null, 0, null).join());
        }
        try (val ledger = open(folder)) {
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
        try (val ledger = open(folder)) {
            assertTrue(ledger.birth(a, ledger.reserve(slot, 4, 0), null).join());
            assertTrue(ledger.birth(other, ledger.reserve(slot, 4, 0), null).join());
            assertTrue(ledger.birth(b, ledger.reserve(slot, 4, 0), null).join());
            ledger.loaded(a.getUuid(), false);
            ledger.loaded(other.getUuid(), false);
            assertTrue(ledger.invalidate(a.getUuid(), null, List.of()).join());
            assertTrue(ledger.invalidate(a.getUuid(), null, List.of()).join());
            assertFalse(ledger.restore(a, false).join());
            assertTrue(ledger.restore(other, false).join());
            assertEquals(new SpawnLedger.Usage(0, 1, 1), ledger.usage(point));
            try (val pending = ledger.reserve(slot, 4, 0)) {
                assertTrue(ledger.invalidate(null, "test:a", List.of()).join());
                assertFalse(ledger.birth(other, pending, null).join());
            }
            assertFalse(ledger.current(a));
            assertTrue(ledger.current(b));
            replacement = new MobSnapshot(UUID.randomUUID(), "test:a", 1, 1, ledger.generation("test:a"));
            assertTrue(ledger.birth(replacement, ledger.reserve(slot, 4, 0), null).join());
        }
        UUID generation;
        try (val ledger = open(folder)) {
            assertFalse(ledger.restore(a, false).join());
            assertFalse(ledger.current(other));
            assertTrue(ledger.current(replacement));
            assertEquals(new SpawnLedger.Usage(0, 0, 2), ledger.usage(point));
            try (val pending = ledger.reserve(slot, 4, 0)) {
                assertTrue(ledger.invalidate(null, null, List.of()).join());
                assertNull(ledger.slot(b.getUuid()));
                assertNull(ledger.slot(replacement.getUuid()));
                assertEquals(new SpawnLedger.Usage(1, 0, 0), ledger.usage(point));
                assertFalse(ledger.birth(b, pending, null).join());
            }
            assertFalse(ledger.current(replacement));
            generation = ledger.generation("test:a");
            assertNotEquals(MobSnapshot.INITIAL_GENERATION, generation);
            assertEquals(generation, ledger.generation("test:b"));
        }
        try (val ledger = open(folder)) {
            assertEquals(0, ledger.usage(point).total());
            assertFalse(ledger.current(b));
            assertEquals(generation, ledger.generation("test:a"));
            ledger.invalidate(null, null, List.of()).join();
            assertNotEquals(generation, ledger.generation("test:a"));
        }
    }

    @Test
    void failedClearKeepsThePreviousGenerationAndCapacity(@TempDir @NonNull Path folder) throws Exception {
        val point = new SpawnLedger.Key(UUID.randomUUID(), "test:pool");
        try (val ledger = open(folder);
             val db = DriverManager.getConnection("jdbc:sqlite:" + folder.resolve("deaths.sqlite"));
             val sql = db.createStatement()) {
            ledger.invalidate(null, "test:a", List.of()).join();
            val mob = new MobSnapshot(UUID.randomUUID(), "test:a", 1, 1, ledger.generation("test:a"));
            assertTrue(ledger.birth(mob, ledger.reserve(new SpawnLedger.Slot(point, point, 1), 1, 0), null).join());
            sql.execute("CREATE TRIGGER reject_clear BEFORE INSERT ON generations BEGIN SELECT RAISE(ABORT,'fail'); END");
            assertThrows(java.util.concurrent.CompletionException.class, () -> ledger.invalidate(null, null, List.of()).join());
            assertFalse(ledger.writer.ready());
            assertNull(ledger.reserve(new SpawnLedger.Slot(point, point, 1), 2, 0));
            try (val recovered = open(folder)) {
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
