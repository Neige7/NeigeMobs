package pers.neige.mobs.entity;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.combat.CombatPoint;
import pers.neige.mobs.combat.HurtSkills;
import pers.neige.mobs.definition.DefinitionSet;
import pers.neige.mobs.definition.DefinitionSet.Rule;
import pers.neige.mobs.event.NeigeMobSignalEvent;

/** 未配置事件、冷却或召唤关系的怪物无需分配此对象。 */
@RequiredArgsConstructor
final class MobEncounter {
    private static final @NonNull ThreadLocal<Integer> CHAIN = new ThreadLocal<>();
    /** 两个区域之间只共享编号、计数和终止标志。 */
    static final class Bond {
        final @NonNull UUID parent;
        volatile @Nullable UUID owner;
        volatile @NonNull AtomicInteger familySize;
        volatile int depth;
        final boolean protects;
        volatile boolean died;
        volatile boolean released;
        boolean pending;

        Bond(@NonNull UUID parent, @Nullable UUID owner, @NonNull AtomicInteger familySize,
             int depth, boolean protects) {
            this.parent = parent;
            this.owner = owner;
            this.familySize = familySize;
            this.depth = depth;
            this.protects = protects;
        }

        synchronized boolean handOff() {
            if (released) return false;
            released = true;
            return true;
        }

        synchronized void release() {
            if (handOff()) familySize.decrementAndGet();
        }
    }

    private record Message(@NonNull String revision, @NonNull String event, @Nullable String signal,
                           @Nullable UUID sender, int hops) {}

    private final @NonNull MobInstance self;
    private final @NonNull HurtSkills skills;
    @Nullable Bond bond;
    private @Nullable AtomicInteger familySize;
    private @Nullable Map<UUID, Bond> children;
    private @Nullable ArrayDeque<Message> inbox;
    private @Nullable Map<Rule, Integer> cooldowns;
    private @Nullable Map<Rule, SkillClock> clocks;
    private @Nullable UUID standaloneOwner;
    private @Nullable String clockRevision;
    private @Nullable String initial;
    private @Nullable String revision;
    private @NonNull List<Rule> timers = List.of();
    private int age;
    private int nextTimer;
    private boolean trackCombat;
    private boolean inCombat;
    int hops;

    void initialize(boolean restored) {
        initial = restored ? "load" : "spawn";
    }

    @NonNull List<UUID> children() {
        if (children == null || children.isEmpty()) return List.of();
        return children.entrySet().stream().filter(entry -> !entry.getValue().released && !entry.getValue().died)
                .map(Map.Entry::getKey).toList();
    }

    boolean protectedByChild() {
        if (children != null) {
            for (val link : children.values()) if (link.protects && !link.released && !link.died) return true;
        }
        return false;
    }

    @Nullable Bond reserve(@Nullable UUID owner, boolean protects) {
        return reserve(owner, protects, 1, null, null);
    }

    private @Nullable Bond reserve(@Nullable UUID owner, boolean protects, int size, @Nullable AtomicInteger old,
                                   @Nullable Bond previous) {
        int depth = bond == null ? 1 : bond.depth + 1;
        if (depth > 8) return null;
        if (bond != null) familySize = bond.familySize;
        if (familySize == null) familySize = new AtomicInteger();
        if (!reserveSlots(familySize, old, previous, size)) return null;
        return new Bond(self.getMob().getUniqueId(), owner, familySize, depth, protects);
    }

    static boolean reserveSlots(@NonNull AtomicInteger family, @Nullable AtomicInteger old,
                                @Nullable Bond previous, int size) {
        if (old == family) {
            // 同族后代仍占位。与旧父体的释放互斥，只有已释放的节点需要补回一个名额。
            if (previous != null && previous.handOff()) return true;
            size = 1;
        }
        int used;
        do {
            used = family.get();
            if (used + size > 32) return false;
        } while (!family.compareAndSet(used, used + size));
        return true;
    }

    void attach(@NonNull MobInstance child, @NonNull Bond link) {
        if (children == null) children = new LinkedHashMap<>();
        children.put(child.getMob().getUniqueId(), link);
        child.encounter().bond = link;
    }

