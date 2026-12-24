package pers.neige.mobs.variable;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.IntStream;
import lombok.NonNull;
import lombok.val;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pers.neige.mobs.definition.DefinitionCompiler;
import pers.neige.mobs.definition.DefinitionSet;
import pers.neige.mobs.entity.MobVariables.Value;

import static org.junit.jupiter.api.Assertions.*;

class VariableSetTest {
    private final @NonNull DefinitionSet defs = DefinitionCompiler.compile(Map.of("variables/a.yml", """
            test:count: {type: number, params: {scope: world, lifetime: persistent, default: 2}}
            test:old: {type: number, params: {scope: world, lifetime: session}}
            test:tmp: {type: number, params: {scope: world, lifetime: instance}}
            """), Map.of()).getDefinitions();

    @Test
    void variableIdFitsPlayerStorageWithEachPrefix() {
        val id = "a:" + "v".repeat(62);
        val skill = "a:" + "s".repeat(126);
        Map.of("s/", "session", "l/", "persistent", "g/", "persistent, storage: shared").forEach((prefix, lifetime) -> {
            val result = DefinitionCompiler.compile(Map.of(
                    "variables/a.yml", id + ": {type: number, params: {scope: player, lifetime: " + lifetime + "}}",
                    "skills/a.yml", skill + ": {type: set-variable, params: {variable: " + id + ", value: 1}}"), Map.of());
            assertNotNull(result.getDefinitions(), result.getReport()::toString);
            val stored = new HashMap<String, Value>();
            val player = new VariableSet("player", "", result::getDefinitions, stored);
            player.set(id, 1);
            assertNotNull(stored.get(prefix + id));
            assertEquals(66, stored.keySet().iterator().next().length());
        });
    }

    @Test
    void variableIdRejectsOverlongDeclarationsAndReferences() {
        val id = "a:" + "v".repeat(63);
        val result = DefinitionCompiler.compile(Map.of("variables/a.yml",
                id + ": {type: number, params: {scope: world, lifetime: persistent}}"), Map.of());
        assertNull(result.getDefinitions());
        assertTrue(result.getReport().toString().contains("INVALID_ID"));
        val reference = DefinitionCompiler.checkNode("action", "hurt",
                "type: set-variable\nparams: {variable: " + id + ", value: 1}", null);
        assertTrue(reference.toString().contains("INVALID_ID"), reference::toString);
    }

    @Test
    void ownerIsolationAndConcurrentOperations(@TempDir @NonNull Path dir) throws Exception {
        try (val db = new LocalVariables(dir)) {
            val first = new VariableSet("world", "one/", () -> defs, db.entries.values);
            val second = new VariableSet("world", "two/", () -> defs, db.entries.values);
            assertEquals(1, IntStream.range(0, 100).parallel().filter(i -> first.compareAndSet("test:count", null, 4)).count());
            IntStream.range(0, 1000).parallel().forEach(i -> first.add("test:count", 1));
            assertEquals(1004, first.getOrDefault("test:count"));
            assertTrue(first.compareAndSetValue("test:count", 1004, 1004L));
            assertFalse(first.compareAndSetValue("test:count", "1004", 0));
            assertEquals(2, second.getOrDefault("test:count"));
            first.set("test:tmp", 6);
            first.set("test:old", 8);
            first.close();
            assertThrows(IllegalStateException.class, () -> first.add("test:count", 1));
            val back = new VariableSet("world", "one/", () -> defs, db.entries.values);
            assertNull(back.get("test:tmp"));
            assertEquals(8, back.getOrDefault("test:old"));
            db.flush();
        }
        try (val db = new LocalVariables(dir)) {
            val back = new VariableSet("world", "one/", () -> defs, db.entries.values);
            assertEquals(1004, back.getOrDefault("test:count"));
            assertNull(back.get("test:old"));
            assertTrue(back.remove("test:count"));
        }
        try (val db = new LocalVariables(dir)) {
            assertTrue(db.entries.values.isEmpty());
        }
    }

    @Test
    void reloadedTypeDoesNotReinterpretSavedData(@TempDir @NonNull Path dir) throws Exception {
        val text = DefinitionCompiler.compile(Map.of("variables/a.yml", """
                test:count: {type: text, params: {scope: world, lifetime: persistent, default: 空}}
                """), Map.of()).getDefinitions();
        try (val db = new LocalVariables(dir)) {
            val numbers = new VariableSet("world", "one/", () -> defs, db.entries.values);
            numbers.set("test:count", 11);
            val typed = new VariableSet("world", "one/", () -> text, db.entries.values);
            assertNull(typed.get("test:count"));
            assertEquals("空", typed.getValueOrDefault("test:count"));
            assertEquals(11, numbers.getOrDefault("test:count"));
            typed.setValue("test:count", "雪");
            assertEquals(2, numbers.getOrDefault("test:count"));
        }
        try (val db = new LocalVariables(dir)) {
            val typed = new VariableSet("world", "one/", () -> text, db.entries.values);
            assertEquals("雪", typed.getValue("test:count"));
        }
    }

    @Test
    void failedExportRetainsDeletesAndNewerValues() throws SQLException {
        val value = new Value(4, "persistent", 0);
        val batch = new ChangeBatch(Map.of("deleted", value));
        batch.values.remove("deleted");
        batch.values.put("updated", value);
        assertThrows(SQLException.class, () -> batch.flush(changes -> {
            batch.values.put("updated", new Value(5, "persistent", 0));
            throw new SQLException("injected");
        }, false));
        batch.flush(changes -> {
            assertTrue(changes.containsKey("deleted"));
            assertNull(changes.get("deleted"));
            assertEquals(5, changes.get("updated").getNumber());
        }, true);
        batch.flush(changes -> assertTrue(changes.isEmpty()), true);
    }
}
