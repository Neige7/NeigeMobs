# AI 选敌、移动与攻击

一只会追击的猎犬需要先找到敌人，再朝它移动，最后在射程内出手。`chase`、`look` 和 `melee` 都读取当前攻击目标。若只有这三项，猎犬可能一直站在原地。

## 让猎犬只反击伤害过它的人

把配置保存到 `plugins/NeigeMobs/mobs/hound.yml`。`ai` 与 `type`、`params`、`skills` 同级。省略 `ai` 沿用原版目标，`append` 保留原目标并追加行为，`replace` 接管原版选敌和行为目标。后两种模式都要写 `goals`，最多 32 项。

```yaml
guide:hound: # 反击型猎犬。
  type: wolf # 使用狼的寻路器。
  ai: # 选敌与行为。
    type: replace # 撤下原版目标。
    goals: # 以下目标分工合作。
      - type: highest-threat # 锁定仇恨最高者。
        params: # 搜索设置。
          priority: 0 # 优先处理仇恨。
          radius: 16 # 搜索半径为 16 格。
      - type: look # 朝向目标。
      - type: chase # 追向目标。
        params: # 移动设置。
          speed: 1.1 # 寻路速度倍率。
          stop-distance: 1.5 # 在近战范围内停下。
      - type: melee # 近战出手。
        params: # 攻击设置。
          reach: 2 # 两格内检查视线。
          interval: 20 # 两次攻击至少相隔 20 刻。
          amount: 3 # 减免前的伤害点数。
```

检查、重载后，在平地执行 `/neigemobs spawn guide:hound`。用生存模式在 10 格内走动，猎犬应保持中立。轻击一次并退开，确认它转头、追击，靠近后才造成伤害。若想让它主动索敌，在 `goals` 里加 `nearest-player`，把该目标的 `params.priority` 设为 3，让仇恨优先。

## 按需要组合目标

| 需求 | 可用目标 | 关键设置 |
| --- | --- | --- |
| 找最近的目标 | `nearest-player`、`nearest-monster`、`nearest-living` | `radius` 默认 16 格，`must-see` 默认开启。`must-reach` 默认关闭，开启后粗略检查水平路径终点，不能保证能登上高台 |
| 按阵营索敌 | `nearest-other-faction`、`nearest-specific-faction`，或带 `-monsters` 后缀的变体 | 怪物用 `params.faction` 设置阵营，指定阵营目标用 `params.name`。同阵营会跳过自定义选敌，直接伤害仍需单独过滤 |
| 反击与助战 | `hurt-by-target`、`highest-threat`、`parent-target`、`owner-target`、`parent-hurt-by`、`owner-hurt-by` | 最高仇恨换敌时，新分值须严格大于当前值乘 `switch-ratio`，默认倍率 1。主从关系见[多阶段首领](bosses.md) |
| 跟随与巡逻 | `follow-parent`、`follow-owner`、`go-to-spawn`、`go-to-location`、`follow-path`、`patrol`、`random-stroll` | 跟随默认停在 3 格内。巡逻的 `points` 用当前世界绝对坐标。读档后 `go-to-spawn` 以存档位置为起点 |
| 逃离 | `flee`、`flee-nearby` | 前者逃离攻击目标，后者独立搜索可见威胁。`distance` 触发，`stop-distance` 结束，后者不能小于前者 |
| 观察 | `look`、`look-at-player`、`random-look` | `look-at-player` 默认在 5 格内看向可见玩家，包含创造玩家，不改变攻击目标 |
| 自定义行为 | `behavior`、`do-nothing`、`extension` | 占用控制权后可按条件施法、暂时阻止某类动作或交由 [Java 附属](server-api.md)执行 |

## 为什么没按预期行动

- **检查控制权。** `priority` 是 0–255，越小越优先，默认 5。同一选择器里占用相同控制权的目标互斥。追击和巡逻都需要移动权，给追击更小的数值。`interval` 是 1–1200 个活动刻的最短间隔，休眠时不补跑。
- **区分能否启动和选谁。** `conditions` 控制目标能否启动或继续。`nearest-*`、`flee-nearby`、`look-at-player` 还可用 [`filters`](conditions-and-targets.md) 逐个筛选候选。自动攻击会跳过创造和旁观玩家，检查原版可攻击性，Folia 上只访问所属区域内有效的对象。
- **为行为选执行时机。** `behavior` 至少提供 `on-start`、`actions`、`on-stop` 中的一组，分别用于开始、周期执行和正常退出或被抢占。`control: none` 可独立施法。成功重载后下个实体刻重装目标，旧 `on-stop` 不保证执行。
- **检查物种和路线。** `replace` 配合 `goals: []` 可撤下原版目标，物种自身的 Brain、末影龙阶段和其他插件逻辑仍可能运行。`params.path-costs` 中 −1 禁行，0–1024 越高越不愿走。先在平地确认追击，再按地图调整[巡逻路线](https://github.com/Neige7/NeigeMobs/blob/main/examples/ai/mobs/scout.yml)。

要组合预警、追击和阶段变化，参考[猎犬](https://github.com/Neige7/NeigeMobs/blob/main/examples/ai/mobs/hunter.yml)。要在筛选中读取候选的生命，参考[警戒犬](https://github.com/Neige7/NeigeMobs/blob/main/examples/ai/mobs/watchdog.yml)和 [JavaScript](javascript.md)。
