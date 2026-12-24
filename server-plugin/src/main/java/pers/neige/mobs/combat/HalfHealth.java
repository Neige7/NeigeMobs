package pers.neige.mobs.combat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.UUID;
import lombok.NonNull;
import lombok.Value;
import lombok.experimental.UtilityClass;
import lombok.val;
import pers.neige.mobs.definition.DefinitionSet;
import pers.neige.mobs.definition.DefinitionStore;

/** 预演和实服使用同一份输入与独立的预期，避免用技能本身生成断言。 */
@UtilityClass
public class HalfHealth {
    public static final @NonNull String ID = "half-health";
    private static final int[] HEALTH = {100, 51, 50, 49, 70, 48};
    private static final @NonNull UUID WORLD = new UUID(0, 0);
    private static final @NonNull UUID FIRST = new UUID(0, 1);
    private static final @NonNull UUID SECOND = new UUID(0, 2);
    private static final @NonNull UUID CASTER = new UUID(0, 3);

    @Value
    public static class State {
        double health;
        int phase;
        double firstLoss;
        double secondLoss;

        private @NonNull JsonObject json() {
            val row = new JsonObject();
            row.addProperty("health", health);
            row.addProperty("phase", phase);
            row.addProperty("loss-a", firstLoss);
            row.addProperty("loss-b", secondLoss);
            return row;
        }
    }

    @FunctionalInterface
    public interface Driver {
        @NonNull State step(int before, int after, boolean first, @NonNull JsonArray trace);
    }

    public static @NonNull JsonObject preview(@NonNull DefinitionSet definitions, @NonNull String type) {
        val mob = definitions.getMobs().get(type);
        if (mob == null) return DefinitionStore.failure("UNKNOWN_MOB", type);
        if (mob.number("max-health") != HEALTH[0]) {
            return DefinitionStore.failure("SCENARIO_INPUT", "half-health 场景需要最大生命值 100");
        }
        return run(definitions, type, new Simulation(definitions, type));
    }

    public static @NonNull JsonObject run(@NonNull DefinitionSet definitions, @NonNull String type, @NonNull Driver driver) {
        val start = System.nanoTime();
        val result = new JsonObject();
        result.addProperty("scenario", ID);
        result.addProperty("mob", type);
        result.addProperty("revision", definitions.getRevision());
        result.addProperty("seed", 0);
        result.addProperty("status", "passed");
        val steps = new JsonArray();
        result.add("steps", steps);
        for (int i = 1; i < HEALTH.length; i++) {
            int from = HEALTH[i - 1], to = HEALTH[i];
            val step = new JsonObject();
            steps.add(step);
            step.addProperty("tick", i);
            step.addProperty("before", from);
            step.addProperty("after", to);
            step.addProperty("source", from < to ? "heal" : i == 1 ? "a" : "b");
            val expected = new State(to, i == 1 ? 1 : 2, i == 2 ? 8 : 0, 0);
            step.add("expected", expected.json());
            val trace = new JsonArray();
            step.add("trace", trace);
            try {
                val actual = driver.step(from, to, i == 1, trace);
                step.add("actual", actual.json());
                boolean pass = expected.equals(actual);
                step.addProperty("status", pass ? "passed" : "failed");
                if (!pass && !result.has("first-failure")) {
                    result.addProperty("first-failure", i);
                    result.addProperty("code", "BEHAVIOR_MISMATCH");
                    result.addProperty("status", "failed");
                }
            } catch (RuntimeException e) {
                val status = e instanceof UnsupportedOperationException && !result.has("first-failure")
                        ? "unverified" : "failed";
                result.addProperty("status", status);
                step.addProperty("status", status);
                step.addProperty("reason", e.toString());
                break;
            }
        }
        result.addProperty("duration-us", (System.nanoTime() - start) / 1000);
        return result;
    }

    @lombok.RequiredArgsConstructor
    private static final class Simulation implements HurtSkills.Actor, Driver {
        private final @NonNull DefinitionSet definitions;
        private final @NonNull String type;
        private final @NonNull HurtSkills skills = new HurtSkills(this);
        private int phase = 1;
        private @org.jetbrains.annotations.Nullable UUID target;
        private double firstLoss, secondLoss;

        public int phase() {
            return phase;
        }

        public void setPhase(int next) {
            phase = next;
        }

        public boolean valid(@NonNull UUID id) {
            return FIRST.equals(id) || SECOND.equals(id) || CASTER.equals(id);
        }

        public @NonNull UUID caster() {
            return CASTER;
        }

        public @NonNull CombatPoint position(@NonNull UUID id) {
            return new CombatPoint(WORLD, FIRST.equals(id) ? 2 : SECOND.equals(id) ? -2 : 0, 0, 0);
        }

        public @NonNull java.util.List<UUID> nearby(@NonNull CombatPoint center, double radius) {
            return java.util.List.of(CASTER, FIRST, SECOND);
        }

        public boolean player(@NonNull UUID id) {
            return false;
        }

        public @org.jetbrains.annotations.Nullable UUID currentTarget() {
            return target;
        }

        public void target(@org.jetbrains.annotations.Nullable UUID id) {
            target = id;
        }

        public void damage(@NonNull UUID target, double amount) {
            if (FIRST.equals(target)) firstLoss += amount;
            else if (SECOND.equals(target)) secondLoss += amount;
            else throw new UnsupportedOperationException("UNVERIFIED_SELF_DAMAGE");
        }

        public @NonNull State step(int before, int after, boolean first, @NonNull JsonArray trace) {
            firstLoss = secondLoss = 0;
            skills.hurt(definitions, type, first ? FIRST : SECOND, before, after, 100, trace);
            return new State(after, phase, firstLoss, secondLoss);
        }
    }
}
