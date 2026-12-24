package pers.neige.mobs.entity;

import java.util.Arrays;
import java.util.UUID;
import lombok.NonNull;
import lombok.val;
import org.junit.jupiter.api.Test;
import pers.neige.mobs.entity.MobVariables.Value;

import static org.junit.jupiter.api.Assertions.*;

class NumberTableTest {
    private final @NonNull UUID owner = UUID.randomUUID();
    private final @NonNull UUID run = UUID.randomUUID();

    @Test
    void sameRunHasTenSecondsLeftAndRestartKeepsOnlyPersistentValues() {
        val table = new NumberTable();
        table.put("test:attempt", new Value(4, "instance", 0), 1000);
        assertFalse(table.isDirty());
        assertNull(table.encode(owner, run, 1000));
        table.put("test:cooldown", new Value(1, "session", 31000), 1000);
        table.put("test:score", new Value(5, "persistent", 0), 1000);
        assertTrue(table.isDirty());
        val saved = table.encode(owner, run, 1000);
        table.saved();
        val back = NumberTable.decode(saved, owner, run, 21000);
        assertNull(back.get("test:attempt", 21000));
        assertEquals(10000L, back.get("test:cooldown", 21000).getExpiresAt() - 21000);
        assertNotNull(back.get("test:cooldown", 30999));
        assertNull(back.get("test:cooldown", 31000));
        assertTrue(back.isDirty());
        val restarted = NumberTable.decode(saved, owner, UUID.randomUUID(), 2000);
        assertNull(restarted.get("test:cooldown", 2000));
        assertEquals(5, restarted.get("test:score", 2000).getNumber());
        assertTrue(restarted.remove("test:score"));
        assertNull(restarted.encode(owner, run, 2000));
    }

    @Test
    void rejectsStaleCorruptAndPartialSnapshots() {
        val table = new NumberTable();
        table.put("test:score", new Value(1, "persistent", 0), 10);
        val data = table.encode(owner, run, 10);
        assertThrows(IllegalArgumentException.class, () -> NumberTable.decode(data, UUID.randomUUID(), run, 10));
        for (int i = 0; i < data.length; i++) {
            val prefix = Arrays.copyOf(data, i);
            val damaged = data.clone();
            damaged[i] ^= 1;
            assertThrows(IllegalArgumentException.class, () -> NumberTable.decode(prefix, owner, run, 10));
            assertThrows(IllegalArgumentException.class, () -> NumberTable.decode(damaged, owner, run, 10));
        }
    }

    @Test
    void limitsAreCheckedAfterExpiry() {
        val table = new NumberTable();
        val value = new Value(42, "persistent", 20);
        for (int i = 0; i < 128; i++) table.put("test:key" + i, value, 10);
        assertThrows(IllegalStateException.class, () -> table.put("test:overflow", value, 19));
        table.put("test:next", new Value(43, "persistent", 0), 20);
        assertEquals(43, NumberTable.decode(table.encode(owner, run, 20), owner, run, 20).get("test:next", 20).getNumber());
    }

    @Test
    void fullTableOfLongChineseValuesIsReadable() {
        val table = new NumberTable();
        val text = "雪".repeat(4096);
        for (int i = 0; i < 128; i++) table.put("a:" + "x".repeat(123) + i, new Value(text, "persistent", 0), 1);
        val back = NumberTable.decode(table.encode(owner, run, 1), owner, run, 1);
        assertEquals(text, back.get("a:" + "x".repeat(123) + 127, 1).getValue());
        assertThrows(IllegalArgumentException.class, () -> new Value(text + "x", "persistent", 0));
    }

    @Test
    void typedValuesRoundTripThroughSnapshot() {
        val table = new NumberTable();
        table.put("test:text", new Value("首领阶段", "persistent", 0), 10);
        table.put("test:flag", new Value(true, "session", 50), 10);
        val back = NumberTable.decode(table.encode(owner, run, 10), owner, run, 10);
        assertEquals("text", back.get("test:text", 10).getType());
        assertEquals("首领阶段", back.get("test:text", 10).getValue());
        assertEquals("boolean", back.get("test:flag", 10).getType());
        assertEquals(true, back.get("test:flag", 10).getValue());
    }
}
