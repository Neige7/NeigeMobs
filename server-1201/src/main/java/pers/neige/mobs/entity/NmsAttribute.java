package pers.neige.mobs.entity;

import java.lang.reflect.Field;
import lombok.NonNull;
import lombok.val;
import net.minecraft.world.entity.EntityInsentient;
import net.minecraft.world.entity.ai.attributes.AttributeModifiable;
import net.minecraft.world.entity.ai.attributes.AttributeMapBase;
import org.bukkit.craftbukkit.v1_20_R1.attribute.CraftAttributeMap;
import org.bukkit.craftbukkit.v1_20_R1.entity.CraftEntity;

final class NmsAttribute extends AttributeModifiable {
    private static final @NonNull Field INSTANCES = AttributeSlot.instances(AttributeMapBase.class);
    private final @NonNull AttributeSlot slot;

    private NmsAttribute(@NonNull AttributeMapBase map, @NonNull AttributeModifiable source,
                         @NonNull MobInstance owner, @NonNull String name) {
        super(source.a(), value -> {
            if (value.a().b()) map.a().add(value);
        });
        slot = new AttributeSlot(owner, name, this::d, super::f);
        a(source);
    }

    static @NonNull AttributeSlot install(@NonNull MobInstance owner, @NonNull String name) {
        val mob = owner.getMob();
        val map = ((EntityInsentient) ((CraftEntity) mob).getHandle()).eM();
        val attribute = MobFactory.attribute(name);
        val key = CraftAttributeMap.toMinecraft(attribute);
        if (map.a(key) == null) mob.registerAttribute(attribute);
        val current = map.a(key);
        if (current instanceof NmsAttribute ours) return ours.slot;
        if (current == null || current.getClass() != AttributeModifiable.class) {
            throw new IllegalStateException("FOREIGN_ATTRIBUTE " + name);
        }
        val next = new NmsAttribute(map, current, owner, name);
        AttributeSlot.replace(INSTANCES, map, key, current, next);
        map.a().remove(current);
        return next.slot;
    }

    @Override
    protected void d() {
        slot.mark();
        super.d();
    }

    @Override
    public double f() {
        return a().a(slot.read(b()));
    }
}
