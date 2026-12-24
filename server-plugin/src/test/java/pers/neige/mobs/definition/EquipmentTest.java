package pers.neige.mobs.definition;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import lombok.NonNull;
import lombok.val;
import org.junit.jupiter.api.Test;
import pers.neige.mobs.combat.CombatPoint;
import pers.neige.mobs.combat.HurtSkills;
import static org.junit.jupiter.api.Assertions.*;

class EquipmentTest {
    private static final @NonNull Map<String, Predicate<String>> REGISTRY = Map.of(
            "item", "guard-hat"::equals, "material", "iron-helmet"::equals,
            "enchantment", "minecraft:unbreaking"::equals);

    @Test
    void validatesSlotsReferencesAndInputTypes() {
        for (val valid : List.of(
                "wearing, params: {slot: head, item: guard-hat}",
                "wearing, params: {slot: head, material: iron-helmet}",
                "enchantment-level, params: {enchantment: 'minecraft:unbreaking'}",
                "compare-inputs, params: {comparison: eq}, inputs: {left: {type: equipment, params: {slot: head, property: material}}, right: {type: literal, params: {value: iron-helmet}}}",
                "compare-inputs, params: {comparison: ge}, inputs: {left: {type: equipment, params: {slot: off-hand, property: amount}}, right: {type: literal, params: {value: 1}}}")) {
            for (val category : List.of("condition", "filter")) {
                val report = DefinitionCompiler.checkNode(category, "hurt", "{type: " + valid + "}", null, REGISTRY);
                assertEquals("passed", report.get("status").getAsString(), report::toString);
            }
        }
        for (val invalid : List.of(
                "wearing, params: {slot: head}",
                "wearing, params: {slot: hand, material: iron-helmet}",
                "wearing, params: {slot: head, item: guard-hat, material: iron-helmet}",
                "wearing, params: {slot: head, item: unknown}",
                "wearing, params: {slot: feet, material: missing-boots}",
                "enchantment-level, params: {slot: tail, enchantment: 'minecraft:unbreaking'}",
                "enchantment-level, params: {enchantment: 'minecraft:missing'}",
                "enchantment-level, params: {enchantment: unbreaking}",
                "compare-inputs, params: {comparison: eq}, inputs: {left: {type: equipment, params: {slot: head, property: item-id}}, right: {type: literal, params: {value: 2}}}")) {
            val report = DefinitionCompiler.checkNode("condition", "hurt", "{type: " + invalid + "}", null, REGISTRY);
            assertEquals("failed", report.get("status").getAsString(), invalid);
        }
        for (val invalid : List.of("", "selector: {type: caster}, params: {slot: unknown}",
                "selector: {type: caster}, params: {drop-chance: 1}")) {
            val report = DefinitionCompiler.checkNode("action", "hurt", "{type: copy-equipment, " + invalid + "}", null);
            assertEquals("failed", report.get("status").getAsString(), invalid);
        }
        for (val invalid : List.of("legacy-stone", "IRON_HELMET", "iron--helmet", "minecraft:stone")) {
            val report = DefinitionCompiler.checkNode("filter", "hurt",
                    "{type: wearing, params: {slot: head, material: " + invalid + "}}", null);
            assertEquals("failed", report.get("status").getAsString(), invalid);
        }
    }

    @Test
    void copySkipsPlayersAndSelfAndOnlyUsesOneSource() {
        val result = DefinitionCompiler.compile(Map.of("mobs/test.yml", """
                # 选取附近的装备来源。
                test:mirror:
                  # 底模。
                  type: zombie
                  # 受伤时复制。
                  skills:
                    # 事件。
                    - trigger: hurt
                      # 复制到施法者。
                      type: copy-equipment
                      # 选择周围生物。
                      selector: {type: nearby, params: {radius: 6}}
                """), Map.of());
        assertNotNull(result.getDefinitions(), result.getReport()::toString);
        val player = new UUID(0, 1);
        val source = new UUID(0, 2);
        val copied = new ArrayList<UUID>();
        val actor = new HurtSkills.Actor() {
            public int phase() { return 1; }
            public void setPhase(int phase) { fail(); }
            public boolean valid(@NonNull UUID id) { return true; }
            public boolean player(@NonNull UUID id) { return id.equals(player); }
            public void damage(@NonNull UUID target, double amount) { fail(); }
            public @NonNull CombatPoint position(@NonNull UUID id) {
                return new CombatPoint(caster(), id.getLeastSignificantBits(), 0, 0);
            }
            public @NonNull List<UUID> nearby(@NonNull CombatPoint center, double radius) {
                return List.of(caster(), player, source, new UUID(0, 3));
            }
            public void affect(@NonNull UUID id, @NonNull DefinitionSet.Rule rule) {
                assertEquals("all", rule.text("slot"));
                copied.add(id);
            }
        };
        new HurtSkills(actor).hurt(result.getDefinitions(), "test:mirror", player, 10, 9, 10, null);
        assertEquals(List.of(source), copied);
    }
}
