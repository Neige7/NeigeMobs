package pers.neige.mobs.script;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.NonNull;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import pers.neige.neigeitems.libs.nashorn.api.tree.*;

/** 只接受有限表达式和立即调用。禁止自由全局变量、动态属性和任意函数调用。 */
final class ApiSyntax {
    static final @NonNull List<String> READS = List.of("caster", "trigger", "target", "highestThreat",
            "currentTarget", "origin", "phase", "level", "healthBefore", "healthAfter", "maxHealth", "isPlayer",
            "eventAmount", "damageCause", "targets", "selected", "targetCount",
            "event", "signalName", "parent", "owner", "children", "spawner", "world", "live", "waiting", "reserved", "capacity", "cost",
            "players", "spawnLevel");
    static final @NonNull List<String> WRITES = List.of("damage", "heal", "setPhase", "setTarget", "addThreat",
            "setVariable", "setValue", "addVariable", "removeVariable", "setLevel", "signal", "cancel",
            "cast", "particle", "sound");
    private static final @NonNull Set<String> MATH = Set.of("abs", "floor", "ceil", "round", "min", "max", "sqrt", "sin", "cos");
    private static final @NonNull Set<String> WITHOUT_TARGET = Set.of("offset", "setPhase", "setLevel",
            "setVariable", "setValue", "addVariable", "removeVariable", "cancel", "particle", "sound");
    final @NonNull Set<String> reads = new HashSet<>();
    private final @NonNull Set<String> locals = new HashSet<>();
    private final boolean action;
    private final @NonNull Set<String> inputs;
    final @NonNull Map<String, Integer> casts = new LinkedHashMap<>();
    private int nodes;
    int line = 1;
    int returned = 1;

    ApiSyntax(boolean action) {
        this(action, Set.of());
    }

    ApiSyntax(boolean action, @NonNull Set<String> inputs) {
        this.action = action;
        this.inputs = inputs;
    }

    void check(@NonNull Tree node, @NonNull String source) {
        visit(node, source, 0);
    }

    private static @NonNull Tree unwrap(@NonNull Tree tree) {
        while (tree instanceof ParenthesizedTree p) tree = p.getExpression();
        return tree;
    }

    private void visit(@Nullable Tree node, @NonNull String source, int depth) {
        if (node == null) return;
        line = 1;
        for (int i = 0; i < node.getStartPosition() && i < source.length(); i++) if (source.charAt(i) == '\n') line++;
        if (++nodes > 512 || depth > 48) throw new IllegalArgumentException("JS_LIMIT 脚本超过 512 个节点或 48 层");
        int next = depth + 1;
        if (node instanceof ExpressionStatementTree expr) visit(expr.getExpression(), source, next);
        else if (node instanceof BlockTree block) block.getStatements().forEach(it -> visit(it, source, next));
        else if (node instanceof ReturnTree ret) {
            returned = line;
            visit(ret.getExpression(), source, next);
        } else if (node instanceof IfTree branch) {
            visit(branch.getCondition(), source, next);
            visit(branch.getThenStatement(), source, next);
            visit(branch.getElseStatement(), source, next);
        } else if (node instanceof VariableTree variable && (variable.isLet() || variable.isConst())
                && variable.getBinding() instanceof IdentifierTree name && !Set.of("ctx", "Math", "Error", "input", "commands",
                        "emit", "answer", "Java", "Packages", "JSON", "undefined").contains(name.getName())) {
            visit(variable.getInitializer(), source, next);
            locals.add(name.getName());
        } else if (node instanceof FunctionCallTree call) {
            val fn = unwrap(call.getFunctionSelect());
            if (fn instanceof MemberSelectTree cast && cast.getExpression() instanceof IdentifierTree context
                    && context.getName().equals("ctx") && cast.getIdentifier().equals("cast")) {
                if (!action || call.getArguments().size() != 1 || !(call.getArguments().get(0) instanceof LiteralTree key)
                        || !(key.getValue() instanceof String skill)) {
                    throw new IllegalArgumentException("JS_CAST 仅动作可用 ctx.cast，需要一个技能 ID 字符串字面量");
                }
                casts.putIfAbsent(skill, (int) call.getStartPosition());
                return;
            }
            if (fn instanceof MemberSelectTree read && read.getExpression() instanceof IdentifierTree context
                    && context.getName().equals("ctx") && read.getIdentifier().equals("read")) {
                if (call.getArguments().size() != 1 || !(call.getArguments().get(0) instanceof LiteralTree key)
                        || !(key.getValue() instanceof String name) || !inputs.contains(name)) {
                    throw new IllegalArgumentException("JS_INPUT ctx.read 需要一个已声明的输入名字符串");
                }
                return;
            }
            if (fn instanceof FunctionExpressionTree body && body.getName() == null && !body.isGenerator() && !body.isArrow()
                    && body.getParameters().isEmpty() && call.getArguments().isEmpty() && depth <= 2) {
                visit(body.getBody(), source, next);
                return;
            }
            if (!(fn instanceof MemberSelectTree member && member.getExpression() instanceof IdentifierTree obj
                    && (obj.getName().equals("ctx") && (member.getIdentifier().equals("offset")
                            || action && WRITES.contains(member.getIdentifier()))
                    || obj.getName().equals("Math") && MATH.contains(member.getIdentifier())))) {
                throw new IllegalArgumentException("JS_ACCESS 仅允许直接调用已声明的 ctx 和 Math 方法");
            }
            // 目标可以来自输入或字面量。实体命令仍须按完整快照校验，新增方法也默认保留这个范围。
            if (obj.getName().equals("ctx") && !WITHOUT_TARGET.contains(member.getIdentifier())) reads.addAll(READS);
            call.getArguments().forEach(it -> visit(it, source, next));
        } else if (node instanceof ThrowTree statement && statement.getExpression() instanceof NewTree creation
                && creation.getConstructorExpression() instanceof FunctionCallTree call
                && call.getFunctionSelect() instanceof IdentifierTree id && id.getName().equals("Error")) {
            call.getArguments().forEach(it -> visit(it, source, next));
        } else if (node instanceof BinaryTree binary) {
            visit(binary.getLeftOperand(), source, next);
            visit(binary.getRightOperand(), source, next);
        } else if (node instanceof UnaryTree unary && Set.of("LOGICAL_COMPLEMENT", "UNARY_MINUS", "UNARY_PLUS", "BITWISE_COMPLEMENT")
                .contains(unary.getKind().name())) visit(unary.getExpression(), source, next);
        else if (node instanceof ConditionalExpressionTree condition) {
            visit(condition.getCondition(), source, next);
            visit(condition.getTrueExpression(), source, next);
            visit(condition.getFalseExpression(), source, next);
        } else if (node instanceof ArrayLiteralTree array) array.getElements().forEach(it -> visit(it, source, next));
        else if (node instanceof ParenthesizedTree p) visit(p.getExpression(), source, next);
        else if (node instanceof MemberSelectTree member && member.getExpression() instanceof IdentifierTree obj
                && "ctx".equals(obj.getName()) && READS.contains(member.getIdentifier())) reads.add(member.getIdentifier());
        else if (node instanceof IdentifierTree id && (locals.contains(id.getName()) || id.getName().equals("undefined"))) return;
        else if (node instanceof LiteralTree) return;
        else throw new IllegalArgumentException("JS_ACCESS 默认模式不支持 " + node.getKind());
    }
}
