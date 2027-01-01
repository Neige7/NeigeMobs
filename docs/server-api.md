# NeigeMobs 服务端 API

附属可用 Bukkit 实体查找怪物、请求生成，或为 YAML 注册条件。只涉及多个条件的组合和已有动作调用时，先看 [JavaScript](javascript.md) 的 `ctx.read` 和 `ctx.cast`。

在附属的 `plugin.yml` 里声明 `depend: [NeigeMobs]`。编译时用 `compileOnly` 引用目标平台匹配的 Paper API、NeigeMobs 服务端 JAR 和用到的 Gson 类型。不要把这些依赖打进附属。支持 Folia 时，在适配并验证区域调度后声明 `folia-supported: true`。平台和 Java 版本见[兼容表](compatibility-1201.md)。

## 1.3.0 的统一入口

在附属启用后调用 `NeigeMobsPlugin.getInstance().getApi()`，返回 `pers.neige.mobs.api.NeigeMobsApi`。监听事件还需用 `compileOnly` 引入 NeigeItems，运行时依赖按 `depend: [NeigeMobs, NeigeItems]` 声明。原有 `getMobs()` 等入口仍可使用。

| 需求 | API |
| --- | --- |
| 当前配置 | `revision()`、`mobIds()`、`skillIds()`、`castableSkillIds()`、`spawnerIds()`、`dropTableIds()`、`variableIds()`。返回只读快照，成功重载后重取。没有生效定义时抛出 `NO_ACTIVE_DEFINITIONS` |
| 在本区域操作 | `find(entity)`、`isMob(entity)`、`spawn(type, at)`、`spawn(type, at, level)`。查询和生成可返回空。生成前还需确认区块已经加载 |
| 从 UUID 调度 | `activeIds()` 和 `activeIds(type)` 复制活动索引中的 UUID，包含尚在登记的实例，不含待清除的目标。`runIfReady(plugin, uuid, action)` 返回调度是否受理。执行时已卸载、死亡或未就绪则跳过，不加载区块 |
| 技能与信号 | `cast(entity, skillId, triggerUuid)` 和 `signal(entity, name, senderUuid)`。第三个参数可空。前者在当前区域调用，后者返回是否接受入队 |
| 其他服务 | `mobs()`、`spawners()`、`variables()`、`hasClient(player)`、`reload()` 及下文三个 `kill` 方法 |

主动施法使用 `api` 上下文。只有 `castableSkillIds()` 中的技能可以直接调用。校验覆盖嵌套引用，不能借此伪造同步伤害、濒死或外层已选目标。未知或不兼容的技能、同一实体正在执行技能、根条件未通过、取消或根节点充能不足会返回 `false`。返回 `true` 表示已执行本次调用，命中和延时完成须另行判断。监听器想再次操作同一只怪时，可用下例调度到后续实体刻。先检查调用者权限。

```java
var api = NeigeMobsPlugin.getInstance().getApi();
api.runIfReady(this, uuid, mob -> {
    if (mob.getSnapshot().getType().equals("ruins:sentry")) {
        mob.signal("rally", null);
    }
});
```

## Bukkit 事件

事件位于 `pers.neige.mobs.event`，各具体类有独立的 `HandlerList`。附属实现 `Listener`，在 `onEnable` 调用 `getServer().getPluginManager().registerEvents(this, this)`。实现 `MobEvent` 的事件提供 `getInstance()`、`getEntity()`、`getMobId()` 和 `getUuid()`。只在所属区域使用活实体，跨区域传递 UUID。移除与提交后的通知使用 `getSnapshot()`。不同区域可能同时回调，避免阻塞等待、同步写库及递归触发同一操作。

以下监听器限制哨狼出生等级，并在其死亡提交后记录操作号。使用 `org.bukkit.event.EventHandler`，导入下列两个具体事件。

```java
@EventHandler(ignoreCancelled = true)
public void onSpawn(NeigeMobSpawnEvent event) {
    if (!event.getMobId().equals("ruins:sentry")) return;
    if (event.getLevel() > 10) event.setLevel(10);
}

@EventHandler
public void onSettled(NeigeMobDeathSettledEvent event) {
    if (!event.getSnapshot().getType().equals("ruins:sentry")) return;
    getLogger().info("Settled " + event.getOperationId());
}
```

