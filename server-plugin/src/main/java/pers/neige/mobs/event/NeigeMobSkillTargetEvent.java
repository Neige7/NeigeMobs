package pers.neige.mobs.event;

import java.util.UUID;
import java.util.List;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.bukkit.event.HandlerList;
import pers.neige.mobs.entity.MobInstance;
import pers.neige.neigeitems.event.CancellableEvent;

/** Filtered action targets. Listeners may remove candidates without introducing foreign entities. */
@Getter
@RequiredArgsConstructor
public final class NeigeMobSkillTargetEvent extends CancellableEvent implements MobEvent {
    private static final @NonNull HandlerList HANDLERS = new HandlerList();
    private final @NonNull MobInstance instance;
    private final @NonNull String action;
    private final @NonNull String selector;
    private final @NonNull List<UUID> targets;

    @Getter(lombok.AccessLevel.NONE)
    private final @NonNull java.util.Set<UUID> excluded = new java.util.HashSet<>();

    public void exclude(@NonNull UUID target) { excluded.add(target); }

    public @NonNull List<UUID> selected() {
        if (isCancelled()) return List.of();
        return excluded.isEmpty() ? targets : targets.stream().filter(id -> !excluded.contains(id)).toList();
    }

    public static boolean hasListeners() { return HANDLERS.getRegisteredListeners().length != 0; }
    public static @NonNull HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public @NonNull HandlerList getHandlers() { return HANDLERS; }
}
