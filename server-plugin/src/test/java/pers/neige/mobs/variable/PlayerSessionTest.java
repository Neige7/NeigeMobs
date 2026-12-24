package pers.neige.mobs.variable;

import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import lombok.NonNull;
import lombok.val;
import org.junit.jupiter.api.Test;
import pers.neige.mobs.definition.DefinitionCompiler;
import pers.neige.mobs.definition.DefinitionSet;
import pers.neige.mobs.entity.MobVariables.Value;
import pers.neige.mobs.variable.VariableSet.State;

import static org.junit.jupiter.api.Assertions.*;

class PlayerSessionTest {
    private final @NonNull DefinitionSet definitions = DefinitionCompiler.compile(Map.of("variables/test.yml", """
            test:count: {type: number, params: {scope: player, lifetime: persistent, storage: shared}}
            test:room: {type: number, params: {scope: player, lifetime: persistent}}
            """), Map.of()).getDefinitions();

    private @NonNull PlayerVariables.Session open(@NonNull ChangeBatch.Writer writer) {
        val batch = new ChangeBatch(Map.of());
        val variables = new VariableSet("player", "", () -> definitions, batch.values);
        return new PlayerVariables.Session(variables, batch, writer);
    }

    @Test
    void retryKeepsTheOriginalBatchAndFailedExitIsFrozen() throws SQLException {
        val fail = new AtomicBoolean(true);
        val stored = new HashMap<String, Value>();
        val session = open(changes -> {
            if (fail.getAndSet(false)) throw new SQLException("simulated");
            stored.putAll(changes);
        });
        session.values.add("test:count", 1);
        session.values.set("test:room", 7);
        assertThrows(SQLException.class, () -> session.flush(false));
        assertEquals(State.SAVE_FAILED, session.values.getState());
        assertThrows(IllegalStateException.class, () -> session.values.get("test:count"));
        session.flush(false);
        assertEquals(1, stored.get("g/test:count").getNumber());
        assertEquals(7, stored.get("l/test:room").getNumber());
        assertEquals(State.READY, session.values.getState());
        session.values.remove("test:room");
        fail.set(true);
        assertThrows(SQLException.class, () -> session.flush(true));
        assertThrows(IllegalStateException.class, () -> session.values.set("test:room", 9));
        session.flush(true);
        assertNull(stored.get("l/test:room"));
        assertEquals(State.STALE, session.values.getState());
    }

    @Test
    void quitDuringPendingSaveCannotReopenTheOldHandle() throws SQLException {
        val holder = new AtomicReference<PlayerVariables.Session>();
        val old = open(changes -> holder.get().leaving());
        holder.set(old);
        old.values.set("test:room", 1);
        old.flush(false);
        assertEquals(State.BUSY, old.values.getState());
        assertThrows(IllegalStateException.class, () -> old.values.set("test:room", 9));
        old.flush(true);
        assertEquals(State.STALE, old.values.getState());
    }

    @Test
    void lostLockAndLateCompletionCannotPublishAStaleSession() {
        val writes = new AtomicInteger();
        val old = open(changes -> {
            writes.incrementAndGet();
            throw new PlayerStorage.LockLost();
        });
        old.values.set("test:count", 7);
        assertThrows(PlayerStorage.LockLost.class, () -> old.flush(false));
        assertEquals(State.LOCK_LOST, old.values.getState());
        old.values.transition(State.READY);
        assertThrows(IllegalStateException.class, () -> old.values.set("test:count", 2));
        assertThrows(PlayerStorage.LockLost.class, () -> old.flush(true));
        assertEquals(1, writes.get());
        val next = open(changes -> fail());
        next.values.close();
        next.values.transition(State.READY);
        assertEquals(State.STALE, next.values.getState());
    }
}
