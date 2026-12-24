# 用 JavaScript 写条件、选择器和技能

在[技能](skill-system.md)的动作、条件、选择器或过滤器位置写 `type: js`，脚本放在 `params.content`。默认 `mode: api` 使用服务端 Nashorn 和当前调用的 `ctx` 快照。简单表达式直接写，声明 `const` 或 `let` 时用无参立即执行函数包裹。

## 首次降到半血时反击

新建 `mobs/retaliator.yml`。条件检查本次血线，选择器取最高仇恨者，没有仇恨目标时退到触发者。过滤器只保留玩家。最后的脚本动作先切阶段，再让原生技能处理伤害。

```yaml
# 反击守卫。
tutorial:retaliator:
  # 使用铁傀儡。
  type: iron-golem
  # 生命上限 100。
  params: {max-health: 100}
  # 绑定受伤事件。
  skills:
    # 结算后检查。
    - trigger: hurt
      # 把选中对象交给子技能。
      type: with-targets
      # 脚本条件。
      conditions:
        # 返回布尔值。
        - type: js
          # 声明需要的输入。
          inputs:
            # 读取阶段。
            stage: {type: context, params: {property: phase}}
          # 条件参数。
          params:
            # 从高于半血降到半血或以下。
            content: |-
              (function() {
                const half = ctx.maxHealth / 2;
                return ctx.read("stage") === 1 && ctx.healthBefore > half && ctx.healthAfter <= half;
              })()
      # 选一个目标。
      selector:
        # 脚本选择器返回编号数组。
        type: js
        # 有最高仇恨者就优先选它。
        params: {content: "[ctx.highestThreat || ctx.trigger]"}
      # 筛选返回的实体。
      filters:
        # 逐候选检查。
        - type: js
          # 只保留玩家并排除自己。
          params: {content: "ctx.isPlayer && ctx.target !== ctx.caster"}
      # 有效目标存在时执行。
      actions:
        # 只有动作能提交命令。
        - type: js
          # 动作参数。
          params:
            # 调用顺序决定子技能看到的阶段。
            content: |-
              (function() {
                ctx.setPhase(2);
                ctx.cast("tutorial:counterattack");
              })()
```

新建 `skills/counterattack.yml`。这里的 `selected` 沿用外层选中的目标。

```yaml
# 可复用的反击技能。
tutorial:counterattack:
  # 发起原版伤害。
  type: damage
  # 基础伤害 4 点。
  params: {amount: 4}
  # 确认阶段已切换。
  conditions:
    # 第二阶段。
    - {type: phase, params: {equals: 2}}
  # 复用已选中的玩家。
  selector: {type: selected}
```

先运行 `/neigemobs check`，成功后重载并执行 `/neigemobs spawn tutorial:retaliator`。让一名生存玩家独自把守卫从 50 点以上打至 50 点或以下，保留守卫生命。应触发一次 4 点基础伤害的反击，实际扣血仍看护甲与[战斗结算](combat-events.md)。继续攻击不会反复触发。若最高仇恨者是非玩家，过滤后无人入选，阶段也不会改变。

## 不同节点返回什么

| 位置 | 返回约定 |
| --- | --- |
| `conditions` | 返回布尔值。`true` 才能继续，数字 1 不能代替它。 |
| `filters` | 每个候选执行一次，返回布尔值。`ctx.target` 是候选 UUID，`ctx.isPlayer` 判断候选是否为玩家。 |
| 实体 `selector` | 返回至多 128 项的 UUID 数组，例如 `[ctx.trigger]`、`ctx.children` 或 `ctx.targets`。跳过空值、按原顺序去重，提交时再核对。 |
| 位置 `selector` | 返回 `ctx.origin` 或 `ctx.offset(0, 1, 0)`。同一世界，每轴离原点最多 32 格。 |
| 动作 | 通过 `ctx` 提交命令，返回 `undefined`。没有显式返回值的立即执行函数即可。 |

## 读取快照

