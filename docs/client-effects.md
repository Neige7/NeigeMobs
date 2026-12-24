# 预警、粒子与可选客户端表现

战斗、阶段、仇恨和掉落由服务端决定。同一场战斗中可以同时有原版玩家、安装 NeigeMobs 的玩家和安装 NeigeEngine 的玩家。先把战斗信号做成原版可见的提示，再按需要加模型和动画。

| 玩家环境 | 可用能力 |
| --- | --- |
| 原版客户端 | 原版实体、快捷栏预警、首领条、原版粒子与音效。 |
| NeigeMobs 客户端 | 增加按实体 UUID 同步的逻辑类型、阶段和最近预警状态，供客户端功能读取。 |
| NeigeEngine 服务端和客户端 | 按观察者替换模型和播放动作，需要对应资源。可独立于 NeigeMobs 客户端使用。 |
| 两者均安装 | 状态同步和模型显示分别生效。 |

增强客户端在 26.3 使用 NeoForge，在 1.20.1 使用 Forge。服务端和客户端请按[安装说明](getting-started.md)配套安装。

## 阶段切换时换模型

保存为 `mobs/beacon.yml`。例子使用 NeigeEngine 示例预设 `crystal` 和 `guardian`，以及后者的 `spin` 动作。请先确认本服资源中有这些名称或换成自己的预设。只演示原版预警时可以去掉 `model`、`phase-models` 和 `animate` 动作。

```yaml
# 带两套外观的守卫。
tutorial:beacon:
  # 保留服务端铁傀儡。
  type: iron-golem
  # 预设与阶段覆盖。
  params:
    # 初始外观。
    model: crystal
    # 按正整数字符串匹配阶段。
    phase-models:
      # 第二阶段模型。
      '2': guardian
  # 受击时触发。
  skills:
    # 检查首轮受击。
    - trigger: hurt
      # 顺序执行。
      type: sequence
      # 只从第一阶段切换。
      conditions:
        # 读取当前阶段。
        - {type: phase, params: {equals: 1}}
      # 先切换模型，再请求动画。
      actions:
        # 改变服务端阶段。
        - type: set-phase
          # 进入第二阶段。
          params: {phase: 2}
        # 给所有正在跟踪的玩家提示。
        - type: warn
          # 显示单行文本。
          params: {message: "守卫已经苏醒"}
        # 播放新模型的动作。
        - type: animate
          # 模型中的动作名。
          params: {clip: spin}
```

运行 `/neigemobs check` 和 `/neigemobs reload`，再用 `/neigemobs spawn tutorial:beacon` 生成。让两位观察者站在附近，一位只用原版，一位有引擎和所需资源。先确认后者看到水晶，再造成一次有效伤害。两人都应收到预警，原版继续显示铁傀儡，另一位看到守卫外观并播放动作。离开追踪范围再回来，仍是第二阶段，旧预警和一次性动画不会重播。

`warn.params.message` 接受非空单行文本，最多 256 个 UTF-16 单元，支持[显式输入](state-and-variables.md)。相同消息可重复发送。`animate.params.clip` 最长 128 个单元，未收到模型的玩家会跳过。模型按观察者会话管理，阶段未命中覆盖项时使用默认模型。缺少资源或引擎能力时无法显示替换效果。

## 仅向攻击者发送粒子与音效

把下列列表项追加到上例的 `skills` 列表，与 `- trigger: hurt` 对齐。每次受伤会先选择玩家攻击者，再在守卫的施法原点上方一格发出表现。观察者即使站得更近，也不会收到这组私人效果。

```yaml
# 每次有效受击。
- trigger: hurt
  # 限定接收者。
  type: with-targets
  # 取本次伤害来源。
  selector: {type: trigger}
  # 只保留玩家。
  filters:
    # 检查实体类型。
    - type: player
  # 仅向选中玩家发送。
  actions:
    # 默认权限的脚本动作。
    - type: js
      # 脚本参数。
      params:
        # 上方一格播放原版粒子和音效。
        content: |-
          (function() {
            const point = ctx.offset(0, 1, 0);
            ctx.particle("minecraft:happy_villager", point, 8, 0.25, 0.1, 0);
            ctx.sound("minecraft:block.amethyst_block.hit", point, 0.5, 1.25);
          })()
```

- `ctx.particle(id, point, count, horizontal, vertical, speed)` 的后四项可从末尾省略。数量为 1 至 128 的整数，默认 1。水平和垂直扩散分别为 0 至 32 格，速度为 0 至 4，三者默认 0。只支持无需额外数据的原版粒子。
- `ctx.sound(id, point, volume, pitch)` 用主音量通道播放已有原版非音乐音效。音量 0 至 4，音高 0.5 至 2，均可省略，默认 1。两种方法都要求当前服务端存在对应的 `minecraft:` 注册键。
- `point` 可为 `ctx.origin`、`ctx.offset(x,y,z)` 或三个有限坐标的数组。每轴离原点最多 32 格。默认给跟踪者发送，有[目标列表](conditions-and-targets.md)时只发给仍有效的选中玩家。非玩家或失效对象不会导致广播。玩家设置和距离衰减仍影响感知。

## 对照两名玩家的视角

![同一头牛旁的绿色粒子在两侧都可见，牛上方的红心只出现在左侧](./images/particle-audience.png)

两名玩家同时跟踪同一头牛。左边是发出信号的玩家，右边是旁观者。两人都看见牛旁的绿色粒子，只有被 `trigger` 选中的左侧玩家看见红心。

可以用上面的受伤事件复现相同的接收范围。把选中玩家脚本中的粒子键改为 `minecraft:heart`，把 `point` 改为 `ctx.offset(0, 1.85, 0)`。再把下列绑定放到同一怪物的 `skills` 中，与 `with-targets` 并列，让绿色粒子发给所有跟踪者。

```yaml
# 同一次受伤也发出公共提示。
- trigger: hurt
  # 在目标列表外执行脚本。
  type: js
  # 公共粒子参数。
  params:
    # 向东偏移两格，让绿色粒子和红心分开。
    content: 'ctx.particle("minecraft:happy_villager", ctx.offset(2, 1, 0), 2)'
```

两位玩家轮流攻击，每次都要让怪物实际掉血。红心应随攻击者切换，绿色粒子始终对双方可见。改变粒子坐标只会移动效果，接收者由动作所在的目标列表决定。

## 首领条与排查

`bar-create` 通过 `params.id` 和 `title` 创建实例内的首领条。相同 ID 会替换，`progress` 为 0 到 1。`bar-set` 只更新显式字段，进度需要主动设置。`bar-remove` 按 ID 移除。创建或更新时立即检查同区域 32 格内的玩家，之后每 5 个实体刻检查一次。首领条随实例清除，建议绑定 `spawn-or-load` 重建。

以有权限的玩家运行 `/neigemobs status`。`neige-engine` 表示引擎服务端可用，`client-ready` 表示当前玩家已完成 NeigeMobs 问候，`views-ready` 表示能接收状态表。三者都不能证明模型已经画到屏幕。先看预警是否触发，再查模型预设、资源会话和动作名。离线检查无法验证的资源会标注 `unverified`。客户端状态不可用于判断伤害、奖励或权限。
