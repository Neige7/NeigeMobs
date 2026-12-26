# NeigeMobs 服务端 API

附属可用 Bukkit 实体查找怪物、请求生成，或为 YAML 注册条件。只涉及多个条件的组合和已有动作调用时，先看 [JavaScript](javascript.md) 的 `ctx.read` 和 `ctx.cast`。

在附属的 `plugin.yml` 里声明 `depend: [NeigeMobs]`。编译时用 `compileOnly` 引用目标平台匹配的 Paper API、NeigeMobs 服务端 JAR 和用到的 Gson 类型。不要把这些依赖打进附属。支持 Folia 时，在适配并验证区域调度后声明 `folia-supported: true`。平台和 Java 版本见[兼容表](compatibility-1201.md)。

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