    void detach(@NonNull UUID id, @NonNull Bond link, @NonNull DefinitionSet definitions) {
        link.release();
        if (children == null || !children.remove(id, link)) return;
        if (link.died) enqueue(definitions, "child-death", null, id, 0);
    }

    void retire() {
        if (bond != null) bond.release();
        if (children != null) children.values().forEach(Bond::release);
    }

    void restoreExternal(@NonNull UUID parent, @Nullable UUID owner, boolean protects) {
        bond = new Bond(parent, owner, new AtomicInteger(1), 1, protects);
        bond.pending = true;
    }

    @Nullable UUID owner() {
        return bond == null ? standaloneOwner : bond.owner;
    }

    void setOwner(@Nullable UUID owner) {
        if (bond == null) standaloneOwner = owner;
        else bond.owner = owner;
    }

    // 先遍历整个活动子树。缺少区域所有权、超过深度或出现循环时不改变任何关系。
    private boolean collect(@NonNull UUID parent, int depth, @NonNull List<Bond> descendants) {
        if (depth > 8 || parent.equals(self.getMob().getUniqueId())) return false;
        if (children == null) return true;
        for (val entry : children.entrySet()) {
            if (entry.getValue().released || entry.getValue().died) continue;
            val child = self.getMob().getWorld().getEntity(entry.getKey());
            if (!(child instanceof org.bukkit.entity.Mob mob) || !Bukkit.isOwnedByCurrentRegion(mob)) return false;
            val instance = NmsAccess.find(mob);
            if (instance == null || instance.encounter().bond != entry.getValue()) return false;
            descendants.add(entry.getValue());
            if (!instance.encounter().collect(parent, depth + 1, descendants)) return false;
        }
        return true;
    }

    boolean reparent(@NonNull UUID id, @Nullable MobEncounter parent) {
        int depth = parent == null || parent.bond == null ? 1 : parent.bond.depth + 1;
        val descendants = new ArrayList<Bond>();
        if (!collect(id, depth, descendants) || descendants.size() >= 32) return false;
        val old = bond == null ? familySize : bond.familySize;
        int offset = depth - (bond == null ? 0 : bond.depth);
        boolean protects = bond != null && bond.protects;
        int count = descendants.size() + 1;
        val next = parent == null ? new Bond(id, owner(), new AtomicInteger(count), depth, protects)
                : parent.reserve(owner(), protects, count, old, bond);
        if (next == null) return false;
        if (old != null && old != next.familySize) old.addAndGet(-descendants.size());
        if (bond != null) bond.release();
        for (val child : descendants) {
            child.familySize = next.familySize;
            child.depth += offset;
        }
        bond = next;
        if (parent != null) parent.attach(self, next);
        return true;
    }

    boolean enqueue(@NonNull DefinitionSet definitions, @NonNull String event, @Nullable String signal,
                    @Nullable UUID sender, int depth) {
        val parent = CHAIN.get();
        if (parent != null) depth = Math.max(depth, parent + 1);
        if (depth > 8 || inbox != null && inbox.size() >= 32) return false;
        if (inbox == null) inbox = new ArrayDeque<>();
        inbox.addLast(new Message(definitions.getRevision(), event, signal, sender, depth));
        return true;
    }

    void continuation(int depth, @NonNull Runnable action) {
        continueStep(depth, () -> {
            action.run();
            return false;
        });
    }

    boolean continueStep(int depth, @NonNull java.util.function.BooleanSupplier action) {
        int previous = hops;
        val chain = CHAIN.get();
        hops = depth;
        CHAIN.set(depth);
        try {
            return action.getAsBoolean();
        } finally {
            hops = previous;
            if (chain == null) CHAIN.remove();
            else CHAIN.set(chain);
        }
    }

    void impact(@NonNull DefinitionSet definitions, @NonNull Rule rule, @NonNull UUID victim,
                @NonNull CombatPoint at) {
        val mob = self.getMob();
        val definition = definitions.getMobs().get(self.getSnapshot().getType());
        if (definition != null && definition.getParams().containsKey("has-skill-hit")) {
            enqueue(definitions, "skill-hit", null, victim, hops + 1);
        }
        skills.impact(definitions, rule, victim, at, mob.getHealth(), mob.getMaxHealth());
    }