### 生成、战斗和结算

| 事件 | 时机与可改内容 |
| --- | --- |
| `NeigeMobSpawnEvent` | 创建前。可取消或设正等级。位置为副本。来源为 `DIRECT`、`SUMMON`、`SPAWNER`、`NATURAL` 或 `ENCOUNTER`。有点位时可读 `getSpawnerId()`。取消会释放本次预留 |
| `NeigeMobSpawnedEvent`、`NeigeMobLoadEvent` | 登记通过后的首次活动刻。分别对应新生和恢复，包含复用原 Java 对象的恢复。此前离开世界可能收不到通知 |
| `NeigeMobRemoveEvent` | 实例离开世界。区分 `UNLOAD`、`DESPAWN`、`CLEAR` 和 `DEATH`。勿在此发奖 |
| `NeigeMobInteractEvent`、`NeigeMobTargetChangeEvent` | 前者可取消主手交互。后者通知已接受的目标变化，目标 UUID 可空 |
| `NeigeMobAttackEvent`、`NeigeMobDamageEvent`、`NeigeMobHealEvent` | 先出手方再受击方，治疗单独处理。各自在对应 YAML 拦截前执行。用 `setAmount` 改基础量或取消原事件。后续监听仍可改值 |
| `NeigeMobHurtEvent`、`NeigeMobKillEvent` | 前者报告受击存活后的实际生命变化。后者从击杀者角度报告受害者 UUID 和是否玩家 |
| `NeigeMobDyingEvent` | 已取得死亡预留，在 `dying` 前可用 `setReviveHealth` 和 `setCancelled(true)` 请求复活。默认 1 点，上限为最大生命 |
| `NeigeMobDeathEvent` | 原版确认死亡，致命贡献已记入。可读 `getKillerId()`、`getContributions()` 和 `getOperationId()`。不可取消 |
| `NeigeMobLootEvent` | NM 分配的每份奖励各一次。可取消该份或改数量。物品 1–64，经验 1–32767。经验的 `getItemId()` 为空，公共掉落的 `getRecipientId()` 为空。原版掉落不受影响 |
| `NeigeMobDeathSettledEvent` | 账本提交成功后在死亡位置所属区域通知，携带快照、操作 UUID、贡献、来源点位和坐标。在 NM 额外掉落投放前执行，无额外掉落也能收到 |
| `NeigeMobSpawnerCooldownEvent` | 点位死亡冷却提交后的全局通知。截止值为本次请求的毫秒时间戳，多次死亡可延长冷却 |

**需要提交后发奖时只监听 `NeigeMobDeathSettledEvent`。** 按操作 UUID 去重，勿同时从原版死亡、确认死亡和移除事件发奖。取消成功和管理清除都跳过结算。提交后停服或目标区域不可调度可能丢失通知，重启不补发。该通知不保证物品已生成，也不保证第三方存储写入成功。见[异常关服边界](upgrading.md)。

### 技能、状态和管理

| 事件 | 时机与可改内容 |
| --- | --- |
| `NeigeMobSignalEvent`、`NeigeMobTriggerEvent` | 信号出队时可取消接收。触发器事件在找到匹配的 YAML 绑定时每次分派一次，可跳过本次绑定，不会撤销原版动作 |
| `NeigeMobSkillCastEvent`、`NeigeMobSkillCastEndEvent` | Java、YAML、JS 调用命名技能时，根条件通过后可取消该次调用。调用正常返回时通知结束。不会回滚外层动作或其冷却。延时效果可继续执行 |
| `NeigeMobSkillTargetEvent` | 动作选择实体后可用 `exclude(uuid)` 排除目标或取消整批。不能追加跨区目标。条件计数和坐标选择不经过此事件 |
| `NeigeMobProjectileHitEvent`、`NeigeMobSkillHitEvent` | 技能弹通过免疫检查后可取消本次碰撞效果。后者通知已确认的直接技能或技能弹命中 |
| `NeigeMobAuraEvent` | 每层光环的 `START` 和 `STOP`，包括被替换、到期、驱散和清理 |
| `NeigeMobPhaseChangeEvent`、`NeigeMobLevelChangeEvent`、`NeigeMobThreatChangeEvent` | 阶段或等级保存后，以及发起怪物更新目标仇恨分数后通知。共享表只从发起者通知，容量淘汰和更换整张表不逐项广播 |
| `NeigeMobVariableChangeEvent`、`NeigeMobsVariableChangeEvent` | 前者对应怪物，后者对应玩家、世界、刷怪点或服务端。在写入线程报告内存值变化，空值表示不存在。相同值、失败的条件更新、自然过期和施法局部量不通知 |
| `NeigeMobsClearEvent` | 管理清除已提交并派发移除任务后全局通知一次。UUID 和定义 ID 同时为空表示全部。命中数只统计已加载目标 |
| `NeigeMobsReloadEvent`、`NeigeMobsReloadedEvent` | 命令或 `reload()` 提交前在请求线程可取消，返回 `applied=false`。新定义成功发布后全局通知版本号。启动和离线预演不触发这组事件 |

