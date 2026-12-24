package pers.neige.mobs.entity;

import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import java.util.logging.Level;
import lombok.Getter;
import lombok.NonNull;
import lombok.val;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.combat.HurtSkills;
import pers.neige.mobs.definition.DefinitionSet.Rule;

/** 只在拥有该实体的区域内安装、执行和恢复。选敌与移动分别交给原版的两个选择器仲裁。 */
final class MobAi implements AutoCloseable {
    private final @NonNull MobInstance owner;
    private final @NonNull Mob mob;
    private final @NonNull HurtSkills skills;
    private final @NonNull Rule plan;
    private final @NonNull String revision;
    private final @NonNull List<Task> goals = new ArrayList<>();
    private final @NonNull List<Task> independent = new ArrayList<>();
    private final @NonNull Location spawn;
    private @Nullable Runnable restore;
    private boolean closed;

    MobAi(@NonNull MobInstance owner, @NonNull Mob mob, @NonNull HurtSkills skills,
          @NonNull Rule plan, @NonNull String revision) {
        this.owner = owner;
        this.mob = mob;
        this.skills = skills;
        this.plan = plan;
        this.revision = revision;
        this.spawn = owner.spawnLocation();
    }

    void install() {
        if ("replace".equals(plan.getType())) restore = NmsAccess.suspendGoals(mob);
        int index = 0;
        for (val rule : plan.getActions()) {
            val goal = new Task(rule, index++);
            // 1.20.1 会强制给空标记添加 UNKNOWN_BEHAVIOR，使独立动作意外互斥。
            if (goal.types.isEmpty()) independent.add(goal);
            else {
                Bukkit.getMobGoals().addGoal(mob, (int) rule.number("priority"), goal);
                goals.add(goal);
            }
        }
    }

    void tick() {
        if (independent.isEmpty() || !mob.hasAI() || !mob.isAware()) return;
        for (int i = 0; i < independent.size(); i++) {
            val goal = independent.get(i);
            if (goal.running) {
                if (!goal.shouldStayActive()) goal.stop();
            } else if (goal.shouldActivate()) goal.start();
            if (goal.running) goal.tick();
        }
    }

    @Override
    public void close() {
        if (closed) return;
        for (val goal : goals) if (goal.running) goal.stop();
        for (val goal : independent) if (goal.running) goal.stop();
        closed = true;
        for (val goal : goals) Bukkit.getMobGoals().removeGoal(mob, goal);
        if (restore != null) restore.run();
    }

    private boolean valid(@Nullable LivingEntity target, boolean watching) {
        if (target == null || target == mob || !Bukkit.isOwnedByCurrentRegion(target)
                || !target.isValid() || target.isDead() || target.getWorld() != mob.getWorld()) return false;
        return !(target instanceof Player player) || player.getGameMode() == GameMode.SURVIVAL
                || player.getGameMode() == GameMode.ADVENTURE || watching && player.getGameMode() == GameMode.CREATIVE;
    }

    private boolean attackable(@Nullable LivingEntity target) {
        return valid(target, false) && owner.canTarget(target) && NmsAccess.canAttack(mob, target);
    }

    private static double square(double value) {
        return value * value;
    }

    private double distance(@NonNull LivingEntity target) {
        return NmsAccess.distanceSquared(mob, target);
    }

    private final class Task implements Goal<Mob> {
        private final @NonNull Rule rule;
        @Getter private final @NonNull GoalKey<Mob> key;
        @Getter private final @NonNull EnumSet<GoalType> types;
        private final int interval;
        private final boolean selects;
        private final boolean watching;
        private final boolean avoiding;
        private int nextCheck;
        private int nextAction;
        private int waypoint;
        private boolean finished;
        private @Nullable Location wanderTarget;
        private boolean running;
        private boolean failed;
        private @Nullable UUID selected;
        private @Nullable UUID assigned;

