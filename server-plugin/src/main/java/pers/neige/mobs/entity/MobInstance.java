package pers.neige.mobs.entity;

import lombok.Getter;
import lombok.NonNull;
import lombok.val;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.AnimalTamer;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.combat.CombatChange;
import pers.neige.mobs.combat.CombatPoint;
import pers.neige.mobs.combat.HurtSkills;
import pers.neige.mobs.common.MobSnapshot;
import pers.neige.mobs.event.NeigeMobHurtEvent;
import pers.neige.mobs.event.NeigeMobLevelChangeEvent;
import pers.neige.mobs.event.NeigeMobLoadEvent;
import pers.neige.mobs.event.NeigeMobPhaseChangeEvent;
import pers.neige.mobs.event.NeigeMobRemoveEvent;
import pers.neige.mobs.event.NeigeMobSkillHitEvent;
import pers.neige.mobs.event.NeigeMobSpawnEvent;
import pers.neige.mobs.event.NeigeMobSpawnedEvent;
import pers.neige.mobs.definition.DefinitionSet;
import pers.neige.mobs.definition.DefinitionSet.Rule;
import pers.neige.mobs.variable.VariableSet;
import pers.neige.mobs.variable.Variables;

/** 由 NMS 实例持有。仅在状态改变时更新世界存档所用的 BukkitValues 标签。 */
public final class MobInstance {
    static final @NonNull NamespacedKey KEY = new NamespacedKey("neigemobs", "mob");
    static final @NonNull NamespacedKey PARENT_KEY = new NamespacedKey("neigemobs", "parent");
    static final @NonNull NamespacedKey OWNER_KEY = new NamespacedKey("neigemobs", "owner");
    static final @NonNull NamespacedKey PROTECTS_KEY = new NamespacedKey("neigemobs", "protects-parent");
    static final @NonNull NamespacedKey TEMPORARY_VEHICLE_KEY = new NamespacedKey("neigemobs", "temporary-vehicle");
    static final @NonNull NamespacedKey FACTION_KEY = new NamespacedKey("neigemobs", "faction");
    private static final @NonNull NamespacedKey STANCE_KEY = new NamespacedKey("neigemobs", "stance");
    private static final @NonNull NamespacedKey LAST_SIGNAL_KEY = new NamespacedKey("neigemobs", "last-signal");
    private static final @NonNull NamespacedKey SPAWNER_CHAIN_KEY = new NamespacedKey("neigemobs", "spawner-chain");
    private final @NonNull Mob entity;
    private @NonNull Location spawnLocation;

    public @NonNull Mob getMob() {
        return entity;
    }

    @NonNull Location spawnLocation() {
        return spawnLocation.clone();
    }

    /** 兼容 0.18 及更早的僵尸附属。新代码请使用 getMob()。 */
    @Deprecated
    public @NonNull Zombie getEntity() {
        if (entity instanceof Zombie zombie) return zombie;
        throw new IllegalStateException("NOT_ZOMBIE 使用 MobInstance.getMob() 访问 " + entity.getType());
    }
    @Getter private @NonNull MobSnapshot snapshot;
    @Getter private final @NonNull MobVariables variables;
    private @Nullable String faction;
    private @NonNull String stance = "default";
    private @Nullable String lastSignal;
    @Getter(lombok.AccessLevel.PACKAGE) private @Nullable SpawnLedger.Key spawnPoint;
    private @Nullable UUID lastAttacker;
    private final @NonNull HurtSkills skills = new HurtSkills(new CombatActor());
    private @Nullable String aiRevision;
    private @Nullable MobAi ai;
    private @Nullable String navigator;
    private @Nullable Rule independentMove;
    private long attributeGeneration;
    private @Nullable Map<String, AttributeSlot> overrides;
    private @Nullable Map<String, Double> levelBases;
    private @Nullable Map<String, Double> levelModifiers;
    private @Nullable CombatEffects effects;
    private @Nullable MobEncounter encounter;
    private @Nullable Map<String, MobBar> bars;
    private boolean dying;
    private boolean intercepting;
    @Getter(lombok.AccessLevel.PACKAGE) private @Nullable UUID incoming;
    private double previousHealth;
    @Getter(lombok.AccessLevel.PACKAGE) private @Nullable CompletableFuture<Boolean> registration;
    @Getter(lombok.AccessLevel.PACKAGE) private boolean detached;
    private volatile boolean clearing;
    private boolean waiting;
    private boolean ended;
    @Getter(lombok.AccessLevel.PACKAGE) private boolean resuming;
    private @Nullable EntityDeathEvent death;
    private boolean activating;
    private NeigeMobSpawnEvent.@Nullable Reason birth;

    void register(@NonNull CompletableFuture<Boolean> commit) {
        registration = commit;
        detached = false;
        activating = true;
        birth = null;
    }

    void spawnReason(NeigeMobSpawnEvent.@NonNull Reason reason) {
        birth = reason;
    }

    NeigeMobRemoveEvent.@NonNull Reason removalReason(boolean destroyed) {
        if (clearing) return NeigeMobRemoveEvent.Reason.CLEAR;
        if (ended || resuming && death != null && !death.isCancelled()) return NeigeMobRemoveEvent.Reason.DEATH;
        return destroyed ? NeigeMobRemoveEvent.Reason.DESPAWN : NeigeMobRemoveEvent.Reason.UNLOAD;
    }

    public @Nullable String getSpawnerId() {
        return spawnPoint == null ? null : spawnPoint.id();
    }

    /** 仅在所属区域读取。出生登记尚未提交或正在处理死亡时不可战斗。 */
    public boolean isReady() {
        return !ended && !frozen();
    }

    boolean frozen() {
        val plugin = NeigeMobsPlugin.getInstance();
        return clearing || waiting || registration == null || !registration.isDone() || registration.isCompletedExceptionally()
                || !registration.getNow(false) || plugin == null || !plugin.getMobs().isLedgerReady();
    }

    void clearing() {
        clearing = true;
    }

    boolean capture(@NonNull EntityDeathEvent event) {
        if (!resuming || death != null) return false;
        death = event;
        return true;
    }

    void beginDeath(@NonNull Runnable vanilla) {
        if (ended) return;
        if (entity.getHealth() <= 0) entity.setHealth(Math.min(1, entity.getMaxHealth()));
        if (!isReady()) return;
        waiting = true;
        val attacker = incoming;
        val before = previousHealth;
        val service = NeigeMobsPlugin.getInstance().getMobs();
        service.claim(this, op -> {
            incoming = attacker;
            previousHealth = before;
            resuming = true;
            try {
                vanilla.run();
            } finally {
                resuming = false;
                val event = death;
                death = null;
                try {
                    if (event != null && event.isCancelled() && entity.isValid()) {
                        service.cancel(this, op, () -> {
                            waiting = false;
                            afterDamage(attacker, before);
                        });
                    } else {
                        ended = true;
                        waiting = false;
                        service.settle(this, op, event);
                    }
                } finally {
                    incoming = null;
                    previousHealth = 0;
                }
            }
        });
    }

    @NonNull MobEncounter encounter() {
        if (encounter == null) encounter = new MobEncounter(this, skills);
        return encounter;
    }

    // 从占位恢复来源。死亡事件在释放占位之后执行，此时仍能读取原刷怪点。
    void spawnPoint(@NonNull SpawnLedger.Key point) {
        spawnPoint = point;
    }

    @NonNull List<String> spawnerChain() {
        val chain = entity.getPersistentDataContainer().get(SPAWNER_CHAIN_KEY, PersistentDataType.STRING);
        if (chain != null) return List.of(chain.split(",", 9));
        return spawnPoint == null ? List.of() : List.of(spawnPoint.id());
    }

    void spawnerChain(@NonNull List<String> chain) {
        if (!chain.isEmpty()) entity.getPersistentDataContainer().set(SPAWNER_CHAIN_KEY, PersistentDataType.STRING, String.join(",", chain));
    }

    public @Nullable UUID getParentId() {
        if (encounter != null && encounter.bond != null) return encounter.bond.parent;
        return readRelation(PARENT_KEY);
    }

