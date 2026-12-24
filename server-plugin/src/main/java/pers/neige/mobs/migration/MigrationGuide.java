package pers.neige.mobs.migration;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.lang.module.ModuleDescriptor.Version;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Level;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.Nullable;

/** One immutable result for the configuration present before default files are installed. */
record MigrationGuide(@NonNull Version version, @NonNull String summary, @NonNull Level level,
                      @NonNull String finding, @NonNull String markdown) {
    // Carry only the path we inspected, never a parser message that may quote YAML or script content.
    @RequiredArgsConstructor
    static final class UnreadableFile extends IOException {
        final @NonNull Path path;
    }

    static @NonNull Version parse(@NonNull String text) {
        if (!text.matches("[0-9]+\\.[0-9]+\\.[0-9]+")) throw new IllegalArgumentException("无效的发布版本");
        return Version.parse(text);
    }

    static @NonNull List<MigrationGuide> between(@NonNull Path root, @Nullable Version previous,
                                                  @NonNull Version current)
        throws IOException, InvalidConfigurationException {
        val index = new YamlConfiguration();
        index.load(new StringReader(resource("index.yml")));
        val results = new ArrayList<MigrationGuide>();
        for (val id : index.getKeys(false)) {
            val entry = index.getConfigurationSection(id);
            if (entry == null) throw new IOException("无效的迁移条目");
            val version = parse(entry.getString("version", ""));
            if (version.compareTo(current) > 0 || previous != null && version.compareTo(previous) <= 0) continue;
            val summary = entry.getString("summary", "").strip();
            if (summary.isEmpty() || !entry.isBoolean("critical")) throw new IOException("迁移摘要或级别缺失");
            val files = entry.isList("file") ? entry.getStringList("file")
                : entry.isString("file") ? List.of(entry.getString("file")) : List.<String>of();
            val section = entry.getString("section");
            val suffix = section == null ? "" : " 的 " + section;
            val critical = entry.getBoolean("critical");
            var level = critical ? Level.SEVERE : files.isEmpty() ? Level.INFO : Level.WARNING;
            var finding = critical ? "重大变更" : files.isEmpty() ? "版本说明" : "需要核对";
            if (!files.isEmpty()) {
                val hits = new ArrayList<String>();
                val unreadable = new ArrayList<String>();
                for (val file : files) {
                    try {
                        if (matches(root.resolve(file), section)) hits.add(file);
                    } catch (IOException | UncheckedIOException error) {
                        unreadable.add(file);
                    }
                }
                if (!hits.isEmpty()) finding += "，检测到 " + String.join("、", hits) + suffix;
                if (!unreadable.isEmpty()) {
                    finding += "，无法检查 " + String.join("、", unreadable) + suffix + "，请人工确认";
                } else if (hits.isEmpty()) {
                    level = Level.INFO;
                    finding = "无需修改，未发现 " + String.join("、", files) + suffix;
                }
            }
            results.add(new MigrationGuide(version, summary, level, finding, resource(version + ".md")));
        }
        results.sort(Comparator.comparing(MigrationGuide::version));
        return results;
    }

    static boolean matches(@NonNull Path file, @Nullable String section) throws IOException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return false;
        if (Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS)) {
            try (val paths = Files.walk(file)) {
                val files = paths.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS));
                if (file.getFileName().toString().equals("resources")) return files.findAny().isPresent();
                val entries = files.filter(path -> path.getFileName().toString().matches("(?i).*\\.ya?ml")).iterator();
                while (entries.hasNext()) if (matches(entries.next(), section)) return true;
                return false;
            }
        }
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new UnreadableFile(file);
        if (section == null) return true;
        val yaml = new YamlConfiguration();
        try {
            yaml.load(file.toFile());
        } catch (IOException | InvalidConfigurationException | RuntimeException error) {
            throw new UnreadableFile(file);
        }
        if (!yaml.contains(section)) return false;
        val content = yaml.getConfigurationSection(section);
        if (content == null) throw new UnreadableFile(file);
        return !content.getKeys(false).isEmpty();
    }

    private static @NonNull String resource(@NonNull String name) throws IOException {
        try (val input = MigrationGuide.class.getResourceAsStream("/migrations/" + name)) {
            if (input == null) throw new IOException("缺少迁移资源");
            val text = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            if (text.isBlank()) throw new IOException("迁移资源为空");
            return text;
        }
    }

    @NonNull String message() {
        return "[v" + version + "][" + finding + "] " + summary;
    }
}