验证时先取消一次刷怪点生成，下一次应能正常取得名额。再取消一次死亡，确认恢复后仍占用名额且没有额外掉落。再次击杀只应得到一个提交操作号。最后清除另一只怪物，检查清除通知与死亡结算分离。

## 注册条件并在玩家位置生成哨狼

下面的附属入口是 `example.GatePlugin`。启用时注册 `ruins:opening`，停用时撤销该附属注册的技能扩展。`spawnHere` 是示例方法，需由已做权限检查的玩家命令或交互调用。请先确认[哨狼](../server-plugin/src/main/resources/mobs/sentry.yml)及其引用已经加载。注册条件本身不会生成怪物。

```java
package example;

import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.script.SkillExtensions;

public final class GatePlugin extends JavaPlugin {
    @Override
    public void onEnable() {
        SkillExtensions.register(this, "condition", "ruins:opening",
                "Caster is in phase one", true, context -> {
                    var input = context.getInput();
                    context.test(input.has("phase") && input.get("phase").getAsInt() == 1);
                });
    }

    public void spawnHere(Player player) {
        player.getScheduler().run(this, task -> {
            var nm = NeigeMobsPlugin.getInstance();
            if (nm == null || !nm.isEnabled() || !player.isOnline()) return;
            var instance = nm.getMobs().spawn("ruins:sentry", player.getLocation());
            if (instance == null) {
                getLogger().warning("Spawn rejected for ruins:sentry");
                return;
            }
            getLogger().info("Spawned " + instance.getSnapshot().getUuid());
        }, null);
    }

    @Override
    public void onDisable() {
        SkillExtensions.release(this);
    }
}
```

玩家调度器跟随玩家当前所在区域。若玩家在执行前离开，空的退出回调表示无需清理额外状态。生成固定坐标的怪物时，改用 `Bukkit.getRegionScheduler()` 调度到落点，重新检查世界、有效高度和区块加载状态。不要从异步线程直接读取实体。

## 验证附属是否接入

将下列单个条件节点保存为 `plugins/NeigeMobs/drafts/opening.yml`。运行 `/neigemobs describe` 检查 `extensions` 中的 `condition/ruins:opening`，再执行 `/neigemobs check condition opening hurt`。

```yaml
# 使用 Java 条件节点。
type: extension
# 对应注册信息。
params:
  # 扩展 ID。
  id: ruins:opening
```

附属在 NeigeMobs 之后启用。初次读取定义时扩展可能尚未注册。此时会出现 `unverified`，缺少处理器的节点无法执行。待附属启动后重新检查。把片段作为列表项替换[半血反击](../server-plugin/src/main/resources/skills/half-health.yml)里第一条 `phase` 条件，保留第二条 `health-crossing`，运行 `/neigemobs check`、`/neigemobs reload`。用 `/neigemobs preview ruins:guardian half-health` 检查第一次越线反击、回血后再次越线不反击。撤掉附属前先恢复原条件并重载。