    @NonNull SkillClock clock(@NonNull DefinitionSet definitions, @Nullable Rule skill) {
        if (clockRevision != definitions.getRevision() || clocks == null) {
            clocks = new IdentityHashMap<>();
            clockRevision = definitions.getRevision();
        }
        return clocks.computeIfAbsent(skill, pool -> pool == null ? new SkillClock(1, 1)
                : new SkillClock((int) pool.number("capacity"), (int) pool.number("recharge")));
    }

    boolean activate(@NonNull Rule binding) {
        if (cooldowns == null) cooldowns = new IdentityHashMap<>();
        int now = self.getMob().getTicksLived();
        val last = cooldowns.get(binding);
        if (last != null && now - last < binding.number("cooldown-ticks")) return false;
        cooldowns.put(binding, now);
        return true;
    }

    void tick(@NonNull DefinitionSet definitions) {
        // 死亡动画期间仍有实体刻，已结算的子代不能重新占位或恢复护盾。
        if (bond != null && !bond.died && (bond.pending || bond.released) && self.getMob().getTicksLived() % 5 == 0) {
            self.reconnectParent();
        }
        if (children != null) {
            children.entrySet().removeIf(entry -> {
                val link = entry.getValue();
                if (!link.released && !link.died) return false;
                link.release();
                if (link.died) enqueue(definitions, "child-death", null, entry.getKey(), 0);
                return true;
            });
            if (children.isEmpty()) children = null;
        }
        if (revision != definitions.getRevision()) {
            val rule = definitions.getMobs().get(self.getSnapshot().getType());
            timers = rule == null ? List.of() : rule.getActions().stream()
                    .filter(action -> "timer".equals(action.getParams().get("trigger"))).toList();
            if (revision != null) cooldowns = null;
            if (clocks != null && clockRevision != definitions.getRevision()) clocks = null;
            trackCombat = rule != null && (rule.getParams().containsKey("has-enter-combat")
                    || rule.getParams().containsKey("has-drop-combat"));
            inCombat = false;
            revision = definitions.getRevision();
            age = 0;
            nextTimer = nextPulse();
        }
        int pending = inbox == null ? 0 : inbox.size();
        if (initial != null) {
            val event = initial;
            initial = null;
            fire(definitions, event, null, null);
        }
        // 回调里新发给自己的信号留到下一刻，避免递归与同刻循环。
        for (int i = 0; i < pending; i++) {
            val message = inbox.removeFirst();
            if (message.revision != revision) continue;
            continuation(message.hops, () -> fire(definitions, message.event, message.signal, message.sender));
        }
        if (timers.isEmpty() && !trackCombat) return;
        age++;
        if (trackCombat && (age == 1 || age % 10 == 0)) {
            val target = skills.highest();
            if (inCombat != (target != null)) {
                inCombat = target != null;
                fire(definitions, inCombat ? "enter-combat" : "drop-combat", null, target);
            }
        }
        if (age == nextTimer) {
            nextTimer = nextPulse();
            fire(definitions, "timer", null, null);
        }
    }

    private int nextPulse() {
        int next = Integer.MAX_VALUE;
        for (val timer : timers) {
            int every = (int) timer.number("event-interval");
            next = Math.min(next, age + every - age % every);
        }
        return next;
    }

    void fire(@NonNull DefinitionSet definitions, @NonNull String event, @Nullable String signal, @Nullable UUID sender) {
        val mob = self.getMob();
        if (!event.equals("death") && (!mob.isValid() || mob.isDead())) return;
        val rule = definitions.getMobs().get(self.getSnapshot().getType());
        if (rule == null) return;
        try {
            if (signal != null && event.equals("signal")) {
                if (NeigeMobSignalEvent.hasListeners() && !new NeigeMobSignalEvent(self, signal, sender).call()) return;
                self.receivedSignal(signal);
            }
            val actions = event.equals("timer") ? timers : rule.getActions();
            double health = mob.getHealth();
            skills.dispatch(definitions, actions, event, signal, sender, health, health, mob.getMaxHealth(), null, age);
        } catch (RuntimeException error) {
            Bukkit.getLogger().log(Level.WARNING, "[NeigeMobs] " + event + " 执行失败 " + rule.getSource(), error);
        }
    }
}
