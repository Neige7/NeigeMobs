# 事件与战斗结算

从 1.2.0 起，致命结果会先暂停该怪，等后台预留提交后在所属区域继续原版死亡流程。期间重复伤害无效。图腾仍在原版伤害流程中判定。`dying` 或其他插件取消死亡后，恢复存活登记再解除保护。直接把生命设为零也可能跨刻。

预留提交前崩服，怪物可以按上次存档恢复，此时尚未分派死亡事件。预留提交后到结算或取消提交前崩服，重启时会无奖励移除该怪，释放占位和遭遇追踪，不补记击杀或冷却。刚取消死亡的怪物也可能因此损失。详见[升级与回退](upgrading.md)。

要挡住一次致命伤害，在 `before-damage` 限制最终伤害。要在越过血线时切阶段，在 `hurt` 判断实际扣血。要在死亡前给怪物一次复活机会，用 `dying`。这三个时机可以组合。先读[技能绑定](skill-system.md)了解 `skills` 列表。

## 让首领在半血停下来

保存为 `mobs/keeper.yml`。守门人处于第一阶段时，单次伤害最多让它降至半血。进入第二阶段后，它可以在冷却就绪时复活。

```yaml
# 两阶段守门人。
tutorial:keeper:
  # 使用铁傀儡。
  type: iron-golem
  # 初始生命上限 100 点。
  params: {max-health: 100}
  # 先限制伤害，再处理扣血。
  skills:
    # 受击方结算。
    - trigger: before-damage
      # 限制生命下限。
      type: health-floor
      # 至少保留一半生命。
      params: {unit: percent, value: 50}
      # 只保护第一阶段。
      conditions:
        # 检查阶段。
        - {type: phase, params: {equals: 1}}
    # 确认扣血且仍然存活。
    - trigger: hurt
      # 按顺序切阶段并通知。
      type: sequence
      # 限定首次越过血线。
      conditions:
        # 仍处于第一阶段。
        - {type: phase, params: {equals: 1}}
        # 原先高于 50%，现在降至 50% 或以下。
        - {type: health-crossing, params: {percent: 50}}
      # 执行第二阶段动作。
      actions:
        # 改为第二阶段。
        - type: set-phase
          # 阶段编号。
          params: {phase: 2}
        # 发出提示。
        - type: warn
          # 消息内容。
          params: {message: "护盾破裂"}
    # 死亡确认之前。
    - trigger: dying
      # 复活后 600 刻内不能再次复活。
      cooldown-ticks: 600
      # 阻止本次死亡。
      type: revive
      # 恢复到 10 点。
      params: {unit: points, value: 10}
      # 第二阶段才允许复活。
      conditions:
        # 检查阶段编号。
        - {type: phase, params: {equals: 2}}
```

`/neigemobs check` 后重载，用 `/neigemobs spawn tutorial:keeper` 生成。用正常攻击把生命压到 50，应看到一次提示。随后打出致命伤害，守门人恢复到 10 点，本次没有死亡掉落。600 刻内再次打出致命伤害，才会进入[掉落流程](loot.md)。重启或成功重载会清掉绑定冷却。

## 哪一侧能改什么

1. 已取消的 Bukkit 事件跳过。在 `HIGHEST` 优先级，先处理出手者的 `before-attack`，再处理受击者的 `before-damage`。原版弹射物能找到本区域射手时也可归给射手。治疗走 `before-heal`。
2. `modify-amount` 用 `mode: set`、`add` 或 `multiply` 和 `value` 改当前基础量，结果最低为 0。`cancel-event` 取消原事件并默认停止分派。`params.stop: false` 允许本侧继续执行并用 `event-cancelled` 判断。出手方取消后跳过受击方。`cancel` 只停止动作，基础量降至 0 也仍可能出现命中反馈。
3. 伤害可用 `damage-cause` 匹配原因，如 `cause: entity-attack`。`tag-damage` 写入区分大小写的 `params.tag`，本次伤害后续节点可用 `damage-tag` 判断，攻守两侧共享。事件结束即清除。
4. `health-floor` 只限 `before-damage`，在护甲、抗性与吸收计算后限制最终伤害。多条取最高下限。已在下限或以下则取消伤害，生命不会被抬高。后续插件仍能改值。直接设置生命或移除实体会绕过这个入口。
5. `dying` 可用 `revive`，多次设置以最后一次为准。它和 `health-floor` 都接受 `unit: points` 或 `percent`，百分比为大于 0 到 100。成功复活跳过死亡记账、掉落与子代死亡通知。若最终生命比原先低，仍可触发 `hurt`。

`event-amount` 作为条件还需要 `comparison` 和 `value`，作为[输入](state-and-variables.md)只需选 `source`。它和 `event-cancelled` 仅用于上述三个 `before-` 事件。

| `source` | 读到的值 |
| --- | --- |
| `current` | 默认。读取当前基础量，前面节点的修改立即可见。 |
| `original` | 进入插件监听器时的基础量。两侧相同，已包含更早插件的改动。 |
| `incoming-final` | 仅限伤害。当前一侧入口时的最终伤害快照。受击方会重新取值，本侧后续修改不改变该快照。 |

同步结算和 `dying` 除各自适用的结算动作外，仅允许 `sequence`、`cast`、`cancel`、`set-faction`、`set-stance` 和 `bar-create`、`bar-set`、`bar-remove`。可用只读 JS 条件。`death` 允许这些通用动作及 `signal`、`damage`、`heal`、`attribute`、`attribute-modifier`、`speed`、`velocity`，此时取消动作无法挽回死亡。间接引用也会检查。

## 事件速查

