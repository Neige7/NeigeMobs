package pers.neige.mobs.variable;

import com.germmc.mysqlsafermodified.manager.SupplierManager;
import com.germmc.mysqlsafermodified.manager.UserManager;
import com.germmc.mysqlsafermodified.supplier.Supplier;
import java.lang.ref.WeakReference;
import java.sql.SQLException;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import lombok.NonNull;
import lombok.val;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.variable.VariableSet.State;

/** 不强引用玩家或其世界。一次登录只发布一份句柄，退出失败时保留冻结批次供前置重试。 */
final class PlayerVariables implements Supplier, AutoCloseable {
    private final @NonNull NeigeMobsPlugin plugin;
    private final @NonNull PlayerStorage storage;
    private final @NonNull Map<UUID, Login> logins = new ConcurrentHashMap<>();
    private volatile boolean closed;

    PlayerVariables(@NonNull NeigeMobsPlugin plugin) throws SQLException {
        this.plugin = plugin;
        storage = new PlayerStorage(plugin, plugin.getSessionId());
        SupplierManager.registerSupplier(this);
    }

    public @NonNull String getName() {
        return NeigeMobsPlugin.class.getName();
    }

    public void loadData(@NonNull Player player) {
        val id = player.getUniqueId();
        val user = UserManager.INSTANCE.get(id);
        if (closed || user == null) throw new IllegalStateException("NOT_LOADED");
        val login = new Login(player, user);
        logins.compute(id, (key, old) -> {
            if (old != null) {
                if (old.owner.get() == user) throw new IllegalStateException("BUSY");
                old.retire();
            }
            return login;
        });
        try {
            val loaded = storage.load(id);
            val values = new VariableSet("player", "", plugin.getDefinitions()::getActive, loaded.getData().values, id, null);
            val session = new Session(values, loaded.getData(), delta -> storage.save(id, loaded.getBackend(), delta));
            login.session = session;
            if (closed || logins.get(id) != login || UserManager.INSTANCE.get(id) != user) {
                session.values.close();
                throw new IllegalStateException("STALE");
            }
        } catch (SQLException | RuntimeException error) {
            logins.remove(id, login);
            throw new IllegalStateException("PLAYER_LOAD_FAILED " + id, error);
        }
    }

    @NonNull State state(@NonNull Player player) {
        val id = player.getUniqueId();
        val login = logins.get(id);
        val current = UserManager.INSTANCE.get(id);
        if (closed || current == null || login == null) return State.NOT_LOADED;
        if (login.player.get() != player || login.owner.get() != current) return State.STALE;
        val session = login.session;
        if (session == null || !current.isLoaded()) return State.BUSY;
        val state = session.values.getState();
        if (state != State.READY) return state;
        return current.isLeave() || UserManager.INSTANCE.isPendingLeave(id) ? State.BUSY : State.READY;
    }

    @NonNull Variables get(@NonNull Player player) {
        val login = logins.get(player.getUniqueId());
        val state = state(player);
        if (state != State.READY) throw new IllegalStateException(state.name());
        if (login == null || logins.get(player.getUniqueId()) != login) throw new IllegalStateException("STALE");
        return login.session.values;
    }

    void quit(@NonNull Player player) {
        val login = logins.get(player.getUniqueId());
        if (login != null && login.player.get() == player && login.session != null) login.session.leaving();
    }

    public void saveData(@NonNull Player player) {
        val id = player.getUniqueId();
        val login = logins.get(id);
        if (login == null || login.player.get() != player) return;
        if (persist(id, login, true)) logins.remove(id, login);
    }

    public void cycleSaveData(@NonNull Collection<Player> players) {
        for (val player : players) {
            val id = player.getUniqueId();
            val login = logins.get(id);
            if (login == null || login.player.get() != player || login.session == null) continue;
            try {
                persist(id, login, false);
            } catch (RuntimeException failure) {
                plugin.getLogger().log(Level.SEVERE, "玩家变量保存失败，已冻结并保留批次 " + id, failure);
            }
        }
    }

    private boolean persist(@NonNull UUID id, @NonNull Login login, boolean leaving) {
        val session = login.session;
        if (session == null || logins.get(id) != login) return false;
        try {
            if (login.owner.get() == null || login.owner.get() != UserManager.INSTANCE.get(id)) {
                session.values.transition(State.LOCK_LOST);
                throw new PlayerStorage.LockLost();
            }
            session.flush(leaving);
            return true;
        } catch (SQLException e) {
            throw new IllegalStateException(session.values.getState().name() + " " + id, e);
        }
    }

    void sweep() {
        logins.forEach((id, login) -> {
            val owner = login.owner.get();
            if (owner != null && owner == UserManager.INSTANCE.get(id)) return;
            if (logins.remove(id, login)) {
                login.retire();
                plugin.getLogger().warning("玩家锁或登录代次已失效，拒绝提交旧批次 " + id);
            }
        });
    }

    @Override
    public void close() {
        closed = true;
        SupplierManager.deleteSupplier(this);
        logins.forEach((id, login) -> {
            try {
                persist(id, login, true);
            } catch (RuntimeException failure) {
                plugin.getLogger().log(Level.SEVERE, "停服玩家变量未写入 " + id, failure);
            } finally {
                login.retire();
            }
        });
        logins.clear();
    }

    private static final class Login {
        final @NonNull WeakReference<Player> player;
        final @NonNull WeakReference<Object> owner;
        volatile @Nullable Session session;

        Login(@NonNull Player player, @NonNull Object owner) {
            this.player = new WeakReference<>(player);
            this.owner = new WeakReference<>(owner);
        }

        void retire() {
            if (session != null) session.values.close();
        }
    }

    @lombok.RequiredArgsConstructor
    static final class Session {
        final @NonNull VariableSet values;
        final @NonNull ChangeBatch batch;
        final @NonNull ChangeBatch.Writer writer;
        private volatile boolean leaving;

        void leaving() {
            synchronized (values) {
                leaving = true;
                values.transition(State.BUSY);
            }
        }

        synchronized void flush(boolean last) throws SQLException {
            if (values.getState() == State.STALE) return;
            if (values.getState() == State.LOCK_LOST) throw new PlayerStorage.LockLost();
            if (last) leaving();
            try {
                batch.flush(writer, true);
                synchronized (values) {
                    if (last) values.close();
                    else if (!leaving) values.transition(State.READY);
                }
            } catch (PlayerStorage.LockLost error) {
                values.transition(State.LOCK_LOST);
                throw error;
            } catch (SQLException | RuntimeException error) {
                values.transition(State.SAVE_FAILED);
                throw error;
            }
        }
    }
}
