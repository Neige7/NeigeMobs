package pers.neige.mobs.script;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import javax.script.Compilable;
import javax.script.CompiledScript;
import javax.script.ScriptEngine;
import javax.script.ScriptException;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NonNull;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import pers.neige.neigeitems.libs.nashorn.api.scripting.JSObject;
import pers.neige.neigeitems.libs.nashorn.api.scripting.NashornException;
import pers.neige.neigeitems.libs.nashorn.api.scripting.NashornScriptEngineFactory;
import pers.neige.neigeitems.libs.nashorn.api.tree.CompilationUnitTree;
import pers.neige.neigeitems.libs.nashorn.api.tree.ExpressionStatementTree;

/** 每个定义版本按权限分离编译环境。只向默认脚本传 JSON，执行结果先校验再提交。 */
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public final class ScriptProgram {
    private static final @NonNull String HEADER = """
              'use strict';
              const ctx = JSON.parse(input);
              if (!ctx.children) ctx.children = [];
              if (!ctx.targets) ctx.targets = [];
              if (ctx.inputs) ctx.read = function(key) { return ctx.inputs[key]; };
              const commands = [];
              ctx.offset = function(x,y,z) {
                return [ctx.origin[0]+x,ctx.origin[1]+y,ctx.origin[2]+z];
              };
              function emit(name, target, value) {
                if (commands.length >= 64) throw new Error('ACTION_LIMIT');
                commands.push([name,target,value]);
              }
              ctx.setPhase = function(value) { emit('set-phase',ctx.caster,value); ctx.phase = value; };
              ctx.setLevel = function(value) { emit('set-level',ctx.caster,value); ctx.level = value; };
              ctx.damage = function(id,value) { emit('damage',id,value); };
              ctx.heal = function(id,value) { emit('heal',id,value); };
              ctx.signal = function(id,name) { emit('signal',id,name); };
              ctx.particle = function(id,point) { emit('particle',id,Array.prototype.slice.call(arguments,1)); };
              ctx.sound = function(id,point) { emit('sound',id,Array.prototype.slice.call(arguments,1)); };
              ctx.addThreat = function(id,value) { emit('threat',id,value); };
              ctx.setTarget = function(id) { emit('set-target',id,null); };
              ctx.setVariable = function(key,value) { emit('set-variable',key,value); };
              ctx.setValue = function(key,value) { emit('set-value',key,value); };
              ctx.addVariable = function(key,value) { emit('add-variable',key,value); };
              ctx.removeVariable = function(key) { emit('remove-variable',key,null); };
              ctx.cancel = function() { emit('cancel',null,null); };
            """;
    private static final @NonNull String FOOTER = """

              );
              return JSON.stringify({type:typeof answer, result:answer, actions:commands});
            })
            """;
    private final @NonNull List<CompiledScript> scripts;
    private final @NonNull ArrayBlockingQueue<Integer> available;
    @Getter private final boolean trusted;
    @Getter private final @NonNull String location;
    private final JSObject @Nullable [] functions;
    /** 当前 API 动作中可调用的静态技能，值为首次调用在脚本中的字符偏移。 */
    @Getter private final @NonNull Map<String, Integer> casts;
    @Getter private final @NonNull ContextReads contextReads;

    /** 按脚本实际引用构建战斗实体快照和刷新人数快照。 */
    public record ContextReads(boolean parent, boolean owner, boolean children, boolean selection,
                               boolean highestThreat, boolean currentTarget, boolean player, boolean spawnerPlayers) {
        public static final @NonNull ContextReads ALL = new ContextReads(true, true, true, true, true, true, true, true);

        /** 旧构造器未记录刷新字段，保留完整人数。 */
        public ContextReads(boolean parent, boolean owner, boolean children, boolean selection,
                            boolean highestThreat, boolean currentTarget, boolean player) {
            this(parent, owner, children, selection, highestThreat, currentTarget, player, true);
        }

        private ContextReads(@NonNull Set<String> fields) {
            this(fields.contains("parent"), fields.contains("owner"), fields.contains("children"),
                    fields.contains("targets") || fields.contains("selected") || fields.contains("targetCount"),
                    fields.contains("highestThreat"), fields.contains("currentTarget"), fields.contains("isPlayer"),
                    fields.contains("players"));
        }
    }

    /** 保留直接传入完整脚本的旧入口，只有经过 API 语法检查的函数可以复用。 */
    public ScriptProgram(@NonNull List<CompiledScript> scripts, @NonNull ArrayBlockingQueue<Integer> available,
                         boolean trusted, @NonNull String location) {
        this(scripts, available, trusted, location, null, Map.of(), ContextReads.ALL);
    }

    public static @NonNull Map<String, Object> describe() {
        return Map.of("reads", ApiSyntax.READS, "action-methods", ApiSyntax.WRITES,
                "max-commands", 64, "max-targets", 128,
                "modes", List.of("api", "java"), "java-preview", "unverified",
                "position", "ctx.offset(x,y,z)", "input", "ctx.read('name')", "binding", "ctx",
                "effects", Map.of("particle", "ctx.particle(id,point[,count=1,horizontal=0,vertical=0,speed=0])",
                        "sound", "ctx.sound(id,point[,volume=1,pitch=1])",
                        "audience", "只发给选中玩家，无选取上下文时发给追踪施法者的玩家",
                        "point", "技能原点所在世界，每轴偏移限正负 32 格",
                        "id", "当前服 minecraft: 原版无附加数据粒子或非音乐音效"));
    }

    // Nashorn 的 JSON 等内置对象会延迟初始化，同一个引擎不能并发进入。
    private static final class Engines {
        private final @NonNull List<ScriptEngine> engines = new ArrayList<>();
        private final @NonNull ArrayBlockingQueue<Integer> available;

        Engines(boolean trusted) {
            int count = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors()));
            available = new ArrayBlockingQueue<>(count);
            val loader = ScriptProgram.class.getClassLoader();
            val factory = new NashornScriptEngineFactory();
            for (int i = 0; i < count; i++) {
                engines.add(trusted ? factory.getScriptEngine(new String[]{"--language=es6"}, loader)
                        : factory.getScriptEngine(new String[]{"--language=es6", "--no-java", "--no-syntax-extensions"}, loader, name -> false));
                available.add(i);
            }
        }
    }

    public static final class Factory {
        private @Nullable Engines api;
        private @Nullable Engines java;
        @Getter private int line;

        public @NonNull ScriptProgram compile(@NonNull String category, boolean trusted, @NonNull String source,
                                              @NonNull CompilationUnitTree tree, @NonNull String file, int firstLine)
                throws ScriptException {
            return compile(category, trusted, source, tree, file, firstLine, Set.of());
        }

        public @NonNull ScriptProgram compile(@NonNull String category, boolean trusted, @NonNull String source,
                                              @NonNull CompilationUnitTree tree, @NonNull String file, int firstLine,
                                              @NonNull java.util.Set<String> inputs) throws ScriptException {
            line = 1;
            if (source.length() > 8192 || tree.getSourceElements().size() != 1
                    || !(tree.getSourceElements().get(0) instanceof ExpressionStatementTree expression)) {
                throw new IllegalArgumentException("JS_EXPRESSION 需要单个表达式或 IIFE，最多 8192 字符");
            }
            int returned = 1;
            Map<String, Integer> casts = Map.of();
            var contextReads = ContextReads.ALL;
            if (!trusted) {
                val syntax = new ApiSyntax(category.equals("action"), inputs);
                try {
                    syntax.check(expression, source);
                    returned = syntax.returned;
                    if (!syntax.casts.isEmpty()) casts = Collections.unmodifiableMap(syntax.casts);
                    contextReads = new ContextReads(syntax.reads);
                } finally {
                    line = syntax.line;
                }
            }
            if (trusted && java == null) java = new Engines(true);
            if (!trusted && api == null) api = new Engines(false);
            val pool = trusted ? java : api;
            val programs = new ArrayList<CompiledScript>();
            val wrapped = (trusted ? "(function () {\n" : "(function (input) {\n") + HEADER
                    + (casts.isEmpty() ? "" : "ctx.cast = function(skill) { emit('cast',null,skill); };\n")
                    + "const answer = (\n" + source.stripTrailing().replaceFirst(";$", "") + FOOTER + (trusted ? "()" : "");
            for (val engine : pool.engines) programs.add(((Compilable) engine).compile(wrapped));
            return new ScriptProgram(List.copyOf(programs), pool.available, trusted, file + ":" + (firstLine + returned - 1),
                    trusted ? null : new JSObject[programs.size()], casts, contextReads);
        }
    }

    public @NonNull JsonObject execute(@NonNull JsonObject input, boolean preview) {
        if (trusted && preview) throw new UnsupportedOperationException("JAVA_UNVERIFIED " + location);
        val index = available.poll();
        if (index == null) throw new IllegalStateException("JS_BUSY " + location);
        try {
            val script = scripts.get(index);
            final String result;
            if (functions == null) {
                val bindings = script.getEngine().createBindings();
                bindings.put("input", input.toString());
                result = (String) script.eval(bindings);
            } else {
                // 引擎由整个定义版本的队列独占。只缓存函数，input、ctx 和命令队列始终属于本次调用。
                var function = functions[index];
                if (function == null) functions[index] = function = (JSObject) script.eval();
                result = (String) function.call(null, input.toString());
            }
            if (result.length() > 65536) throw new IllegalArgumentException("JS_OUTPUT_LIMIT " + location);
            return JsonParser.parseString(result).getAsJsonObject();
        } catch (ScriptException | NashornException ex) {
            throw new IllegalArgumentException("JS_RUNTIME " + location + " " + ex.getMessage(), ex);
        } finally {
            available.add(index);
        }
    }
}