`trigger` 作为绑定字段是事件名，作为实体选择器取事件来源。来源可以缺失。普通事件通知在接收者的活动刻执行，此时不能再取消原事件。`hurt` 与 `death` 分别依赖实际扣血与确认死亡。

| 绑定 | 触发时机与来源 |
| --- | --- |
| `spawn`、`load`、`spawn-or-load` | 新建或读档后的首次活动刻，第三项兼容两种情况。重载定义不会触发 `load`。 |
| `ready` | [固定点或区域点](spawning.md)生成成功并确认名额后，在 `spawn` 之后执行。直接生成、召唤、读档和自然替换均不触发。 |
| `timer`、`signal` | 同级必填 `interval` 或 `signal`。具名信号精确匹配，来源是仍有效的发送者。 |
| `before-attack`、`before-damage`、`before-heal`、`dying` | 同步处理，来源分别为受击者、伤害来源、空、致命来源。 |
| `hurt`、`attack`、`combat` | 受击存活并掉血、出手产生未取消的正最终伤害、匹配前两者。来源是对方。`health-crossing` 仅用于 `hurt`。 |
| `healed` | 治疗事件被接受且治疗量为正。实际回血仍受上限限制。 |
| `enter-combat`、`drop-combat` | 首次活动及之后每 10 个活动刻检查有效仇恨目标的有无。进战来源为最高仇恨者。短战斗可能没有通知。 |
| `target-change`、`targeted` | 追击目标改变或清空、自己被选为追击目标。来源为新目标或空、选敌者。 |
| `death`、`child-death` | 确认死亡时可取致命来源。直接子代死亡并释放名额后通知父实体。超时和移除不算死亡。 |
| `kill`、`kill-player` | 击杀成功。击杀玩家时两项都能执行，死者 UUID 仍可能存在但无法再选为存活目标。 |
| `shoot`、`projectile-throw`、`trident-throw` | 原版箭类、任意原版弹射物、三叉戟发射。`shoot` 可取射手当时的追击目标。 |
| `projectile-hit`、`bow-hit`、`trident-hit`、`projectile-land` | 前三项指原版弹射物、箭、三叉戟造成正伤害，来源是受击者。最后一项为弹射物撞击方块。 |
| `skill-hit` | 直接技能或技能弹扣除生命或吸收值，纯动作弹通过免疫检查也算。来源为命中者。 |
| `interact`、`tame`、`breed`、`sheared` | 主手右键、驯服、繁殖、剪毛。来源依次为玩家、主人、另一亲本、玩家。 |
| `mount`、`dismount`、`dismounted` | 乘客骑上、乘客离开、坐骑被离开。来源是另一方。 |
| `teleport`、`portal` | 普通传送事件与未取消且有目的地的传送门请求。`portal` 来源为自身，不保证跨世界成功。换实例时旧通知可能丢失。 |
| `thrown-by-mechanic` | `impulse` 以 `direction: away` 向目标写入速度后通知受管目标，来源是施力者。即使实际位移为零也可能触发。可用 `notify-thrown: false` 关闭。 |
| `effect-apply`、`effect-remove`、`item-pickup`、`item-drop` | 药水效果新增或覆盖、移除、拾取和丢出物品。 |
| `prime`、`explode`、`creeper-charge` | 引爆前置事件、爆炸、苦力怕充能。自爆后的收件者可能已失效，临终逻辑请用 `death`。 |

信号和通知共用每只怪 32 条的队列，连续传递最多 8 跳。重载成功后旧消息失效。只有当前区域仍可访问的实体能被选中。详见[首领协作](bosses.md)。

## 主动伤害、治疗与技能弹

- `damage`、`heal`、`set-health` 和 `absorption` 使用实体选择器，`amount` 默认按点数。`unit: health-percent` 或 `max-health-percent` 使用当前或最大生命的百分比，25 表示四分之一。`set-health` 直接写生命，0 会致死。`absorption` 用 `mode: set` 或 `add`，可配 `limit`。`heal` 可用 `overheal-percent` 限制溢出转化的护盾总量。
- `damage` 默认每人承受完整数值。`distribution: split` 按筛选数量分摊，途中失效的份额不重新分配。`amount: attack-damage` 或 `base-attack-damage` 可配正数 `multiplier`，只适用于点数。技能弹命中时读取[攻击属性](attributes-and-levels.md)。
- `projectile` 必填 `range`，单段最多 128 格，至少提供 `amount` 或 `actions`。`linear` 直飞，`homing` 每刻转向原目标，两者必填 `speed`，每刻 0.25 至 32 格。`ray` 下一调度刻走完整段，省略速度。遇到首个生物或碰撞方块会被拦截，遇未加载或跨区路径就停止。技能弹只在服务端判定。
- `immunity: 2s` 按施法者、`group` 和命中 UUID 限制重复命中。`jumps` 可加 1 至 8 段，按 `jump-radius` 内最近的未命中生物连锁，默认 6 格。连锁不沿用首选过滤器，也不检查阵营。弹内 `actions` 获得碰撞点原点、`trigger` 和 `selected`，外层 `skill-hit` 通知另行处理，原点在施法者。

仇恨和[掉落贡献](loot.md)分别记账，每张表最多 128 个 UUID。普通命中按实扣生命，致命一击按命中前剩余生命计贡献。`threat` 用 `mode` 和 `value` 修改所选目标的分数，支持 `set/add/multiply/divide/remove/reset`。`clear-threat` 清表，`clear-target` 清追击对象，`clear-path` 停止寻路。`disengage` 同时清理三者，贡献保留。`taunt` 把施法者提到选中受管怪物的仇恨首位，实际换敌还取决于 [AI](ai-goals.md)。
