# 技能、冷却与光环

让一只守卫受伤后先预警，过 10 刻开始自愈，每 20 刻恢复 2 点生命，共恢复两次。这个例子把**何时触发**留在怪物定义里，把**如何自愈**放进一个可复用的技能。普通玩家也能看到提示。

## 绑定并调用技能

在 `plugins/NeigeMobs/` 下新建 `mobs/sentinel.yml`。每项绑定的 `trigger` 和 `type` 同级，`params` 只放该动作的参数。省略 `trigger` 时默认为 `hurt`。

```yaml
# 遗迹守卫。
tutorial:sentinel:
  # 使用铁傀儡。
  type: iron-golem
  # 事件绑定列表。
  skills:
    # 实际扣血后执行。
    - trigger: hurt
      # 同一只守卫在 100 刻内不会重复触发此项。
      cooldown-ticks: 100
      # 调用独立技能。
      type: cast
      # 指定恢复技能。
      params: {skill: tutorial:mend}
```

再建 `skills/mend.yml`。独立技能的根是一项动作，不再填写事件。两份文件都保存后再检查。

```yaml
# 可由不同怪物调用的恢复技能。
tutorial:mend:
  # 按顺序处理下列动作。
  type: sequence
  # 先通知，再安排延迟任务。
  actions:
    # 向观察者提示蓄力。
    - type: warn
      # 预警文字。
      params: {message: "蓄力自愈"}
    # 只延迟内部动作。
    - type: delay
      # 等待 10 刻。
      params: {ticks: 10}
      # 到时开始恢复。
      actions:
        # 给施法者添加光环。
        - type: aura
          # 持续 40 刻，周期 20 刻。
          params: {id: mend, tags: [recovery], duration: 40, interval: 20}
          # 安装后立即提示。
          on-start:
            # 开始提示。
            - type: warn
              # 快捷栏消息。
              params: {message: "正在自愈"}
          # 每个周期执行一次。
          actions:
            # 发起正常治疗。
            - type: heal
              # 每次两点生命。
              params: {amount: 2}
              # 治疗守卫自身。
              selector: {type: caster}
          # 自然到期或驱散后通知。
          on-end:
            # 结束提示。
            - type: warn
              # 快捷栏消息。
              params: {message: "自愈结束"}
```

运行 `/neigemobs check`，通过后执行 `/neigemobs reload` 与 `/neigemobs spawn tutorial:sentinel`。先让守卫损失超过 4 点生命但仍存活。没有其他治疗或干预时，相对受伤时刻，第 10 刻出现开始提示，第 30、50 刻各回复 2 点。光环到期后，下一次任务刻显示结束提示。冷却内再伤一次不会新建光环。

## 动作如何衔接

同一事件的绑定按声明顺序运行。先检查 `conditions`，通过后才尝试进入绑定冷却，再执行动作。即使该动作最终没选到人，冷却仍会生效。调用 `cast` 时沿用原点、触发者、已选实体和本次施法变量。选择规则见[条件与目标](conditions-and-targets.md)。

| 动作 | 子节点和执行方式 |
| --- | --- |
| `sequence` | 依次处理 `actions`。某项条件不通过只跳过该项。 |
| `first-match` | 执行首个条件通过的子动作。末项省略条件可作默认分支。 |
| `choose` | 从条件通过的子项中抽取一项。子动作的 `weight` 与 `type` 同级，默认 1，支持 [Evaluator](state-and-variables.md#evaluator)。权重为 0 时跳过，全部为 0 时不执行子动作。旧的正数数组 `params.weights` 仍可用，不可混写。 |
| `with-targets` | 选一次，`mode: all` 整组执行一次，`each` 逐目标执行。子动作通过 `selected` 复用。 |
| `cancel` | 停止本次分派余下的动作和绑定，已执行的效果保留。取消伤害或治疗用 [`cancel-event`](combat-events.md)。 |

独立技能引用会在加载时检查，包括 [JS 的 `ctx.cast`](javascript.md)。循环、超过 64 层的引用、在错误事件中调用专用节点都会被拒绝。每次施法最多处理 1024 个动作节点，执行嵌套深度上限 128。把反复施放写成有明确周期和终止条件的技能。

## 绑定冷却、技能充能和公共冷却

- `cooldown-ticks` 只管一个怪物的一条绑定。`timer` 的 `interval` 写在 `trigger` 同级。两者均为 1 至 1200 个实体刻。计时器在实体休眠时不会补发。
- 多条绑定共用次数时，将独立技能的根改成 `type: charges`，加 `params: {capacity: 2, recharge: 80}`，保留 `actions`。同一怪物初始有两层，每 80 刻补一层，再次消耗不会重置已有进度。容量 1 至 64，周期 1 至 1200 刻。根条件通过且技能可用便扣层。
- `add-charges` 用 `skill` 与 `amount` 补层。`set-cooldown` 用 `skill` 与 `ticks` 锁定充能技能，填 0 解锁但不补层。两者都要指定受管实体选择器。`set-cooldown` 省略 `skill` 时设置公共冷却，参与互斥的入口需各自用 `skill-state` 检查公共 `cooldown` 等于 0。
- `skill-state` 可作条件、过滤器或数值输入。指定技能时 `property` 可以是可用层数 `charges`、上限 `capacity`、下一层等待刻数 `recharge`，或解锁且可用一层还需的刻数 `cooldown`。省略技能只读公共冷却。

## 延迟、等待和清理

`delay` 与尚未满足的 `wait-until` 会让同级动作继续。依赖结果的动作应放进内部。`wait-until` 先检查一次 `until` 条件列表，再每隔 `params.interval` 刻检查，默认 1 刻。`params.timeout` 到期时再检查一次，通过则执行 `actions`，否则执行可选的 `on-timeout`。等待、延迟、光环周期和持续时间均用 1 至 1200 刻。

光环只加在施法者身上。`max-stacks` 默认 1，最高 8。超过上限时替换最早的同名层，旧层不执行 `on-end`。`speed-multiplier` 的临时修饰随层移除。`on-start` 立即可看到新层，周期恰好落在结束刻时仍会执行最后一次。

`aura-stacks` 和 `dispel` 用区分大小写的 `id` 或忽略大小写的 `tag` 二选一。标签可跨编号统计。`dispel` 默认清除自身全部匹配层，也能配实体选择器和过滤器。`limit` 每目标 1 至 64 层，优先移除最早的层。驱散立即移除效果，在持有者的下一次任务刻执行一次结束动作，原触发者保持不变。

每只怪最多挂起 64 个任务。延后执行时保留事件、原点与目标 UUID，重新检查实体，另建[施法变量](state-and-variables.md)。原有目标全部失效就跳过，不寻找替补。卸载或成功重载会丢弃旧任务和冷却，充能恢复满层，旧光环不补发结束动作。检查或重载失败时原配置继续生效。