        Task(@NonNull Rule rule, int index) {
            this.rule = rule;
            key = GoalKey.of(Mob.class, new NamespacedKey("neigemobs", "goal_" + index));
            interval = (int) rule.number("interval");
            types = "none".equals(rule.text("control")) ? EnumSet.noneOf(GoalType.class) : switch (rule.getType()) {
                case "highest-threat", "hurt-by-target", "owner-target", "owner-hurt-by", "parent-hurt-by",
                        "nearest-player", "nearest-monster", "nearest-living", "nearest-other-faction",
                        "nearest-other-faction-monsters", "nearest-specific-faction", "nearest-specific-faction-monsters",
                        "parent-target" -> EnumSet.of(GoalType.TARGET);
                case "look", "look-at-player", "random-look" -> EnumSet.of(GoalType.LOOK);
                case "chase", "patrol", "follow-path", "follow-parent", "follow-owner",
                        "go-to-location", "go-to-spawn", "flee", "flee-nearby", "random-stroll" -> EnumSet.of(GoalType.MOVE);
                case "melee" -> EnumSet.of(GoalType.UNKNOWN_BEHAVIOR);
                default -> switch (rule.text("control")) {
                    case "none" -> EnumSet.noneOf(GoalType.class);
                    case "move-look" -> EnumSet.of(GoalType.MOVE, GoalType.LOOK);
                    default -> EnumSet.of(GoalType.valueOf(rule.text("control").toUpperCase(java.util.Locale.ROOT)));
                };
            };
            selects = types.contains(GoalType.TARGET) && !"target".equals(rule.getParams().get("control"));
            watching = "look-at-player".equals(rule.getType());
            avoiding = "flee-nearby".equals(rule.getType());
        }

        private @Nullable LivingEntity resolve(@Nullable UUID id) {
            if (id == null) return null;
            val found = mob.getWorld().getEntity(id);
            return found instanceof LivingEntity living && valid(living, watching) ? living : null;
        }

        private @Nullable UUID search() {
            if (watching || avoiding || rule.getType().startsWith("nearest-")) {
                if (rule.getFilters().isEmpty()) return nearest(id -> true);
                val current = NeigeMobsPlugin.getInstance().getDefinitions().getActive();
                if (current == null || current.getRevision() != revision) return null;
                return skills.aiTarget(current, rule, mob.getHealth(), mob.getMaxHealth(), this::nearest);
            }
            double radius = rule.number("radius");
            if ("hurt-by-target".equals(rule.getType())) {
                val target = resolve(owner.lastAttacker());
                return attackable(target) && distance(target) <= square(radius) ? target.getUniqueId() : null;
            }
            if ("owner-target".equals(rule.getType())) return relationTarget(owner.getOwnerId(), radius);
            if ("owner-hurt-by".equals(rule.getType())) return relationAttacker(owner.getOwnerId(), radius);
            if ("parent-hurt-by".equals(rule.getType())) return relationAttacker(owner.getParentId(), radius);
            if ("parent-target".equals(rule.getType())) return relationTarget(owner.getParentId(), radius);
            if ("highest-threat".equals(rule.getType())) {
                val candidate = skills.highest(id -> {
                    val target = resolve(id);
                    return target != null && distance(target) <= square(radius) && NmsAccess.canAttack(mob, target);
                });
                val current = mob.getTarget();
                if (candidate != null && attackable(current) && distance(current) <= square(radius)
                        && skills.threat(candidate) <= skills.threat(current.getUniqueId()) * rule.number("switch-ratio")) {
                    return current.getUniqueId();
                }
                return candidate;
            }
            return null;
        }

        private boolean eligible(@Nullable LivingEntity target) {
            if (watching) return target instanceof Player && valid(target, true) && target.getVehicle() != mob;
            return attackable(target) && factionMatches(target);
        }

