# 条件、选择器与目标效果

想让怪物只标记最近的两名可见玩家，先写 `conditions` 限制施法时机，用 `selector` 搜索范围，再用 `filters` 筛掉不合适的实体。`nearby` 过滤后才应用人数上限。没有有效目标时跳过这一项动作。

## 给两名玩家短暂发光

保存为 `mobs/lookout.yml`。第一次损失生命后，哨兵检查剩余生命，向半径 8 格内最多两名可见玩家施加 40 刻发光。每次受伤都能重复检查。

```yaml
# 哨兵。
tutorial:lookout:
  # 使用铁傀儡。
  type: iron-golem
  # 绑定受击技能。
  skills:
    # 存活并掉血时触发。
    - trigger: hurt
      # 选一次并复用结果。
      type: with-targets
      # 每人执行一次内部动作。
      params: {mode: each}
      # 检查施法者状态。
      conditions:
        # 生命降到 80% 或以下才启用。
        - {type: metric, params: {property: health-percent, comparison: le, value: 80}}
      # 以施法者脚底为中心，取最近两名。
      selector: {type: nearby, params: {center: caster, radius: 8, limit: 2}}
      # 逐候选筛选。
      filters:
        # 只选玩家。
        - type: player
        # 施法者必须看得见。
        - type: visible
      # 处理本轮选中的玩家。
      actions:
        # 施加原版药水效果。
        - type: potion
          # 发光 40 刻。
          params: {effect: minecraft:glowing, duration: 40}
          # 使用当前玩家。
          selector: {type: selected}
```

检查并重载后，执行 `/neigemobs spawn tutorial:lookout`。从三个不同距离观察，保持在 8 格内。让哨兵的生命降到 80% 以下，最近两名应发光。等效果结束后挡住最近玩家的视线，再次造成有效伤害。原本第三名应补入。需要隔墙排除时必须配置视线过滤。

## 先区分对象

| 写法 | 指向谁 |
| --- | --- |
| `caster`、`trigger` | 技能拥有者、本次[事件来源](combat-events.md)。例如 `hurt` 的来源通常是攻击者，也可能为空。 |
| `current-target`、`target-of-target` | 怪物正在追击的对象、该对象正在追击的生物。 |
| `highest-threat`、`threat-table` | 最高有效仇恨者、按 `order: highest`、`lowest` 或 `random` 抽取的仇恨列表。同分按加入顺序，随机不重复，默认上限 128。 |
| `parent`、`owner`、`children`、`siblings` | 直接召唤者、主人、直接子代、同一召唤者的其他子代。见[首领](bosses.md)。 |
| `vehicle`、`passengers`、`by-uuid` | 生物坐骑、直接生物乘客、`params.id` 指定的当前世界有效 UUID。 |
| `selected` | `with-targets` 内保留的目标，或技能弹命中的对象。实体选择器返回整组，`subject`、`center` 和 `direction` 取第一名有效对象。 |
| `candidate` | [过滤器输入](state-and-variables.md)中正在判断的那个候选。普通过滤器自动取候选，不填 `subject`。 |

条件里的 `subject` 通常默认为 `caster`，也可用 `trigger`、`current-target`、`highest-threat`、`parent`、`owner`、`selected`。AI 筛选没有技能触发者或上层选中列表。目标须存活、同世界并可在当前区域访问。嵌套 `with-targets` 结束后恢复外层列表。延迟只保留原 UUID，途中失效不会重新找人。

## 常用条件与过滤器

