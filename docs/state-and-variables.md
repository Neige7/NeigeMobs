# 状态、变量与输入

要让怪物记住上次受伤以来的连击数，用 `scope: mob` 的变量。要在提示中显示这个值，给 `warn` 声明同名输入。变量保存数据，输入在执行该节点时读取数据。

## 记录 10 秒内的连续受击

先建 `variables/streak.yml`。从最近一次写入算起，超过 10 秒没有新命中就重新计数。

```yaml
# 每只怪物独立计数。
tutorial:streak:
  # 数值可累加。
  type: number
  # 归属与有效期。
  params:
    # 归属于当前怪物。
    scope: mob
    # 实例卸载后不恢复。
    lifetime: instance
    # 初始和过期后的数值。
    default: 0
    # 写入后十秒失效。
    ttl: 10s
```

再建 `mobs/counter.yml`。先写变量，下一项动作重新读取它。`inputs` 与 `params` 同级。

```yaml
# 显示连续受击次数的守卫。
tutorial:counter:
  # 使用铁傀儡。
  type: iron-golem
  # 绑定技能。
  skills:
    # 只计实际扣血。
    - trigger: hurt
      # 先累加再提示。
      type: sequence
      # 动作列表。
      actions:
        # 增加受击次数。
        - type: add-variable
          # 指向已声明的数值。
          params: {variable: tutorial:streak, value: 1}
        # 给跟踪者发消息。
        - type: warn
          # 用花括号引用输入名。
          params: {message: "连击 {hits}，生命 {hp}"}
          # 本次动作所需数据。
          inputs:
            # 刚刚写入的次数。
            hits: {type: variable, params: {variable: tutorial:streak}}
            # 此刻的当前生命。
            hp: {type: metric, params: {property: health}}
```

检查并重载后，执行 `/neigemobs spawn tutorial:counter`。在 10 秒内造成两次独立的生命损失，计数应从 1 到 2。等 10 秒以上再打，计数回到 1。另生成一只，它从自己的 1 开始。

## 选归属和生命周期

变量 ID 形如 `tutorial:streak`，命名空间和冒号计入 **64 字符**上限。可用小写字母、数字、下划线、点、短横线，名称部分另可用斜线。`neigemobs:phase` 是内置阶段，不能重定义。修改阶段用 `set-phase`。

| `scope` | 结构化动作使用的归属 | 数据位置 |
| --- | --- | --- |
| `cast` | 一次分派及其直接子技能。延迟或光环周期另开上下文。 | 仅 `instance` |
| `mob` | 施法者。每只怪最多 128 个自定义变量。 | 可恢复的值写入实体 PDC |
| `player` | 事件来源玩家。没有玩家来源时跳过写入。 | 由 MySQLSaferModified 管理玩家锁与批量保存 |
| `spawner` | 另填 `params.spawner` 指定刷怪点 ID。 | 本地 `variables.sqlite` |
| `world`、`server` | 施法者所在世界、当前后端。 | 本地 `variables.sqlite` |

`instance` 随归属实例结束而清除，玩家离服即失效。`session` 在同一次后端启动内有效，玩家切服后回到原服仍可读取。`persistent` 可跨重启。可选 `ttl` 使用 `ms`、`s`、`m`、`h`，写入续期，读取和重载不续期。已过期或与当前类型不符的值按缺失处理。

只有持久玩家变量可写 `storage`。默认 `local` 按后端隔离。`shared` 需要相同数据库、锁域和玩家 UUID，各后端保持独立且稳定的 `server-id`，新服取得锁后读取。离开玩家会话时旧句柄失效，加载未完成、保存失败或丢锁时不能把数据当成未领取奖励。涉及发奖时请看[服务端 API](server-api.md)。

玩家表的 `name` 由 `s/`、`l/` 或 `g/` 加变量 ID 组成，分别用于会话、本服持久和共享持久。新表为 `VARCHAR(66)`，已有表不会自动缩列。长 ID 改名前先备份世界、数据库与插件目录，同步修改声明和引用，另迁移需要保留的存档键。旧键不会被自动截断或映射。

## 写入、比较和删除

| `type` | 缺省值 | 动作和条件 |
| --- | --- | --- |
| `number` | `0` | `set-variable`、`add-variable`、`set-value`。条件 `variable` 支持 `eq/ne/lt/le/gt/ge`。 |
| `text` | 空串 | `set-value`。条件 `variable-value` 支持 `eq/ne`。数字和布尔文本请加引号。 |
| `boolean` | `false` | `set-value`。条件 `variable-value` 支持 `eq/ne`，写布尔值时不加引号。 |

写操作传 `params.variable` 和 `value`，`remove-variable` 只需变量标识和必要的归属信息。文本上限 4096 个 UTF-16 代码单元，拒绝空字符和未配对的代理项。已有归属中未写入或已删除的变量会读出 `default`，用 `variable-set` 区分。显式写入 0、空串或 `false` 都算已设置。归属实体不存在时输入返回 `null`。

## NeigeItems Evaluator {#evaluator}

例如让反击伤害等于怪物等级加 2。把下面的动作放在怪物的 `skills` 列表里。

```yaml
# 受击后反击。
- trigger: hurt
  # 对触发者造成伤害。
  type: damage
  # 供本动作求值的输入。
  inputs:
    # 可换成变量、属性等数值输入。
    bonus:
      # 固定加成。
      type: literal
      # 加成点数。
      params: {value: 2}
  # 伤害设置。
  params:
    # 用 NI 节点计算点数。
    amount: "<fastcalc::<level>+<input-bonus>>"
  # 选择伤害来源。
  selector: {type: trigger}
```