        private @Nullable UUID nearest(@NonNull Predicate<UUID> filter) {
            double radius = avoiding ? rule.number(running ? "stop-distance" : "distance") : rule.number("radius");
            double best = square(radius);
            UUID nearest = null;
            boolean monsters = rule.getType().endsWith("-monsters") || "nearest-monster".equals(rule.getType());
            boolean see = !Boolean.FALSE.equals(rule.getParams().get("must-see"));
            boolean reach = Boolean.TRUE.equals(rule.getParams().get("must-reach"));
            val candidates = watching || "nearest-player".equals(rule.getType())
                    ? mob.getWorld().getNearbyPlayers(mob.getLocation(), radius)
                    : mob.getWorld().getNearbyLivingEntities(mob.getLocation(), radius);
            for (val target : candidates) {
                if (monsters && !(target instanceof Monster) || !eligible(target)) continue;
                val id = target.getUniqueId();
                double d = distance(target);
                if (d > best || d == best && nearest != null && id.compareTo(nearest) >= 0) continue;
                // 只有原先锁定的逃离对象可留在触发距离与停止距离之间。
                if (avoiding && d >= square(rule.number(running && id.equals(selected) ? "stop-distance" : "distance"))) continue;
                if (see && !mob.hasLineOfSight(target) || !filter.test(id)) continue;
                if (reach && (!valid(target, false) || !canReach(target))) continue;
                best = d;
                nearest = id;
            }
            return nearest;
        }

        private boolean canReach(@NonNull LivingEntity target) {
            // 沿用原版 TargetGoal 的终点 XZ 近似，垂直方向不在判据内。
            val path = mob.getPathfinder().findPath(target);
            val end = path == null ? null : path.getFinalPoint();
            if (end == null) return false;
            val at = target.getLocation();
            return square(end.getBlockX() - at.getBlockX()) + square(end.getBlockZ() - at.getBlockZ()) <= 2.25;
        }

        private @Nullable UUID relationTarget(@Nullable UUID id, double radius) {
            val source = resolve(id);
            if (!(source instanceof Mob controller)) return null;
            val target = controller.getTarget();
            return target != controller && attackable(target) && distance(target) <= square(radius) ? target.getUniqueId() : null;
        }

        private @Nullable UUID relationAttacker(@Nullable UUID id, double radius) {
            val source = resolve(id);
            if (!(source instanceof Mob controller)) return null;
            val instance = NmsAccess.find(controller);
            val target = instance == null ? null : resolve(instance.lastAttacker());
            return attackable(target) && distance(target) <= square(radius) ? target.getUniqueId() : null;
        }

        private boolean factionMatches(@NonNull LivingEntity target) {
            val type = rule.getType();
            if (!type.contains("faction")) return true;
            val instance = NmsAccess.find(target);
            if (instance == null || instance.faction() == null) return false;
            if (type.startsWith("nearest-specific")) return instance.faction().equals(rule.text("name"));
            val own = owner.faction();
            return own == null || !own.equals(instance.faction());
        }

        private boolean active() {
            return !failed && !closed && mob.isValid() && !mob.isDead();
        }

        private boolean canAct() {
            if ("follow-parent".equals(rule.getType())) {
                val parent = resolve(owner.getParentId());
                return parent != null && distance(parent) > square(rule.number("stop-distance"));
            }
            if ("follow-owner".equals(rule.getType())) {
                val target = resolve(owner.getOwnerId());
                return target != null && distance(target) > square(rule.number("stop-distance"));
            }
            return switch (rule.getType()) {
                case "extension" -> NeigeMobsPlugin.getInstance().getMobs().getGoals().contains(rule.text("id"));
                case "behavior", "patrol", "follow-path", "go-to-location", "go-to-spawn", "random-look", "do-nothing",
                        "random-stroll" -> true;
                case "flee" -> {
                    val target = mob.getTarget();
                    yield attackable(target) && distance(target) < square(rule.number(running ? "stop-distance" : "distance"));
                }
                default -> attackable(mob.getTarget());
            };
        }

        private boolean evaluate(boolean continuing) {
            if (!active() || finished) return false;
            try {
                int now = mob.getTicksLived();
                if (now < nextCheck) {
                    if (!continuing) return false;
                    if (!selects && !watching && !avoiding) return canAct();
                    val candidate = resolve(selected);
                    if (!eligible(candidate)) return false;
                    if (watching) return distance(candidate) <= square(rule.number("radius"));
                    return !avoiding || distance(candidate) < square(rule.number("stop-distance"));
                }
                nextCheck = now + interval;
                if (!rule.getConditions().isEmpty()) {
                    // 延迟加载的附属也可能提供该目标的条件，暂停期间不能执行它们。
                    if ("extension".equals(rule.getType()) && !canAct()) return false;
                    if (!invoke(rule.getConditions(), List.of())) return false;
                }
                if (!selects && !watching && !avoiding) return canAct();
                selected = search();
                return selected != null;
            } catch (RuntimeException error) {
                fail(error);
                return false;
            }
        }