- `ctx.caster`、`ctx.trigger`、`ctx.currentTarget`、`ctx.highestThreat`、`ctx.parent` 和 `ctx.owner` 提供 UUID 字符串或空值，`ctx.children` 是直接子代 UUID 数组。`ctx.origin` 是三个坐标。实体命令只能引用本次上下文中已有的 UUID。
- `ctx.event`、`ctx.signalName` 表示事件与信号名。`ctx.healthBefore`、`ctx.healthAfter`、`ctx.maxHealth`、`ctx.phase`、`ctx.level` 表示生命快照、阶段与等级。结算中的条件还可读 `ctx.eventAmount` 和 `ctx.damageCause`。修改伤害仍用原生结算动作。
- 在 [`with-targets`](conditions-and-targets.md) 中，`ctx.targets` 是有效 UUID 数组，`ctx.selected` 是第一个，`ctx.targetCount` 为数量。没有选择时分别为空数组、`null` 和 0。`ctx.trigger` 仍为原来源。
- `ctx.read("stage")` 的参数必须是本节点已声明的[输入](state-and-variables.md)名称字面量。同一次调用重复读取结果相同，包括随机输入。用严格相等区分 `false`、0、空串与 `null`。刷怪前的 `ctx.players`、`ctx.spawnLevel` 等字段见[刷新](spawning.md)。

## 提交命令

| 调用 | 作用 |
| --- | --- |
| `ctx.cast("tutorial:counterattack")` | 在当前施法中调用已编译技能。只接收一个带命名空间的字符串字面量。 |
| `ctx.setPhase(n)`、`ctx.setLevel(n)` | 改阶段或等级。阶段为正整数，等级为正数。 |
| `ctx.damage(id,n)`、`ctx.heal(id,n)` | 对指定实体发起正数点伤害或治疗。 |
| `ctx.addThreat(id,n)`、`ctx.setTarget(id)`、`ctx.signal(id,name)` | 调整仇恨、设追击目标、发送具名信号。空目标会跳过。 |
| `ctx.setValue(key,value)`、`ctx.removeVariable(key)` | 按声明写入标量或删除。数值还可用 `ctx.setVariable(key,n)` 和 `ctx.addVariable(key,n)`。刷怪点变量请用带 `spawner` 的原生动作。 |
| `ctx.particle(...)`、`ctx.sound(...)` | 发送[原版粒子和音效](client-effects.md)。 |
| `ctx.cancel()` | 停止余下命令与动作，前面已经产生的效果保留。 |

脚本结束后先检查整批命令，再按原顺序执行。脚本内读取仍是旧快照，下一条原生技能可以看到之前已写入的值。一次最多提交 64 条。抛出异常或批次校验失败时不提交本批命令。执行过程没有数据库式回滚。

`ctx.cast` 仅限默认模式的动作。要按条件选技能，在每个分支分别写一个字面量。拼接 ID、传变量、追加目标参数、在条件或过滤器里调用都会被拒绝。加载时检查所有分支的引用、循环、深度、事件与 `selected` 作用域。子技能共用原施法预算，子技能的 `cancel` 也会停止后续命令。

## 语法和排错

默认模式支持 `if`、`return`、三元表达式、数组和 `Math.abs/floor/ceil/round/min/max/sqrt/sin/cos`。请勿使用循环、动态属性、额外函数、箭头函数或任意全局对象。上限为 8192 个字符、512 个语法节点和 48 层嵌套。脚本函数随定义复用，每次调用重新建立快照与命令列表。

`/neigemobs describe action js` 查询本服接口。`JS_INPUT` 检查输入名，`JS_CAST` 检查调用形式，`JS_RESULT` 检查返回类型、目标和参数。`JS_BUSY` 表示引擎暂不可用。配置检查只编译脚本。完整 `mode: java` 赋予 JVM 访问权限，只能用于可信配置，调用者需遵守 Folia 线程归属，离线预演不会运行。独立插件接入见[服务端 API](server-api.md)。
