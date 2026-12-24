package pers.neige.mobs.definition;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Predicate;
import java.util.function.Supplier;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.combat.HalfHealth;

@RequiredArgsConstructor
public final class DefinitionStore {
    private final @NonNull Path root;
    private final @NonNull Map<String, Predicate<String>> external;
    @Getter private volatile @Nullable DefinitionSet active;
    private @Nullable CompletableFuture<JsonObject> pending;
    private boolean closed;

    public @NonNull DefinitionCompiler.Result compile() throws IOException {
        return prepare().get();
    }

    private @NonNull Supplier<DefinitionCompiler.Result> prepare() throws IOException {
        val files = new LinkedHashMap<String, String>();
        if (!Files.isDirectory(root)) throw new IOException("配置目录不存在 " + root);
        for (val name : DefinitionCompiler.DIRS.keySet()) {
            val folder = root.resolve(name);
            if (!Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) continue;
            if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) throw new IOException("无效配置目录 " + name);
            try (val stream = Files.walk(folder)) {
                for (val path : stream.filter(p -> p.toString().endsWith(".yml") || p.toString().endsWith(".yaml"))
                        .sorted().toList()) {
                    files.put(root.relativize(path).toString().replace('\\', '/'), read(path));
                }
            }
        }
        if (files.isEmpty()) throw new IOException("没有找到 YAML 定义文件");
        return DefinitionCompiler.prepare(files, external);
    }

    public synchronized @NonNull JsonObject reload() {
        if (closed) return rejected("DISABLED", "插件已关闭");
        invalidate("SUPERSEDED", "已有新的同步重载");
        try {
            return publish(compile());
        } catch (IOException | RuntimeException e) {
            return rejected("LOAD_FAILED", e.toString());
        }
    }

    /** 同时只允许一次后台编译。外部清单检查和发布在 owner 上执行。 */
    public synchronized @NonNull CompletableFuture<JsonObject> reloadAsync(@NonNull Executor worker, @NonNull Executor owner) {
        if (closed) return CompletableFuture.completedFuture(rejected("DISABLED", "插件已关闭"));
        if (pending != null) return CompletableFuture.completedFuture(rejected("BUSY", "已有配置正在编译"));
        val result = new CompletableFuture<JsonObject>();
        pending = result;
        try {
            CompletableFuture.supplyAsync(() -> {
                long start = System.nanoTime();
                try {
                    val finish = prepare();
                    long elapsed = System.nanoTime() - start;
                    return (Supplier<JsonObject>) () -> {
                        val row = publish(finish.get());
                        row.addProperty("prepare-ns", elapsed);
                        return row;
                    };
                } catch (IOException | RuntimeException e) {
                    return (Supplier<JsonObject>) () -> rejected("LOAD_FAILED", e.toString());
                }
            }, worker).thenAcceptAsync(finish -> complete(result, finish), owner)
                    .exceptionally(error -> {
                        complete(result, () -> rejected("LOAD_FAILED", error.toString()));
                        return null;
                    });
        } catch (RuntimeException error) {
            invalidate("LOAD_FAILED", error.toString());
        }
        return result;
    }

    private synchronized void complete(@NonNull CompletableFuture<JsonObject> result, @NonNull Supplier<JsonObject> finish) {
        if (pending != result) return;
        long start = System.nanoTime();
        val report = result.isDone() ? null : finish.get();
        pending = null;
        if (report == null) return;
        report.addProperty("publish-ns", System.nanoTime() - start);
        result.complete(report);
    }

    private @NonNull JsonObject publish(@NonNull DefinitionCompiler.Result candidate) {
        val next = candidate.getDefinitions();
        if (next != null) active = next;
        val report = candidate.getReport();
        report.addProperty("applied", next != null);
        if (active != null) report.addProperty("active-revision", active.getRevision());
        return report;
    }

    private @NonNull JsonObject rejected(@NonNull String code, @NonNull String message) {
        val report = failure(code, message);
        report.addProperty("applied", false);
        if (active != null) report.addProperty("active-revision", active.getRevision());
        return report;
    }

    private void invalidate(@NonNull String code, @NonNull String message) {
        val old = pending;
        pending = null;
        if (old != null) old.complete(rejected(code, message));
    }

    public synchronized void close() {
        closed = true;
        invalidate("DISABLED", "插件已关闭");
    }

    public @NonNull JsonObject check(@NonNull String category, @NonNull String event, @NonNull String yaml) {
        return DefinitionCompiler.checkNode(category, event, yaml, active, external);
    }

    public @NonNull JsonObject preview(@NonNull String type, @NonNull String scenario) throws IOException {
        if (!scenario.equals(HalfHealth.ID)) return failure("UNKNOWN_SCENARIO", scenario);
        val candidate = compile();
        val report = candidate.getReport();
        if (candidate.getDefinitions() == null) return report;
        val result = HalfHealth.preview(candidate.getDefinitions(), type);
        result.add("diagnostics", report.getAsJsonArray("diagnostics"));
        if ("unverified".equals(report.get("status").getAsString()) && "passed".equals(result.get("status").getAsString())) {
            result.addProperty("status", "unverified");
        }
        return result;
    }

    public @NonNull JsonObject checkDraft(@NonNull String category, @NonNull String id, @NonNull String event)
            throws IOException {
        if (!id.matches("[a-z0-9_-]{1,64}")) return failure("INVALID_ID", "草案名只允许小写字母、数字、横线和下划线");
        val dir = root.resolve("drafts");
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return failure("NO_DRAFTS", "缺少 drafts 目录");
        val result = check(category, event, read(dir.resolve(id + ".yml")));
        for (val e : result.getAsJsonArray("diagnostics")) e.getAsJsonObject().addProperty("file", "drafts/" + id + ".yml");
        return result;
    }

    static @NonNull String read(@NonNull Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > 1_048_576) {
            throw new IOException("需要不超过 1 MiB 的普通 YAML 文件 " + path);
        }
        return Files.readString(path);
    }

    public static @NonNull JsonObject failure(@NonNull String code, @NonNull String detail) {
        val report = new JsonObject();
        report.addProperty("status", "failed");
        report.addProperty("code", code);
        report.addProperty("message", detail);
        return report;
    }
}
