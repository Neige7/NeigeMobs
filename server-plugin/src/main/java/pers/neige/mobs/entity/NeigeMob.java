package pers.neige.mobs.entity;

import lombok.NonNull;
import org.bukkit.entity.Mob;

/** 所有受管实体的 NMS 子类均持有独立的运行实例。只在实体所属区域使用。 */
public interface NeigeMob {
    @NonNull MobInstance getInstance();

    default @NonNull Mob getMob() {
        return getInstance().getMob();
    }
}