- `conditions` 默认全部通过。`all`、`any`、`none` 在下一级 `conditions` 里分别要求全部、至少一条、零条通过，按顺序短路。`chance` 用 `probability` 表示 0 到 1 的概率。`target-count` 搭配自己的 `selector` 和 `filters`，用 `comparison` 与 `value` 判断限量后的数量。
- `state` 用 `property` 和默认真的 `equals` 判断布尔状态，如 `visible`、`on-ground`、`in-water`、`burning`、`blocking`、`sprinting`、`has-target`、`managed`、`night`。`metric` 用 `property`、`comparison`、`value` 比数值，包括 `health-percent`、`distance`、`level`、`threat` 和 `contribution`。运算符为 `eq/ne/lt/le/gt/ge`。
- `match` 用 `property` 和 `value` 匹配世界、群系、`entity-type`、`mob-type`、`stance`、`last-signal`、`tag`、`permission` 或 `potion`。缺失的数值或文本不会通过反向比较。`wearing` 检查槽位的 `material` 或 `item`，`enchantment-level` 比较附魔等级。
- `faction` 用 `name` 查指定阵营。`same-faction` 默认比较追击目标与施法者，两者都没有阵营也相同。自动选敌只把同一非空阵营视为友军。直接伤害不会自动避免友伤。
- 常用过滤器还有 `alive`、`exclude-self`、`exclude-trigger`、`player`、`visible`、`managed`，以及按 `name` 判断的 `entity-type` 和 `tag`、按 `mob` 判断的 `mob-type`。复杂比较见[输入](state-and-variables.md)和 [JS 过滤器](javascript.md)。

## 范围和位置

`nearby` 按目标脚底计算三维距离，含边界。`radius` 大于 0 且最多 32 格。先去重和筛选，再按 `order: nearest` 或 `farthest` 排序，同距按 UUID 升序。`limit` 默认 32，最高 128。`shape` 默认 `sphere`，可能选到自己。`ring` 是带 `inner-radius` 的球壳。`cone` 的 `angle` 是完整顶角，默认 90 度。`line` 使用 `half-width`，默认 1 格。后两者以 `direction` 指定 `facing`、`trigger`、`current-target` 或 `selected`，排除中心点。

| 位置选择器 | 使用方法 |
| --- | --- |
| `position` | `center` 默认取固定的 `origin`。改用 `caster`、`trigger`、`selected`、`current-target`、`parent` 或 `owner` 时重新定位。`world-spawn` 和 `caster-spawn` 分别取世界与实体原出生点。`anchor` 可用 `feet/eyes/floor`。`forward` 沿施法者朝向，`x/y/z` 沿世界轴，`predict-ticks` 用当前速度外推 0 至 32 刻。 |
| `location`、`spawner` | 前者提供绝对 `x/y/z` 和可选当前世界名 `world`。后者按 `params.spawner` 取本区域已加载的[刷怪点](spawning.md)中心。 |
| `formation` | 多点召唤。写 `shape`、`points` 和 `radius`，1 至 32 个点。支持 `ring/arc/line/sphere/disc/cone/rectangle`。 |
| `chunk-positions` | 召唤专用。`chunk-radius` 为 0、1、2 时在中心、3×3、5×5 的已加载同区区块重复相同的区块内位置。 |

`distance-to` 比较至单点选择器的距离，`cuboid` 按脚底判断长方体，包含下界、排除上界。`bounding-box-overlap` 需要碰撞箱有体积交叠。`origin-visible` 检查对象眼睛能否看到技能原点。以上四项可作条件和过滤器。`origin-location` 只能作条件，默认比较方块坐标。

## 给选中的实体施加效果

`potion` 默认持续 100 刻，`level` 从 1 开始。移除指定效果用 `mode: remove` 和 `effect`，清空用 `clear-potions`。`impulse` 按方向施力，`velocity` 使用世界轴分量，`stun` 可限制 AI、重力、位置和朝向。`flag` 切换状态，`tag` 添加或移除记分板标签。`remove` 跳过玩家。伤害、治疗和弹道详见[战斗结算](combat-events.md)。

`move-to` 和 `teleport` 让施法者前往单点。传送还要求目标碰撞箱水平外扩三格后涉及的区块都已加载且属于本区域。参数详情可运行 `/neigemobs describe selector nearby` 和 `/neigemobs describe action potion`。