注册键由类别和命名空间 ID 组成。同类同 ID 重复注册抛出 `DUPLICATE_EXTENSION`。单独撤销时关闭 `register` 返回的 `AutoCloseable`。批量撤销用注册时的同一个对象调用 `SkillExtensions.release`。示例用插件实例作为所有者。`true` 表示允许预演调用处理器，只有不依赖真实世界且无外部副作用的实现才应打开。`context.getInput()` 提供本次输入的 JSON 副本，`getArgument()` 返回可选的 `params.argument`。不同区域可同时执行处理器，避免在共享字段中保留本次调用的数据。

| 类别 | 如何提交结果 |
| --- | --- |
| `condition`、`filter` | 用 `context.test(boolean)` 返回布尔值。过滤器的 `target` 是当前候选 |
| `selector` | 用 `select(List<UUID>)` 返回至多 128 个上下文内的实体，或用 `position(x, y, z)` 返回坐标 |
| `action` | 用 `submit(name, target, value)` 提交至多 64 个受支持的命令，例如 `context.submit("set-phase", context.getInput().get("caster").getAsString(), 2)`。该接口的值参数是 `Number`，不能直接提交字符串技能名 |

## 映射参数扩展

从 1.5.0 起，动作、选择器、条件和过滤器可以用 `SkillExtensions.registerMap` 注册。原有 `register` 接口仍接收文本。每个类别和 ID 只注册一次，两个接口共享注销、预演和重载检查。AI 目标继续使用自己的接口。

用 `/neigemobs describe` 查看 `extensions[].argument`。类型为 `map` 的节点把 `params.argument` 写成 YAML 映射，省略时传空表。类型为 `text` 的节点传非空文本，省略时传 null。类型不匹配会出现 `EXTENSION_ARGUMENT`，请先检查再重载。未注册的扩展仍显示 `unverified`。

`MapHandler.validate(argument, inputs)` 和 `MapHandler.run(context, argument)` 共享定义编译时生成的只读映射。键是字符串，值可以是文本、十进制整数（Long）、有限小数（Double）、布尔值、列表或下一级映射。嵌套容器同样只读。运行时用 `context.getInput()` 读取当前实体与输入，`context.getArgument()` 在映射回调中为 null。

以下条件在点数达到下限时通过。在附属的 `onLoad` 中注册，停用时用 `SkillExtensions.release(this)` 注销。示例使用 `java.util.Map`、`java.util.Set`、`lombok.NonNull` 和 `lombok.val`。

```java
SkillExtensions.registerMap(this, "condition", "ruins:minimum", "Minimum roll", true,
        new SkillExtensions.MapHandler() {
            @Override public void validate(@NonNull Map<String, Object> argument, @NonNull Set<String> inputs) {
                if (!(argument.get("minimum") instanceof Number) || !inputs.contains("roll"))
                    throw new IllegalArgumentException("minimum and inputs.roll are required");
            }
            @Override public void run(SkillExtensions.@NonNull Context context, @NonNull Map<String, Object> argument) {
                val inputs = context.getInput().getAsJsonObject("inputs");
                val roll = inputs == null ? null : inputs.get("roll");
                context.test(roll != null && roll.isJsonPrimitive() && roll.getAsJsonPrimitive().isNumber()
                        && roll.getAsDouble() >= ((Number) argument.get("minimum")).doubleValue());
            }
        });
```

```yaml
# 使用 Java 条件扩展。
type: extension
# 每次执行时提供的输入。
inputs:
  # 本次点数。
  roll:
    # 示例使用固定值。
    type: literal
    # 固定值参数。
    params:
      # 测试点数。
      value: 8
# 扩展标识与固定参数。
params:
  # 与注册 ID 一致。
  id: ruins:minimum
  # 附属声明使用映射。
  argument:
    # 达到该点数时条件通过。
    minimum: 5
```

把下限设为 9 时条件为假。把整项 `argument` 改成字符串时应拒绝发布，保留先前定义。

## 校验技能扩展参数

从 1.4.0 起，`SkillExtensions.Handler` 提供默认空实现 `default void validate(@Nullable String argument, @NonNull Set<String> inputs) {}`。`register` 和 `run` 的签名不变，上面的 lambda 仍可使用。`action`、`selector`、`condition` 和 `filter` 的 `extension` 节点支持此校验。`goal` 仍由 AI 目标接口处理。

