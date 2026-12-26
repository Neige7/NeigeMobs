package pers.neige.mobs.entity;

import lombok.NonNull;
import lombok.val;
import org.bukkit.Bukkit;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreeperPowerEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityDropItemEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.event.NeigeMobKillEvent;
import pers.neige.mobs.event.NeigeMobTargetChangeEvent;

/** 只接收未取消的通知。投递时只保留编号，等实体活动刻再选取目标。 */
abstract class MobEvents implements Listener {
    abstract @Nullable Entity killer(@NonNull EntityDeathEvent event);

    static @NonNull Entity attacker(@NonNull EntityDamageByEntityEvent event) {
        val source = event.getDamager();
        if (source instanceof Projectile shot && Bukkit.isOwnedByCurrentRegion(shot)
                && shot.getShooter() instanceof Entity shooter) return shooter;
        return source;
    }

    static void notify(@Nullable Entity receiver, @NonNull String event, @Nullable Entity other) {
        if (!(receiver instanceof Mob) || !Bukkit.isOwnedByCurrentRegion(receiver)) return;
        val instance = NmsAccess.find(receiver);
        if (instance == null) return;
        val plugin = NeigeMobsPlugin.getInstance();
        if (plugin == null) return;
        val active = plugin.getDefinitions().getActive();
        val rule = active == null ? null : active.getMobs().get(instance.getSnapshot().getType());
        if (rule == null || !rule.getParams().containsKey("has-" + event)) return;
        instance.encounter().enqueue(active, event, null, other == null ? null : other.getUniqueId(), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void attack(@NonNull EntityDamageByEntityEvent event) {
        if (event.getFinalDamage() <= 0) return;
        val receiver = attacker(event);
        notify(receiver, "attack", event.getEntity());
        if (event.getDamager() instanceof Projectile shot) {
            notify(receiver, "projectile-hit", event.getEntity());
            if (shot instanceof Trident) notify(receiver, "trident-hit", event.getEntity());
            else if (shot instanceof AbstractArrow) notify(receiver, "bow-hit", event.getEntity());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void death(@NonNull EntityDeathEvent event) {
        if (event.getEntity() instanceof Mob mob && mob.getPersistentDataContainer().has(MobInstance.KEY)) return;
        killed(event);
    }

    void killed(@NonNull EntityDeathEvent event) {
        val source = killer(event);
        if (event.isCancelled() || source == null || source == event.getEntity()) return;
        notify(source, "kill", event.getEntity());
        if (event.getEntity() instanceof Player) notify(source, "kill-player", event.getEntity());
        if (NeigeMobKillEvent.hasListeners() && source instanceof Mob && Bukkit.isOwnedByCurrentRegion(source)) {
            val instance = NmsAccess.find(source);
            if (instance != null) new NeigeMobKillEvent(instance, event.getEntity().getUniqueId(),
                    event.getEntity() instanceof Player).call();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void heal(@NonNull EntityRegainHealthEvent event) {
        if (event.getAmount() > 0) notify(event.getEntity(), "healed", null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void target(@NonNull EntityTargetEvent event) {
        if (event.getEntity() instanceof Mob && NmsAccess.find(event.getEntity()) != null) return;
        notify(event.getTarget(), "targeted", event.getEntity());
    }

    // Bukkit 的 Mob.setTarget 会绕过目标事件。NMS 返回后才能读到其他监听器最终选择的目标。
    static void targetChanged(@NonNull Mob source) {
        val target = source.getTarget();
        notify(source, "target-change", target);
        notify(target, "targeted", source);
        if (NeigeMobTargetChangeEvent.hasListeners()) {
            val instance = NmsAccess.find(source);
            if (instance != null && instance.isReady()) {
                new NeigeMobTargetChangeEvent(instance, target == null ? null : target.getUniqueId()).call();
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void interact(@NonNull PlayerInteractEntityEvent event) {
        if (event.getHand() == EquipmentSlot.HAND) notify(event.getRightClicked(), "interact", event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void launch(@NonNull ProjectileLaunchEvent event) {
        val shot = event.getEntity();
        if (!(shot.getShooter() instanceof Mob source) || !Bukkit.isOwnedByCurrentRegion(source)) return;
        notify(source, "projectile-throw", null);
        if (shot instanceof Trident) notify(source, "trident-throw", null);
        else if (shot instanceof AbstractArrow) notify(source, "shoot", source.getTarget());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void land(@NonNull ProjectileHitEvent event) {
        if (event.getHitBlock() != null && event.getEntity().getShooter() instanceof Mob source) {
            notify(source, "projectile-land", null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void potion(@NonNull EntityPotionEffectEvent event) {
        if (event.getNewEffect() == null) notify(event.getEntity(), "effect-remove", null);
        else if (event.getOldEffect() == null || event.isOverride()) notify(event.getEntity(), "effect-apply", null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleport(@NonNull EntityTeleportEvent event) {
        notify(event.getEntity(), "teleport", null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void portal(@NonNull EntityPortalEvent event) {
        if (event.getTo() != null) notify(event.getEntity(), "portal", event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void itemPickup(@NonNull EntityPickupItemEvent event) {
        notify(event.getEntity(), "item-pickup", null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void itemDrop(@NonNull EntityDropItemEvent event) {
        notify(event.getEntity(), "item-drop", null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void prime(@NonNull ExplosionPrimeEvent event) {
        notify(event.getEntity(), "prime", null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void explode(@NonNull EntityExplodeEvent event) {
        notify(event.getEntity(), "explode", null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void creeperCharge(@NonNull CreeperPowerEvent event) {
        notify(event.getEntity(), "creeper-charge", null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void tame(@NonNull EntityTameEvent event) {
        notify(event.getEntity(), "tame", event.getOwner() instanceof Entity owner ? owner : null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void breed(@NonNull EntityBreedEvent event) {
        notify(event.getMother(), "breed", event.getFather());
        notify(event.getFather(), "breed", event.getMother());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void sheared(@NonNull PlayerShearEntityEvent event) {
        notify(event.getEntity(), "sheared", event.getPlayer());
    }
}