        @Override public boolean shouldActivate() { return evaluate(false); }
        @Override public boolean shouldStayActive() { return evaluate(true); }

        private boolean invoke(@NonNull List<Rule> conditions, @NonNull List<Rule> actions) {
            val plugin = NeigeMobsPlugin.getInstance();
            val current = plugin == null ? null : plugin.getDefinitions().getActive();
            return current != null && current.getRevision() == revision
                    && skills.ai(current, conditions, actions, mob.getHealth(), mob.getMaxHealth());
        }

        @SuppressWarnings("unchecked")
        private void hook(@NonNull String name) {
            if (!active() || !(rule.getParams().get(name) instanceof List<?> actions)) return;
            try {
                invoke(List.of(), (List<Rule>) actions);
            } catch (RuntimeException error) {
                fail(error);
            }
        }

        @Override
        public void start() {
            running = true;
            hook("on-start");
        }

        @Override
        public void stop() {
            if (!running) return;
            running = false;
            try {
                if (mob.isValid() && !mob.isDead()) {
                    if (types.contains(GoalType.MOVE)) owner.stopNavigation();
                    else if ("go-to-location".equals(rule.getType())) owner.stopNavigation(rule);
                    val target = mob.getTarget();
                    if (assigned != null && target != null && Bukkit.isOwnedByCurrentRegion(target)
                            && assigned.equals(target.getUniqueId())) mob.setTarget(null);
                    hook("on-stop");
                }
            } catch (RuntimeException error) {
                fail(error);
            }
            assigned = selected = null;
            wanderTarget = null;
        }

        @SuppressWarnings("unchecked")
        private void patrol() {
            val points = (List<List<Double>>) rule.getParams().get("points");
            val next = points.get(waypoint);
            val at = new Location(mob.getWorld(), next.get(0), next.get(1), next.get(2));
            if (at.distanceSquared(mob.getLocation()) <= square(rule.number("tolerance"))) {
                owner.stopNavigation();
                if (++waypoint == points.size()) {
                    waypoint = 0;
                    finished = Boolean.FALSE.equals(rule.getParams().get("loop"));
                }
            } else owner.navigate(rule.text("navigator"), at, rule.number("speed"));
        }

        private void moveTo(@NonNull Location at, double tolerance) {
            moveTo(at, tolerance, rule.number("speed"));
        }

        private void moveTo(@NonNull Location at, double tolerance, double speed) {
            val independent = types.isEmpty() ? rule : null;
            if (at.distanceSquared(mob.getLocation()) <= square(tolerance)) owner.stopNavigation(independent);
            else owner.navigate(rule.text("navigator"), at, speed, independent);
        }

        private void moveTo(@NonNull Location at) {
            moveTo(at, rule.number("tolerance"));
        }

        private void follow(@Nullable UUID id) {
            val target = resolve(id);
            if (target == null) {
                owner.stopNavigation();
                return;
            }
            moveTo(target.getLocation(), rule.number("stop-distance"));
        }

        private void flee() {
            val target = avoiding ? resolve(selected) : mob.getTarget();
            if (!attackable(target)) {
                owner.stopNavigation();
                return;
            }
            double distance = Math.sqrt(distance(target));
            double safe = rule.number("stop-distance");
            double speed = rule.number(avoiding && distance >= 7 ? "safe-speed" : "speed");
            if (distance >= safe || avoiding && speed == 0) {
                owner.stopNavigation();
                return;
            }
            val away = mob.getLocation().toVector().subtract(target.getLocation().toVector());
            if (away.lengthSquared() < 1.0E-6) {
                away.setX(ThreadLocalRandom.current().nextDouble(-1, 1));
                away.setZ(ThreadLocalRandom.current().nextDouble(-1, 1));
            }
            away.setY(0);
            if (away.lengthSquared() < 1.0E-6) {
                away.setX(1);
                away.setZ(0);
            }
            away.normalize().multiply(Math.max(1, safe));
            moveTo(mob.getLocation().clone().add(away), rule.number("tolerance"), speed);
        }

