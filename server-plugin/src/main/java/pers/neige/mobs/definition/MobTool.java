package pers.neige.mobs.definition;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import lombok.NonNull;
import lombok.experimental.UtilityClass;
import lombok.val;

@UtilityClass
public class MobTool {
    public static void main(@NonNull String[] args) {
        JsonObject result;
        try {
            result = execute(args);
        } catch (IOException | RuntimeException error) {
            result = DefinitionStore.failure("INPUT_ERROR", error.toString());
        }
        result.addProperty("platform", System.getProperty("neigemobs.platform", "offline"));
        result.addProperty("mode", "offline");
        System.out.writeBytes((result + "\n").getBytes(StandardCharsets.UTF_8));
        System.out.flush();
        if ("failed".equals(result.get("status").getAsString())) System.exit(1);
    }

    private static @NonNull JsonObject execute(@NonNull String[] args) throws IOException {
        if (args.length >= 1 && args[0].equals("describe") && args.length <= 3) {
            return NodeCatalog.describe(args.length > 1 ? args[1] : null, args.length > 2 ? args[2] : null);
        }
        if (args.length == 2 && args[0].equals("check")) {
            return new DefinitionStore(Path.of(args[1]), Map.of()).compile().getReport();
        }
        if (args.length == 4 && args[0].equals("preview")) {
            return new DefinitionStore(Path.of(args[1]), Map.of()).preview(args[2], args[3]);
        }
        if ((args.length == 3 || args.length == 4) && args[0].equals("fragment")) {
            val text = args[2].equals("-") ? new String(System.in.readNBytes(1_048_577), StandardCharsets.UTF_8)
                    : DefinitionStore.read(Path.of(args[2]));
            if (text.getBytes(StandardCharsets.UTF_8).length > 1_048_576) throw new IOException("输入超过 1 MiB");
            return DefinitionCompiler.checkNode(args[1], args.length == 4 ? args[3] : "hurt", text, null);
        }
        return DefinitionStore.failure("USAGE", "describe [类别 [类型]] | check 目录 | fragment 类别 文件或- [事件] | preview 目录 怪物ID half-health");
    }
}
