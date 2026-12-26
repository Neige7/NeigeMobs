package pers.neige.mobs.event;

import java.util.UUID;
import lombok.NonNull;
import org.bukkit.entity.Mob;
import pers.neige.mobs.entity.MobInstance;

/** Shared accessors for owner-thread events. Subscribe to the concrete Bukkit event class. */
public interface MobEvent {
    @NonNull MobInstance getInstance();

    default @NonNull String getMobId() { return getInstance().getSnapshot().getType(); }
    default @NonNull UUID getUuid() { return getInstance().getSnapshot().getUuid(); }
    default @NonNull Mob getEntity() { return getInstance().getMob(); }
}
