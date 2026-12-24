package pers.neige.mobs.entity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.NonNull;
import lombok.val;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pers.neige.mobs.definition.DefinitionCompiler;
import pers.neige.mobs.definition.DefinitionSet.Rule;
import pers.neige.mobs.definition.DefinitionStore;
import static org.junit.jupiter.api.Assertions.*;

class DropTableTest {
    private static final @NonNull String MOB = """
            # 掉落来源。
            test:mob:
              # 底模。
              type: zombie
              # 掉落配置。
              params:
                # 调用共享表。
                drops:
                  # 引用表。
                  - type: table
                    # 表参数。
                    params:
                      # 主表编号。
                      table: test:main
            """;
    private static final @NonNull String TABLES = """
            # 先生成经验，再选一个候选。
            test:main:
              # 按顺序处理各项。
              type: all
              # 主表设置。
              params:
                # 掉落项。
                drops:
                  # 固定经验。
                  - type: experience
                    # 经验参数。
                    params:
                      # 点数。
                      amount: 7
                  # 固定跳过。
                  - type: experience
                    # 概率边界。
                    params:
                      # 经验点数。
                      amount: 12
                      # 从不命中。
                      chance: 0
                  # 调用下一表。
                  - type: table
                    # 表参数。
                    params:
                      # 子表编号。
                      table: test:choice
            # 按权重选择物品或空结果。
            test:choice:
              # 只选一项。
              type: weighted
              # 抽取设置。
              params:
                # 概率分别为四分之一和四分之三。
                weights: [1, 3]
                # 两个候选。
                drops:
                  # 空结果占一个候选。
                  - type: nothing
                  # 真实物品。
                  - type: item
                    # 物品参数。
                    params:
                      # NeigeItems 物品。
                      item: gem
                      # 按贡献分配。
                      recipient: contributors
            """;

    @Test
    void validatesAndKeepsLastGoodSnapshot(@TempDir @NonNull Path root) throws Exception {
        val file = Files.createDirectories(root.resolve("drop-tables")).resolve("base.yml");
        Files.writeString(file, TABLES);
        Files.writeString(Files.createDirectories(root.resolve("mobs")).resolve("mob.yml"), MOB);
        val store = new DefinitionStore(root, Map.of("item", "gem"::equals));
        val report = store.reload();
        assertEquals("passed", report.get("status").getAsString(), report::toString);
        assertEquals(2, report.getAsJsonObject("counts").get("drop-tables").getAsInt());
        val live = store.getActive();
        val ref = "{type: table, params: {table: test:main}}";
        assertEquals("passed", store.check("drop", "death", ref).get("status").getAsString());
        assertEquals("unverified", DefinitionCompiler.checkNode("drop", "death", ref, null).get("status").getAsString());
        assertEquals("failed", store.check("drop", "death", ref.replace("test:main", "test:missing")).get("status").getAsString());
        Files.writeString(file, TABLES.replace("table: test:choice", "table: test:missing"));
        val missing = store.reload();
        val issue = missing.getAsJsonArray("diagnostics").get(0).getAsJsonObject();
        assertEquals("UNKNOWN_REFERENCE", issue.get("code").getAsString());
        assertEquals("drop-tables/base.yml", issue.get("file").getAsString());
        assertEquals("test:main.params.drops[2].params.table", issue.get("path").getAsString());
        assertSame(live, store.getActive());
        for (val invalid : Map.of(
                "CYCLIC_DROP_TABLE", TABLES.replace("- type: nothing", "- {type: table, params: {table: test:main}}"),
                "UNKNOWN_REFERENCE", TABLES.replace("item: gem", "item: missing"),
                "WEIGHT_COUNT", TABLES.replace("[1, 3]", "[2]"),
                "EMPTY_DROP_TABLE", "test:main: {type: all, params: {drops: []}}",
                "INVALID_NUMBER", TABLES.replace("chance: 0", "chance: 1.1")).entrySet()) {
            Files.writeString(file, invalid.getValue());
            val failed = store.reload();
            assertEquals("failed", failed.get("status").getAsString(), failed::toString);
            assertTrue(failed.get("diagnostics").toString().contains(invalid.getKey()), failed::toString);
            assertSame(live, store.getActive());
        }
    }

    @Test
    void entryWeightsStayWithTheirDropsAndSkipDisabledChoices() {
        val entries = "test:pick: {type: weighted, params: {drops: [" +
                "{type: experience, weight: 3, params: {amount: 2}}, {type: nothing}, {type: nothing, weight: 0}]}}";
        for (val source : List.of(entries, entries.replace("weight: 3", "weight: 0"))) {
            val compiled = DefinitionCompiler.compile(Map.of("drop-tables/test.yml", source), Map.of());
            assertNotNull(compiled.getDefinitions(), compiled.getReport()::toString);
            val tables = compiled.getDefinitions().getDropTables();
            for (double draw : new double[]{0, 0.749, 0.75, Math.nextDown(1.0)}) {
                val outputs = new ArrayList<Rule>();
                MobItems.roll(tables.get("test:pick"), tables, () -> draw, outputs);
                assertEquals(source.equals(entries) && draw < 0.75 ? 1 : 0, outputs.size());
            }
        }
        val zero = entries.replace("weight: 3", "weight: 0").replace("{type: nothing}", "{type: nothing, weight: 0}");
        val tables = DefinitionCompiler.compile(Map.of("drop-tables/test.yml", zero), Map.of()).getDefinitions().getDropTables();
        MobItems.roll(tables.get("test:pick"), tables, () -> fail("全零权重不应抽取"), new ArrayList<>());
    }

