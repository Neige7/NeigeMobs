package pers.neige.mobs;

import com.germmc.mysqlsafermodified.MySQLSaferModified;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import lombok.Getter;
import lombok.NonNull;
import lombok.val;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.common.network.HelloPacket;
import pers.neige.mobs.combat.HalfHealth;
import pers.neige.mobs.definition.DefinitionStore;
import pers.neige.mobs.definition.NodeCatalog;
import pers.neige.mobs.entity.MobService;
import pers.neige.mobs.migration.UpgradeCheck;
import pers.neige.mobs.network.ClientLinks;
import pers.neige.mobs.variable.VariableService;
import pers.neige.mobs.api.NeigeMobsApi;
import pers.neige.mobs.event.NeigeMobsReloadEvent;
import pers.neige.mobs.event.NeigeMobsReloadedEvent;
import pers.neige.neigeitems.NeigeItems;
import pers.neige.neigeitems.manager.BaseActionManager;
import pers.neige.neigeitems.manager.ItemManager;

public final class NeigeMobsPlugin extends JavaPlugin implements Listener {
    @Getter
    private static @Nullable NeigeMobsPlugin instance;
    @Getter private final @NonNull UUID sessionId = UUID.randomUUID();
    @Getter private final @NonNull ClientLinks links = new ClientLinks(this);
    @Getter private final @NonNull MobService mobs = new MobService(this);
    @Getter private final @NonNull NeigeMobsApi api = new NeigeMobsApi(this);
    @Getter private @Nullable BaseActionManager evaluatorManager;
    private @Nullable VariableService variables;
    private @Nullable Runnable upgradeNotice;
    private @Nullable AutoCloseable metrics;

    public @NonNull VariableService getVariables() {
        if (variables == null) throw new IllegalStateException("NOT_LOADED");
        return variables;
    }
    @Getter(lazy = true)
    private final @NonNull DefinitionStore definitions = new DefinitionStore(getDataFolder().toPath(),
            Map.of("item", id -> ItemManager.INSTANCE.hasItem(id), "navigator", id -> mobs.getNavigation().contains(id),
                    "goal", id -> mobs.getGoals().contains(id),
                    "material", id -> {
                        val material = org.bukkit.Material.getMaterial(id.toUpperCase(java.util.Locale.ROOT).replace('-', '_'));
                        return material == org.bukkit.Material.AIR || material != null && material.isItem();
                    },
                    "enchantment", id -> org.bukkit.Registry.ENCHANTMENT.get(org.bukkit.NamespacedKey.fromString(id)) != null,
                    "potion-effect", id -> {
                        val key = org.bukkit.NamespacedKey.fromString(id);
                        return key != null && org.bukkit.potion.PotionEffectType.getByKey(key) != null;
                    }));

    @Override
    public void onLoad() {
        instance = this;
    }