- `argument` 是 `params.argument` 的原文，省略时为 `null`。`inputs` 是当前节点声明的输入名的只读集合。校验时只检查格式和引用，不展开变量、不执行 `run`、不访问实体。实际值在执行时从 `context.getInput()` 读取。
- 编译末尾检查外部引用时调用 `validate`。异步重载在负责发布的线程执行这一步，插件的 `reloadDefinitions()` 使用全局区域调度器。`DefinitionCompiler.checkNode` 在调用线程同步检查。校验可能早于附属的 `onEnable`，不要依赖启用后才有的状态。
- 即使 `preview=false`，编译时也会校验已注册的处理器。预演仍不能执行该处理器。未注册的扩展标为 `unverified`，请在附属注册后重新检查。

将以下方法加入上面的 `GatePlugin`，在首次编译前注册第二个条件。它要求参数指向本节点声明的一个输入，施法时才将输入值与当前阶段比较。已有的 `onDisable` 会一并注销两个条件。

```java
@Override
public void onLoad() {
    SkillExtensions.register(this, "condition", "ruins:phase-is",
            "Compare the caster phase with a named input", false, new SkillExtensions.Handler() {
        @Override
        public void validate(String argument, java.util.Set<String> inputs) {
            if (argument == null || !inputs.contains(argument))
                throw new IllegalArgumentException("Expected an input name declared on this node");
        }

        @Override
        public void run(SkillExtensions.Context context) {
            var key = context.getArgument();
            var data = context.getInput();
            var fields = data.getAsJsonObject("inputs");
            var expected = key == null || fields == null ? null : fields.get(key);
            context.test(expected != null && expected.isJsonPrimitive()
                    && expected.getAsJsonPrimitive().isNumber()
                    && data.has("phase") && data.get("phase").isJsonPrimitive()
                    && data.get("phase").getAsInt() == expected.getAsDouble());
        }
    });
}
```

将以下片段保存为 `plugins/NeigeMobs/drafts/phase-is.yml`，重启加载附属后运行 `/neigemobs check condition phase-is hurt`。

```yaml
# 使用附属提供的条件。
type: extension
# 指定扩展和参数。
params:
  # 检查施法者阶段的扩展。
  id: ruins:phase-is
  # 本节点声明的输入名。
  argument: expected
# 条件执行时读取的输入。
inputs:
  # 期望阶段。
  expected:
    # 使用固定数值。
    type: literal
    # 固定值参数。
    params:
      # 阶段编号。
      value: 1
```

把 `argument` 改为 `missing` 再检查。示例抛出的 `IllegalArgumentException` 会产生 `EXTENSION_ARGUMENT`，定位到 `params.argument`。删除这一项时，诊断指向 `params.id`。恢复 `expected` 后重新检查。草稿不参与重载。正式定义出现同样的错误时，重载返回 `applied: false`，原定义继续生效。

## 访问当前实例

下表的 `nm` 是启用中的 `NeigeMobsPlugin.getInstance()`。实体操作在所属区域执行。跨区域或延后处理时传递 UUID 和不可变数据，回到实体调度器后用当前实体重新查找。区块卸载、实体移除或插件停用后丢弃旧引用。

| 操作 | 入口与失败边界 |
| --- | --- |
| 查找 | `nm.getMobs().find(entity)` 可能返回 `null`，跨区域查询生物会抛出 `FOREIGN_REGION`。用 `instance.getMob()` 取得任意物种的 Bukkit `Mob`，用 `getSnapshot()` 读取 UUID、定义 ID、阶段与等级 |
| 生成 | `spawn(type, location, level)` 可传 `null` 沿用配置等级。未知定义或插入被拒返回 `null`。无效等级、错误区域或未加载的坐标会抛出异常 |
| 玩法 | `instance.setPhase(2)` 保存阶段并通知观察者。`instance.signal("rally", senderUuid)` 返回是否接受入队。`getParentId()`、`getOwnerId()` 与 `getChildren()` 分别查询直接父代、主人和子代 |
| 刷怪点 | 在点位所属区域调用 `nm.getMobs().getSpawners().request("ruins:post")`，检查 `reason()` 和可空的 `entity()`。先按[刷新](spawning.md)启用点位 |
| 变量 | 怪物用 `instance.getVariables()`。玩家先查 `nm.getVariables().playerState(player)`，得到 `VariableSet.State.READY` 后再调用 `nm.getVariables().player(player)`，处理期间状态变化导致的异常。重登后重取。见[变量](state-and-variables.md) |
| 校验和重载 | `nm.getDefinitions().check("condition", "hurt", yaml)` 检查单个片段。`nm.reloadDefinitions()` 返回 `CompletableFuture<JsonObject>`，完成后检查 `status`、`applied` 与 `active-revision`。已有重载时会返回 `BUSY`。不要阻塞区域线程等待完成 |
| 客户端 | `nm.hasClient(player)` 查询本次连接握手，`nm.getLinks().isViewReady(player)` 查询状态同步。模型和动画由 [NeigeEngine](client-effects.md) 单独处理 |