        private void randomStroll() {
            if (wanderTarget == null || mob.getLocation().distanceSquared(wanderTarget) <= square(rule.number("tolerance"))) {
                double radius = rule.number("radius");
                val random = ThreadLocalRandom.current();
                double angle = random.nextDouble(2 * Math.PI);
                double length = Math.sqrt(random.nextDouble()) * radius;
                wanderTarget = mob.getLocation().add(Math.cos(angle) * length, 0, Math.sin(angle) * length);
            }
            if (!owner.navigate(rule.text("navigator"), wanderTarget, rule.number("speed"))) wanderTarget = null;
        }

        private void randomLook() {
            val random = java.util.concurrent.ThreadLocalRandom.current();
            mob.setRotation(random.nextFloat() * 360F - 180F, random.nextFloat() * 180F - 90F);
        }

        @Override
        public void tick() {
            if (!active() || finished || mob.getTicksLived() < nextAction) return;
            nextAction = mob.getTicksLived() + interval;
            try {
                if (selects) {
                    val candidate = resolve(selected);
                    if (attackable(candidate) && mob.getTarget() != candidate && factionMatches(candidate)) {
                        mob.setTarget(candidate);
                        assigned = mob.getTarget() == candidate ? selected : null;
                    }
                } else if ("patrol".equals(rule.getType()) || "follow-path".equals(rule.getType())) {
                    patrol();
                } else if ("follow-parent".equals(rule.getType())) {
                    follow(owner.getParentId());
                } else if ("follow-owner".equals(rule.getType())) {
                    follow(owner.getOwnerId());
                } else if ("go-to-location".equals(rule.getType())) {
                    moveTo(new Location(mob.getWorld(), rule.number("x"), rule.number("y"), rule.number("z")));
                } else if ("go-to-spawn".equals(rule.getType())) {
                    moveTo(spawn);
                } else if (avoiding || "flee".equals(rule.getType())) {
                    flee();
                } else if (watching) {
                    val player = resolve(selected);
                    if (player instanceof Player && distance(player) <= square(rule.number("radius"))
                            && player.getVehicle() != mob && mob.hasLineOfSight(player)) mob.lookAt(player);
                } else if ("random-stroll".equals(rule.getType())) {
                    randomStroll();
                } else if ("extension".equals(rule.getType())) {
                    val plugin = NeigeMobsPlugin.getInstance();
                    if (plugin == null) throw new IllegalStateException("PLUGIN_UNAVAILABLE");
                    plugin.getMobs().getGoals().execute(owner, rule);
                } else if ("behavior".equals(rule.getType())) {
                    if (!rule.getActions().isEmpty()) invoke(List.of(), rule.getActions());
                } else if ("random-look".equals(rule.getType())) {
                    randomLook();
                } else {
                    val target = mob.getTarget();
                    if (!attackable(target)) return;
                    switch (rule.getType()) {
                        case "look" -> mob.lookAt(target);
                        case "chase" -> {
                            if (distance(target) <= square(rule.number("stop-distance"))) owner.stopNavigation();
                            else owner.navigate(rule.text("navigator"), target.getLocation(), rule.number("speed"));
                        }
                        case "melee" -> {
                            if (distance(target) <= square(rule.number("reach")) && mob.hasLineOfSight(target)) {
                                double amount = owner.damageAmount(rule);
                                if (amount > 0) target.damage(amount, mob);
                            }
                        }
                    }
                }
            } catch (RuntimeException error) {
                fail(error);
            }
        }

        private void fail(@NonNull RuntimeException error) {
            if (failed) return;
            failed = true;
            Bukkit.getLogger().log(Level.WARNING, "[NeigeMobs] 禁用当前实体的 AI 目标 " + mob.getUniqueId()
                    + " " + rule.getSource(), error);
        }
    }
}
