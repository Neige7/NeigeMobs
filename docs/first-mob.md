# 第一只怪物

给一只 40 点生命的狼加上半血预警。它在受伤后首次降到 20 点或更低时进入第二阶段。治好后再受伤也不会重复预警。这个例子只需要一个 YAML 文件，不依赖其他示例或客户端 Mod。

## 1. 写入定义

在后端新建 `plugins/NeigeMobs/mobs/forest/scout.yml`，用 UTF-8 保存以下完整内容。缩进用空格。文件可以移动到 `mobs/` 的其他子目录，存档仍按 `forest:scout` 识别它。

```yaml
# 用独立 ID 保存这只巡林狼的定义。
forest:scout:
  # 继承原版狼的行为。
  type: wolf
  # 生成属性。
  params:
    # 生命上限为 40 点。
    max-health: 40
  # 挂载受伤技能。
  skills:
    # 实际扣血后判断。
    - trigger: hurt
      # 按顺序执行两个动作。
      type: sequence
      # 两个条件都需要通过。
      conditions:
        # 只在第一阶段触发。
        - type: phase
          # 检查当前阶段。
          params: {equals: 1}
        # 比较本次受击前后的血量。
        - type: health-crossing
          # 降到恰好半血也触发。
          params: {percent: 50, comparison: le}
      # 按声明顺序执行。
      actions:
        # 先切换到第二阶段。
        - type: set-phase
          # 后续攻击不能再通过第一阶段的条件。
          params: {phase: 2}
        # 再提示追踪这只狼的玩家。
        - type: warn
          # 显示在快捷栏上方。
          params: {message: "巡林狼进入第二阶段！"}
```

`skills` 中的每条绑定都要指定事件。这里用 `hurt` 观察已发生的扣血。`health-crossing` 比较前后的生命百分比，`phase` 负责限制重复触发。若要在扣血前限制伤害，改看[战斗事件](combat-events.md)。

## 2. 检查并发布

1. 控制台执行 `neigemobs describe condition health-crossing` 查看字段与单位，再执行 `neigemobs check`。应得到 `status: passed`。保存这次的 `revision`。
2. 执行 `neigemobs reload`，等待最终回复。`applied: true` 且 `active-revision` 与上一步相同，说明这份定义已生效。
3. 以有 `neigemobs.spawn` 权限的玩家在开阔处执行 `/neigemobs spawn forest:scout`。成功时返回 UUID。在控制台执行这条命令会得到 `PLAYER_OR_PERMISSION_REQUIRED`。

若尚未发布过此 ID，单独执行 `check` 后立即生成会收到 `UNKNOWN_MOB`。配置通过检查后仍需重载。

## 3. 验证触发时机

以下数字是实际生命值。请用非致命伤害逐步验证，留意护甲、吸收与无敌时间。

| 生命变化 | 预期结果 |
| --- | --- |
| 40 → 21 | 未跨线，无预警。 |
| 21 → 20 | 恰好半血，进入第二阶段并预警一次。 |
| 20 → 19 | 已在阈值内，无预警。 |
| 治疗到 30，再降到 18 | 又一次跨线，第一阶段条件不再成立，无预警。 |

若要重新观察首次触发，请生成新个体。重载不会把已存在的狼重置到第一阶段。普通的原版狼也不会自动套用这份定义。

## 4. 复用技能

需要多只怪物共用同一套逻辑时，把 `sequence`、条件和动作放进 `skills/` 的独立定义。怪物保留 `trigger: hurt`，用 `type: cast` 和 `params.skill` 指向技能 ID。参考[默认哨狼](../server-plugin/src/main/resources/mobs/sentry.yml)和[护盾技能](../server-plugin/src/main/resources/skills/last-stand.yml)。下一步可用[配置实例](recipes.md)把技能、变量和刷怪点连起来。
