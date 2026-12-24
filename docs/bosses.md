# 多阶段首领与护卫

做一个会召唤护卫的首领，先决定两件事。玩家一击伤害很高时，怎样保证战斗进入护卫阶段？护卫意外消失时，怎样保证首领还能被击败？

## 一只护卫的版本

将下面两条定义放进同一个 `plugins/NeigeMobs/mobs/captain.yml`。首领首次跌到七成血时召唤一只狼。狼存活时拦截首领受到的常规伤害。保护直接绑定到这只狼，阶段只负责防止重复召唤。

```yaml
guide:captain: # 首领 ID。
  type: iron-golem # 选用铁傀儡。
  params: # 初始参数。
    max-health: 100 # 满血 100 点。
  skills: # 按事件绑定动作。
    - trigger: before-damage # 实际扣血前。
      type: health-floor # 限制最低生命。
      conditions: # 只保护初始阶段。
        - type: phase # 检查阶段。
          params: # 阶段条件。
            equals: 1 # 初始阶段。
      params: # 保底值。
        unit: percent # 按上限百分比计算。
        value: 65 # 保留 65% 生命。
    - trigger: hurt # 扣血后仍存活。
      type: sequence # 先切阶段再召唤。
      conditions: # 下列条件均须满足。
        - type: phase # 检查当前阶段。
          params: # 阶段条件。
            equals: 1 # 防止重复召唤。
        - type: health-crossing # 检测向下跨越血线。
          params: # 血线设置。
            percent: 70 # 触发线高于保底值。
      actions: # 按顺序执行。
        - type: set-phase # 切换阶段。
          params: # 新阶段。
            phase: 2 # 后续不再锁血。
        - type: summon # 召唤临时护卫。
          params: # 召唤设置。
            mob: guide:escort # 引用下方的狼。
            duration: 400 # 最多存活 400 刻。
            owner: caster # 首领也是主人。
            threat: share # 共享仇恨表。
            protect-parent: true # 存活期间保护父体。
          selector: # 指定落点。
            type: position # 使用相对坐标。
            params: # 按世界坐标轴偏移。
              x: 3 # 向正 X 方向偏移三格。
guide:escort: # 临时护卫 ID。
  type: wolf # 护卫物种。
  ai: # 护卫行为。
    type: replace # 替换原版目标。
    goals: # 攻击仇恨最高者。
      - type: highest-threat # 读取共享表。
      - type: chase # 接近敌人。
      - type: melee # 近距离攻击。
```

1. 执行 `/neigemobs check` 和 `/neigemobs reload`。选一处平地，在世界 X 轴正方向留出至少三格，执行 `/neigemobs spawn guide:captain`。
2. 让首领从满血承受足以扣掉 35 点以上生命的一击。`before-damage` 先把最低生命限制在 65，随后 `hurt` 检测到穿过 70% 血线。**保底生命应低于触发线**，否则大伤害也可能进不了下一阶段。
3. 趁狼存活再攻击首领，确认它没有继续扣血。杀掉狼或等 400 个活动刻，首领应重新受伤。治好首领再打到七成血，阶段已是 2，不会再召唤。直接移除实体或直接改写生命不经过这层保护。

## 扩展为双护卫战

将[完整守门人配置](https://github.com/Neige7/NeigeMobs/blob/main/examples/boss/mobs/warden.yml)保存到 `mobs/warden.yml`。检查、重载，在 X 轴两侧各留五格，执行 `/neigemobs spawn ruins:warden`。它把战斗分成以下几个环节。

| 环节 | 实现与观察点 |
| --- | --- |
| 进入阶段 2 | `set-target` 指向攻击者，随后左右各召一只护卫。两只都开启 `protect-parent`，击杀第一只后首领仍受保护 |
| 集结 | 首领向 `children` 发送 `rally`。每只狼向 `parent` 回复 `ready`，首领再给本次 `trigger` 回 `engage`。另一个 `ready` 绑定有 60 刻冷却，连续两次回执只加一次生命上限 |
| 护卫死亡 | 护卫用 `death` 向 `owner` 发送 `avenge`，每只使首领生命上限增加 2。`child-death` 在子代移出列表后检查 `child-count`，归零便进入阶段 4 开始追击 |
| 超时或恢复 | 临时护卫不存档，超时、普通移除不会产生击杀。`timer` 和 `load` 检查阶段 2 且无护卫时转到阶段 4，避免重载或读档后卡住 |

`signal` 由接收者在自己的实体刻处理，消息只携带发送者标识和信号名。名为 `ready` 的信号使用 `trigger: signal` 配合 `signal: ready`，与[刷怪点](spawning.md)的 `trigger: ready` 分开。发送时接收者必须在同一世界、本区可访问。每只怪最多排队 32 条消息，每条链最多 8 跳。不要把唯一的解锁条件放在回信里。

## 谁跟随谁，谁记仇

- **父体与主人。** `parent` 是直接召唤者，`children` 只选存活的直接子代。`owner` 可选 `none`、`caster`、`inherit` 或 `trigger`。`set-parent` 可改父体，`set-owner` 和 `remove-owner` 可另改主人。要跟随父体并瞄准同一敌人，组合 [`follow-parent` 和 `parent-target`](ai-goals.md)。
- **仇恨表。** `threat: empty` 从空表开始，`copy` 复制当时的数值，`share` 共享同一张表。双护卫示例左侧共享、右侧复制。攻击左侧狼会同时增加首领对攻击者的仇恨，右侧保留旧值。清空共享表也会影响所有共享者。
- **换敌和奖励。** `threat` 动作调整施法者对目标的分值，`taunt` 提高目标怪物对施法者的仇恨，`set-target` 只改变当前目标。`params.threat-use-damage-taken: false` 可关闭受伤加仇恨。`threat-decay-unreachable` 配合 `threat-max-distance`、`threat-drop-ticks` 处理长期不可达者。各实体独立记录伤害贡献，用于[分发掉落](loot.md)。
- **召唤限制。** 一棵树最多同时存在 32 只后代，深度最多 8 层，限时 1–1200 刻。移除父体会清理临时召唤物。Folia 上清理可能延至子代自己的调度执行。更多时机见[战斗事件](combat-events.md)。
