# 属性与等级

在 `mobs/` 里给一级怪物设基础值，再用 `params.level-modifiers` 指定每升一级的增量。这样[刷怪点](spawning.md)可以按人数调整难度，多处营地共用一份怪物定义。

## 会在受伤后变强的狼

将下面的内容保存为 `plugins/NeigeMobs/mobs/veteran.yml`。这只狼以四级出生，每次受伤存活后升一级。示例用于观察上限变化，长期使用时可加[条件](conditions-and-targets.md)限制最高等级。

```yaml
guide:veteran: # 会升级的老兵。
  type: wolf # 使用狼的行为。
  params: # 初始属性。
    level: 4 # 出生等级。
    attributes: # 一级基础值。
      max-health: 100 # 一级时的生命上限。
      attack-damage: 10 # 一级时的攻击力。
    level-modifiers: # 每级增量。
      max-health: 10 # 每级多 10 点生命上限。
      attack-damage: 2 # 每级多 2 点攻击力。
  skills: # 绑定受伤技能。
    - trigger: hurt # 扣血后仍存活时触发。
      type: set-level # 调整自身等级。
      params: # 等级运算。
        mode: add # 在当前等级上累加。
        value: 1 # 增加一级。
```

运行 `/neigemobs check`、`/neigemobs reload`，在空地执行 `/neigemobs spawn guide:veteran`。**计算顺序为一级基础值 + 每级增量 × (等级 − 1)**。下表按没有额外修饰符计算。

| 时机 | 等级 | 生命上限 | 基础攻击力 |
| --- | --- | --- | --- |
| 刚生成 | 4 | 130，满血 | 16 |
| 首次受伤并存活 | 5 | 140，保留扣血后的当前生命 | 18 |
| 再次受伤并存活 | 6 | 150，仍不自动治疗 | 20 |

可在附近只有这一只狼时用 `/data get entity @e[type=minecraft:wolf,sort=nearest,limit=1] Health` 查看当前生命。初始应为 130，受伤后低于 130。若要让升级同时回血，需再调用 `heal`。降低上限则会把当前生命截到新上限。

## 选择配置位置

| 需求 | 写法 | 注意事项 |
| --- | --- | --- |
| 基础属性 | `params.attributes` | 也可用 `params.max-health` 写生命上限，两处不能重复声明 |
| 生成等级 | `params.level`，默认 1 | 可用正小数。刷怪点可覆盖，移动和重载不重新计算存活实体的等级 |
| 实体开关 | `params.options` | `persistent` 管存档，`remove-when-far-away` 管玩家远离后的移除。`ai-enabled` 与 `aware` 分别控制 AI 和感知 |
| 运行中改等级 | `set-level` 的 `mode` 可选 `set`、`add`、`subtract`、`multiply`、`divide` | 操作数与结果都必须是有限正数。`metric` 的 `property: level` 读取对象等级，[脚本](javascript.md)用 `ctx.level` 读取施法者等级 |
| 改基础值 | `attribute` 指定 `name`、`mode`、`value` 和实体选择器 | 支持 `set`、`add`、`multiply`。有等级加成时会反推一级基础值 |
| 加临时效果 | `attribute-modifier` 指定 `name`、`operation`、`amount`、`id`、`duration` 和实体选择器 | 运算可选 `add-number`、`add-scalar`、`multiply-scalar`。目标、属性、ID 均相同会替换已有修饰符 |

例如四级时给攻击力基础值加 3 点，16 变为 19，升到五级后得到 21。存档恢复会保留已有基础值，避免重复叠加。修饰符的 `duration` 为 1–1200 时按施法者活动刻计时，成功重载会清理临时效果。省略或填 0 则随实体存档。

## 跨版本配置

执行 `/neigemobs describe mob wolf` 查看本服的 `attributes` 和 `mob-options`。两版共用下列 13 个属性名。

```text
armor armor-toughness attack-damage attack-knockback attack-speed
flying-speed follow-range jump-strength knockback-resistance luck
max-health movement-speed spawn-reinforcements
```

26.3 共有 40 项，还支持 `scale`、`gravity`、`step-height` 等。`attributes.gravity` 是数值，`options.gravity` 是开关。[1.20.1](compatibility-1201.md) 会拒绝平台不支持的属性。

属性是否生效也取决于[物种](mob-types.md)和 [AI 目标](ai-goals.md)。例如 `flying-speed` 不会赋予牛飞行能力。自定义近战用 `melee.params.interval` 定攻击间隔，用 `amount: attack-damage` 读取包含修饰符的最终攻击力，命中后仍有伤害减免。