    public @Nullable UUID getOwnerId() {
        if (encounter != null) return encounter.owner();
        return readRelation(OWNER_KEY);
    }

    public double getLevel() {
        return snapshot.getLevel();
    }

    void forceThreat(@NonNull UUID id) {
        skills.forceThreat(id);
    }

    public @NonNull List<UUID> getChildren() {
        if (!Bukkit.isOwnedByCurrentRegion(entity)) throw new IllegalStateException("FOREIGN_REGION");
        return encounter == null ? List.of() : encounter.children();
    }

    /** 同一实体的嵌套施法交给技能节点，附属入口不能重置当前施法的预算。 */
    public boolean cast(@NonNull String skill, @Nullable UUID trigger) {
        checkOwner();
        if (!isReady() || intercepting) return false;
        val active = NeigeMobsPlugin.getInstance().getDefinitions().getActive();
        if (active == null || !active.getApiSkills().contains(skill)) return false;
        val depth = DEPTH.get();
        if (depth >= 8) return false;
        DEPTH.set(depth + 1);
        try {
            return skills.cast(active, skill, trigger, entity.getHealth(), entity.getMaxHealth());
        } finally {
            if (depth == 0) DEPTH.remove();
            else DEPTH.set(depth);
        }
    }

    public boolean signal(@NonNull String name, @Nullable UUID sender) {
        checkOwner();
        if (name.isBlank() || name.length() > 128 || name.chars().anyMatch(Character::isISOControl)
                || !MobVariables.Value.validText(name)) {
            throw new IllegalArgumentException("INVALID_SIGNAL");
        }
        val definitions = NeigeMobsPlugin.getInstance().getDefinitions().getActive();
        return definitions != null && encounter().enqueue(definitions, "signal", name, sender, 1);
    }

    private @NonNull CombatEffects effects() {
        if (effects == null) effects = new CombatEffects(this, NeigeMobsPlugin.getInstance());
        return effects;
    }

    // 只在本实体的区域刻切换。每次成功编译生成新的 revision 对象，未配置 AI 时无需分配控制器。
    void beforeTick() {
        try {
            if (activating) {
                activating = false;
                if (birth != null) {
                    if (NeigeMobSpawnedEvent.hasListeners()) new NeigeMobSpawnedEvent(this, birth, getSpawnerId()).call();
                } else if (NeigeMobLoadEvent.hasListeners()) new NeigeMobLoadEvent(this).call();
                if (!isReady() || !entity.isValid() || entity.isDead()) return;
            }
            val plugin = NeigeMobsPlugin.getInstance();
            skills.tickThreat();
            if (bars != null && entity.getTicksLived() % 5 == 0) syncBars();
            if (plugin != null) syncAttributes(plugin.getMobs().getAttributes());
            if (navigator != null && (plugin == null || !plugin.getMobs().getNavigation().contains(navigator))) stopNavigation();
            val active = plugin == null ? null : plugin.getDefinitions().getActive();
            val revision = active == null ? null : active.getRevision();
            if (revision == aiRevision) {
                if (active != null && encounter != null) encounter.tick(active);
                if (ai != null) ai.tick();
                return;
            }
            if (active != null && (!entity.isValid() || entity.isDead())) return;
            aiRevision = revision;
            if (ai != null) {
                ai.close();
                ai = null;
            }
            if (active == null) return;
            val rule = active.getMobs().get(snapshot.getType());
            if (rule != null && (rule.getParams().containsKey("has-timer") || rule.getParams().containsKey("has-enter-combat")
                    || rule.getParams().containsKey("has-drop-combat"))) encounter();
            if (encounter != null) encounter.tick(active);
            if (rule == null || !(rule.getParams().get("ai") instanceof Rule plan)
                    || !MobService.base(entity).equals(rule.getType())) return;
            ai = new MobAi(this, entity, skills, plan, revision);
            try {
                ai.install();
                ai.tick();
            } catch (RuntimeException failure) {
                ai.close();
                ai = null;
                plugin.getLogger().log(Level.WARNING, "AI 安装失败 " + plan.getSource(), failure);
            }
        } finally {
            variables.save();
        }
    }

    void prepareAttributes(@NonNull AttributeOverrides service) {
        if (service.getGeneration() == 0) return;
        for (val entry : service.bindings(snapshot.getType())) installAttribute(entry, false);
    }

    private void installAttribute(@NonNull AttributeOverrides.Binding entry, boolean bind) {
        if (overrides == null) overrides = new HashMap<>();
        try {
            val slot = overrides.computeIfAbsent(entry.name, name -> NmsAttribute.install(this, name));
            if (bind) slot.bind(entry);
        } catch (RuntimeException | LinkageError failure) {
            Bukkit.getLogger().log(Level.SEVERE, "[NeigeMobs] 无法接管属性 " + entry.name, failure);
        }
    }

    void syncAttributes(@NonNull AttributeOverrides service) {
        long generation = service.getGeneration();
        if (attributeGeneration == generation || !entity.isValid() || entity.isDead()) return;
        attributeGeneration = generation;
        val bindings = service.bindings(snapshot.getType());
        if (overrides == null && bindings.isEmpty()) return;
        if (overrides == null) overrides = new HashMap<>();
        boolean healthChanged = overrides.containsKey("max-health");
        for (val slot : overrides.values()) {
            if (bindings.stream().noneMatch(it -> it.name.equals(slot.name))) slot.bind(null);
        }
        for (val entry : bindings) {
            installAttribute(entry, true);
            if ("max-health".equals(entry.name)) healthChanged = true;
        }
        if (healthChanged) clampHealth();
    }

    /** 外部变量变化时手动标脏。基础值与修饰符变化由 NMS 自动标脏。 */
    public boolean invalidateAttribute(@NonNull String name) {
        checkOwner();
        val slot = overrides == null ? null : overrides.get(name);
        if (slot == null) return false;
        slot.refresh();
        return true;
    }