## 清除怪物

附属先校验调用者权限。以下三个调用各自独立，均返回 `CompletableFuture<Integer>`，可以跨区域发起，无需持有 Bukkit 实体。

| 目标 | 调用 |
| --- | --- |
| 单个 UUID | `nm.getMobs().kill(uuid)` |
| NM 定义 ID | `nm.getMobs().killType("ruins:sentry")` |
| 本后端全部 NM 怪物 | `nm.getMobs().killAll()` |

成功完成时，账本变更已提交，已加载的目标已交给各自的实体调度器。返回值是新标记的已加载目标数，实际移除会分批执行。存储或调度失败时 future 异常完成。类型格式无效会直接抛出 `IllegalArgumentException`。无需等待区块加载，也不要在区域线程上阻塞等待 future。

需要保留新一批怪物时，在成功回调中调度到生成位置的区域，再调用 `spawn`。清除范围和刷怪点行为见[清除命令](getting-started.md)。备份和回退时保持世界与 `deaths.sqlite` 一致。

### 1.2.1 的时序

正常卸载发生在原版死亡开始前时，撤销该次预留。即使是同一个 Java 实例，重新进入世界时也须等待存活登记核对。旧回调不能解冻新一轮预留。检查 `ledgerStatus()` 的 `lives` 和 `life-limit`，容量已满时 `spawn` 返回 `null`，已有怪物可继续恢复和结算。

`MobService.isLedgerReady()` 表示账本可用，`ledgerStarted()` 可用于安排启动后的工作。回调不保证区域归属。请勿在主线程或区域线程等待 Future。

`spawn` 仍同步返回已插入世界的实例，刷怪点 `request` 返回相应 UUID。出生提交前实例受保护。请在实体调度器上确认实例仍有效且 `MobInstance.isReady()` 为真，再施加伤害。账本不可用时生成可返回 `null`，已插入的待确认实例暂停活动。死亡预留与取消恢复也可跨刻。不能在 `damage()` 返回时推断已发奖或已释放名额。

管理清除等待已取得预留的死亡结束，清除先取得目标时阻止其再申请死亡。清除 Future 在账本提交且已调度移除时完成。受保护的旧怪不计入新生，清除后再生成同类型会使用新标记。

## 自定义 AI、导航与属性

这些注册表都从 `nm.getMobs()` 取得。用已启用的插件实例注册，保存返回的 `AutoCloseable`，在不再需要时关闭并处理关闭异常。NeigeMobs 也会在收到附属停用事件时释放相关注册。重新启用后重新注册。

- `getGoals().register(plugin, id, description, handler)` 对应 `ai.goals` 中的 `type: extension`。回调从 `context.getMob()` 取得 `MobInstance`，用 `getArgument()` 读可选参数。调度规则见 [AI 目标](ai-goals.md)。
- `getNavigation().register(plugin, id, navigator)` 注册寻路器。`move(mob, destination, speed)` 返回是否接手，`stop(mob)` 收回移动。跨世界、跨区域或未加载的目的地会被 `instance.navigate` 拒绝。
- `getAttributes().register(plugin, type, name, calculator)` 按怪物定义 ID 和属性名独占注册。计算器接收实例、名称、基础值和原版结果的 `DoubleSupplier`。若依赖的附属数值发生变化，用 `instance.invalidateAttribute(name)` 标记重新计算。详见[属性与等级](attributes-and-levels.md)。
