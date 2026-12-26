package pers.neige.mobs.entity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;
import lombok.NonNull;
import lombok.experimental.UtilityClass;
import lombok.val;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Mob;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.event.NeigeMobLootEvent;
import pers.neige.mobs.definition.DefinitionSet.Rule;
import pers.neige.mobs.definition.DynamicValue;
import pers.neige.neigeitems.action.ActionContext;
import pers.neige.neigeitems.manager.ItemManager;

/** 出生和技能共用装备逻辑。还原时沿用实体存档中的装备。 */
@UtilityClass
class MobItems {
    private static final @NonNull Map<String, EquipmentSlot> SLOTS = Map.of(
            "main-hand", EquipmentSlot.HAND, "off-hand", EquipmentSlot.OFF_HAND,
            "head", EquipmentSlot.HEAD, "chest", EquipmentSlot.CHEST, "legs", EquipmentSlot.LEGS, "feet", EquipmentSlot.FEET);

    private static @NonNull ItemStack create(@NonNull String id) {
        val stack = ItemManager.INSTANCE.getItemStack(id);
        if (stack == null || stack.getType().isAir()) throw new IllegalStateException("ITEM_UNAVAILABLE " + id);
        return stack;
    }

    static void equip(@NonNull Mob mob, @NonNull Rule definition) {
        if (definition.getParams().containsKey("item")) equip(mob, "main-hand", definition.text("item"), 0);
        if (definition.getParams().get("equipment") instanceof Map<?, ?> slots) {
            slots.forEach((slot, id) -> equip(mob, (String) slot, (String) id, 0));
        }
    }

    static void equip(@NonNull Mob mob, @NonNull String slot, @NonNull String id, double dropChance) {
        val equipment = mob.getEquipment();
        val key = SLOTS.get(slot);
        equipment.setItem(key, create(id));
        equipment.setDropChance(key, (float) dropChance);
    }

    static @Nullable Object read(@Nullable EntityEquipment equipment, @NonNull String slot, @NonNull String property) {
        if (equipment == null) return null;
        val stack = equipment.getItem(SLOTS.get(slot));
        boolean empty = stack == null || stack.getType().isAir();
        return switch (property) {
            case "material" -> empty ? "air" : EntityFacts.key(stack.getType());
            case "amount" -> empty ? 0 : stack.getAmount();
            case "item-id" -> empty ? null : ItemManager.INSTANCE.getItemId(stack);
            default -> throw new IllegalArgumentException(property);
        };
    }

    static boolean wearing(@NonNull LivingEntity target, @NonNull Rule rule) {
        val equipment = target.getEquipment();
        if (equipment == null) return false;
        boolean item = rule.getParams().containsKey("item");
        val actual = read(equipment, rule.text("slot"), item ? "item-id" : "material");
        return rule.text(item ? "item" : "material").equals(actual) == Boolean.TRUE.equals(rule.getParams().get("equals"));
    }

    static double enchantmentLevel(@NonNull LivingEntity target, @NonNull Rule rule) {
        val equipment = target.getEquipment();
        val enchantment = Registry.ENCHANTMENT.get((NamespacedKey) rule.getParams().get("enchantment"));
        if (equipment == null || enchantment == null) return Double.NaN;
        val slot = rule.text("slot");
        int level = 0;
        for (val entry : SLOTS.entrySet()) {
            if (!slot.equals("all") && !entry.getKey().equals(slot)) continue;
            val stack = equipment.getItem(entry.getValue());
            if (stack != null && !stack.getType().isAir()) level += stack.getEnchantmentLevel(enchantment);
        }
        return level;
    }

    static void copy(@NonNull Mob caster, @NonNull LivingEntity target, @NonNull String slot) {
        val source = target.getEquipment();
        if (source == null) return;
        val destination = caster.getEquipment();
        for (val entry : SLOTS.entrySet()) {
            if (!slot.equals("all") && !entry.getKey().equals(slot)) continue;
            val key = entry.getValue();
            val stack = source.getItem(key);
            if (stack == null || stack.getType().isAir()) continue;
            destination.setItem(key, stack.clone());
            destination.setDropChance(key, 0);
        }
    }

    static void roll(@NonNull Rule root, @NonNull Map<String, Rule> tables, @NonNull DoubleSupplier random,
                     @NonNull List<Rule> result) {
        roll(root, tables, random, result, () -> { throw new UnsupportedOperationException("UNVERIFIED_EVALUATOR"); });
    }

    private static double value(@NonNull Rule rule, @NonNull String key, @NonNull Supplier<ActionContext> context) {
        val field = rule.getParams().get(key);
        if (field instanceof Number number) return number.doubleValue();
        try {
            return ((DynamicValue) field).number(context.get());
        } catch (RuntimeException failure) {
            Bukkit.getLogger().log(Level.WARNING, "[NeigeMobs] 掉落参数求值失败 " + rule.getSource() + " " + key, failure);
            return Double.NaN;
        }
    }

