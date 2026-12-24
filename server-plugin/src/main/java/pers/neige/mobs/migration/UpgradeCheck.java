package pers.neige.mobs.migration;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import lombok.val;
import org.bukkit.configuration.InvalidConfigurationException;
import org.jetbrains.annotations.Nullable;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class UpgradeCheck {
    /** 在创建定义目录和释放资源前判定，已有空目录也视为既有安装。 */
    public static boolean isFresh(@NonNull Path root) {
        return List.of("version.txt", "mobs", "skills", "variables", "spawners", "drop-tables", "drafts",
                "deaths.sqlite", "variables.sqlite")
                .stream().allMatch(name -> Files.notExists(root.resolve(name), LinkOption.NOFOLLOW_LINKS));
    }

    /** Inspect the old installation now. Do not acknowledge an upgrade until the server has started. */
    public static @NonNull Runnable prepare(@NonNull Path root, @NonNull String version, @NonNull Logger logger) {
        val marker = root.resolve("version.txt");
        try {
            val current = MigrationGuide.parse(version);
            val stored = readMarker(marker);
            val previous = stored == null ? null : MigrationGuide.parse(stored);
            if (current.equals(previous)) return () -> {};
            if (previous != null && previous.compareTo(current) > 0) {
                return () -> logger.warning("[版本回退] 已记录 v" + previous + "，当前运行 v" + current
                    + "。请核对配置兼容性，保留原版本记录。");
            }
            val fresh = stored == null && isFresh(root);
            val guides = fresh ? List.<MigrationGuide>of() : MigrationGuide.between(root, previous, current);
            return () -> {
                try {
                    if (!Objects.equals(stored, readMarker(marker))) {
                        logger.warning("[版本检查] 启动期间 version.txt 已变化，保留现场，请重启后重新检查。");
                        return;
                    }
                    Files.createDirectories(root);
                    if (!fresh) {
                        val from = previous == null ? "未标记的已有配置" : "v" + previous;
                        report(root, from + " → v" + current, guides, logger);
                    }
                    saveMarker(marker, version);
                } catch (IOException error) {
                    logger.severe("[版本检查] 写入迁移指导或版本记录失败（" + error.getClass().getSimpleName()
                        + "）。请检查 " + root.toAbsolutePath() + " 的写权限与磁盘空间，下次启动将重试。");
                }
            };
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException error) {
            return () -> logger.severe("[版本检查] 无法读取版本或迁移清单，未修改版本记录。请核对 "
                + marker.toAbsolutePath() + " 中的三段版本号及插件 JAR 内的 migrations 目录。");
        }
    }

    private static @Nullable String readMarker(@NonNull Path marker) throws IOException {
        if (Files.notExists(marker, LinkOption.NOFOLLOW_LINKS)) return null;
        if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) throw new IOException("无效的版本文件");
        return Files.readString(marker).strip();
    }

    private static void saveMarker(@NonNull Path marker, @NonNull String version) throws IOException {
        val temp = Files.createTempFile(marker.getParent(), "version-", ".tmp");
        try {
            Files.writeString(temp, version + "\n");
            try {
                Files.move(temp, marker, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, marker, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static void report(@NonNull Path root, @NonNull String range, @NonNull List<MigrationGuide> guides,
                               @NonNull Logger logger) throws IOException {
        if (guides.isEmpty()) {
            logger.info("[版本升级] " + range + "，无迁移注意事项。");
            return;
        }
        logger.info("[版本升级] " + range);
        for (val guide : guides) logger.log(guide.level(), guide.message());
        if (guides.stream().allMatch(guide -> guide.level() == Level.INFO)) return;

        val directory = createDirectory(root);
        val readme = new StringBuilder("# NeigeMobs 迁移指导\n\n")
            .append("本次升级为 **").append(range).append("**。版本记录表示升级提示已送达，迁移操作仍需逐项核实。\n\n")
            .append("## 给 Agent 的执行顺序\n\n")
            .append("先阅读全部重大变更，再按以下版本顺序处理。以本目录的上一级为插件数据目录。")
            .append("先备份将修改的文件，按实际使用情况操作，不覆盖已有实现。标注无需修改的项目可跳过。\n\n");
        for (val guide : guides) {
            val name = guide.version() + ".md";
            Files.writeString(directory.resolve(name), guide.markdown(), StandardOpenOption.CREATE_NEW);
            readme.append("1. [v").append(guide.version()).append("](").append(name).append(") **")
                .append(guide.finding()).append("** ").append(guide.summary()).append("\n");
        }
        readme.append("\n按各篇指导完成测试，报告变更文件、验证结果、跳过原因和待确认事项。")
            .append("不要改写 version.txt，不要把凭据写入报告。\n");
        val entry = directory.resolve("README.md");
        Files.writeString(entry, readme, StandardOpenOption.CREATE_NEW);
        logger.warning("[版本升级] 请将这份迁移指导交给 Agent 执行 " + entry.toAbsolutePath().normalize());
    }

    private static @NonNull Path createDirectory(@NonNull Path root) throws IOException {
        val prefix = "迁移指导" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "_";
        for (var number = 1; ; number++) {
            try {
                return Files.createDirectory(root.resolve(prefix + number));
            } catch (FileAlreadyExistsException ignored) {
                // Reserve a new directory even if an earlier export or a file occupies the name.
            }
        }
    }
}
