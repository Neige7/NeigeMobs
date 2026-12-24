package pers.neige.mobs.combat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.NonNull;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import pers.neige.mobs.definition.DefinitionCompiler;
import pers.neige.mobs.definition.DefinitionSet;
import static org.junit.jupiter.api.Assertions.*;

class BattleTest {
    private static final @NonNull UUID SELF = new UUID(0, 0), A = new UUID(0, 1), B = new UUID(0, 2),
            FOREIGN = new UUID(0, 3), NEXT = new UUID(0, 4);

    private static @NonNull DefinitionSet compile(@NonNull String action) {
        val result = DefinitionCompiler.compile(Map.of("mobs/test.yml",
                "test:mob: {type: zombie, skills: [{trigger: hurt, " + action + "}] }"), Map.of());
        assertNotNull(result.getDefinitions(), result.getReport().toString());
        return result.getDefinitions();
    }

    private static final class Scene implements HurtSkills.Actor {
        private final @NonNull Map<UUID, Double> hits = new LinkedHashMap<>();
        private final @NonNull Map<UUID, String> stances = new LinkedHashMap<>();
        private final @NonNull List<UUID> swaps = new ArrayList<>();
        private @Nullable CombatPoint end;
        private boolean invalidated;

        public int phase() { return 1; }
        public void setPhase(int phase) { fail(); }
        public @NonNull UUID caster() { return SELF; }
        public boolean valid(@NonNull UUID id) { return !invalidated || !B.equals(id); }
        public @NonNull CombatPoint position(@NonNull UUID id) {
            return new CombatPoint(id.equals(FOREIGN) ? FOREIGN : SELF, id.equals(A) ? 1 : id.equals(B) ? -1 :
                    id.equals(NEXT) ? 2 : 0, 0, 0);
        }
        public @NonNull List<UUID> nearby(@NonNull CombatPoint center, double radius) {
            return List.of(FOREIGN, SELF, B, NEXT, A, B);
        }
        public void damage(@NonNull UUID target, double amount) {
            hits.put(target, amount);
            invalidated = true;
        }
        public void move(@NonNull CombatPoint point, double speed) { end = point; }
        public void swap(@NonNull UUID target) { swaps.add(target); }
        public void setStance(@NonNull UUID target, @NonNull String text) { stances.put(target, text); }
    }

    @Test
    void stanceUsesExplicitTargetsAndRendersOnce() {
        val action = compile("type: set-stance, selector: {type: trigger}, params: {message: 'guard-{status}'}, "
                + "inputs: {status: {type: literal, params: {value: '{patrol}'}}}");
        val scene = new Scene();
        new HurtSkills(scene).hurt(action, "test:mob", B, 10, 9, 10, null);
        assertEquals(Map.of(B, "guard-{patrol}"), scene.stances);
    }

    @Test
    void typedComparisonsDistinguishMissingEmptyBlankAndFalse() {
        for (val test : List.of(
                "eq, 0, -0.0, true", "ne, false, true, true", "eq, true, false, false",
                "gt, 'b', 'a', true", "ge, 4, 4, true", "le, 4, 3, false", "lt, 2, 3, true",
                "eq, 'A', 'a', false", "empty, '', -, true", "not-empty, ' ', -, true",
                "contains, 'left-right', 'right', true", "contains, 'left-right', 'Right', false",
                "contains, missing, 'right', false",
                "empty, missing, -, true", "not-empty, missing, -, false", "ne, missing, 'x', false")) {
            val parts = test.split(", ");
            val left = parts[1].equals("missing") ? "{type: text, params: {subject: parent, property: name}}"
                    : "{type: literal, params: {value: " + parts[1] + "}}";
            val right = parts[2].equals("-") ? "" : ", right: {type: literal, params: {value: " + parts[2] + "}}";
            val action = compile("type: swap, selector: {type: trigger}, conditions: [{type: compare-inputs, "
                    + "params: {comparison: " + parts[0] + "}, inputs: {left: " + left + right + "}}]");
            val scene = new Scene();
            new HurtSkills(scene).hurt(action, "test:mob", B, 10, 9, 10, null);
            assertEquals(Boolean.parseBoolean(parts[3]), scene.swaps.equals(List.of(B)), test);
        }
    }

    @Test
    void swapUsesOnlyFirstValidOtherTarget() {
        val scene = new Scene();
        val action = compile("type: swap, selector: {type: nearby, params: {radius: 2, limit: 4}}");
        new HurtSkills(scene).hurt(action, "test:mob", B, 10, 9, 10, null);
        assertEquals(List.of(A), scene.swaps);
    }

    @Test
    void duplicatesWrongWorldTiesAndLateInvalidationAffectOnlyTheirOwnEntry() {
        val scene = new Scene();
        val skill = compile("type: damage, params: {amount: 9, distribution: split}, "
                + "selector: {type: nearby, params: {radius: 2, limit: 3}}, filters: [{type: exclude-self}]");
        new HurtSkills(scene).hurt(skill, "test:mob", B, 10, 9, 10, null);
        assertEquals(List.of(A, NEXT), List.copyOf(scene.hits.keySet()));
        assertEquals(Map.of(A, 3D, NEXT, 3D), scene.hits);
    }

    @Test
    void positionCenterAndTargetTypesAreExplicit() {
        val scene = new Scene();
        val action = compile("type: move-to, selector: {type: position, params: {center: trigger, x: -1, z: 4}}");
        new HurtSkills(scene).hurt(action, "test:mob", A, 10, 9, 10, null);
        assertEquals(new CombatPoint(SELF, 0, 0, 4), scene.end);
        for (val bad : List.of("type: move-to, selector: {type: caster}",
                "type: heal, params: {amount: 1}, selector: {type: position}",
                "type: set-target, selector: {type: nearby, params: {radius: 33}}",
                "type: remove-variable, params: {variable: test:missing}")) {
            val result = DefinitionCompiler.compile(Map.of("skills/t.yml", "test:bad: {" + bad + "}"), Map.of());
            assertNull(result.getDefinitions(), bad);
        }
    }
}