    private static void roll(@NonNull Rule root, @NonNull Map<String, Rule> tables, @NonNull DoubleSupplier random,
                             @NonNull List<Rule> result, @NonNull Supplier<ActionContext> context) {
        val drops = root.section("drops");
        if (!root.getType().equals("weighted")) {
            for (val drop : drops) rollEntry(drop, tables, random, result, context);
            return;
        }
        double[] weights = null;
        double total = 0;
        if (root.getParams().get("total-weight") instanceof Number fixed) total = fixed.doubleValue();
        else {
            // 每次抽取只求一次，避免随机表达式在定位候选时得到另一个结果。
            weights = new double[drops.size()];
            for (int i = 0; i < drops.size(); i++) {
                weights[i] = value(drops.get(i), "weight", context);
                if (!Double.isFinite(weights[i])) return;
                total += weights[i];
            }
        }
        if (total == 0) return;
        double roll = random.getAsDouble() * total;
        Rule choice = null;
        for (int i = 0; i < drops.size(); i++) {
            double weight = weights == null ? drops.get(i).number("weight") : weights[i];
            if (weight == 0) continue;
            choice = drops.get(i);
            if ((roll -= weight) < 0) break;
        }
        if (choice != null) rollEntry(choice, tables, random, result, context);
    }

    private static void rollEntry(@NonNull Rule drop, @NonNull Map<String, Rule> tables,
                                  @NonNull DoubleSupplier random, @NonNull List<Rule> result,
                                  @NonNull Supplier<ActionContext> context) {
        if (drop.getType().equals("nothing")) return;
        double chance = value(drop, "chance", context);
        if (!Double.isFinite(chance) || chance == 0 || chance < 1 && random.getAsDouble() >= chance) return;
        if (drop.getType().equals("table")) roll(tables.get(drop.text("table")), tables, random, result, context);
        else result.add(drop);
    }

    static @Nullable Runnable plan(@NonNull NeigeMobsPlugin plugin, @NonNull EntityDeathEvent event,
                     @NonNull MobInstance instance, @NonNull Rule definition, @NonNull Map<String, Rule> tables,
                     @NonNull Location at) {
        if (definition.section("drops").isEmpty()) return null;
        val drops = new ArrayList<Rule>();
        Supplier<ActionContext> context = () -> {
            val entity = event.getEntity();
            val killer = entity.getKiller();
            val player = killer != null && Bukkit.isOwnedByCurrentRegion(killer) ? killer : null;
            val snapshot = instance.getSnapshot();
            val values = new HashMap<String, Object>();
            values.put("mobId", snapshot.getType());
            return DynamicValue.context(player, entity.getUniqueId(), killer == null ? null : killer.getUniqueId(),
                    "death", snapshot.getLevel(), snapshot.getPhase(), values);
        };
        roll(definition, tables, ThreadLocalRandom.current()::nextDouble, drops, context);
        val rewards = new ArrayList<Reward>();
        val experience = new ArrayList<Integer>();
        for (val rule : drops) {
            double countValue = value(rule, "amount", context);
            if (!Double.isFinite(countValue)) continue;
            int amount = (int) countValue;
            if (rule.getType().equals("experience")) {
                experience.add(amount);
                continue;
            }
            val mode = rule.text("recipient");
            val id = rule.text("item");
            switch (mode) {
                case "ground" -> rewards.add(new Reward(null, id, amount));
                case "killer" -> {
                    val killer = event.getEntity().getKiller();
                    if (killer != null) rewards.add(new Reward(killer.getUniqueId(), id, amount));
                }
                default -> {
                    double max = 0;
                    UUID best = null;
                    for (val score : instance.contributions().entrySet()) {
                        val player = event.getEntity().getWorld().getEntity(score.getKey());
                        if (!(player instanceof Player)) continue;
                        if (mode.equals("contributors")) rewards.add(new Reward(score.getKey(), id, amount));
                        else if (score.getValue() > max) {
                            max = score.getValue();
                            best = score.getKey();
                        }
                    }
                    if (best != null) rewards.add(new Reward(best, id, amount));
                }
            }
        }
        if (NeigeMobLootEvent.hasListeners()) {
            val items = rewards.listIterator();
            while (items.hasNext()) {
                val item = items.next();
                val hook = new NeigeMobLootEvent(instance, item.id, item.owner, item.amount);
                if (!hook.call()) items.remove();
                else if (hook.getAmount() != item.amount) items.set(new Reward(item.owner, item.id, hook.getAmount()));
            }
            val orbs = experience.listIterator();
            while (orbs.hasNext()) {
                val hook = new NeigeMobLootEvent(instance, null, null, orbs.next());
                if (!hook.call()) orbs.remove();
                else orbs.set(hook.getAmount());
            }
        }
        if (rewards.isEmpty() && experience.isEmpty()) return null;
        // 仅在结算提交后安排一次投放，不跨线程读取事件或重新抽取。
        return () -> {
            if (!at.isWorldLoaded() || !at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                plugin.getLogger().warning("掉落区块已卸载，跳过 " + (rewards.size() + experience.size()) + " 项奖励");
                return;
            }
            for (val reward : rewards) {
                try {
                    val stack = create(reward.id);
                    int left = reward.amount;
                    while (left > 0) {
                        int count = Math.min(left, Math.max(1, stack.getMaxStackSize()));
                        stack.setAmount(count);
                        at.getWorld().dropItem(at, stack.clone(), item -> {
                            if (reward.owner != null) item.setOwner(reward.owner);
                        });
                        left -= count;
                    }
                } catch (RuntimeException error) {
                    plugin.getLogger().log(Level.SEVERE, "掉落物品生成失败 " + reward.id, error);
                }
            }
            for (val amount : experience) {
                try {
                    at.getWorld().spawn(at, ExperienceOrb.class, orb -> orb.setExperience(amount));
                } catch (RuntimeException error) {
                    plugin.getLogger().log(Level.SEVERE, "经验球生成失败", error);
                }
            }
        };
    }

    private record Reward(@Nullable UUID owner, @NonNull String id, int amount) {}
}
