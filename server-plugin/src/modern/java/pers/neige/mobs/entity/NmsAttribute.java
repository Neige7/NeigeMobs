package pers.neige.mobs.entity;

import java.lang.reflect.Field;
import lombok.NonNull;
import lombok.val;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import org.bukkit.craftbukkit.attribute.CraftAttribute;
import org.bukkit.craftbukkit.entity.CraftEntity;

final class NmsAttribute extends AttributeInstance {
    private static final @NonNull Field INSTANCES = AttributeSlot.instances(AttributeMap.class);
    private final @NonNull AttributeSlot slot;

    private NmsAttribute(@NonNull AttributeMap map, @NonNull AttributeInstance source,
                         @NonNull MobInstance owner, @NonNull String name) {
        super(source.getAttribute(), value -> {
            map.getAttributesToUpdate().add(value);
            if (value.getAttribute().value().isClientSyncable()) map.getAttributesToSync().add(value);
        });
        slot = new AttributeSlot(owner, name, this::setDirty, super::getValue);
        replaceFrom(source);
    }

    static @NonNull AttributeSlot install(@NonNull MobInstance owner, @NonNull String name) {
        val mob = owner.getMob();
        val map = ((Mob) ((CraftEntity) mob).getHandle()).getAttributes();
        val attribute = MobFactory.attribute(name);
        val key = CraftAttribute.bukkitToMinecraftHolder(attribute);
        if (map.getInstance(key) == null) mob.registerAttribute(attribute);
        val current = map.getInstance(key);
        if (current instanceof NmsAttribute ours) return ours.slot;
        if (current == null || current.getClass() != AttributeInstance.class) {
            throw new IllegalStateException("FOREIGN_ATTRIBUTE " + name);
        }
        val next = new NmsAttribute(map, current, owner, name);
        AttributeSlot.replace(INSTANCES, map, key, current, next);
        map.getAttributesToSync().remove(current);
        map.getAttributesToUpdate().remove(current);
        return next.slot;
    }

    @Override
    protected void setDirty() {
        slot.mark();
        super.setDirty();
    }

    @Override
    public double getValue() {
        return getAttribute().value().sanitizeValue(slot.read(getBaseValue()));
    }
}
