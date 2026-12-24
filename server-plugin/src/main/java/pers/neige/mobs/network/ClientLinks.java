package pers.neige.mobs.network;

import com.germmc.mysqlsafermodified.utils.FoliaScheduler;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import io.papermc.paper.event.player.PlayerUntrackEntityEvent;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.entity.Mob;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.combat.CombatPoint;
import pers.neige.mobs.common.network.HelloPacket;
import pers.neige.mobs.common.network.ViewPacket;
import pers.neige.mobs.definition.DefinitionSet;
import pers.neige.mobs.definition.DefinitionSet.Rule;
import pers.neige.mobs.entity.MobInstance;

@RequiredArgsConstructor
public final class ClientLinks implements Listener, PluginMessageListener, AutoCloseable {
    private final @NonNull NeigeMobsPlugin plugin;
    private final @NonNull ConcurrentMap<UUID, Session> sessions = new ConcurrentHashMap<>();

    public void start() {
        val server = plugin.getServer();
        server.getMessenger().registerOutgoingPluginChannel(plugin, HelloPacket.CHANNEL);
        server.getMessenger().registerIncomingPluginChannel(plugin, HelloPacket.CHANNEL, this);
        server.getPluginManager().registerEvents(this, plugin);
        server.getOnlinePlayers().forEach(this::connect);
    }

    @EventHandler
    public void onJoin(@NonNull PlayerJoinEvent event) {
        connect(event.getPlayer());
    }

    private void connect(@NonNull Player player) {
        val id = player.getUniqueId();
        val session = new Session(new WeakReference<>(player));
        sessions.put(id, session);
        // Forge 的通道可能在加入后才注册，届时由 onRegister 重新发送。
        FoliaScheduler.runEntity(plugin, player, () -> {
            if (sessions.get(id) == session) session.send(plugin, player);
        }, () -> sessions.remove(id, session));
        player.getScheduler().runAtFixedRate(plugin, task -> {
            if (sessions.get(id) != session) task.cancel();
            else if (!session.views.isEmpty()) session.refresh(player);
        }, null, 10, 20);
    }

    @EventHandler
    public void onRegister(@NonNull PlayerRegisterChannelEvent event) {
        if (!HelloPacket.CHANNEL.equals(event.getChannel())) return;
        val player = event.getPlayer();
        val session = sessions.get(player.getUniqueId());
        if (session != null && session.owns(player)) session.send(plugin, player);
    }

    @Override
    public void onPluginMessageReceived(@NonNull String channel, @NonNull Player player, byte @NonNull [] data) {
        if (!HelloPacket.CHANNEL.equals(channel)) return;
        val session = sessions.get(player.getUniqueId());
        if (session == null || !session.owns(player)) return;
        val reply = HelloPacket.decode(data);
        if (reply != null && reply.isResponse() && session.id.equals(reply.getConnectionId())) {
            session.ready = true;
            return;
        }
        if (!session.ready) return;
        val packet = ViewPacket.decode(data);
        if (packet == null || !session.id.equals(packet.getConnection())) return;
        if (packet.getOp() == ViewPacket.READY && session.id.equals(packet.getEntity()) && !session.enhanced) {
            session.enhanced = true;
            session.views.forEach((id, view) -> session.sync(player, view, null, null));
        } else if (packet.getOp() == ViewPacket.REPORT && packet.getEntity().equals(session.query)) {
            session.query = null;
            session.report = packet;
        }
    }

    public boolean isViewReady(@NonNull Player player) {
        val session = sessions.get(player.getUniqueId());
        return session != null && session.owns(player) && session.enhanced;
    }

    /** 单连接仅保留最后一次诊断。回报来自客户端，不能参与战斗判定。 */
    public void query(@NonNull Player player, @NonNull UUID id) {
        val session = sessions.get(player.getUniqueId());
        if (session == null || !session.owns(player) || !session.enhanced) throw new IllegalStateException("VIEW_UNAVAILABLE");
        session.report = null;
        session.query = id;
        session.write(player, ViewPacket.control(ViewPacket.QUERY, session.id, id));
    }

    public @Nullable ViewPacket report(@NonNull Player player) {
        val session = sessions.get(player.getUniqueId());
        return session != null && session.owns(player) ? session.report : null;
    }

    public @Nullable String model(@NonNull Player player, @NonNull UUID id) {
        val session = sessions.get(player.getUniqueId());
        val view = session != null && session.owns(player) ? session.views.get(id) : null;
        return view == null ? null : view.model;
    }