    void configure(@NonNull Rule definition, boolean restored, @Nullable Double spawnLevel) {
        // NMS 构造时尚未设置出生坐标或载入存档。
        spawnLocation = entity.getLocation();
        if (restored) {
            restoreRelations();
            val data = entity.getPersistentDataContainer();
            stance = data.getOrDefault(STANCE_KEY, PersistentDataType.STRING, "default");
            lastSignal = data.get(LAST_SIGNAL_KEY, PersistentDataType.STRING);
        } else {
            val type = snapshot.getType();
            snapshot = new MobSnapshot(snapshot.getUuid(), type, snapshot.getPhase(),
                    spawnLevel == null ? definition.number("level") : spawnLevel,
                    NeigeMobsPlugin.getInstance().getMobs().getSpawners().getLedger().generation(type));
            save();
        }
        val storedFaction = restored ? entity.getPersistentDataContainer().get(FACTION_KEY, PersistentDataType.STRING) : null;
        faction = storedFaction == null ? (String) definition.getParams().get("faction")
                : storedFaction.isEmpty() ? null : storedFaction;
        if (!restored) {
            if (faction == null) entity.getPersistentDataContainer().remove(FACTION_KEY);
            else entity.getPersistentDataContainer().set(FACTION_KEY, PersistentDataType.STRING, faction);
        }
        if (definition.getParams().containsKey(restored ? "has-load" : "has-spawn")) encounter().initialize(restored);
        if (definition.getParams().get("attributes") instanceof Map<?, ?> values) {
            values.forEach((key, value) -> {
                val name = (String) key;
                if ("max-health".equals(name)) return;
                if (!restored || entity.getAttribute(MobFactory.attribute(name)) == null) {
                    changeBase(name, "set", ((Number) value).doubleValue());
                }
            });
        }
        if (definition.getParams().get("level-modifiers") instanceof Map<?, ?> values) {
            val modifiers = new HashMap<String, Double>();
            val bases = new HashMap<String, Double>();
            values.forEach((key, value) -> {
                val name = (String) key;
                val modifier = ((Number) value).doubleValue();
                val type = MobFactory.attribute(name);
                if (entity.getAttribute(type) == null) entity.registerAttribute(type);
                val attribute = entity.getAttribute(type);
                if (attribute == null) throw new IllegalStateException("UNAVAILABLE_ATTRIBUTE " + name);
                modifiers.put(name, modifier);
                double current = attribute.getBaseValue();
                bases.put(name, restored ? current - modifier * (snapshot.getLevel() - 1) : current);
            });
            levelModifiers = modifiers;
            levelBases = bases;
            applyLevelAttributes();
            if (!restored && modifiers.containsKey("max-health")) entity.setHealth(entity.getMaxHealth());
        }
        skills.configureThreat(Boolean.TRUE.equals(definition.getParams().get("threat-use-damage-taken")),
                Boolean.TRUE.equals(definition.getParams().get("threat-decay-unreachable")),
                ((Number) definition.getParams().get("threat-max-distance")).doubleValue(),
                ((Number) definition.getParams().get("threat-drop-ticks")).intValue());
        if (definition.getParams().get("options") instanceof Map<?, ?> options) {
            options.forEach((key, value) -> {
                boolean enabled = (boolean) value;
                switch ((String) key) {
                    case "gravity" -> entity.setGravity(enabled);
                    case "silent" -> entity.setSilent(enabled);
                    case "glowing" -> entity.setGlowing(enabled);
                    case "collidable" -> entity.setCollidable(enabled);
                    case "invulnerable" -> entity.setInvulnerable(enabled);
                    case "can-pick-up-items" -> entity.setCanPickupItems(enabled);
                    case "persistent" -> entity.setPersistent(enabled);
                    case "remove-when-far-away" -> entity.setRemoveWhenFarAway(enabled);
                    case "ai-enabled" -> entity.setAI(enabled);
                    case "aware" -> entity.setAware(enabled);
                    case "can-float" -> entity.getPathfinder().setCanFloat(enabled);
                    case "can-open-doors" -> entity.getPathfinder().setCanOpenDoors(enabled);
                    case "can-pass-doors" -> entity.getPathfinder().setCanPassDoors(enabled);
                }
            });
        }
        if (definition.getParams().get("path-costs") instanceof Map<?, ?> costs) {
            costs.forEach((name, cost) -> NmsAccess.cost(entity, (String) name, ((Number) cost).floatValue()));
        }
    }

    public float pathCost(@NonNull String terrain) {
        checkOwner();
        return NmsAccess.cost(entity, terrain);
    }

    @Nullable String faction() {
        return faction;
    }

    public @NonNull String getStance() {
        checkOwner();
        return stance;
    }

    public void setStance(@NonNull String value) {
        checkOwner();
        if (value.equals(stance)) return;
        if (value.isBlank() || value.length() > 256 || value.chars().anyMatch(Character::isISOControl)
                || !MobVariables.Value.validText(value)) throw new IllegalArgumentException("INVALID_STANCE");
        entity.getPersistentDataContainer().set(STANCE_KEY, PersistentDataType.STRING, value);
        stance = value;
    }

    public @Nullable String getLastSignal() {
        checkOwner();
        return lastSignal;
    }

    void receivedSignal(@NonNull String name) {
        if (name.equals(lastSignal)) return;
        entity.getPersistentDataContainer().set(LAST_SIGNAL_KEY, PersistentDataType.STRING, name);
        lastSignal = name;
    }

    public @Nullable String getFaction() {
        checkOwner();
        return faction;
    }

    public boolean setFaction(@Nullable String value) {
        checkOwner();
        if (value != null && (value.isBlank() || value.length() > 256
                || value.chars().anyMatch(Character::isISOControl))) {
            throw new IllegalArgumentException("INVALID_FACTION");
        }
        faction = value;
        entity.getPersistentDataContainer().set(FACTION_KEY, PersistentDataType.STRING, value == null ? "" : value);
        return true;
    }

    @Nullable UUID lastAttacker() {
        return lastAttacker;
    }

    boolean canTarget(@NonNull LivingEntity target) {
        if (faction == null) return true;
        val other = NmsAccess.find(target);
        return other == null || !faction.equals(other.faction());
    }

    public boolean navigate(@NonNull String id, @NonNull Location destination, double speed) {
        return navigate(id, destination, speed, null);
    }

    boolean navigate(@NonNull String id, @NonNull Location destination, double speed, @Nullable Rule independent) {
        checkOwner();
        val world = entity.getWorld();
        destination.checkFinite();
        if (!Double.isFinite(speed) || speed <= 0 || destination.getWorld() != world
                || destination.getY() < world.getMinHeight() || destination.getY() >= world.getMaxHeight()
                || !Bukkit.isOwnedByCurrentRegion(destination)
                || !world.isChunkLoaded(destination.getBlockX() >> 4, destination.getBlockZ() >> 4)) return false;
        if (navigator != null && !id.equals(navigator)) stopNavigation();
        if ("vanilla".equals(id)) {
            if (!entity.getPathfinder().moveTo(destination, speed)) return false;
            independentMove = independent;
            return true;
        }
        val handler = NeigeMobsPlugin.getInstance().getMobs().getNavigation().find(id);
        if (handler == null) return false;
        navigator = id;
        independentMove = independent;
        return handler.move(this, destination.clone(), speed);
    }

    public void stopNavigation() {
        stopNavigation(null);
    }

    void stopNavigation(@Nullable Rule independent) {
        if (!Bukkit.isOwnedByCurrentRegion(entity)) throw new IllegalStateException("FOREIGN_REGION");
        // 不占移动控制位的目标只能停止自己发起且尚未被替换的路径。
        if (independent != null && independentMove != independent) return;
        independentMove = null;
        entity.getPathfinder().stopPathfinding();
        val previous = navigator;
        navigator = null;
        val plugin = NeigeMobsPlugin.getInstance();
        if (previous == null || plugin == null) return;
        val handler = plugin.getMobs().getNavigation().find(previous);
        if (handler != null) {
            try {
                handler.stop(this);
            } catch (RuntimeException error) {
                plugin.getLogger().log(Level.WARNING, "寻路器停止失败 " + previous, error);
            }
        }
    }

    double damageAmount(@NonNull Rule rule) {
        if (rule.getParams().get("amount") instanceof Number amount) return amount.doubleValue();
        val attribute = entity.getAttribute(MobFactory.attribute("attack-damage"));
        if (attribute == null) return 0;
        double amount = "base-attack-damage".equals(rule.getParams().get("amount")) ? attribute.getBaseValue() : attribute.getValue();
        return Math.min(Float.MAX_VALUE, amount * rule.number("multiplier"));
    }

    public void modifyAttribute(@NonNull String name, @NonNull String mode, double value) {
        checkOwner();
        changeBase(name, mode, value);
        rebaseLevel(name);
        if ("max-health".equals(name)) clampHealth();
    }

    private void createBar(@NonNull Rule rule) {
        checkOwner();
        if (bars == null) bars = new HashMap<>();
        val old = bars.put(rule.text("id"), new MobBar(rule));
        if (old != null) old.clear();
        syncBars();
    }

    private void setBar(@NonNull Rule rule) {
        checkOwner();
        if (bars == null) return;
        val bar = bars.get(rule.text("id"));
        if (bar == null) return;
        bar.update(rule);
        syncBars();
    }

    private void removeBar(@NonNull String id) {
        if (bars == null) return;
        val bar = bars.remove(id);
        if (bar != null) bar.clear();
        if (bars.isEmpty()) bars = null;
    }

