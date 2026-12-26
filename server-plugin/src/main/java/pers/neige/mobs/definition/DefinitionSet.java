package pers.neige.mobs.definition;

import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.NonNull;
import lombok.Getter;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import lombok.Value;
import org.jetbrains.annotations.Nullable;

/** 一次成功编译的只读结果。施法期间持有同一版本。 */
@Value
@AllArgsConstructor
public class DefinitionSet {
    @NonNull String revision;
    @NonNull Map<String, Rule> mobs;
    @NonNull Map<String, Rule> skills;
    @NonNull Map<String, Rule> variables;
    @NonNull Map<String, Rule> spawners;
    @NonNull Map<String, Rule> dropTables;
    @Getter(lazy = true) @EqualsAndHashCode.Exclude @ToString.Exclude
    private final @NonNull SpawnIndex spawnIndex = new SpawnIndex(spawners);
    @Getter(lazy = true) @EqualsAndHashCode.Exclude @ToString.Exclude
    private final @NonNull Set<String> apiSkills = DefinitionCompiler.apiSkills(skills);

    public DefinitionSet(@NonNull String revision, @NonNull Map<String, Rule> mobs, @NonNull Map<String, Rule> skills,
                         @NonNull Map<String, Rule> variables, @NonNull Map<String, Rule> spawners) {
        this(revision, mobs, skills, variables, spawners, Map.of());
    }

    @Value
    public static class Rule {
        @NonNull String type;
        @NonNull Map<String, Object> params;
        @NonNull List<Rule> conditions;
        @Nullable Rule selector;
        @NonNull List<Rule> filters;
        @NonNull List<Rule> actions;
        @NonNull String source;

        @SuppressWarnings("unchecked")
        public @NonNull Map<String, Rule> inputs() {
            return (Map<String, Rule>) params.getOrDefault("inputs", Map.of());
        }

        @SuppressWarnings("unchecked")
        public @NonNull List<Rule> section(@NonNull String name) {
            return (List<Rule>) params.getOrDefault(name, List.of());
        }

        public double number(@NonNull String name) {
            return ((Number) params.get(name)).doubleValue();
        }

        public @NonNull String text(@NonNull String name) {
            return (String) params.get(name);
        }
    }
}