    @Test
    void rejectsMisplacedWeightsAndChecksDynamicValuesWithoutRunningThem() {
        val yaml = "type: weighted\nparams: {drops: [{type: experience, weight: 2, params: {amount: 5}}]}";
        for (val invalid : List.of(yaml.replace("weighted", "all"), yaml.replace("drops:", "weights: [1], drops:"),
                yaml.replace("weight: 2", "weight: -1"), yaml.replace("weight: 2", "weight: .inf"),
                yaml.replace("weight: 2", "weight: {type: typo}"), yaml.replace("weight: 2", "weight: 'js: ('"),
                yaml.replace("weight: 2", "weight: 'raw: -1'"), yaml.replace("weight: 2", "weight: []"))) {
            val report = DefinitionCompiler.checkNode("drop-table", "death", invalid, null);
            assertEquals("failed", report.get("status").getAsString(), invalid);
        }
        for (val weight : List.of("'<level>'", "'js: global.level * 2'", "{js: 'global.level'}",
                "{type: condition, condition: 'global.level > 2', then: 3, else: 1}",
                "['js: null', '<phase>']")) {
            val report = DefinitionCompiler.checkNode("drop-table", "death", yaml.replace("weight: 2", "weight: " + weight), null);
            assertEquals("unverified", report.get("status").getAsString(), report::toString);
            assertTrue(report.get("diagnostics").toString().contains("drops[0].weight"));
            assertFalse(report.getAsJsonArray("full-java-access").isEmpty());
        }
    }

    @Test
    void choosesOnceAndDoesNotRerollAnEmptyOrMissedResult() {
        val tables = TABLES.replace("item: gem", "item: gem\n          # 半数命中。\n          chance: 0.5");
        val result = DefinitionCompiler.compile(Map.of("mobs/test.yml", MOB, "drop-tables/base.yml", tables),
                Map.of("item", "gem"::equals));
        val definitions = result.getDefinitions();
        assertNotNull(definitions, result.getReport()::toString);
        for (val rolls : List.of(List.of(0.24), List.of(0.25, 0.49), List.of(0.75, 0.5))) {
            val random = new ArrayDeque<>(rolls);
            val outputs = new ArrayList<Rule>();
            MobItems.roll(definitions.getMobs().get("test:mob"), definitions.getDropTables(), random::remove, outputs);
            assertTrue(random.isEmpty());
            assertEquals(rolls.get(0) == 0.25 ? 2 : 1, outputs.size());
            assertEquals("experience", outputs.get(0).getType());
            assertEquals(7, outputs.get(0).number("amount"));
            if (outputs.size() == 2) assertEquals("contributors", outputs.get(1).text("recipient"));
        }
    }

    @Test
    void countsEachSharedSubtableUseAndLimitsExpansion() {
        val tables = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            val entry = i == 0 ? "{type: nothing}" : "{type: table, params: {table: 'test:t" + (i - 1) + "'}}";
            tables.append("test:t").append(i).append(": {type: all, params: {drops: [")
                    .append(entry).append(", ").append(entry).append("]}}\n");
        }
        val report = DefinitionCompiler.compile(Map.of("drop-tables/base.yml", tables.toString()), Map.of()).getReport();
        assertEquals("failed", report.get("status").getAsString());
        assertTrue(report.get("diagnostics").toString().contains("DROP_LIMIT"), report::toString);
        val weighted = tables.toString().replace("type: all, params: {drops:", "type: weighted, params: {weights: [1, 1], drops:");
        val valid = DefinitionCompiler.compile(Map.of("drop-tables/base.yml", weighted), Map.of());
        assertNotNull(valid.getDefinitions(), valid.getReport()::toString);
    }

    @Test
    void rejectsInvalidAmountsOwnershipAndBranches() {
        for (val entry : List.of(
                "type: experience", "type: experience, params: {amount: -1}",
                "type: experience, params: {amount: 32768}", "type: experience, params: {amount: 1.2}",
                "type: experience, params: {amount: 1, recipient: killer}",
                "type: nothing, params: {amount: 1}", "type: table, params: {table: missing}",
                "type: command", "type: item, params: {item: gem, chance: -0.1}")) {
            val report = DefinitionCompiler.checkNode("drop", "death", "{" + entry + "}", null);
            assertEquals("failed", report.get("status").getAsString(), entry);
        }
    }
}
