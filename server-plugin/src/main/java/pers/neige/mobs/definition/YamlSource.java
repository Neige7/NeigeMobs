package pers.neige.mobs.definition;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.Mark;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;
import org.yaml.snakeyaml.nodes.Tag;

/** 直接使用带源位置的语法树，保留重复字段，不实例化 YAML 中指定的 Java 类型。 */
@RequiredArgsConstructor
final class YamlSource {
    final @NonNull String file;
    final @NonNull String text;
    final @NonNull JsonArray diagnostics;

    @Nullable At parse() {
        val options = new LoaderOptions();
        options.setMaxAliasesForCollections(0);
        options.setNestingDepthLimit(48);
        options.setCodePointLimit(1_048_576);
        try {
            val node = new Yaml(options).compose(new StringReader(text));
            if (node != null) return new At(node, "", node.getStartMark());
            issue("", "EMPTY_FILE", "需要一个 YAML 节点", 1, 1, false);
        } catch (MarkedYAMLException e) {
            val mark = e.getProblemMark();
            issue("", "YAML_SYNTAX", e.getProblem(), mark == null ? 1 : mark.getLine() + 1,
                    mark == null ? 1 : mark.getColumn() + 1, false);
        } catch (YAMLException e) {
            issue("", "YAML_SYNTAX", e.getMessage(), 1, 1, false);
        }
        return null;
    }

    void issue(@NonNull String path, @NonNull String code, @NonNull String message,
               int line, int column, boolean unverified) {
        val error = new JsonObject();
        error.addProperty("file", file);
        error.addProperty("path", path);
        error.addProperty("line", line);
        error.addProperty("column", column);
        error.addProperty("code", code);
        error.addProperty("message", message);
        error.addProperty("status", unverified ? "unverified" : "failed");
        diagnostics.add(error);
    }

    @RequiredArgsConstructor
    final class At {
        final @NonNull Node node;
        final @NonNull String path;
        final @NonNull Mark key;

        @NonNull String source() {
            return file + ":" + (key.getLine() + 1) + ":" + (key.getColumn() + 1) + " " + path;
        }

        @NonNull String fileName() {
            return file;
        }

        int scriptLine() {
            return node.getStartMark().getLine() + (((ScalarNode) node).getScalarStyle()
                    == org.yaml.snakeyaml.DumperOptions.ScalarStyle.LITERAL ? 2 : 1);
        }

        void error(@NonNull String code, @NonNull String reason) {
            issue(path, code, reason, key.getLine() + 1, key.getColumn() + 1, false);
        }

        void missing(@NonNull String field) {
            issue(child(field), "MISSING_FIELD", "缺少必填字段 " + field, key.getLine() + 1, key.getColumn() + 1, false);
        }

        void unverified(@NonNull String reason) {
            issue(path, "UNVERIFIED", reason, key.getLine() + 1, key.getColumn() + 1, true);
        }

        void scriptError(@NonNull String reason, int line, int column) {
            scriptIssue("JS_SYNTAX", reason, line, column);
        }

        void scriptReference(@NonNull String code, @NonNull String reason, int offset) {
            val content = ((ScalarNode) node).getValue();
            int line = 1, column = 0;
            for (int i = 0; i < offset && i < content.length(); i++) {
                if (content.charAt(i) == '\n') {
                    line++;
                    column = 0;
                } else column++;
            }
            scriptIssue(code, reason, line, column);
        }

        private void scriptIssue(@NonNull String code, @NonNull String reason, int line, int column) {
            val mark = node.getStartMark();
            val scalar = (ScalarNode) node;
            int base = mark.getLine();
            int indent = mark.getColumn();
            if (scalar.getScalarStyle() == org.yaml.snakeyaml.DumperOptions.ScalarStyle.LITERAL) {
                base++;
                val rows = text.split("\\R", -1);
                for (int i = base; i < rows.length; i++) {
                    if (rows[i].isBlank()) continue;
                    indent = rows[i].length() - rows[i].stripLeading().length();
                    break;
                }
            } else if (!scalar.isPlain()) indent++;
            issue(path, code, reason, base + Math.max(1, line), indent + Math.max(0, column) + 1, code.equals("UNVERIFIED"));
        }

        @NonNull String child(@NonNull String name) {
            return path.isEmpty() ? name : path + "." + name;
        }

        @NonNull Map<String, At> fields() {
            if (!(node instanceof MappingNode map) || !node.getTag().equals(Tag.MAP)) {
                error("EXPECTED_MAP", "需要键值映射");
                return Map.of();
            }
            val result = new LinkedHashMap<String, At>();
            for (val tuple : map.getValue()) {
                val k = tuple.getKeyNode();
                if (!(k instanceof ScalarNode name) || !name.getTag().equals(Tag.STR)) {
                    error("INVALID_KEY", "字段名必须为字符串");
                    continue;
                }
                val value = new At(tuple.getValueNode(), child(name.getValue()), k.getStartMark());
                if (result.putIfAbsent(name.getValue(), value) != null) {
                    value.error("DUPLICATE_KEY", "字段重复 " + name.getValue());
                }
            }
            return result;
        }

        @NonNull List<At> entries() {
            if (!(node instanceof SequenceNode seq) || !node.getTag().equals(Tag.SEQ)) {
                error("EXPECTED_LIST", "需要节点列表");
                return List.of();
            }
            val result = new ArrayList<At>();
            for (val item : seq.getValue()) result.add(new At(item, path + "[" + result.size() + "]", item.getStartMark()));
            return result;
        }

        /** 只向 NI 传普通数据，沿用当前文件的重复键、别名和类型检查。 */
        @Nullable Object evaluatorInput() {
            if (node instanceof MappingNode) {
                val result = new LinkedHashMap<String, Object>();
                fields().forEach((name, child) -> result.put(name, child.evaluatorInput()));
                return result;
            }
            if (node instanceof SequenceNode) {
                val result = new ArrayList<Object>();
                for (val child : entries()) result.add(child.evaluatorInput());
                return result;
            }
            if (node instanceof ScalarNode scalar) {
                val value = scalar.getValue();
                if (node.getTag().equals(Tag.STR)) return value;
                if (node.getTag().equals(Tag.BOOL) && (value.equals("true") || value.equals("false"))) return Boolean.valueOf(value);
                if (node.getTag().equals(Tag.INT) || node.getTag().equals(Tag.FLOAT)) {
                    try {
                        double number = Double.parseDouble(value);
                        if (Double.isFinite(number)) return number;
                    } catch (NumberFormatException ignored) {
                        // 统一在下方报告字段位置。
                    }
                }
            }
            error("INVALID_EVALUATOR", "需要文本、有限数值、布尔值、列表或映射");
            return null;
        }

        @Nullable String string() {
            if (node instanceof ScalarNode scalar && scalar.getTag().equals(Tag.STR) && !scalar.getValue().isBlank()) {
                return scalar.getValue();
            }
            error("EXPECTED_STRING", "需要非空字符串");
            return null;
        }
    }
}
