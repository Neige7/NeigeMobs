package pers.neige.mobs.entity;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.definition.DefinitionSet.Rule;

/** 多个施法者可影响同一个目标。只有目标所属区域可以修改该目标的状态。 */
final class TargetEffects {
    private final @NonNull Map<UUID, State> targets = new ConcurrentHashMap<>();

    private record Slot(@NonNull Attribute attribute, @NonNull UUID id) {}

    @RequiredArgsConstructor
    static final class Modifier implements Runnable {
        final @NonNull AttributeModifier value;
        final @NonNull Runnable cleanup;
        // 目标在自己的区域撤销，施法者可能已切换到另一个区域。
        volatile boolean cancelled;

        public void run() {
            if (!cancelled) cleanup.run();
        }
    }

    private static final class State {
        final @NonNull Map<Slot, Modifier> modifiers = new HashMap<>();
        int aiLocks;
        int gravityLocks;
        boolean hadAi;
        boolean hadGravity;
    }

    private void release(@NonNull UUID id, @NonNull State state) {
        if (state.aiLocks == 0 && state.gravityLocks == 0 && state.modifiers.isEmpty()) targets.remove(id, state);
    }

    void retire(@NonNull LivingEntity target) {
        val state = targets.remove(target.getUniqueId());
        if (state == null) return;
        if (state.aiLocks > 0 && target instanceof Mob mob) mob.setAI(state.hadAi);
        if (state.gravityLocks > 0) target.setGravity(state.hadGravity);
        state.modifiers.forEach((slot, modifier) -> {
            modifier.cancelled = true;
            val attribute = target.getAttribute(slot.attribute());
            if (attribute != null) attribute.removeModifier(modifier.value);
        });
        if (!state.modifiers.isEmpty()) clampHealth(target);
    }

    private static void restore(@NonNull LivingEntity target, @NonNull Runnable action) {
        if (Bukkit.isOwnedByCurrentRegion(target)) action.run();
        else target.getScheduler().run(NeigeMobsPlugin.getInstance(), task -> action.run(), null);
    }

    @NonNull Runnable stun(@NonNull LivingEntity target, @NonNull Rule rule) {
        val id = target.getUniqueId();
        val state = targets.computeIfAbsent(id, ignored -> new State());
        boolean ai = target instanceof Mob && Boolean.TRUE.equals(rule.getParams().get("stop-ai"));
        boolean gravity = Boolean.TRUE.equals(rule.getParams().get("stop-gravity"));
        if (ai && state.aiLocks++ == 0) {
            state.hadAi = target.hasAI();
            target.setAI(false);
        }
        if (gravity && state.gravityLocks++ == 0) {
            state.hadGravity = target.hasGravity();
            target.setGravity(false);
        }
        return () -> restore(target, () -> {
            if (targets.get(id) != state) return;
            if (ai && --state.aiLocks == 0) target.setAI(state.hadAi);
            if (gravity && --state.gravityLocks == 0) target.setGravity(state.hadGravity);
            release(id, state);
        });
    }

    @Nullable Modifier modifier(@NonNull LivingEntity target, @NonNull Rule rule, @Nullable Consumer<Modifier> check) {
        val type = MobFactory.attribute(rule.text("name"));
        val attribute = target.getAttribute(type);
        if (attribute == null) return null;
        val id = target.getUniqueId();
        val key = UUID.nameUUIDFromBytes(("neigemobs:attribute:" + id + ":" + rule.text("id"))
                .getBytes(StandardCharsets.UTF_8));
        val slot = new Slot(type, key);
        val existing = targets.get(id);
        val old = existing == null ? null : existing.modifiers.get(slot);
        if (check != null) check.accept(old);
        val operation = switch (rule.text("operation")) {
            case "add-number" -> AttributeModifier.Operation.ADD_NUMBER;
            case "add-scalar" -> AttributeModifier.Operation.ADD_SCALAR;
            case "multiply-scalar" -> AttributeModifier.Operation.MULTIPLY_SCALAR_1;
            default -> throw new IllegalArgumentException("UNKNOWN_ATTRIBUTE_OPERATION");
        };
        val modifier = new AttributeModifier(key, rule.text("id"), rule.number("amount"), operation);
        for (val previous : attribute.getModifiers()) {
            if (previous.getUniqueId().equals(key)) attribute.removeModifier(previous);
        }
        if (check != null) attribute.addTransientModifier(modifier);
        else attribute.addModifier(modifier);
        if (old != null) old.cancelled = true;
        if ("max-health".equals(rule.text("name"))) clampHealth(target);
        if (check == null) {
            if (old != null) {
                existing.modifiers.remove(slot);
                release(id, existing);
            }
            return null;
        }
        val state = targets.computeIfAbsent(id, ignored -> new State());
        val effect = new Modifier(modifier, () -> restore(target, () -> {
            // 同编号同数值的续期也会产生一个新实例，不能用 equals 判断代次。
            val active = state.modifiers.get(slot);
            if (targets.get(id) != state || active == null || active.value != modifier) return;
            state.modifiers.remove(slot);
            release(id, state);
            val current = target.getAttribute(type);
            if (current != null) current.removeModifier(modifier);
            if ("max-health".equals(rule.text("name"))) clampHealth(target);
        }));
        state.modifiers.put(slot, effect);
        return effect;
    }

    private static void clampHealth(@NonNull LivingEntity target) {
        if (target.getHealth() > target.getMaxHealth()) target.setHealth(target.getMaxHealth());
    }
}
