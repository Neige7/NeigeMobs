# 第二次受伤时呼叫援军

哨兵第二次受到有效伤害时发出预警，向指定哨位请求一只援军。哨位有自己的容量和死亡冷却。援军死亡后从一张共用表抽取额外经验。这个例子适用于两个游戏版本。

以下五个文件都相对于 `plugins/NeigeMobs/`。一起保存后再检查，因为这些文件互相引用。如果已有 `grove:` 开头的同名 ID，请同时改掉定义和引用。

## 保存五份定义

### 1. `variables/lookout.yml`

```yaml
# 每只哨兵独立计数。
grove:hits:
  # 使用数值存储。
  type: number
  # 定义归属和有效期。
  params:
    # 归当前怪物所有。
    scope: mob
    # 卸载后重置。
    lifetime: instance
    # 未写入前按零计算。
    default: 0
```

这里用 `instance` 让每只哨兵从零开始。要让数字在同次开服中跨区块卸载保留，改成 `session`。跨重启则用 `persistent`。详见[变量与状态](state-and-variables.md)。

### 2. `mobs/lookout.yml`

```yaml
# 手动生成的哨兵。
grove:lookout:
  # 使用狼。
  type: wolf
  # 初始属性。
  params:
    # 为连续受击留出生命值。
    max-health: 60
  # 监听扣血。
  skills:
    # 只统计成功扣血。
    - trigger: hurt
      # 默认脚本权限。
      type: js
      # 声明脚本输入。
      inputs:
        # 取本次动作前的次数。
        hits: {type: variable, params: {variable: grove:hits}}
      # 脚本参数。
      params:
        # 先提交累加，再在第二次受伤时呼叫增援。
        content: |-
          (function() {
            const before = ctx.read("hits");
            ctx.addVariable("grove:hits", 1);
            if (before === 1) ctx.cast("grove:alarm");
          })()

# 点位生成的援军，不会继续呼叫。
grove:helper:
  # 也使用狼。
  type: wolf
  # 配置死亡奖励。
  params:
    # 确认死亡后抽取。
    drops:
      # 引用共享表。
      - type: table
        # 共用表 ID。
        params: {table: grove:supplies}
```

[默认 JS](javascript.md) 先取得输入快照，再提交一批命令。因此第二次受伤时 `before` 为 1。在其他脚本中复用技能时也要写出完整的技能 ID。条件与过滤器只返回布尔值。

### 3. `skills/alarm.yml`

```yaml
# 可复用的增援技能。
grove:alarm:
  # 顺序执行。
  type: sequence
  # 先通知，再请求。
  actions:
    # 提醒附近追踪者。
    - type: warn
      # 仅说明发出请求。
      params: {message: "哨兵呼叫增援！"}
    # 请求点位生成一批。
    - type: activate-spawner
      # 指定点位。
      params: {spawner: grove:gate}
```

预警说明技能已执行。点位仍可能因停用、满员或冷却而拒绝请求，判断结果请查看点位状态。

### 4. `spawners/gate.yml`

```yaml
# 固定援军位置。
grove:gate:
  # 使用一个落点。
  type: fixed
  # 落点和生成限制。
  params:
    # 只生成援军。
    mob: grove:helper
    # 改为实际世界名。
    world: world
    # 替换为落点方块中心的 X。
    x: 0.5
    # 狼脚下的位置，下方应有支撑。
    y: 64
    # 替换为落点方块中心的 Z。
    z: 0.5
    # 先验证停用分支，之后再启用。
    active: false
    # 等技能发起请求。
    activation: manual
    # 同时只允许一只。
    capacity: 1
    # 确认死亡后等待三十秒。
    cooldown: 30s
```

先把点位改到哨兵附近的已加载空地。落点上方留足空间，Folia 上还要让点位与哨兵处于同一区域。`activation: manual` 会保留手动请求模式，打开 `active` 后仍不会自动刷新。详见[刷怪点](spawning.md)。

### 5. `drop-tables/supplies.yml`

```yaml
# 可供多个怪物引用。
grove:supplies:
  # 每次抽取一项。
  type: weighted
  # 按权重抽取。
  params:
    # 带权重的候选。
    drops:
      # 追加公共经验。
      - type: experience
        # 经验占三份。
        weight: 3
        # 保留原版经验，再额外给两点。
        params: {amount: 2}
      # 不追加，也不重抽。
      - type: nothing
        # 空结果占一份。
        weight: 1
```

每次确认死亡有 75% 概率追加 2 点经验，25% 概率没有额外奖励。把空结果的 `weight` 暂时改为 0，就能稳定验证每次追加 2 点。物品奖励请先在 NeigeItems 定义，再按 [掉落表](loot.md) 引用。

## 分步验证

1. 执行 `/neigemobs check` 和 `/neigemobs reload`。在落点附近执行 `/neigemobs spawn grove:lookout`。等待每次伤害生效再进行下一击。第一次不预警，第二次预警一次，但点位仍停用。用 `/neigemobs spawner grove:gate` 确认 `active: false`。
2. 把 `active` 设为 `true`，检查、重载，**生成新的哨兵**再试。第二次受伤应出现一只援军。第三次受伤不再发起请求。援军只保留狼的原版行为，若想让它集火哨兵的目标，另见[首领与护卫](bosses.md)。
3. 援军还活着时，让另一只新哨兵请求增援，检查 `last` 是否为 `CAPACITY`。援军死亡后，冷却内的请求应为 `COOLDOWN`。冷却结束后需要再次请求。点位不会补发以前被拒绝的请求。
4. 若要停用，改回 `active: false` 并检查、重载。已经生成的援军仍会保留。常见错误见[排障](troubleshooting.md)。
