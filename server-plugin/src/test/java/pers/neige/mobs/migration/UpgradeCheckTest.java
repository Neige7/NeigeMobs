package pers.neige.mobs.migration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import lombok.NonNull;
import lombok.val;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class UpgradeCheckTest {
    private final @NonNull Logger logger = Logger.getAnonymousLogger();
    private final @NonNull List<LogRecord> messages = new ArrayList<>();

    UpgradeCheckTest() {
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override public void publish(@NonNull LogRecord record) { messages.add(record); }
            @Override public void flush() {}
            @Override public void close() {}
        });
    }

    @Test
    void publishedGuidesAreCompleteAndOrdered(@TempDir @NonNull Path root) throws Exception {
        val guides = MigrationGuide.between(root, null, MigrationGuide.parse("999.0.0"));
        assertFalse(guides.isEmpty());
        val first = MigrationGuide.parse("1.0.0");
        assertEquals(first, guides.get(0).version());
        assertEquals(Level.INFO, guides.get(0).level());
        assertEquals(System.getProperty("neigemobs.version"), guides.get(guides.size() - 1).version().toString());
        for (int i = 1; i < guides.size(); i++) {
            assertTrue(guides.get(i - 1).version().compareTo(guides.get(i).version()) < 0);
        }
        assertEquals(List.of(guides.get(0)), MigrationGuide.between(root, null, first));
        assertTrue(MigrationGuide.between(root, first, first).isEmpty());
    }

    @Test
    void onlyReleaseNewExamplesWhenNoInstallationRemains(@TempDir @NonNull Path root) throws IOException {
        assertTrue(UpgradeCheck.isFresh(root));
        for (val name : List.of("mobs", "skills", "variables", "spawners", "drop-tables", "drafts")) {
            val folder = Files.createDirectory(root.resolve(name));
            Files.createDirectory(folder.resolve(name));
            assertFalse(UpgradeCheck.isFresh(folder), name);
        }
        for (val name : List.of("version.txt", "deaths.sqlite", "variables.sqlite")) {
            val folder = Files.createDirectory(root.resolve(name));
            Files.createFile(folder.resolve(name));
            assertFalse(UpgradeCheck.isFresh(folder), name);
        }
    }

    @Test
    void freshInstallWaitsForStartupAndRestartIsSilent(@TempDir @NonNull Path root) throws IOException {
        val marker = root.resolve("version.txt");
        val start = UpgradeCheck.prepare(root, "1.0.0", logger);
        Files.createDirectory(root.resolve("mobs"));
        assertFalse(Files.exists(marker));
        assertTrue(messages.isEmpty());
        start.run();
        assertEquals("1.0.0", Files.readString(marker).strip());
        UpgradeCheck.prepare(root, "1.0.0", logger).run();
        assertTrue(messages.isEmpty());
        try (val paths = Files.list(root)) { assertEquals(2, paths.count()); }
    }

    @Test
    void forwardUpgradeAcknowledgesTheVersionOnlyAfterStartup(@TempDir @NonNull Path root) throws IOException {
        val marker = Files.writeString(root.resolve("version.txt"), "1.9.0");
        val action = UpgradeCheck.prepare(root, "1.10.0", logger);
        assertTrue(messages.isEmpty());
        assertEquals("1.9.0", Files.readString(marker));
        action.run();
        assertEquals("1.10.0", Files.readString(marker).strip());
        assertTrue(messages.get(0).getMessage().contains("v1.9.0 → v1.10.0"));
        val count = messages.size();
        UpgradeCheck.prepare(root, "1.10.0", logger).run();
        assertEquals(count, messages.size());
    }

    @Test
    void existingDropTablesOnlyReceiveAnInformationalNotice(@TempDir @NonNull Path root) throws IOException {
        Files.createDirectory(root.resolve("drop-tables"));
        val marker = root.resolve("version.txt");
        val start = UpgradeCheck.prepare(root, "1.0.0", logger);
        assertFalse(Files.exists(marker));
        assertTrue(messages.isEmpty());
        start.run();
        assertEquals(2, messages.size());
        assertTrue(messages.get(0).getMessage().contains("未标记的已有配置"));
        assertTrue(messages.get(1).getMessage().contains("首次公开发行"));
        assertTrue(messages.stream().allMatch(record -> record.getLevel() == Level.INFO));
        assertEquals("1.0.0", Files.readString(marker).strip());
        try (val paths = Files.list(root)) { assertEquals(2, paths.count()); }
    }

    @Test
    void mixedNoticesExportInNumericVersionOrderWithoutOverwritingFiles(@TempDir @NonNull Path root)
        throws IOException {
        val prefix = "迁移指导" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "_";
        Files.createDirectory(root.resolve(prefix + "1"));
        Files.writeString(root.resolve(prefix + "2"), "keep");
        val note = new MigrationGuide(MigrationGuide.parse("1.9.0"), "版本说明", Level.INFO, "无需修改", "说明正文");
        val warning = new MigrationGuide(MigrationGuide.parse("1.9.1"), "核对掉落", Level.WARNING,
            "检测到 drop-tables", "掉落指导");
        val critical = new MigrationGuide(MigrationGuide.parse("1.10.0"), "备份数据", Level.SEVERE,
            "重大变更", "备份指导");
        val guides = List.of(critical, warning, note).stream()
            .sorted(Comparator.comparing(MigrationGuide::version)).toList();
        assertEquals(List.of(note, warning, critical), guides);
        val range = "v1.8.0 → v1.10.0";
        UpgradeCheck.report(root, range, guides, logger);
        val folder = root.resolve(prefix + "3");
        val readme = Files.readString(folder.resolve("README.md"));
        assertTrue(readme.contains(range));
        int previous = -1;
        for (val guide : guides) {
            val name = guide.version() + ".md";
            val position = readme.indexOf("(" + name + ")");
            assertTrue(position > previous, name);
            previous = position;
            assertTrue(readme.contains(guide.finding()));
            assertTrue(readme.contains(guide.summary()));
            assertEquals(guide.markdown(), Files.readString(folder.resolve(name)));
        }
        assertTrue(Files.isDirectory(root.resolve(prefix + "1")));
        assertEquals("keep", Files.readString(root.resolve(prefix + "2")));
        assertEquals(List.of(Level.INFO, Level.INFO, Level.WARNING, Level.SEVERE, Level.WARNING),
            messages.stream().map(LogRecord::getLevel).toList());
        assertTrue(messages.get(4).getMessage().contains(folder.resolve("README.md").toAbsolutePath().toString()));
        UpgradeCheck.report(root, "v1.9.0 → v1.9.1", List.of(warning), logger);
        assertEquals(warning.markdown(), Files.readString(root.resolve(prefix + "4").resolve("1.9.1.md")));
    }

    @Test
    void detectsNestedSectionsWithoutLoggingInvalidInput(@TempDir @NonNull Path root) throws IOException {
        val file = Files.createDirectories(root.resolve("sub")).resolve("data.yaml");
        assertFalse(MigrationGuide.matches(root, "example"));
        Files.writeString(file, "example: {}");
        assertTrue(MigrationGuide.matches(root, null));
        assertFalse(MigrationGuide.matches(root, "example"));
        Files.writeString(file, "example:\n  item: 2");
        assertTrue(MigrationGuide.matches(root, "example"));
        assertFalse(MigrationGuide.matches(root, "other"));
        Files.writeString(file, "example: [broken");
        val failure = assertThrows(IOException.class, () -> MigrationGuide.matches(root, "example"));
        assertFalse(String.valueOf(failure.getMessage()).contains("broken"));
    }

    @Test
    void preserveDowngradeInvalidAndConcurrentEdits(@TempDir @NonNull Path root) throws IOException {
        val file = root.resolve("version.txt");
        for (val old : List.of("1.2.0", "invalid")) {
            Files.writeString(file, old);
            UpgradeCheck.prepare(root, "1.1.0", logger).run();
            assertEquals(old, Files.readString(file));
        }
        Files.writeString(file, "1.0.0");
        val action = UpgradeCheck.prepare(root, "1.1.0", logger);
        Files.writeString(file, "1.0.1");
        action.run();
        assertEquals("1.0.1", Files.readString(file));
        assertEquals(List.of(Level.WARNING, Level.SEVERE, Level.WARNING),
            messages.stream().map(LogRecord::getLevel).toList());
    }
}
