# 装备与掉落表

NeigeItems 定义物品的材质、名称和附魔。NeigeMobs 按物品 ID 给怪物穿戴装备，在死亡确认后决定抽取哪项奖励以及谁能拾取。两版服务端使用同一套写法，玩家无需安装客户端 Mod。

## 让卫兵佩剑，击败后有机会掉宝石

先在 NeigeItems 中准备一把剑 `GuardBlade` 和一颗宝石 `RuinsGem`，或将下文两处物品 ID 换成本服已有的 ID。把卫兵写到 `plugins/NeigeMobs/mobs/keeper.yml`。

```yaml
guide:keeper: # 卫兵 ID。
  type: zombie # 僵尸可以手持武器。
  params: # 装备和奖励。
    equipment: # 出生装备。
      main-hand: GuardBlade # 替换为实际的剑 ID。
    drops: # 独立处理以下奖励。
      - type: experience # 追加公共经验球。
        params: # 经验设置。
          amount: 7 # 七点经验。
      - type: table # 调用共享表。
        params: # 表引用。
          table: guide:cache # 引用下方定义。
```

把共用奖励写到 `plugins/NeigeMobs/drop-tables/cache.yml`。其他怪物也能引用 `guide:cache`。每个候选的 `weight` 和 `type` 同级。宝石占 3 份，空结果占 1 份。先按 `3 / (3 + 1)` 选中宝石，再按 0.8 的概率发奖。每次击杀最终有 **60%** 的概率产生一份两颗宝石的奖励。无论是否掉宝石，都会追加 7 点公共经验。

```yaml
guide:cache: # 补给表 ID。
  type: weighted # 按权重单抽。
  params: # 抽取参数。
    drops: # 每个候选自带权重。
      - type: item # 生成 NeigeItems 物品。
        weight: 3 # 宝石占三份。
        params: # 物品设置。
          item: RuinsGem # 替换为实际的宝石 ID。
          amount: 2 # 每份两颗。
          chance: 0.8 # 选中后再按八成概率判定。
          recipient: highest-contributor # 归最高贡献玩家。
      - type: nothing # 本次不发物品。
        weight: 1 # 空结果占一份。
```

先运行 `/neigemobs check` 核对物品和表引用，再执行 `/neigemobs reload`。用 `/neigemobs spawn guide:keeper` 生成卫兵，确认主手持剑。检查拾取归属时，可临时把空结果的 `weight` 改为 0，物品的 `chance` 改为 1。让两名玩家参与，使伤害贡献最高者与最后一击者不同，确认物品归前者。检查完恢复原配置并重载。

## 按怪物等级调整奖励

将上面宝石的 `weight` 改为 `"<level>"`，等级 1 和 3 的怪物抽中宝石的概率分别是 1/2 和 3/4。乘以 `chance: 0.8` 后，实际发奖率分别是 40% 和 60%。也可用 `weight: "js: global.phase >= 2 ? 3 : 0"` 限定第二阶段才掉宝石。

`weight`、`params.chance` 和 `params.amount` 都支持 [NeigeItems Evaluator](state-and-variables.md#evaluator)。死亡结算提供 `<level>`、`<phase>`、`<mobId>`、`<caster>` 和 `<event>`。事件名为 `death`。有击杀玩家时 `<trigger>` 是其 UUID，只有本区域的击杀玩家才绑定到 `player`。按贡献分配仍共用同一次抽取。

## 装备与掉率

- `params.equipment` 支持 `main-hand`、`off-hand`、`head`、`chest`、`legs`、`feet`。旧写法 `params.item` 也写主手，不能重复配置。出生时仅写指定槽位，其原版掉率设为 0。恢复存档沿用已保存的装备。
- 技能 `equip` 使用 `slot` 和 `item` 替换装备，`drop-chance` 为 0–1，默认 0，仍受原版掉落规则影响。`copy-equipment` 从首个有效的非玩家、非自身来源复制到施法者，默认复制六槽。来源空槽会跳过，已复制槽的掉率置零。
- [条件与过滤器](conditions-and-targets.md) `wearing` 要求 `slot`，另从 `material` 或 `item` 中选一个。`material: iron-helmet` 匹配材质，`item` 精确匹配 NeigeItems ID。`enchantment-level` 使用 `minecraft:unbreaking` 这样的附魔名。省略槽位或用 `all` 会累加六槽直接附魔的等级。

## 抽取顺序与归属

怪物的 `params.drops` 和 `type: all` 表按顺序独立处理每项，不接受 `weight`。`weighted` 每次只求一次各项权重，省略为 1，0 跳过，全部为 0 时不发奖。可继续使用旧的正数数组 `params.weights`，长度须等于候选数，同表不可混用两种写法。

选中后才判定 `item`、`experience`、`table` 的 `chance`，默认 1，允许 0–1。表引用命中后才进入子表。抽中 `nothing` 或概率未命中都不重抽。物品数量为 1–64，经验点数为 1–32767，均须为整数。权重无效时跳过本次单抽，概率或数量无效时跳过该项，后台记录配置位置。经验球始终公开，保留原有经验和其他原版掉落。

| `item.params.recipient` | 谁能拾取 |
| --- | --- |
| `ground` | 默认公共掉落 |
| `killer` | 原版记录的击杀玩家 |
| `highest-contributor` | 当前世界中累计贡献最高的玩家，同分取先入表者 |
| `contributors` | 当前世界中仍在贡献表的每名玩家各一份，共享同一次抽取结果 |

个人奖励通过地面掉落物的原版归属实现。没有符合条件的玩家就跳过。仇恨变化不改贡献，见[首领与护卫](bosses.md)。

死亡预留提交后才进入原版死亡流程。取消死亡和管理清除均不发奖。确认死亡只抽一次，等存活登记、占位、冷却与遭遇进度的事务成功后，再调度死亡地点所属区域投放额外奖励。进程中断、区块卸载或物品创建失败可能少发，重启后不补发。原版掉落、第三方脚本和玩家背包不参与账本事务，无法保证独立回档后的物品数量。

## 检查失败时

用 `/neigemobs describe drop` 和 `/neigemobs describe drop-table` 查看参数。怪物列表最多 32 项，每表 1–32 项。引用可以嵌套，禁止循环。展开上限为 64 个节点，引用本身也计数，独立项相加，单抽分支取最大值。`chance: 0` 仍参与检查。离线缺少 NeigeItems 清单时，`unverified` 的引用要到实际服务器复核。
