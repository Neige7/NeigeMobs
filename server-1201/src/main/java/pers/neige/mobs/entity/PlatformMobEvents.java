package pers.neige.mobs.entity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.NonNull;
import lombok.val;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.jetbrains.annotations.Nullable;
import org.spigotmc.event.entity.EntityDismountEvent;
import org.spigotmc.event.entity.EntityMountEvent;

final class PlatformMobEvents extends MobEvents {
    // 1.20.1 的死亡事件没有 DamageSource。只保留原版实体在本刻刚收到的致命命中。
    private final @NonNull Map<UUID, UUID> lethal = new HashMap<>();
    private int tick;

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void lethal(@NonNull EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof LivingEntity victim) || event.getFinalDamage() < victim.getHealth()) return;
        val source = attacker(event);
        if (!(source instanceof Mob) || NmsAccess.find(source) == null || victim instanceof Mob && NmsAccess.find(victim) != null) return;
        if (tick != Bukkit.getCurrentTick()) {
            lethal.clear();
            tick = Bukkit.getCurrentTick();
        }
        lethal.put(victim.getUniqueId(), source.getUniqueId());
    }

    @Override
    @Nullable Entity killer(@NonNull EntityDeathEvent event) {
        val victim = event.getEntity();
        val instance = victim instanceof Mob ? NmsAccess.find(victim) : null;
        val id = instance != null ? instance.getIncoming() : tick == Bukkit.getCurrentTick() ? lethal.remove(victim.getUniqueId()) : null;
        return id == null ? null : victim.getWorld().getEntity(id);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void mount(@NonNull EntityMountEvent event) {
        notify(event.getEntity(), "mount", event.getMount());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void dismount(@NonNull EntityDismountEvent event) {
        notify(event.getEntity(), "dismount", event.getDismounted());
        notify(event.getDismounted(), "dismounted", event.getEntity());
    }
}