同一个公式可以写成 `amount: "js: global.level + global.inputs.get('bonus')"`。NI 自带的 `level()` 读取玩家等级，怪物等级用 `global.level` 或 `<level>`。固定数值直接写数字。动态值在加载时编译，可用 NI 节点、`js: ` 表达式、条件映射或按顺序取首个非空结果的列表。运行时仍检查范围与整数要求。

| 使用位置 | 求值时机 |
| --- | --- |
| [掉落](loot.md)的 `weight`、`chance`、`amount` | 死亡确认后。每个候选先计算权重，选中才检查概率，命中才计算数量。 |
| [`choose`](skill-system.md) 子动作的 `weight` | 条件通过后求值。可在子动作声明 `inputs`，用 `weight: "<input-priority>"` 读取名为 `priority` 的输入。选中后，动作复用这次读取的值，随机输入也只抽一次。 |
| 技能动作的数值参数、`message` 和血条 `title`，以及 `set-value`、`variable-value` 的 `value` | 执行到该节点时。动作数值由本次选中的目标共享。需要逐目标计算时用 `with-targets` 的 `each`。 |
| 条件、过滤器和选择器的数值参数 | 判定或选取时，过滤器按候选分别求值。 |
| 显式输入 `type: evaluator` | 设置 `params.kind` 为 `number`、`text` 或 `boolean`，将 NI 表达式写入 `params.value`。可通过 `ctx.read`、`compare-inputs` 或下方的文本模板使用。 |

技能可读 `<level>`、`<phase>`、`<event>`、`<caster>`、`<healthBefore>`、`<healthAfter>`、`<maxHealth>`。有相应上下文时还可读 `<trigger>`、`<candidate>`、`<selected>`、`<signalName>`、`<eventAmount>`。实体值为 UUID，`selected` 取上层选中的首个对象。过滤器使用当前候选，其他技能节点使用触发者，只有本区域可访问的玩家才会绑定为 `player`。

怪物基础配置、AI 目标参数、刷新索引、ID 与引用、触发间隔、绑定冷却和充能池保持静态。`cuboid`、`origin-location` 和 `predict-ticks` 也在加载时检查。普通 `{name}` 模板只替换一次，动态消息请用 `<input-name>` 或 `global.inputs.get('name')`。要原样保留节点文本，可用 `raw: ` 前缀。

**只加载可信配置。** NI Evaluator 可调用有完整服务端权限的脚本，检查报告在 `full-java-access` 列出字段位置。调用它的输入同样受此约束。[JS 节点](javascript.md)本身仍默认使用 `mode: api`。离线检查将需要 NI 的字段标为 `unverified`，预演不会执行这些表达式。请在目标服运行 `/neigemobs check` 后实测。

## 输入速查

每个节点最多 32 项输入。输入名以小写字母开头，可含数字和短横线，最多 32 字符，禁用 `constructor`。`warn`、`set-name`、`set-stance` 在声明 `inputs` 后检查 `{name}` 引用。缺值替换为空串，不递归替换，结果必须是最多 256 个 UTF-16 单元的非空单行文本。`set-stance` 对一组选中对象渲染一次，逐人渲染用 `with-targets` 的 `each`。

| 节点 | 主要参数与结果 |
| --- | --- |
| `literal`、`random` | `value` 提供常量。随机用 `kind: integer`、`decimal` 或 `uuid`。数值指定 `min` 和 `max`，整数含两端，小数不含上界，UUID 省略范围。 |
| `metric`、`state`、`text` | `property` 选择[实体数值、布尔或文本](conditions-and-targets.md)。例如 `health`、`visible`、`name`。`text` 还可读取 `stance`、`last-signal`、`spawner` 和 `spawn-reason`。 |
| `variable` | 按 `variable` 读取三类值或阶段。怪物和玩家输入按 `subject` 取归属。读取触发玩家请显式写 `subject: trigger`。 |
| `attribute`、`equipment`、`enchantment-level` | `attribute` 用 `name` 读最终值，`base: true` 取基础值。装备按槽取 `material/amount/item-id`，附魔可按单槽或六槽合计。 |
| `skill-state`、`aura-stacks` | 读取[技能充能、冷却或光环层数](skill-system.md)。 |
| `event-amount`、`event-cancelled` | [结算前](combat-events.md)读取基础量、入场快照或取消状态。 |
| `context` | `property` 可为 `event`、`signal`、`target-count`、`threat-count`、`phase`、`level`、`origin-x/y/z`、`origin-world` 或 `epoch-seconds`。世界为 UUID。 |

`compare-inputs` 用在条件或过滤器中。`inputs.left` 和 `inputs.right` 必须同类型，`params.comparison` 可用 `eq/ne`，数值和区分大小写的文本还支持 `lt/le/gt/ge`。`contains` 检查左侧文本是否包含右侧子串。缺值时连 `ne` 也不通过。`empty` 与 `not-empty` 只写左侧文本，前者接受缺失或空串，空格算非空。[脚本](javascript.md)用 `ctx.read("hits")` 读取该节点自己声明的输入。

数字阶段、文本姿态和最近信号彼此独立。姿态初始为 `default`。最近信号在有效消息出队、条件判断之前更新，没有同名技能也会记录。`context` 的 `signal` 只表示当前事件信号。用 `match` 精确匹配持久姿态或最近信号，用 `last-signal` 条件的 `params.pattern` 做最长 128 字符的全串正则匹配。
