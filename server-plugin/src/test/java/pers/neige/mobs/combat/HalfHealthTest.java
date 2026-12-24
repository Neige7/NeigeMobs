package pers.neige.mobs.combat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import lombok.NonNull;
import lombok.val;
import org.junit.jupiter.api.Test;
import pers.neige.mobs.definition.DefinitionCompiler;

import static org.junit.jupiter.api.Assertions.*;

class HalfHealthTest {
    private static @NonNull String read(@NonNull String path) throws IOException {
        try (val stream = HalfHealthTest.class.getResourceAsStream("/" + path)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static @NonNull DefinitionCompiler.Result compile(@NonNull String skill) throws IOException {
        return DefinitionCompiler.compile(Map.of("mobs/guardian.yml", read("mobs/guardian.yml"),
                "skills/half-health.yml", skill), Map.of());
    }

    @Test
    void sentryShipsWithAnInactiveManualPostAndDoesNotAlterGuardian() throws IOException {
        val files = new java.util.HashMap<String, String>();
        for (val path : java.util.List.of("mobs/guardian.yml", "skills/half-health.yml", "mobs/sentry.yml",
                "skills/last-stand.yml", "spawners/sentry.yml", "drop-tables/sentry.yml")) files.put(path, read(path));
        val compiled = DefinitionCompiler.compile(files, Map.of());
        val definitions = compiled.getDefinitions();
        assertNotNull(definitions, compiled.getReport()::toString);
        val post = definitions.getSpawners().get("ruins:post");
        assertEquals("ruins:sentry", post.text("mob"));
        assertEquals(false, post.getParams().get("active"));
        assertEquals("manual", post.text("activation"));
        assertTrue(definitions.getSpawnIndex().getAnchors().isEmpty());
        assertTrue(definitions.getSpawnIndex().getNatural().isEmpty());
        assertEquals("weighted", definitions.getDropTables().get("ruins:supplies").getType());
        assertEquals("passed", HalfHealth.preview(definitions, "ruins:guardian").get("status").getAsString());
    }

    @Test
    void pinpointsLateTransformationAndReplaysTheCorrectedConfig() throws IOException {
        val source = read("skills/half-health.yml");
        val broken = compile(source.replace("comparison: le", "comparison: lt"));
        assertEquals("passed", broken.getReport().get("status").getAsString());
        val failed = HalfHealth.preview(broken.getDefinitions(), "ruins:guardian");
        assertEquals("failed", failed.get("status").getAsString());
        assertEquals(2, failed.get("first-failure").getAsInt());
        val missed = failed.getAsJsonArray("steps").get(1).getAsJsonObject();
        assertEquals(1, missed.getAsJsonObject("actual").get("phase").getAsInt());
        assertEquals(50, missed.get("after").getAsInt());
        val fixed = compile(source).getDefinitions();
        val result = HalfHealth.preview(fixed, "ruins:guardian");
        assertEquals("passed", result.get("status").getAsString());
        assertEquals(5, result.getAsJsonArray("steps").size());
        assertEquals(result.get("steps"), HalfHealth.preview(fixed, "ruins:guardian").get("steps"));
        assertNotEquals(failed.get("revision"), result.get("revision"));
    }

    @Test
    void detectsWrongTargetAndWrongScriptOutput() throws IOException {
        val source = read("skills/half-health.yml");
        val wrong = compile(source.replace("highest-threat", "trigger")).getDefinitions();
        val step = HalfHealth.preview(wrong, "ruins:guardian").getAsJsonArray("steps").get(1).getAsJsonObject();
        assertEquals("failed", step.get("status").getAsString());
        assertEquals(8, step.getAsJsonObject("actual").get("loss-b").getAsInt());
        val js = compile("ruins:half-health: {type: js, params: {content: '(function() { return 1; })()'}}").getDefinitions();
        val invalid = HalfHealth.preview(js, "ruins:guardian");
        assertEquals("failed", invalid.get("status").getAsString());
        assertTrue(invalid.toString().contains("JS_RESULT"), invalid.toString());
    }
}