    @Override
    public void onEnable() {
        val items = NeigeItems.getInstance();
        if (items == null || !items.isEnabled()) {
            getLogger().severe("NeigeItems 尚未启用，NeigeMobs 无法启动。");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        val storage = MySQLSaferModified.INSTANCE;
        if (storage == null || !storage.isDatabaseReady()) {
            getLogger().severe("MySQLSaferModified 数据库尚未就绪，NeigeMobs 无法启动。");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        evaluatorManager = new BaseActionManager(this) {};
        evaluatorManager.loadJSLib(items, "JavaScriptLib/lib.js");
        val folder = getDataFolder().toPath();
        val existing = Files.exists(folder.resolve("variables.sqlite")) || Files.exists(folder.resolve("version.txt"));
        val notice = UpgradeCheck.prepare(folder, getPluginMeta().getVersion(), getLogger());
        val fresh = UpgradeCheck.isFresh(folder);
        if (Files.notExists(folder.resolve("mobs")) && Files.notExists(folder.resolve("skills"))) {
            saveResource("mobs/guardian.yml", false);
            saveResource("skills/half-health.yml", false);
            if (Files.notExists(folder.resolve("variables"))) {
                saveResource("variables/guardian.yml", false);
                saveResource("variables/scopes.yml", false);
                saveResource("variables/players.yml", false);
            }
        }
        if (fresh) {
            saveResource("skills/last-stand.yml", false);
            saveResource("drop-tables/sentry.yml", false);
            saveResource("mobs/sentry.yml", false);
            saveResource("spawners/sentry.yml", false);
        }
        if (Files.notExists(folder.resolve("drafts"))) saveResource("drafts/damage.yml", false);
        for (val name : List.of("variables", "spawners", "drop-tables")) {
            try {
                Files.createDirectories(folder.resolve(name));
            } catch (IOException e) {
                throw new IllegalStateException("创建定义目录失败 " + name, e);
            }
        }
        val report = getDefinitions().reload();
        if (!report.get("status").getAsString().equals("passed")) getLogger().warning(report.toString());
        try {
            variables = new VariableService(this);
        } catch (Exception e) {
            throw new IllegalStateException("变量存储初始化失败", e);
        }
        links.start();
        mobs.start(existing);
        if (report.get("status").getAsString().equals("passed")) {
            upgradeNotice = notice;
            getServer().getPluginManager().registerEvents(this, this);
        } else getLogger().warning("[版本检查] 定义未通过校验，保留版本记录，修复后重启检查。");
        metrics = MobMetrics.start(this);
        getLogger().info("NeigeMobs 已启用，客户端协议 " + HelloPacket.VERSION
                + "，NeigeEngine " + (engineEnabled() ? "可用" : "未启用"));
    }

    @EventHandler
    public void onServerLoad(@NonNull ServerLoadEvent event) {
        val notice = upgradeNotice;
        if (notice == null) return;
        upgradeNotice = null;
        mobs.ledgerStarted().thenRunAsync(() -> {
            if (isEnabled()) getServer().getGlobalRegionScheduler().runDelayed(this, task -> notice.run(), 2L);
        });
    }

    @Override
    public void onDisable() {
        upgradeNotice = null;
        if (metrics != null) {
            try {
                metrics.close();
            } catch (Exception error) {
                getLogger().log(Level.WARNING, "关闭 NeigeMobs bStats 统计失败", error);
            }
            metrics = null;
        }
        getDefinitions().close();
        mobs.close();
        links.close();
        if (variables != null) variables.close();
        variables = null;
        evaluatorManager = null;
        instance = null;
    }

    private boolean engineEnabled() {
        return getServer().getPluginManager().isPluginEnabled("NeigeEngine");
    }

    public boolean hasClient(@NonNull Player player) {
        return links.isReady(player);
    }

    public @NonNull CompletableFuture<JsonObject> reloadDefinitions() {
        if (NeigeMobsReloadEvent.hasListeners() && !new NeigeMobsReloadEvent().call()) {
            val rejected = DefinitionStore.failure("CANCELLED", "附属取消了重载");
            rejected.addProperty("applied", false);
            val current = getDefinitions().getActive();
            if (current != null) rejected.addProperty("active-revision", current.getRevision());
            return CompletableFuture.completedFuture(rejected);
        }
        val result = getDefinitions().reloadAsync(
                work -> getServer().getAsyncScheduler().runNow(this, ignored -> work.run()),
                work -> getServer().getGlobalRegionScheduler().execute(this, work));
        result.thenAccept(report -> {
            if (isEnabled() && report.get("applied").getAsBoolean() && NeigeMobsReloadedEvent.hasListeners()) {
                val revision = report.get("active-revision").getAsString();
                getServer().getGlobalRegionScheduler().execute(this, () -> new NeigeMobsReloadedEvent(revision).call());
            }
        });
        return result;
    }

    private void reply(@NonNull CommandSender sender, @NonNull JsonObject report) {
        report.addProperty("platform", getServer().getMinecraftVersion());
        report.addProperty("plugin", getPluginMeta().getVersion());
        report.addProperty("neige-items", NeigeItems.getInstance().getPluginMeta().getVersion());
        val active = getDefinitions().getActive();
        if (active != null && !report.has("active-revision")) report.addProperty("active-revision", active.getRevision());
        sender.sendMessage(report.toString());
    }

    private void replyLater(@NonNull CommandSender sender, @NonNull JsonObject report) {
        if (!isEnabled()) return;
        if (sender instanceof Player player) {
            player.getScheduler().run(this, task -> reply(player, report), null);
        } else getServer().getGlobalRegionScheduler().execute(this, () -> reply(sender, report));
    }

    private boolean kill(@NonNull CommandSender sender, @NonNull String[] args) {
        if (!sender.hasPermission("neigemobs.kill")) {
            sender.sendMessage("{\"error\":\"PERMISSION_REQUIRED\"}");
            return true;
        }
        val all = args[0].equalsIgnoreCase("killall");
        if (args.length != (all ? 1 : 2)) return false;
        CompletableFuture<Integer> result;
        try {
            if (all) result = mobs.killAll();
            else if (args[1].contains(":")) result = mobs.killType(args[1]);
            else {
                val id = UUID.fromString(args[1]);
                if (!id.toString().equalsIgnoreCase(args[1])) throw new IllegalArgumentException();
                result = mobs.kill(id);
            }
        } catch (IllegalArgumentException error) {
            reply(sender, DefinitionStore.failure("INVALID_TARGET", "请提供完整 UUID 或命名空间怪物 ID"));
            return true;
        }
        result.whenComplete((count, failure) -> {
            if (failure != null) {
                getLogger().log(Level.SEVERE, "清除怪物失败", failure);
                replyLater(sender, DefinitionStore.failure("KILL_FAILED", "请检查服务端日志"));
                return;
            }
            val report = new JsonObject();
            report.addProperty("status", "passed");
            report.addProperty("target", all ? "all" : args[1]);
            report.addProperty("matched-active", count);
            replyLater(sender, report);
        });
        return true;
    }

    @Override
    public boolean onCommand(@NonNull CommandSender sender, @NonNull Command command,
                             @NonNull String label, @NonNull String[] args) {
        if (args.length > 0 && (args[0].equalsIgnoreCase("kill") || args[0].equalsIgnoreCase("killall"))) {
            return kill(sender, args);
        }
        if (args.length > 0 && List.of("describe", "check", "preview", "reload", "spawner").contains(args[0])) {
            if (!sender.hasPermission("neigemobs.admin")) {
                sender.sendMessage("{\"error\":\"PERMISSION_REQUIRED\"}");
                return true;
            }
            JsonObject report;
            try {
                if (args[0].equals("spawner") && args.length == 2) {
                    report = mobs.getSpawners().inspect(args[1]);
                } else if (args[0].equals("describe") && args.length <= 3) {
                    report = NodeCatalog.describe(args.length > 1 ? args[1] : null, args.length > 2 ? args[2] : null);
                } else if (args[0].equals("check") && args.length == 1) {
                    report = getDefinitions().compile().getReport();
                } else if (args[0].equals("check") && (args.length == 3 || args.length == 4)) {
                    report = getDefinitions().checkDraft(args[1], args[2], args.length == 4 ? args[3] : "hurt");
                } else if (args[0].equals("preview") && args.length == 3) {
                    report = getDefinitions().preview(args[1], args[2]);
                } else if (args[0].equals("reload") && args.length == 1) {
                    reloadDefinitions().thenAccept(result -> replyLater(sender, result));
                    return true;
                } else return false;
            } catch (IOException | RuntimeException e) {
                report = DefinitionStore.failure("CHECK_FAILED", e.toString());
            }
            reply(sender, report);
            return true;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("spawn")) {
            if (!(sender instanceof Player player) || !player.hasPermission("neigemobs.spawn")) {
                sender.sendMessage("{\"error\":\"PLAYER_OR_PERMISSION_REQUIRED\"}");
                return true;
            }
            val active = getDefinitions().getActive();
            if (active == null || !active.getMobs().containsKey(args[1])) {
                sender.sendMessage(DefinitionStore.failure("UNKNOWN_MOB", args[1]).toString());
                return true;
            }
            val mob = mobs.spawn(args[1], player.getLocation());
            if (mob == null) sender.sendMessage("{\"error\":\"SPAWN_REJECTED\"}");
            else sender.sendMessage("{\"uuid\":\"" + mob.getSnapshot().getUuid() + "\"}");
            return true;
        }
        if (args.length != 1 || !args[0].equalsIgnoreCase("status")) return false;
        if (!sender.hasPermission("neigemobs.status")) {
            sender.sendMessage("{\"error\":\"PERMISSION_REQUIRED\"}");
            return true;
        }
        val status = new JsonObject();
        status.addProperty("version", getPluginMeta().getVersion());
        status.addProperty("minecraft", getServer().getMinecraftVersion());
        status.addProperty("neige-items", getServer().getPluginManager().isPluginEnabled("NeigeItems"));
        status.addProperty("database-ready", MySQLSaferModified.INSTANCE.isDatabaseReady());
        status.add("ledger", mobs.ledgerStatus());
        status.addProperty("neige-engine", engineEnabled());
        status.addProperty("protocol", HelloPacket.VERSION);
        val active = getDefinitions().getActive();
        if (active != null) status.addProperty("active-revision", active.getRevision());
        status.addProperty("clients", links.readyCount());
        if (sender instanceof Player player) {
            status.addProperty("client-ready", hasClient(player));
            status.addProperty("views-ready", links.isViewReady(player));
        }
        sender.sendMessage(status.toString());
        return true;
    }

    @Override
    public @NonNull List<String> onTabComplete(@NonNull CommandSender sender, @NonNull Command command,
                                             @NonNull String alias, @NonNull String[] args) {
        if (args.length == 0) return List.of();
        List<String> options = List.of();
        if (args.length == 1) {
            val commands = new java.util.ArrayList<String>();
            if (sender.hasPermission("neigemobs.status")) commands.add("status");
            if (sender.hasPermission("neigemobs.spawn")) commands.add("spawn");
            if (sender.hasPermission("neigemobs.kill")) commands.addAll(List.of("kill", "killall"));
            if (sender.hasPermission("neigemobs.admin")) commands.addAll(List.of("describe", "check", "preview", "reload", "spawner"));
            options = commands;
        } else if (args.length == 2 && (args[0].equals("spawn") && sender.hasPermission("neigemobs.spawn")
                || args[0].equalsIgnoreCase("kill") && sender.hasPermission("neigemobs.kill"))) {
            val active = getDefinitions().getActive();
            if (active != null) options = active.getMobs().keySet().stream().sorted().toList();
        } else if (sender.hasPermission("neigemobs.admin")) {
            val active = getDefinitions().getActive();
            if (args[0].equals("spawner") && args.length == 2 && active != null) {
                options = active.getSpawners().keySet().stream().sorted().toList();
            } else if (args[0].equals("preview")) {
                if (args.length == 2 && active != null) options = active.getMobs().keySet().stream().sorted().toList();
                if (args.length == 3) options = List.of(HalfHealth.ID);
            }
            if (args.length == 2 && List.of("describe", "check").contains(args[0])) options = NodeCatalog.names(null);
            if (args.length == 3 && args[0].equals("describe")) options = NodeCatalog.names(args[1]);
        }
        return options.stream().filter(value -> value.startsWith(args[args.length - 1])).toList();
    }
}
