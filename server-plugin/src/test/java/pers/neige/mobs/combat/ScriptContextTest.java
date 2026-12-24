package pers.neige.mobs.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.NonNull;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import pers.neige.mobs.definition.DefinitionCompiler;
import pers.neige.mobs.definition.DefinitionSet;

import static org.junit.jupiter.api.Assertions.*;

class ScriptContextTest {
    private static final @NonNull UUID CHILD = new UUID(0, 1), ENEMY = new UUID(0, 2), VICTIM = new UUID(0, 3);
    private final @NonNull List<String> queries = new ArrayList<>();
    private final @NonNull List<UUID> hits = new ArrayList<>();
    private final @NonNull List<String> effects = new ArrayList<>();
    private final @NonNull CombatPoint origin = new CombatPoint(ENEMY, 1, 2, 3);
    private int phase = 1;
    private @Nullable CombatPoint destination;
    private boolean live;
    private final @NonNull HurtSkills skills = new HurtSkills(new HurtSkills.Actor() {
        public boolean live() { return live; }
        public int phase() { return phase; }
        public void setPhase(int value) { phase = value; }
        public @NonNull CombatPoint position(@NonNull UUID id) { return origin; }
        public void move(@NonNull CombatPoint point, double speed) { destination = point; }
        public void damage(@NonNull UUID id, double amount) { hits.add(id); }
        public @NonNull Object effectType(@NonNull String kind, @NonNull String id) { return id; }
        public void effect(@NonNull DefinitionSet generation, @NonNull DefinitionSet.Rule rule, @NonNull List<UUID> selected) {
            assertEquals(List.of(VICTIM), selected);
            effects.add(rule.getType());
        }
        public boolean valid(@NonNull UUID id) { queries.add("valid-" + id); return true; }
        public @NonNull UUID parent() { queries.add("parent"); return ENEMY; }
        public @NonNull UUID owner() { queries.add("owner"); return ENEMY; }
        public @NonNull List<UUID> children() { queries.add("children"); return List.of(CHILD); }
        public @NonNull UUID currentTarget() { queries.add("current"); return ENEMY; }
        public boolean player(@NonNull UUID id) { queries.add("player"); return id.equals(VICTIM); }
    });

    private static @NonNull DefinitionSet compile(@NonNull String body) {
        val result = DefinitionCompiler.compile(Map.of("skills/context.yml", "test:node: {" + body + "}"), Map.of());
        assertNotNull(result.getDefinitions(), result.getReport()::toString);
        return result.getDefinitions();
    }

    private void filter(@NonNull String code) {
        val definitions = compile("type: set-target, selector: {type: caster}, filters: [{type: js, params: {content: '" + code + "'}}]");
        val rule = definitions.getSkills().get("test:node");
        assertEquals(VICTIM, skills.aiTarget(definitions, rule, 20, 20, test -> test.test(VICTIM) ? VICTIM : null));
    }

    private void impact(@NonNull String actions) {
        val definitions = compile("type: sequence, actions: [" + actions + "]");
        skills.impact(definitions, definitions.getSkills().get("test:node"), VICTIM, origin, 20, 20);
    }

    @Test
    void simpleFilterAndImpactSkipUnreferencedEntityLookups() {
        skills.forceThreat(ENEMY);
        filter("ctx.event === \"ai\" && !!ctx.target && ctx.phase === 1");
        assertEquals(List.of("valid-" + VICTIM), queries);
        queries.clear();
        impact("{type: js, params: {content: 'ctx.setPhase(ctx.phase + 1)'}}, "
                + "{type: move-to, selector: {type: js, params: {content: 'ctx.offset(2, 0, 0)'}}}");
        assertEquals(2, phase);
        assertEquals(origin.offset(2, 0, 0), destination);
        assertTrue(queries.isEmpty(), queries::toString);
    }

    @Test
    void visualCommandsKeepTheirAudienceWithoutForcingEntityQueries() {
        skills.forceThreat(ENEMY);
        val code = "ctx.particle(\"minecraft:heart\", ctx.offset(0, 1, 0)); "
                + "ctx.sound(\"minecraft:block.amethyst_block.hit\", ctx.origin);";
        impact("{type: js, params: {content: '(function() { " + code + " })()'}}");
        assertEquals(List.of("particle", "sound"), effects);
        assertTrue(queries.isEmpty(), queries::toString);
        effects.clear();
        impact("{type: js, params: {content: '(function() { " + code + " ctx.damage(\"" + CHILD + "\", 1); })()'}}");
        assertEquals(List.of("particle", "sound"), effects);
        assertEquals(List.of(CHILD), hits);
        assertTrue(queries.contains("children"));
    }

    @Test
    void branchesArgumentsAndArraysContributeToTheReadSet() {
        skills.forceThreat(ENEMY);
        filter("(function() { if (ctx.isPlayer) return ctx.highestThreat === \"" + ENEMY + "\" && [ctx.children] + \"\" === \"" + CHILD + "\"; "
                + "return ctx.parent === ctx.owner || !!ctx.currentTarget; })()");
        assertEquals(Set.of("valid-" + VICTIM, "parent", "owner", "children", "valid-" + ENEMY, "current", "player"),
                Set.copyOf(queries));
        for (val code : List.of("ctx.selected === \"" + VICTIM + "\"", "ctx.targetCount === 1", "ctx.targets + \"\" === \"" + VICTIM + "\"")) {
            impact("{type: js, params: {content: 'ctx.setPhase((" + code + ") ? 2 : 1)'}}");
            assertEquals(2, phase, code);
        }
    }

    @Test
    void restrictedScriptsCannotPassTheWholeContextOrUseDynamicFields() {
        for (val code : List.of("ctx.setTarget(ctx)", "ctx.setPhase(Math.abs(ctx))", "ctx.damage(ctx.targets[0], 1)")) {
            val result = DefinitionCompiler.compile(Map.of("skills/context.yml",
                    "test:invalid: {type: js, params: {content: '" + code + "'}}"), Map.of());
            assertNull(result.getDefinitions(), code);
            assertTrue(result.getReport().toString().contains("JS_ACCESS"), result.getReport()::toString);
        }
    }

    @Test
    void entityCommandsAndSelectorsKeepTheOriginalUuidScope() {
        val outsider = new UUID(0, 4);
        val highest = new UUID(0, 5);
        val selected = new UUID(0, 6);
        skills.forceThreat(highest);
        for (val action : List.of("{type: js, params: {content: 'ctx.damage(\"%s\", 1)'}}",
                "{type: damage, params: {amount: 1}, selector: {type: js, params: {content: '[\"%s\"]'}}}")) {
            impact(action.formatted(CHILD));
            impact(action.formatted(VICTIM));
            impact(action.formatted(highest));
            impact("{type: with-targets, selector: {type: by-uuid, params: {id: '" + selected + "'}}, actions: ["
                    + action.formatted(selected) + "]}");
            val error = assertThrows(IllegalArgumentException.class, () -> impact(action.formatted(outsider)));
            assertTrue(error.getMessage().contains("expected=context-entity"), error::toString);
            assertEquals(List.of(CHILD, VICTIM, highest, selected), hits);
            hits.clear();
        }
    }

    @Test
    void trustedScriptRetainsComputedPropertiesButCannotRunDuringPreview() {
        val action = "{type: js, params: {mode: java, content: 'ctx.setPhase(ctx[\"target\" + \"Count\"] + 2)'}}";
        assertThrows(UnsupportedOperationException.class, () -> impact(action));
        assertEquals(1, phase);
        live = true;
        impact(action);
        assertEquals(3, phase);
    }
}
