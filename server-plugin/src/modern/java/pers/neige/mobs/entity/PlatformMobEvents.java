package pers.neige.mobs.entity;

import lombok.NonNull;
import lombok.val;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.jetbrains.annotations.Nullable;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityMountEvent;
import pers.neige.mobs.NeigeMobsPlugin;

final class PlatformMobEvents extends MobEvents {
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void shield(@NonNull EntityDamageEvent event) {
        if (!(event.getEntity() instanceof LivingEntity target) || target.getAbsorptionAmount() <= 0) return;
        val cap = target.getAttribute(Attribute.MAX_ABSORPTION);
        if (cap == null || cap.getModifier(NmsAccess.SHIELD) == null) return;
        target.getScheduler().run(NeigeMobsPlugin.getInstance(), task -> {
            if (target.getAbsorptionAmount() <= 0) cap.removeModifier(NmsAccess.SHIELD);
        }, null);
    }

    @Override
    @Nullable Entity killer(@NonNull EntityDeathEvent event) {
        return event.getDamageSource().getCausingEntity();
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
