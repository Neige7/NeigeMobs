package pers.neige.mobs.definition;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.val;

/** 仅对显式声明 inputs 的文本解析一次。替换值不再作为模板求值。 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class TextTemplate {
    private static final @NonNull Pattern SLOT = Pattern.compile("\\{([^{}]*)}");
    private final @NonNull List<String> literals;
    private final @NonNull List<String> keys;

    public static @NonNull TextTemplate compile(@NonNull String source, @NonNull Set<String> inputs) {
        val literals = new ArrayList<String>();
        val keys = new ArrayList<String>();
        val matcher = SLOT.matcher(source);
        int end = 0;
        while (matcher.find()) {
            val name = matcher.group(1);
            if (!inputs.contains(name)) throw new IllegalArgumentException("未声明的文本输入 " + name);
            literals.add(source.substring(end, matcher.start()));
            keys.add(name);
            end = matcher.end();
        }
        literals.add(source.substring(end));
        for (val literal : literals) {
            if (literal.contains("{") || literal.contains("}")) throw new IllegalArgumentException("输入占位符的花括号不匹配");
        }
        return new TextTemplate(literals, keys);
    }

    public @NonNull String render(@NonNull Map<String, Object> values) {
        val text = new StringBuilder(literals.get(0));
        for (int i = 0; i < keys.size(); i++) {
            val value = values.get(keys.get(i));
            if (value instanceof Double n && n == n.longValue()) text.append(n.longValue());
            else if (value != null) text.append(value);
            text.append(literals.get(i + 1));
        }
        return text.toString();
    }
}
