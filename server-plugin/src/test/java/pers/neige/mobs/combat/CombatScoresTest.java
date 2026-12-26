package pers.neige.mobs.combat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.NonNull;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import pers.neige.mobs.definition.DefinitionCompiler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class CombatScoresTest {
    private static final UUID CASTER = UUID.randomUUID();
    private static final UUID TARGET = UUID.randomUUID();
    private static final @NonNull UUID OTHER = UUID.randomUUID();

    private static final class Actor implements HurtSkills.Actor {
        private @Nullable UUID target;
        private @Nullable UUID ally;
        private boolean visible = true;

        public int phase() { return 1; }
        public void setPhase(int phase) {}
        public boolean valid(UUID id) { return true; }
        public boolean hostile(@NonNull UUID id) { return !id.equals(ally); }
        public @NonNull List<UUID> children() { return List.of(TARGET, OTHER); }
        public @Nullable UUID currentTarget() { return target; }
        public void target(@Nullable UUID id) { target = id; }
        public boolean lineOfSight(@NonNull UUID id) { return visible; }
        public CombatPoint position(UUID id) { return new CombatPoint(CASTER, 0, 0, 0); }
        public void damage(UUID target, double amount) {}
        public UUID caster() { return CASTER; }
    }

    @Test
    void reportedScoreMatchesRemovedThreat() {
        val scores = new CombatScores();
        scores.change(TARGET, 5, false);
        assertEquals(0, scores.scale(TARGET, -1));
        assertEquals(0, scores.size());
        scores.change(TARGET, 5, false);
        assertEquals(0, scores.divide(TARGET, -2));
        assertEquals(0, scores.size());
    }

    @Test
    void topRaisesAnEntryAboveTheCurrentHighest() {
        var scores = new CombatScores();
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();

        scores.change(first, 5, true);
        scores.change(second, 10, true);

        assertEquals(11, scores.top(first));
        assertEquals(11, scores.get(first));
        assertEquals(10, scores.get(second));
        assertEquals(11, scores.top(first));
    }

    @Test
    void tauntWinsTiesAndLargeScores() {
        val scores = new CombatScores();
        scores.change(CASTER, 5, false);
        scores.change(TARGET, 5, false);
        scores.top(TARGET);
        assertEquals(TARGET, scores.highest(id -> true));
        scores.change(CASTER, 1e30, false);
        scores.top(TARGET);
        assertEquals(TARGET, scores.highest(id -> true));
    }

    @Test
    void tauntAtTheNumericLimitPreservesThePreviousRanking() {
        val scores = new CombatScores();
        scores.change(OTHER, Math.nextDown(Double.MAX_VALUE), false);
        scores.change(CASTER, Double.MAX_VALUE, false);
        scores.top(TARGET);
        assertEquals(TARGET, scores.highest(id -> true));
        assertEquals(CASTER, scores.highest(id -> !id.equals(TARGET)));
    }

    @Test
    void setTargetSkipsAlliesAndThreatFollowsTheCurrentFaction() {
        val result = DefinitionCompiler.compile(Map.of("mobs/test.yml",
                "test:mob: {type: zombie, skills: [{trigger: hurt, type: set-target, selector: {type: children}}]}"), Map.of());
        val definitions = result.getDefinitions();
        assertNotNull(definitions, result.getReport().toString());
        val actor = new Actor();
        val skills = new HurtSkills(actor);
        actor.ally = TARGET;
        skills.hurt(definitions, "test:mob", TARGET, 10, 8, 10, null);
        assertEquals(OTHER, actor.target);
        assertEquals(0, skills.threat(TARGET));
        assertEquals(2, skills.contribution(TARGET));
        actor.ally = OTHER;
        skills.hurt(definitions, "test:mob", TARGET, 8, 5, 10, null);
        assertEquals(TARGET, actor.target);
        assertEquals(3, skills.threat(TARGET));
        assertEquals(5, skills.contribution(TARGET));
        actor.ally = TARGET;
        assertNull(skills.highest());
        actor.ally = null;
        assertEquals(TARGET, skills.highest());
    }

    @Test
    void newlySharedThreatDoesNotInheritThePreviousTablesTimeout() {
        val actor = new Actor();
        val parent = new HurtSkills(new Actor());
        val shared = new HurtSkills(actor);
        val copy = new HurtSkills(new Actor());
        parent.forceThreat(OTHER);
        parent.forceThreat(TARGET);
        parent.lethal(TARGET, 4);
        shared.forceThreat(TARGET);
        shared.configureThreat(true, true, 40, 2);
        actor.target = TARGET;
        actor.visible = false;
        shared.tickThreat();
        shared.inheritThreat(parent, true);
        copy.inheritThreat(parent, false);
        shared.tickThreat();
        assertEquals(2 * .96, parent.threat(TARGET));
        shared.tickThreat();
        assertEquals(0, parent.threat(TARGET));
        assertEquals(OTHER, actor.target);
        assertEquals(2, copy.threat(TARGET));
        assertEquals(4, parent.contribution(TARGET));
        assertEquals(0, shared.contribution(TARGET));
        assertEquals(0, copy.contribution(TARGET));
    }

    @Test
    void threatDivisionDoesNotOverflowOnAFiniteQuotient() {
        val result = DefinitionCompiler.compile(Map.of("mobs/test.yml", """
                test:mob:
                  type: zombie
                  skills:
                    - {trigger: hurt, type: threat, params: {mode: set, value: 1.0e-320}, selector: {type: trigger}}
                    - {trigger: hurt, type: threat, params: {mode: divide, value: 1.0e-320}, selector: {type: trigger}}
                """), Map.of());
        assertNotNull(result.getDefinitions(), result.getReport().toString());
        val skills = new HurtSkills(new Actor());
        skills.hurt(result.getDefinitions(), "test:mob", TARGET, 10, 8, 10, null);
        assertEquals(1, skills.threat(TARGET));
        assertEquals(2, skills.contribution(TARGET));
    }

    @Test
    void threatModesKeepTheirNumericSemantics() {
        val source = """
                test:mob:
                  type: zombie
                  skills:
                    - trigger: signal
                      signal: modes
                      type: sequence
                      actions:
                        - type: threat
                          params:
                            mode: set
                            value: 5
                          selector:
                            type: trigger
                        - type: threat
                          params:
                            mode: add
                            value: 3
                          selector:
                            type: trigger
                        - type: threat
                          params:
                            mode: multiply
                            value: 2
                          selector:
                            type: trigger
                        - type: threat
                          params:
                            mode: divide
                            value: 2
                          selector:
                            type: trigger
                    - trigger: signal
                      signal: remove
                      type: threat
                      params:
                        mode: remove
                        value: 0
                      selector:
                        type: trigger
                    - trigger: signal
                      signal: reset
                      type: threat
                      params:
                        mode: reset
                        value: 0
                      selector:
                        type: trigger
                """;
        val result = DefinitionCompiler.compile(Map.of("mobs/skills.yml", source), Map.of());
        assertNotNull(result.getDefinitions(), result.getReport().toString());
        val actor = new Actor();
        val skills = new HurtSkills(actor);
        val definitions = result.getDefinitions();
        val bindings = definitions.getMobs().get("test:mob").getActions();
        val target = TARGET;

        skills.dispatch(definitions, bindings, "signal", "modes", target, 0, 0, 10, null, 0);
        assertEquals(8, skills.threat(target));
        skills.dispatch(definitions, bindings, "signal", "remove", target, 0, 0, 10, null, 0);
        assertEquals(0, skills.threat(target));
        skills.dispatch(definitions, bindings, "signal", "modes", target, 0, 0, 10, null, 0);
        skills.dispatch(definitions, bindings, "signal", "reset", target, 0, 0, 10, null, 0);
        assertEquals(0, skills.threat(target));
    }
}
