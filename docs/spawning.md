# 刷怪点、兵力与出生等级

一个刷怪点负责决定在哪里生成、还能生成几只以及新怪的等级。可以先把点位设为停用，用技能请求一次生成，确认落点和冷却后再开启自动刷新。

## 建一个手动哨位

在 `plugins/NeigeMobs/mobs/post.yml` 定义一只守卫和一个负责发出请求的村民。村民每次受伤存活后请求一次增援。

```yaml
guide:post-guard: # 哨位守卫。
  type: wolf # 使用狼。
  params: # 基础设置。
    max-health: 40 # 一级生命上限。
    level-modifiers: # 等级加成。
      max-health: 5 # 每级多五点。
guide:caller: # 求援村民。
  type: villager # 使用村民。
  skills: # 求援动作。
    - trigger: hurt # 存活受伤时。
      type: activate-spawner # 请求生成一批。
      params: # 请求参数。
        spawner: guide:post # 下方定义的哨位。
```

把下面的配置写到 `plugins/NeigeMobs/spawners/post.yml`。改成真实世界名和坐标。`y` 填脚底高度，下方要有实心支撑，脚部与头部可通行且没有液体。检查不包含完整碰撞箱、亮度和生物群系限制。

```yaml
guide:post: # 哨位 ID。
  type: fixed # 固定落点。
  params: # 刷新参数。
    mob: guide:post-guard # 调用守卫定义。
    world: world # 按实际世界修改。
    x: 0.5 # 方块中心的 X 坐标。
    y: 64 # 脚底高度。
    z: 0.5 # 方块中心的 Z 坐标。
    active: false # 检查位置后改为 true。
    activation: manual # 只接受主动请求。
    capacity: 1 # 同时最多一只。
    cooldown: 30s # 确认死亡后等待三十秒。
    level: 3 # 出生基础等级。
    scaling-range: 16 # 以中心为球心统计人数。
    level-per-player: 1 # 每人增加一级。
```

1. 执行 `/neigemobs check` 和 `/neigemobs reload`。在点位附近执行 `/neigemobs spawn guide:caller`。轻击村民，执行 `/neigemobs spawner guide:post`，确认 `active` 为 `false`，没有守卫生成。
2. 把 `active` 改为 `true`，检查并重载。`manual` 仍要主动请求。轻击村民，确认只出现一只狼。再次请求，`last` 应显示 `CAPACITY`。
3. 击杀狼，30 秒内再请求应显示 `COOLDOWN`。等冷却结束再触发一次。想自动刷新时把 `activation` 改成 `nearby` 并重载。若只想停用，把 `active` 改回 `false`，现有守卫、占位和冷却都会保留。

## 选择点位类型和触发方式

| `type` | 用法 |
| --- | --- |
| `fixed` | 使用给定世界的 `x`、`y`、`z` |
| `area` | 增加 `radius`，在同一高度的圆盘内按面积均匀取点。落点需要已加载 |
| `natural` | 用 `source` 指定原物种，默认 `zombie`。只处理 `NATURAL` 生成，按距中心的三维距离筛选，替换成功才取消原生成。多条规则按 ID 依次尝试 |
| `encounter` | 由[服务端附属](server-api.md)提供队伍或房间归属，组合固定点与区域点，实现波次、精英、护送和警戒增援 |

- 用 `mob` 指定单一 ID，或用 `pool` 把最多 64 个怪物 ID 映射到 1–128 的整数权重。两者任选一项。
- 固定点和区域点默认 `activation: nearby`，玩家半径 `player-radius` 默认 24 格。`always` 可以在无人时尝试，`manual` 只接受请求。自动间隔 `interval` 默认 100 刻，`batch` 默认 1，最多 8。不会主动加载区块。
- 技能 `activate-spawner` 请求一批，跳过自动调度的玩家门槛，仍受启用状态、容量、冷却和落点限制。首个失败即停止，保留已成功的怪物。`set-spawner-active` 用 `params.spawner` 和布尔 `params.value` 临时启停，成功重载或重启后恢复配置值。
- 同世界相同 `group` 共享 `capacity`，各点须声明相同容量。每只占 `cost`，默认 1。省略分组时使用点位 ID。`reserved + live + waiting` 为已占用的兵力。卸载保留名额，恢复不重复扣费，确认死亡才启动原点位的冷却。备份世界时一并备份 `deaths.sqlite`。
- [管理清除](getting-started.md)释放匹配的占位，不计入遭遇击杀。1.1.0 之前的占位没有保存实际抽中的类型，按类型清除时，这些旧占位要等对应实体首次加载才能释放。按 UUID 或全服清除可直接释放。
- 1.2.0 起，出生登记、占位和对应遭遇成员一起提交。确认死亡时，移除存活行、释放占位、写入原点位冷却及遭遇进度在同一事务中完成。运行时查询包含排队中的变化。受保护的实例需等登记提交后才进入战斗。遇到 `LEDGER_UNAVAILABLE` 时先查看[排障](troubleshooting.md)。

## 核算出生等级

示例以 3 级为起点，中心 16 格内有两名可计数玩家时，新狼为 5 级，按[等级公式](attributes-and-levels.md)满血 60 点。省略点位 `level` 就取怪物定义的等级。`scaling-range` 默认 32 格，最多 32 格，只统计当前区域可安全读取的有效存活玩家。它与自动激活半径相互独立。

开启 `world-scaling: true` 后再加 `world-scale-base`。填写正数 `world-scale-per-blocks` 后再加实际落点到世界出生点的水平距离除以该数，保留小数。落点 Y 小于 0 时还加 `world-scale-below-zero`。开启世界缩放时最终等级至少为 0.0001。移动、读档和重载都不会重新计算出生等级。

点位 `conditions` 可在预留后用 [JS](javascript.md) 或 `extension` 判断。`ctx.players` 为 0 表示没有玩家，`null` 表示无法计数。`ctx.spawnLevel` 是本次最终等级，此时还没有施法者。固定点和区域点确认生成后，先执行 `spawn` 再执行 `ready`。实体技能识别来源用 `match` 的 `property: spawner`。自然替换后新实体的 `spawn-reason` 可能是 `custom`。

## 从查询结果排查

查看 `/neigemobs spawner guide:post` 的 `active`、`last` 和组内用量。`UNLOADED` 表示区块不可用，`UNSAFE` 表示落点不合适，`NO_PLAYER` 表示未达到自动激活条件，`NO_PLAYER_COUNT` 表示人数加成所需的中心无法安全读取。Folia 上技能必须能访问同世界、本区已加载的中心与落点。`SPAWNER_CHAIN` 表示生成链重复点位、超过八个点位或在生成回调里递归请求。