    private void syncBars() {
        if (bars == null || bars.isEmpty() || !entity.isValid() || entity.isDead()) return;
        val at = entity.getLocation();
        val nearby = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Player, Boolean>());
        for (val player : entity.getWorld().getNearbyPlayers(at, 32)) {
            if (Bukkit.isOwnedByCurrentRegion(player) && player.isOnline()
                    && player.getLocation().distanceSquared(at) <= 32 * 32) nearby.add(player);
        }
        for (val bar : bars.values()) bar.sync(nearby);
    }

    public boolean hasBar(@NonNull String id) {
        checkOwner();
        return bars != null && bars.containsKey(id);
    }

    public @Nullable Double barProgress(@NonNull String id) {
        checkOwner();
        val bar = bars == null ? null : bars.get(id);
        return bar == null ? null : bar.getProgress();
    }

    public @Nullable String barTitle(@NonNull String id) {
        checkOwner();
        val bar = bars == null ? null : bars.get(id);
        return bar == null ? null : bar.getTitle();
    }

    void modifySpeed(@NonNull String mode, double value) {
        checkOwner();
        val attribute = entity.getAttribute(NmsAccess.SPEED);
        if (attribute == null) return;
        double factor = "multiply".equals(mode) ? attribute.getBaseValue() : 1;
        double next = Math.min(16, value * factor);
        if (!Double.isFinite(next) || next < 0) throw new IllegalArgumentException("INVALID_ATTRIBUTE movement-speed");
        attribute.setBaseValue(next);
        rebaseLevel("movement-speed");
    }

    private void changeBase(@NonNull String name, @NonNull String mode, double value) {
        val type = MobFactory.attribute(name);
        if (entity.getAttribute(type) == null) entity.registerAttribute(type);
        val attribute = entity.getAttribute(type);
        double next = switch (mode) {
            case "set" -> value;
            case "add" -> attribute.getBaseValue() + value;
            case "multiply" -> attribute.getBaseValue() * value;
            default -> throw new IllegalArgumentException("UNKNOWN_OPERATION " + mode);
        };
        if (!Double.isFinite(next) || ("max-health".equals(name) && next <= 0)) {
            throw new IllegalArgumentException("INVALID_ATTRIBUTE " + name);
        }
        attribute.setBaseValue(next);
    }

    private void rebaseLevel(@NonNull String name) {
        if (levelBases == null || levelModifiers == null || !levelBases.containsKey(name)) return;
        val attribute = entity.getAttribute(MobFactory.attribute(name));
        if (attribute == null) return;
        levelBases.put(name, attribute.getBaseValue() - levelModifiers.get(name) * (snapshot.getLevel() - 1));
    }

    private void applyLevelAttributes() {
        if (levelBases == null || levelModifiers == null || levelBases.isEmpty()) return;
        val values = new HashMap<String, Double>();
        for (val entry : levelBases.entrySet()) {
            val modifier = levelModifiers.get(entry.getKey());
            val next = entry.getValue() + modifier * (snapshot.getLevel() - 1);
            if (!Double.isFinite(next) || "max-health".equals(entry.getKey()) && next <= 0) {
                throw new IllegalArgumentException("INVALID_LEVEL_ATTRIBUTE " + entry.getKey());
            }
            values.put(entry.getKey(), next);
        }
        boolean healthChanged = false;
        for (val entry : values.entrySet()) {
            val attribute = entity.getAttribute(MobFactory.attribute(entry.getKey()));
            if (attribute == null) throw new IllegalStateException("UNAVAILABLE_ATTRIBUTE " + entry.getKey());
            attribute.setBaseValue(entry.getValue());
            if ("max-health".equals(entry.getKey())) healthChanged = true;
            if (overrides != null) {
                val slot = overrides.get(entry.getKey());
                if (slot != null) slot.refresh();
            }
        }
        if (healthChanged) clampHealth();
    }

    private void clampHealth() {
        double max = entity.getMaxHealth();
        if (entity.getHealth() > max) entity.setHealth(max);
    }

    void retire() {
        // 区块离开跟踪范围后可能原样返回，不一定重新反序列化。
        detached = true;
        registration = null;
        if (!resuming) waiting = false;
        variables.save();
        if (encounter != null) encounter.retire();
        if (navigator != null) stopNavigation();
        if (effects != null) effects.remove();
        effects = null;
        if (bars != null) {
            for (val bar : bars.values()) bar.clear();
            bars = null;
        }
    }

    public int activeEffects() {
        checkOwner();
        return effects == null ? 0 : effects.size();
    }

    public void dispel(@NonNull String name) {
        checkOwner();
        if (effects != null) effects.dispel(name, null, Integer.MAX_VALUE);
    }
    private static final @NonNull ThreadLocal<Integer> DEPTH = ThreadLocal.withInitial(() -> 0);

    MobInstance(@NonNull Mob entity, @NonNull MobSnapshot snapshot) {
        this.entity = entity;
        this.snapshot = snapshot;
        this.spawnLocation = entity.getLocation();
        this.variables = new MobVariables(this, NeigeMobsPlugin.getInstance().getSessionId());
    }

    private void restoreRelations() {
        val parent = readRelation(PARENT_KEY);
        val owner = readRelation(OWNER_KEY);
        val protects = entity.getPersistentDataContainer().getOrDefault(PROTECTS_KEY, PersistentDataType.BYTE, (byte) 0) != 0;
        if (parent != null) {
            if (encounter == null || encounter.bond == null) encounter().restoreExternal(parent, owner, protects);
        } else if (owner != null && encounter == null) encounter().setOwner(owner);
    }

    private @Nullable UUID readRelation(@NonNull NamespacedKey key) {
        val value = entity.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (value == null) return null;
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            entity.getPersistentDataContainer().remove(key);
            return null;
        }
    }

    void saveRelations() {
        val data = entity.getPersistentDataContainer();
        val parent = getParentId();
        if (parent == null) {
            data.remove(PARENT_KEY);
            data.remove(PROTECTS_KEY);
        } else {
            data.set(PARENT_KEY, PersistentDataType.STRING, parent.toString());
            data.set(PROTECTS_KEY, PersistentDataType.BYTE,
                    (byte) (encounter != null && encounter.bond != null && encounter.bond.protects ? 1 : 0));
        }
        val owner = getOwnerId();
        if (owner == null) data.remove(OWNER_KEY);
        else data.set(OWNER_KEY, PersistentDataType.STRING, owner.toString());
    }

    void save() {
        entity.getPersistentDataContainer().set(KEY, PersistentDataType.BYTE_ARRAY, snapshot.encode());
    }

    public double threat(@NonNull UUID id) {
        if (!Bukkit.isOwnedByCurrentRegion(entity)) throw new IllegalStateException("FOREIGN_REGION");
        return skills.threat(id);
    }

    public double contribution(@NonNull UUID id) {
        if (!Bukkit.isOwnedByCurrentRegion(entity)) throw new IllegalStateException("FOREIGN_REGION");
        return skills.contribution(id);
    }

    public void inheritThreat(@NonNull MobInstance parent, boolean shared) {
        checkOwner();
        parent.checkOwner();
        skills.inheritThreat(parent.skills, shared);
    }

    public boolean setOwner(@Nullable UUID id) {
        checkOwner();
        val target = id == null ? null : resolveLocal(id);
        if (id != null && target == null) return false;
        encounter().setOwner(id);
        if (entity instanceof Tameable tameable) {
            val health = entity.getHealth();
            tameable.setOwner(target instanceof AnimalTamer tamer ? tamer : null);
            tameable.setTamed(target instanceof AnimalTamer);
            if (entity.isValid() && !entity.isDead()) entity.setHealth(Math.min(health, entity.getMaxHealth()));
        }
        saveRelations();
        return true;
    }

    public boolean setParent(@NonNull UUID id) {
        checkOwner();
        if (id.equals(entity.getUniqueId())) return false;
        val target = resolveLocal(id);
        if (target == null) return false;
        val parent = NmsAccess.find(target);
        if (parent == null && target.getPersistentDataContainer().has(KEY)) return false;
        val current = encounter == null ? null : encounter.bond;
        if (current != null && current.parent.equals(id) && !current.pending && !current.released) return true;
        if (!encounter().reparent(id, parent == null ? null : parent.encounter())) return false;
        saveRelations();
        return true;
    }

    void reconnectParent() {
        if (encounter == null || encounter.bond == null) return;
        val link = encounter.bond;
        val target = resolveLocal(link.parent);
        if (target == null || target == entity) return;
        val parent = NmsAccess.find(target);
        // 原版实体可能正在等待下一刻替换成 NMS 子类。
        if (parent == null && target.getPersistentDataContainer().has(KEY)) return;
        encounter.reparent(link.parent, parent == null ? null : parent.encounter());
    }

    public boolean removeOwner() {
        return setOwner(null);
    }

    private @Nullable LivingEntity resolveLocal(@NonNull UUID id) {
        val found = entity.getWorld().getEntity(id);
        return found instanceof LivingEntity living && Bukkit.isOwnedByCurrentRegion(living)
                && living.isValid() && !living.isDead() ? living : null;
    }

    public @NonNull Map<UUID, Double> contributions() {
        if (!Bukkit.isOwnedByCurrentRegion(entity)) throw new IllegalStateException("FOREIGN_REGION");
        return skills.contributions();
    }

    // 致命一击由 beginDeath 保存；嵌套伤害返回时仍还原外层。
    boolean damage(@Nullable UUID attacker, @NonNull BooleanSupplier hit) {
        if (!isReady()) return false;
        if (encounter != null && encounter.protectedByChild()) return false;
        val outer = incoming;
        double prior = previousHealth;
        double before = entity.getHealth();
        incoming = attacker;
        previousHealth = before;
        boolean accepted;
        try {
            accepted = hit.getAsBoolean();
        } finally {
            incoming = outer;
            previousHealth = prior;
        }
        if (accepted) {
            if (attacker != null) lastAttacker = attacker;
            if (!waiting) afterDamage(attacker, before);
        }
        return accepted;
    }

    @Nullable CombatChange intercept(@NonNull String event, @Nullable UUID target, double amount,
                                     @Nullable EntityDamageEvent damage, @Nullable CombatChange attack) {
        if (intercepting) return null;
        val plugin = NeigeMobsPlugin.getInstance();
        val active = plugin.getDefinitions().getActive();
        val rule = active == null ? null : active.getMobs().get(snapshot.getType());
        if (rule == null || !rule.getParams().containsKey("has-" + event)) return null;
        val change = damage == null ? new CombatChange(null, amount)
                : new CombatChange(damage.getCause().name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'),
                amount, damage.getFinalDamage(), attack);
        intercepting = true;
        try {
            double health = entity.getHealth();
            val sender = event.equals("before-attack") ? target : event.equals("before-heal") ? null : incoming;
            skills.dispatch(active, rule.getActions(), event, null, sender,
                    health, health, entity.getMaxHealth(), null, 0, change);
            return change;
        } catch (RuntimeException error) {
            plugin.getLogger().log(Level.WARNING, event + " 执行失败 " + rule.getSource(), error);
            return change.isCancelled() ? change : null;
        } finally {
            intercepting = false;
        }
    }

    void finishDamage() {
        if (incoming != null) skills.lethal(incoming, previousHealth);
        if (encounter != null && encounter.bond != null) encounter.bond.died = true;
        val active = NeigeMobsPlugin.getInstance().getDefinitions().getActive();
        val rule = active == null ? null : active.getMobs().get(snapshot.getType());
        if (rule != null && rule.getParams().containsKey("has-death")) {
            dying = true;
            try {
                encounter().fire(active, "death", null, incoming);
            } finally {
                dying = false;
            }
        }
    }

    private void afterDamage(@Nullable UUID attacker, double before) {
        val plugin = NeigeMobsPlugin.getInstance();
        if (plugin == null || !entity.isValid() || entity.isDead() || entity.getHealth() >= before) return;
        val active = plugin.getDefinitions().getActive();
        if (active == null) return;
        int depth = DEPTH.get();
        if (depth >= 8) return;
        DEPTH.set(depth + 1);
        try {
            val health = entity.getHealth();
            skills.hurt(active, snapshot.getType(), attacker, before, health, entity.getMaxHealth(), null);
            if (NeigeMobHurtEvent.hasListeners()) new NeigeMobHurtEvent(this, attacker, before, health).call();
        } catch (RuntimeException error) {
            plugin.getLogger().log(Level.WARNING, "技能执行失败 " + snapshot.getType() + " " + active.getRevision(), error);
        } finally {
            if (depth == 0) DEPTH.remove();
            else DEPTH.set(depth);
        }
    }

    private final class CombatActor implements HurtSkills.Actor {
        public @NonNull MobInstance instance() { return MobInstance.this; }

        public boolean live() {
            return true;
        }

        public @Nullable Object effectType(@NonNull String kind, @NonNull String id) {
            if (kind.equals("sound")) return org.bukkit.Registry.SOUNDS.get(NamespacedKey.fromString(id));
            val particle = NmsAccess.particle(id);
            return particle != null && particle.getDataType() == Void.class ? particle : null;
        }

        public void effect(@NonNull DefinitionSet generation, @NonNull Rule rule, @NonNull List<UUID> selected) {
            val point = (CombatPoint) rule.getParams().get("point");
            if (!entity.getWorld().getUID().equals(point.getWorld())) return;
            val links = NeigeMobsPlugin.getInstance().getLinks();
            if (selected.isEmpty()) {
                val caster = entity.getUniqueId();
                for (val viewer : entity.getTrackedPlayers()) links.effect(viewer, caster, generation, rule);
            } else {
                for (val id : selected) if (resolve(id) instanceof Player viewer) links.effect(viewer, null, generation, rule);
            }
        }

        public int phase() {
            return snapshot.getPhase();
        }

        public double level() {
            return snapshot.getLevel();
        }

        public void setPhase(int phase) {
            variables.set(MobVariables.PHASE, phase);
        }

        public void setLevel(@NonNull String mode, double value) {
            MobInstance.this.setLevel(mode, value);
        }

        public void setStance(@NonNull UUID id, @NonNull String value) {
            val target = resolve(id);
            val instance = target == null ? null : NmsAccess.find(target);
            if (instance != null) instance.setStance(value);
        }

        public void present(@NonNull Rule rule, @NonNull String text) {
            switch (rule.getType()) {
                case "warn" -> warn(text);
                case "set-name" -> {
                    entity.setCustomName(text);
                    entity.setCustomNameVisible(Boolean.TRUE.equals(rule.getParams().get("visible")));
                }
                default -> animate(text);
            }
        }

        public void barCreate(@NonNull Rule rule) { createBar(rule); }
        public void barSet(@NonNull Rule rule) { setBar(rule); }
        public void barRemove(@NonNull Rule rule) { removeBar(rule.text("id")); }

        public @Nullable Object input(@NonNull Rule rule, @NonNull UUID id) {
            val target = resolve(id);
            if (target == null) return null;
            return switch (rule.getType()) {
                case "state" -> EntityFacts.state(entity, target, rule.text("property"));
                case "text" -> EntityFacts.text(target, rule.text("property"));
                case "equipment" -> MobItems.read(target.getEquipment(), rule.text("slot"), rule.text("property"));
                case "attribute" -> {
                    val attribute = target.getAttribute(MobFactory.attribute(rule.text("name")));
                    if (attribute == null) yield null;
                    yield Boolean.TRUE.equals(rule.getParams().get("base")) ? attribute.getBaseValue() : attribute.getValue();
                }
                case "variable" -> {
                    val instance = NmsAccess.find(target);
                    if (instance == null) yield null;
                    val key = rule.text("variable");
                    yield instance.variables.getValueOrDefault(key);
                }
                default -> throw new IllegalArgumentException(rule.getSource());
            };
        }

        private @Nullable LivingEntity resolve(@NonNull UUID id) {
            val target = id.equals(caster()) ? entity : entity.getWorld().getEntity(id);
            return target instanceof LivingEntity living && Bukkit.isOwnedByCurrentRegion(living)
                    && living.isValid() && !living.isDead() && living.getWorld() == entity.getWorld() ? living : null;
        }

        public boolean valid(@NonNull UUID id) {
            return resolve(id) != null;
        }

        public void remove(@NonNull UUID id) {
            val target = resolve(id);
            if (target == null || target instanceof Player) return;
            target.remove();
        }

        public void teleport(@NonNull CombatPoint point) {
            val at = location(point);
            if (at == null) return;
            // Paper 的异步传送会请求碰撞箱水平外扩三格内的区块。
            double margin = entity.getWidth() * .5 + 3 + 1e-7;
            if (CombatEffects.loaded(at.clone().subtract(margin, 0, margin), at.clone().add(margin, 0, margin))) {
                entity.teleportAsync(at);
            }
        }

        public void patrol(@NonNull UUID id, @NonNull CombatPoint point) {
            if (resolve(id) instanceof org.bukkit.entity.Raider raider) {
                val at = location(point);
                if (at != null) raider.setPatrolTarget(at.getBlock());
            }
        }

        public void swap(@NonNull UUID id) {
            val target = resolve(id);
            if (target == null || target == entity) return;
            val plugin = NeigeMobsPlugin.getInstance();
            val generation = plugin.getDefinitions().getActive();
            val casterLocation = entity.getLocation();
            val targetLocation = target.getLocation();
            entity.teleportAsync(targetLocation).thenAccept(moved -> {
                if (!moved || !plugin.isEnabled()) return;
                target.getScheduler().run(plugin, task -> {
                    if (generation != plugin.getDefinitions().getActive() || !target.isValid() || target.isDead()
                            || target.getWorld() != targetLocation.getWorld() || !Bukkit.isOwnedByCurrentRegion(entity)
                            || !entity.isValid() || entity.isDead() || entity.getWorld() != target.getWorld()
                            || NmsAccess.find(entity) != MobInstance.this) return;
                    target.teleportAsync(casterLocation);
                }, null);
            });
        }

        public void suicide() {
            if (!entity.isValid() || entity.isDead()) return;
            entity.damage(Float.MAX_VALUE, entity);
        }

        public void stun(@NonNull DefinitionSet definitions, @NonNull UUID id, @NonNull Rule rule) {
            val target = resolve(id);
            if (target != null) effects().stun(definitions, rule, target);
        }

        public void equip(@NonNull Rule rule) {
            MobItems.equip(entity, rule.text("slot"), rule.text("item"), rule.number("drop-chance"));
        }

        public void taunt(@NonNull UUID id) {
            val target = resolve(id);
            if (target == entity || !(target instanceof Mob mob)) return;
            val instance = NmsAccess.find(mob);
            if (instance == null || faction != null && faction.equals(instance.faction())) return;
            instance.forceThreat(caster());
        }

        public double damageAmount(@NonNull Rule rule) { return MobInstance.this.damageAmount(rule); }

        public void damage(@NonNull UUID id, double amount) {
            val target = resolve(id);
            if (target == null || !dying && (!entity.isValid() || entity.isDead())) return;
            val active = NeigeMobsPlugin.getInstance().getDefinitions().getActive();
            val definition = active == null ? null : active.getMobs().get(snapshot.getType());
            boolean bound = definition != null && definition.getParams().containsKey("has-skill-hit");
            boolean track = !dying && (bound || NeigeMobSkillHitEvent.hasListeners());
            double before = track ? target.getHealth() + target.getAbsorptionAmount() : 0;
            target.damage(amount, entity);
            if (track && target.getHealth() + target.getAbsorptionAmount() < before && entity.isValid() && !entity.isDead()) {
                if (bound) encounter().enqueue(active, "skill-hit", null, id, encounter.hops + 1);
                if (NeigeMobSkillHitEvent.hasListeners()) new NeigeMobSkillHitEvent(MobInstance.this, id, false).call();
            }
        }

        public @NonNull UUID caster() {
            return entity.getUniqueId();
        }

        public @Nullable UUID currentTarget() {
            val target = entity.getTarget();
            return target != null && Bukkit.isOwnedByCurrentRegion(target) ? target.getUniqueId() : null;
        }

        public boolean lineOfSight(@NonNull UUID id) {
            val target = resolve(id);
            return target != null && entity.hasLineOfSight(target);
        }

        public boolean hostile(@NonNull UUID id) {
            val target = resolve(id);
            return target != null && MobInstance.this.canTarget(target);
        }

        public @Nullable CombatPoint position(@NonNull UUID id) {
            val target = dying && id.equals(caster()) ? entity : resolve(id);
            if (target == null) return null;
            val at = target.getLocation();
            return new CombatPoint(at.getWorld().getUID(), at.getX(), at.getY(), at.getZ());
        }

        public @Nullable CombatPoint spawner(@NonNull DefinitionSet definitions, @NonNull String id) {
            val rule = definitions.getSpawners().get(id);
            if (rule == null || !entity.getWorld().getName().equals(rule.text("world"))) return null;
            val point = new CombatPoint(entity.getWorld().getUID(), rule.number("x"), rule.number("y"), rule.number("z"));
            return location(point) == null ? null : point;
        }

        public @NonNull String controlSpawner(@NonNull DefinitionSet definitions, @NonNull Rule rule) {
            return NeigeMobsPlugin.getInstance().getMobs().getSpawners().control(definitions, MobInstance.this, rule);
        }

        public @Nullable CombatPoint floor(@NonNull CombatPoint point) {
            val at = location(point);
            if (at == null) return null;
            double altitude = EntityFacts.altitude(at);
            return Double.isFinite(altitude) ? point.offset(0, 1 - altitude, 0) : null;
        }

        public @Nullable CombatPoint spawnPoint(boolean worldSpawn) {
            val world = entity.getWorld();
            val at = worldSpawn ? world.getSpawnLocation() : entity.getOrigin();
            if (at == null || !at.isWorldLoaded() || at.getWorld() != world) return null;
            return new CombatPoint(world.getUID(), at.getX(), at.getY(), at.getZ());
        }

        public boolean inWorld(@NonNull String name) {
            return entity.getWorld().getName().equals(name);
        }

        public @Nullable Boolean seesOrigin(@NonNull UUID id, @NonNull CombatPoint origin) {
            val target = resolve(id);
            val at = location(origin);
            if (target == null || at == null) return null;
            val eyes = target.getEyeLocation();
            if (eyes.distanceSquared(at) > 128 * 128) return null;
            // 原版方块射线会把两端各延长线段长度的 1e-7，整区块边界也需预检。
            val margin = at.toVector().subtract(eyes.toVector()).multiply(1e-7);
            if (!CombatEffects.loaded(eyes.subtract(margin), at.clone().add(margin))) return null;
            return target.hasLineOfSight(at);
        }

        public @Nullable CombatPoint predict(@NonNull UUID id, boolean eyes, int ticks) {
            val target = resolve(id);
            if (target == null) return null;
            val at = eyes ? target.getEyeLocation() : target.getLocation();
            if (ticks > 0) {
                val delta = target.getVelocity().multiply(ticks);
                if (delta.lengthSquared() > 32 * 32) return null;
                at.add(delta);
            }
            return new CombatPoint(at.getWorld().getUID(), at.getX(), at.getY(), at.getZ());
        }

        public @NonNull CombatPoint facing() {
            val direction = entity.getLocation().getDirection();
            return new CombatPoint(entity.getWorld().getUID(), direction.getX(), direction.getY(), direction.getZ());
        }

        public @NonNull List<UUID> related(@NonNull String relation) {
            return switch (relation) {
                case "vehicle" -> entity.getVehicle() instanceof LivingEntity mob ? List.of(mob.getUniqueId()) : List.of();
                case "passengers" -> entity.getPassengers().stream().filter(LivingEntity.class::isInstance)
                        .map(org.bukkit.entity.Entity::getUniqueId).toList();
                case "siblings" -> {
                    val parent = getParentId();
                    val leader = parent == null ? null : resolve(parent);
                    val instance = leader == null ? null : NmsAccess.find(leader);
                    yield instance == null ? List.of() : instance.getChildren().stream().filter(id -> !id.equals(caster())).toList();
                }
                case "target-of-target" -> {
                    val target = entity.getTarget();
                    val next = target instanceof Mob mob && Bukkit.isOwnedByCurrentRegion(mob) ? mob.getTarget() : null;
                    yield next == null ? List.of() : List.of(next.getUniqueId());
                }
                default -> throw new IllegalArgumentException(relation);
            };
        }

        public double metric(@NonNull Rule rule, @NonNull UUID id) {
            val target = resolve(id);
            if (target == null) return Double.NaN;
            if (rule.getType().equals("enchantment-level")) return MobItems.enchantmentLevel(target, rule);
            if (rule.getType().equals("skill-state")) {
                val mob = NmsAccess.find(target);
                return mob == null ? Double.NaN : clock(mob, rule).read(rule.text("property"), target.getTicksLived());
            }
            if (rule.getType().equals("aura-stacks")) {
                val mob = NmsAccess.find(target);
                return mob == null || mob.effects == null ? 0 : mob.effects.stacks(rule);
            }
            return EntityFacts.metric(MobInstance.this, target, rule.text("property"));
        }

        public boolean filter(@NonNull Rule rule, @NonNull UUID id) {
            val target = resolve(id);
            if (target == null) return false;
            return switch (rule.getType()) {
                case "state" -> EntityFacts.state(entity, target, rule.text("property")) == Boolean.TRUE.equals(rule.getParams().get("equals"));
                case "wearing" -> MobItems.wearing(target, rule);
                case "match" -> {
                    val value = rule.text("value");
                    boolean expected = Boolean.TRUE.equals(rule.getParams().get("equals"));
                    yield switch (rule.text("property")) {
                        case "tag" -> target.getScoreboardTags().contains(value) == expected;
                        case "permission" -> target.hasPermission(value) == expected;
                        case "potion" -> target.getActivePotionEffects().stream()
                                .anyMatch(effect -> effect.getType().getKey().toString().equals(value)) == expected;
                        default -> {
                            val actual = EntityFacts.text(target, rule.text("property"));
                            yield actual != null && value.equals(actual) == expected;
                        }
                    };
                }
                case "last-signal" -> {
                    val instance = NmsAccess.find(target);
                    yield instance != null && instance.lastSignal != null
                            && ((java.util.regex.Pattern) rule.getParams().get("pattern")).matcher(instance.lastSignal).matches();
                }
                case "faction" -> {
                    val instance = NmsAccess.find(target);
                    boolean same = instance != null && java.util.Objects.equals(instance.faction(), rule.text("name"));
                    yield same == Boolean.TRUE.equals(rule.getParams().get("equals"));
                }
                case "same-faction" -> {
                    val instance = NmsAccess.find(target);
                    boolean same = java.util.Objects.equals(faction, instance == null ? null : instance.faction());
                    yield same == Boolean.TRUE.equals(rule.getParams().get("equals"));
                }
                case "visible" -> entity.hasLineOfSight(target) == Boolean.TRUE.equals(rule.getParams().get("equals"));
                case "bounding-box-overlap" -> {
                    val box = entity.getBoundingBox();
                    double forward = rule.number("forward");
                    if (forward != 0) {
                        val direction = entity.getLocation().getDirection();
                        box.shift(direction.getX() * forward, 0, direction.getZ() * forward);
                    }
                    yield box.overlaps(target.getBoundingBox()) == Boolean.TRUE.equals(rule.getParams().get("equals"));
                }
                case "entity-type" -> rule.text("name").equals(MobService.base(target));
                case "tag" -> target.getScoreboardTags().contains(rule.text("name"));
                case "managed" -> (NmsAccess.find(target) != null) == Boolean.TRUE.equals(rule.getParams().get("equals"));
                case "mob-type" -> {
                    val instance = NmsAccess.find(target);
                    yield instance != null && instance.getSnapshot().getType().equals(rule.text("mob"));
                }
                default -> throw new IllegalArgumentException(rule.getSource());
            };
        }

        private @Nullable Location location(@NonNull CombatPoint point) {
            val world = entity.getWorld();
            if (!world.getUID().equals(point.getWorld())) return null;
            val at = new Location(world, point.getX(), point.getY(), point.getZ());
            return Bukkit.isOwnedByCurrentRegion(at) && world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)
                    && at.getY() >= world.getMinHeight() && at.getY() < world.getMaxHeight() ? at : null;
        }

        public @NonNull Collection<UUID> nearby(@NonNull CombatPoint center, double radius) {
            val result = new ArrayList<UUID>();
            val at = location(center);
            if (at == null) return result;
            for (val candidate : entity.getWorld().getNearbyLivingEntities(at, radius + 1.0E-6)) {
                if (Bukkit.isOwnedByCurrentRegion(candidate)) result.add(candidate.getUniqueId());
            }
            return result;
        }

        public boolean player(@NonNull UUID id) {
            return resolve(id) instanceof Player;
        }

        public @Nullable Player localPlayer(@NonNull UUID id) {
            return resolve(id) instanceof Player player ? player : null;
        }

        public void target(@Nullable UUID id) {
            if (id == null) {
                entity.setTarget(null);
                stopNavigation();
            } else {
                val target = resolve(id);
                if (target != null && target != entity && canTarget(target)) entity.setTarget(target);
            }
        }

        public void dismount() {
            entity.leaveVehicle();
        }

        public void ejectPassengers() {
            entity.eject();
        }

        public void remount() {
            if (entity.isInsideVehicle()) return;
            if (encounter == null) return;
            for (val id : encounter.children()) {
                val child = resolve(id);
                if (child != null && child.addPassenger(entity)) return;
            }
        }

        public void setParent(@NonNull UUID id) {
            if (!MobInstance.this.setParent(id)) throw new IllegalStateException("INVALID_PARENT");
        }

        public void setOwner(@NonNull UUID id) {
            if (!MobInstance.this.setOwner(id)) throw new IllegalStateException("INVALID_OWNER");
        }

        public void setLeashHolder(@NonNull UUID id, boolean remove) {
            if (remove) entity.setLeashHolder(null);
            else {
                val holder = resolve(id);
                if (holder != null) entity.setLeashHolder(holder);
            }
        }

        public void removeOwner() {
            MobInstance.this.removeOwner();
        }

        public void move(@NonNull CombatPoint point, double speed) {
            move(point, speed, "vanilla");
        }

        public void move(@NonNull CombatPoint point, double speed, @NonNull String id) {
            val at = location(point);
            if (at != null) navigate(id, at, speed);
        }

        public @Nullable UUID parent() { return getParentId(); }
        public @Nullable UUID owner() { return getOwnerId(); }
        public @NonNull List<UUID> children() { return getChildren(); }
        public boolean activate(@NonNull Rule rule) { return encounter().activate(rule); }

        public boolean consume(@NonNull Rule rule) {
            val definitions = NeigeMobsPlugin.getInstance().getDefinitions().getActive();
            return encounter().clock(definitions, rule).consume(entity.getTicksLived());
        }

        private @NonNull SkillClock clock(@NonNull MobInstance target, @NonNull Rule rule) {
            val definitions = NeigeMobsPlugin.getInstance().getDefinitions().getActive();
            val name = (String) rule.getParams().get("skill");
            return target.encounter().clock(definitions, name == null ? null : definitions.getSkills().get(name));
        }

        public void signal(@NonNull DefinitionSet definitions, @NonNull UUID id, @NonNull String name) {
            val target = resolve(id);
            val receiver = target == null ? null : NmsAccess.find(target);
            if (receiver == null) return;
            receiver.encounter().enqueue(definitions, "signal", name, caster(), encounter == null ? 1 : encounter.hops + 1);
        }

        public void schedule(@NonNull DefinitionSet definitions, @NonNull Rule rule, @NonNull Runnable action) {
            schedule(definitions, rule, action, null);
        }

        public void schedule(@NonNull DefinitionSet definitions, @NonNull Rule rule, @NonNull Runnable action, @Nullable Runnable end) {
            int depth = encounter == null ? 0 : encounter.hops;
            if (depth == 0) effects().schedule(definitions, rule, action, end);
            else effects().schedule(definitions, rule, () -> encounter.continuation(depth, action),
                    end == null ? null : () -> encounter.continuation(depth, end));
        }

        public void await(@NonNull DefinitionSet definitions, @NonNull Rule rule, @NonNull java.util.function.IntPredicate pending) {
            effects().await(definitions, rule, pending);
        }

        public void dispel(@NonNull String name) {
            MobInstance.this.dispel(name);
        }

        public void summon(@NonNull DefinitionSet definitions, @NonNull Rule rule, @NonNull CombatPoint point, @Nullable UUID owner) {
            val at = location(point);
            if (at != null) effects().summon(definitions, rule, at, owner);
        }

        public void shoot(@NonNull DefinitionSet definitions, @NonNull Rule rule, @NonNull UUID id) {
            val target = resolve(id);
            if (target != null && target != entity) effects().shoot(definitions, rule, target);
        }

        public double health(@NonNull UUID id, boolean maximum) {
            val target = resolve(id);
            return target == null ? 0 : maximum ? target.getMaxHealth() : target.getHealth();
        }

        public void clearPath() { stopNavigation(); }

        public void affect(@NonNull UUID id, @NonNull Rule rule) {
            val target = resolve(id);
            if (target == null || !dying && (!entity.isValid() || entity.isDead())) return;
            switch (rule.getType()) {
                case "dispel" -> {
                    val instance = NmsAccess.find(target);
                    if (instance != null && instance.effects != null) {
                        instance.effects.dispel((String) rule.getParams().get("id"), (String) rule.getParams().get("tag"),
                                ((Number) rule.getParams().getOrDefault("limit", Integer.MAX_VALUE)).intValue());
                    }
                }
                case "set-cooldown", "add-charges" -> {
                    val instance = NmsAccess.find(target);
                    if (instance == null) return;
                    val state = clock(instance, rule);
                    if ("set-cooldown".equals(rule.getType())) state.lock(target.getTicksLived(), (int) rule.number("ticks"));
                    else state.add(target.getTicksLived(), (int) rule.number("amount"));
                }
                case "attribute" -> {
                    val instance = NmsAccess.find(target);
                    if (instance != null) instance.modifyAttribute(rule.text("name"), rule.text("mode"), rule.number("value"));
                }
                case "attribute-modifier" -> effects().modifier(target, rule);
                case "copy-equipment" -> MobItems.copy(entity, target, rule.text("slot"));
                case "set-tongue-target" -> {
                    if (entity instanceof org.bukkit.entity.Frog frog) effects().tongue(frog, target, rule);
                }
                case "set-faction" -> {
                    val instance = NmsAccess.find(target);
                    if (instance != null) {
                        instance.setFaction("clear".equals(rule.text("mode")) ? null : rule.text("name"));
                    }
                }
                case "speed" -> {
                    val instance = NmsAccess.find(target);
                    if (instance != null) instance.modifySpeed(rule.text("mode"), rule.number("value"));
                    else {
                        val attribute = target.getAttribute(NmsAccess.SPEED);
                        if (attribute == null) return;
                        double factor = "multiply".equals(rule.text("mode")) ? attribute.getBaseValue() : 1;
                        attribute.setBaseValue(Math.min(16, rule.number("value") * factor));
                    }
                }
                case "set-pathfinding-malus" -> {
                    if (target instanceof Mob) NmsAccess.cost(target, rule.text("terrain"), (float) rule.number("value"));
                }
                case "mount-target" -> {
                    if (target != entity) {
                        String mode = rule.getParams().getOrDefault("mode", "add").toString();
                        if ("replace".equals(mode)) target.eject();
                        if (!"set".equals(mode) || target.getPassengers().isEmpty()) target.addPassenger(entity);
                    }
                }
                case "mount-me" -> {
                    if (target != entity) entity.addPassenger(target);
                }
                case "velocity" -> {
                    val velocity = new Vector(rule.number("x"), rule.number("y"), rule.number("z"));
                    if ("add".equals(rule.text("mode"))) velocity.add(target.getVelocity());
                    target.setVelocity(velocity);
                }
                case "heal" -> {
                    val event = new EntityRegainHealthEvent(target, TargetActions.amount(target, rule), EntityRegainHealthEvent.RegainReason.CUSTOM);
                    Bukkit.getPluginManager().callEvent(event);
                    if (!event.isCancelled() && event.getAmount() > 0 && resolve(id) == target) {
                        double health = target.getHealth() + event.getAmount();
                        double max = target.getMaxHealth();
                        target.setHealth(Math.min(max, health));
                        if (health > max && rule.getParams().get("overheal-percent") instanceof Number limit) {
                            double base = target.getAbsorptionAmount();
                            double next = Math.min(base + health - max, max * limit.doubleValue() / 100);
                            if (next > base) NmsAccess.absorption(target, next);
                        }
                    }
                }
                default -> TargetActions.apply(entity, target, rule);
            }
        }

        public @NonNull VariableSet castVariables() {
            return NeigeMobsPlugin.getInstance().getVariables().cast();
        }

        public @Nullable Variables variables(@NonNull String scope, @Nullable UUID trigger, @Nullable String spawner) {
            val service = NeigeMobsPlugin.getInstance().getVariables();
            return switch (scope) {
                case "mob" -> variables;
                case "world" -> service.world(entity.getWorld().getUID());
                case "server" -> service.server();
                case "spawner" -> spawner == null ? null : service.spawner(entity.getWorld().getUID(), spawner);
                case "player" -> trigger != null && resolve(trigger) instanceof Player player ? service.player(player) : null;
                default -> throw new IllegalArgumentException("UNKNOWN_SCOPE " + scope);
            };
        }
    }

    void checkReadable() {
        if ((intercepting || dying) && Bukkit.isOwnedByCurrentRegion(entity) && NmsAccess.find(entity) == this) return;
        checkOwner();
    }

    void checkOwner() {
        if (!Bukkit.isOwnedByCurrentRegion(entity) || !entity.isValid() || entity.isDead()
                || NmsAccess.find(entity) != this) {
            throw new IllegalStateException("STALE_OR_FOREIGN_ENTITY");
        }
    }

    public void setPhase(int phase) {
        checkOwner();
        if (snapshot.getPhase() == phase) return;
        val previous = snapshot.getPhase();
        val next = snapshot.withPhase(phase);
        entity.getPersistentDataContainer().set(KEY, PersistentDataType.BYTE_ARRAY, next.encode());
        snapshot = next;
        NeigeMobsPlugin.getInstance().getLinks().changed(this, null, null);
        if (NeigeMobPhaseChangeEvent.hasListeners()) new NeigeMobPhaseChangeEvent(this, previous, phase).call();
    }

    public void setLevel(@NonNull String mode, double value) {
        checkOwner();
        if (!Double.isFinite(value) || value <= 0) throw new IllegalArgumentException("INVALID_LEVEL");
        double next = switch (mode) {
            case "set" -> value;
            case "add" -> snapshot.getLevel() + value;
            case "subtract" -> snapshot.getLevel() - value;
            case "multiply" -> snapshot.getLevel() * value;
            case "divide" -> snapshot.getLevel() / value;
            default -> throw new IllegalArgumentException("UNKNOWN_OPERATION " + mode);
        };
        if (!Double.isFinite(next) || next <= 0 || next > Float.MAX_VALUE) throw new IllegalArgumentException("INVALID_LEVEL");
        if (snapshot.getLevel() == next) return;
        val previous = snapshot;
        snapshot = snapshot.withLevel(next);
        try {
            applyLevelAttributes();
        } catch (RuntimeException failure) {
            snapshot = previous;
            throw failure;
        }
        save();
        if (NeigeMobLevelChangeEvent.hasListeners()) new NeigeMobLevelChangeEvent(this, previous.getLevel(), next).call();
    }

    public void warn(@NonNull String message) {
        checkOwner();
        if (message.isBlank() || message.length() > 256 || message.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("INVALID_WARNING");
        }
        NeigeMobsPlugin.getInstance().getLinks().changed(this, message, null);
    }

    public void animate(@NonNull String clip) {
        checkOwner();
        if (clip.isBlank() || clip.length() > 128 || clip.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("INVALID_CLIP");
        }
        NeigeMobsPlugin.getInstance().getLinks().changed(this, null, clip);
    }
}