    /** 仅影响本次连接的外观，逻辑状态和预警独立发送。 */
    public void models(@NonNull Player player, boolean enabled) {
        if (!Bukkit.isOwnedByCurrentRegion(player)) throw new IllegalStateException("FOREIGN_REGION");
        val session = sessions.get(player.getUniqueId());
        if (session == null || !session.owns(player) || session.models == enabled) return;
        session.models = enabled;
        for (val view : session.views.values()) session.sync(player, view, null, null);
    }

    public long modelChanges(@NonNull Player player) {
        val session = sessions.get(player.getUniqueId());
        return session == null || !session.owns(player) ? 0 : session.changes;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void track(@NonNull PlayerTrackEntityEvent event) {
        if (!(event.getEntity() instanceof Mob entity)) return;
        val player = event.getPlayer();
        val session = sessions.get(player.getUniqueId());
        if (session == null || !session.owns(player)) return;
        val id = entity.getUniqueId();
        val view = new View(id);
        session.views.put(id, view);
        Runnable prepare = () -> {
            val mob = plugin.getMobs().find(entity);
            if (mob == null) session.views.remove(id, view);
            else session.change(player, view, mob, null, null);
        };
        if (Bukkit.isOwnedByCurrentRegion(entity)) prepare.run();
        else entity.getScheduler().run(plugin, task -> prepare.run(), () -> session.views.remove(id, view));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void untrack(@NonNull PlayerUntrackEntityEvent event) {
        if (!(event.getEntity() instanceof Mob entity)) return;
        val player = event.getPlayer();
        val session = sessions.get(player.getUniqueId());
        if (session == null || !session.owns(player)) return;
        val id = entity.getUniqueId();
        val view = session.views.remove(id);
        if (view == null) return;
        session.onOwner(player, () -> {
            if (session.views.containsKey(id)) return;
            if (view.sent != null) session.write(player, ViewPacket.control(ViewPacket.CLEAR, session.id, id));
            if (view.model != null) session.model(player, view, null, null);
        });
    }

    public void changed(@NonNull MobInstance mob, @Nullable String warning, @Nullable String clip) {
        for (val player : mob.getMob().getTrackedPlayers()) {
            val session = sessions.get(player.getUniqueId());
            if (session == null || !session.owns(player)) continue;
            val view = session.views.get(mob.getSnapshot().getUuid());
            if (view != null) session.change(player, view, mob, warning, clip);
        }
    }

    /** 原版粒子与声音独立于增强端握手。跨区投递时复核本次会话和追踪关系。 */
    public void effect(@NonNull Player player, @Nullable UUID tracked, @NonNull DefinitionSet generation, @NonNull Rule rule) {
        val session = sessions.get(player.getUniqueId());
        if (session == null || !session.owns(player)) return;
        val view = tracked == null ? null : session.views.get(tracked);
        if (tracked != null && view == null) return;
        session.onOwner(player, () -> {
            if (plugin.getDefinitions().getActive() != generation || !player.isOnline() || !player.isValid()
                    || tracked != null && session.views.get(tracked) != view) return;
            val at = (CombatPoint) rule.getParams().get("point");
            val world = player.getWorld();
            if (!world.getUID().equals(at.getWorld())) return;
            val effect = rule.getParams().get("effect");
            if (effect instanceof org.bukkit.Particle particle) {
                double spread = rule.number("horizontal");
                player.spawnParticle(particle, at.getX(), at.getY(), at.getZ(), (int) rule.number("count"),
                        spread, rule.number("vertical"), spread, rule.number("speed"));
            } else if (effect instanceof org.bukkit.Sound sound) {
                val location = new org.bukkit.Location(world, at.getX(), at.getY(), at.getZ());
                player.playSound(location, sound, org.bukkit.SoundCategory.MASTER,
                        (float) rule.number("volume"), (float) rule.number("pitch"));
            }
        });
    }

    public boolean isReady(@NonNull Player player) {
        val session = sessions.get(player.getUniqueId());
        return session != null && session.owns(player) && session.isReady();
    }

    public long readyCount() {
        return sessions.values().stream().filter(Session::isReady).count();
    }

    @EventHandler
    public void onQuit(@NonNull PlayerQuitEvent event) {
        val player = event.getPlayer();
        val id = player.getUniqueId();
        val session = sessions.get(id);
        if (session != null && session.owns(player)) sessions.remove(id, session);
    }

    @Override
    public void close() {
        HandlerList.unregisterAll(this);
        val messenger = plugin.getServer().getMessenger();
        messenger.unregisterIncomingPluginChannel(plugin, HelloPacket.CHANNEL, this);
        messenger.unregisterOutgoingPluginChannel(plugin, HelloPacket.CHANNEL);
        sessions.clear();
    }

    @RequiredArgsConstructor
    private static final class View {
        private final @NonNull UUID id;
        private @Nullable ViewPacket desired;
        private @Nullable ViewPacket sent;
        private @Nullable String model;
    }

    @RequiredArgsConstructor
    private final class Session {
        private final @NonNull WeakReference<Player> owner;
        private final @NonNull UUID id = UUID.randomUUID();
        private final @NonNull ConcurrentMap<UUID, View> views = new ConcurrentHashMap<>();
        private @Nullable Object link;
        private @Nullable String revision;
        private @Nullable UUID query;
        private @Nullable ViewPacket report;
        private volatile boolean enhanced;
        private boolean models = true;
        private volatile long changes;
        @Getter
        private volatile boolean ready;

        private void onOwner(@NonNull Player player, @NonNull Runnable action) {
            if (Bukkit.isOwnedByCurrentRegion(player)) action.run();
            else player.getScheduler().run(plugin, task -> {
                if (sessions.get(player.getUniqueId()) == this) action.run();
            }, null);
        }

        private void change(@NonNull Player player, @NonNull View view, @NonNull MobInstance mob,
                            @Nullable String warning, @Nullable String clip) {
            val snapshot = mob.getSnapshot();
            val phase = snapshot.getPhase();
            val type = snapshot.getType();
            onOwner(player, () -> {
                if (views.get(view.id) != view) return;
                val last = view.desired == null ? "" : view.desired.getWarning();
                view.desired = new ViewPacket(ViewPacket.SET, id, view.id, phase, type, warning == null ? last : warning);
                sync(player, view, warning, clip);
            });
        }

        private void write(@NonNull Player player, @NonNull ViewPacket packet) {
            player.sendPluginMessage(plugin, HelloPacket.CHANNEL, packet.encode());
        }

        private void refresh(@NonNull Player player) {
            val active = plugin.getDefinitions().getActive();
            if (active == null) return;
            val current = plugin.getServer().getPluginManager().isPluginEnabled("NeigeEngine") ? EngineViews.link(player) : null;
            boolean changed = current != link;
            if (!changed && active.getRevision().equals(revision)) return;
            link = current;
            revision = active.getRevision();
            for (val view : views.values()) {
                if (changed) view.model = null;
                sync(player, view, null, null);
            }
        }

        private void sync(@NonNull Player player, @NonNull View view, @Nullable String warning, @Nullable String clip) {
            val state = view.desired;
            if (state == null) return;
            if (warning != null) player.sendActionBar(Component.text(warning));
            if (enhanced && (!state.equals(view.sent) || warning != null)) {
                write(player, state);
                view.sent = state;
            }
            if (link == null) return;
            if (!models) {
                if (view.model != null) model(player, view, null, null);
                return;
            }
            val active = plugin.getDefinitions().getActive();
            val rule = active == null ? null : active.getMobs().get(state.getType());
            String desired = rule == null ? null : (String) rule.getParams().get("model");
            if (rule != null && rule.getParams().get("phase-models") instanceof Map<?, ?> models
                    && models.get(state.getPhase()) instanceof String override) desired = override;
            if (!java.util.Objects.equals(view.model, desired) || clip != null) model(player, view, desired, clip);
        }

        private void model(@NonNull Player player, @NonNull View view, @Nullable String desired, @Nullable String clip) {
            if (plugin.getServer().getPluginManager().isPluginEnabled("NeigeEngine")) {
                val previous = view.model;
                view.model = EngineViews.update(player, view.id, previous, desired, clip);
                if (!java.util.Objects.equals(previous, view.model)) changes++;
            }
        }

        private boolean owns(@NonNull Player player) {
            return owner.get() == player;
        }

        private void send(@NonNull NeigeMobsPlugin plugin, @NonNull Player player) {
            if (!ready && player.isOnline()) {
                player.sendPluginMessage(plugin, HelloPacket.CHANNEL, new HelloPacket(id, false).encode());
            }
        }
    }
}
