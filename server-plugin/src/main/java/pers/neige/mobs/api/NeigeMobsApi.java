package pers.neige.mobs.api;

import com.google.gson.JsonObject;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.definition.DefinitionSet;
import pers.neige.mobs.entity.MobInstance;
import pers.neige.mobs.entity.MobService;
import pers.neige.mobs.entity.SpawnService;
import pers.neige.mobs.variable.VariableService;

/** Obtain via NeigeMobsPlugin.getInstance().getApi(). Use live entities only on their owning thread. */
@RequiredArgsConstructor
public final class NeigeMobsApi {
    private final @NonNull NeigeMobsPlugin plugin;

    private @NonNull NeigeMobsPlugin enabled() {
        if (!plugin.isEnabled() || NeigeMobsPlugin.getInstance() != plugin) {
            throw new IllegalStateException("NeigeMobs is not enabled");
        }
        return plugin;
    }

    private @NonNull DefinitionSet definitions() {
        val active = enabled().getDefinitions().getActive();
        if (active == null) throw new IllegalStateException("NO_ACTIVE_DEFINITIONS");
        return active;
    }

    public @NonNull String revision() { return definitions().getRevision(); }
    public @NonNull Set<String> mobIds() { return Set.copyOf(definitions().getMobs().keySet()); }
    public @NonNull Set<String> skillIds() { return Set.copyOf(definitions().getSkills().keySet()); }
    public @NonNull Set<String> castableSkillIds() { return definitions().getApiSkills(); }
    public @NonNull Set<String> spawnerIds() { return Set.copyOf(definitions().getSpawners().keySet()); }
    public @NonNull Set<String> dropTableIds() { return Set.copyOf(definitions().getDropTables().keySet()); }
    public @NonNull Set<String> variableIds() { return Set.copyOf(definitions().getVariables().keySet()); }

    public @NonNull MobService mobs() { return enabled().getMobs(); }
    public @NonNull SpawnService spawners() { return mobs().getSpawners(); }
    public @NonNull VariableService variables() { return enabled().getVariables(); }
    public boolean hasClient(@NonNull Player player) { return enabled().hasClient(player); }
    public @NonNull CompletableFuture<JsonObject> reload() { return enabled().reloadDefinitions(); }

    public @Nullable MobInstance find(@NonNull Entity entity) { return mobs().find(entity); }
    public boolean isMob(@NonNull Entity entity) { return find(entity) != null; }
    public @NonNull Set<UUID> activeIds() { return mobs().activeIds(null); }
    public @NonNull Set<UUID> activeIds(@NonNull String type) { return mobs().activeIds(type); }

    /** Schedules on the entity owner. A true result does not guarantee the mob will still be available. */
    public boolean runIfReady(@NonNull Plugin owner, @NonNull UUID id, @NonNull Consumer<MobInstance> action) {
        return mobs().runIfReady(owner, id, action);
    }

    public @Nullable MobInstance spawn(@NonNull String type, @NonNull Location at) {
        return mobs().spawn(type, at);
    }

    public @Nullable MobInstance spawn(@NonNull String type, @NonNull Location at, double level) {
        return mobs().spawn(type, at, level);
    }

    public boolean cast(@NonNull Entity caster, @NonNull String skill, @Nullable UUID trigger) {
        val instance = find(caster);
        return instance != null && instance.cast(skill, trigger);
    }

    public boolean signal(@NonNull Entity target, @NonNull String name, @Nullable UUID sender) {
        val instance = find(target);
        return instance != null && instance.isReady() && instance.signal(name, sender);
    }

    public @NonNull CompletableFuture<Integer> kill(@NonNull UUID id) { return mobs().kill(id); }
    public @NonNull CompletableFuture<Integer> killType(@NonNull String type) { return mobs().killType(type); }
    public @NonNull CompletableFuture<Integer> killAll() { return mobs().killAll(); }
}
