# 选择怪物物种

想做一只会射箭的守卫，先选 `skeleton`。想要能沿墙爬行的伏兵，先选 `spider`。`type` 决定原版生物的外形、碰撞箱、移动方式和默认行为。文件里的顶层 ID 决定它用哪套玩法配置，多个 ID 可以用同一种生物。

## 放一名守卫

把下面的定义放到 `plugins/NeigeMobs/mobs/gate.yml`。它沿用骷髅的 AI，发光方便在远处辨认。请先选一块有屋顶的空地，骷髅仍会在阳光下燃烧。

```yaml
guide:gate: # 城门守卫的唯一 ID。
  type: skeleton # 保留骷髅的原版特性。
  params: # 出生参数。
    max-health: 40 # 出生时有 40 点生命。
    options: # 实体开关。
      glowing: true # 显示发光轮廓。
```

1. 运行 `/neigemobs check`，检查通过后执行 `/neigemobs reload`，等到 `applied=true`。
2. 在游戏内执行 `/neigemobs spawn guide:gate`。确认脚下出现一只发光的骷髅。自然生成的普通骷髅不受这份定义影响。
3. 需要调整射程、速度或生命时，先用 `/neigemobs describe mob skeleton` 查看当前平台的字段，再按[属性与等级](attributes-and-levels.md)配置。换敌、追击和巡逻见 [AI 目标](ai-goals.md)。

## 两版可以选哪些物种

26.3 Paper、Folia 和 1.20.1 Paper 共用以下 **79** 个 `type`。名称用小写和短横线。比如铁傀儡写 `iron-golem`。原版客户端能看到对应的原版生物，[额外模型和表现](client-effects.md)单独配置。

```text
allay axolotl bat bee blaze camel cat cave-spider chicken cod cow creeper
dolphin donkey drowned elder-guardian ender-dragon enderman endermite evoker
fox frog ghast giant glow-squid goat guardian hoglin horse husk illusioner
iron-golem llama magma-cube mooshroom mule ocelot panda parrot phantom pig
piglin piglin-brute pillager polar-bear pufferfish rabbit ravager salmon sheep
shulker silverfish skeleton skeleton-horse slime sniffer snow-golem spider
squid stray strider tadpole trader-llama tropical-fish turtle vex villager
vindicator wandering-trader warden witch wither wither-skeleton wolf zoglin
zombie zombie-horse zombie-villager zombified-piglin
```

26.3 还支持以下 **11** 种，共 90 种。给 [1.20.1](compatibility-1201.md) 部署同一套配置时，应移出这些定义及其引用。即使没计划生成它们，也会在整包检查时遇到未知类型。

```text
armadillo bogged breeze camel-husk copper-golem creaking happy-ghast nautilus
parched sulfur-cube zombie-nautilus
```

能作为基类的是原版 `Mob`。玩家、盔甲架、载具、投射物、展示实体和龙的部件都不在这个范围内。物种清单见 [26.3](https://github.com/Neige7/NeigeMobs/blob/main/server-plugin/src/modern/mob-types.txt) 和 [1.20.1](https://github.com/Neige7/NeigeMobs/blob/main/server-1201/src/main/mob-types.txt) 源文件。

## 已生成的实体怎么办

- 保留存档中的 ID 和物种配对。若想把守卫换成蜘蛛，新建 `guide:wall-guard`，将[刷怪点](spawning.md)改为引用新 ID，再处理旧守卫。
- 若恢复时出现 `BASE_MISMATCH`，原实体会保留。先把旧 ID 的 `type` 改回原物种，检查并重载，再让相应区块重新加载。
- 选择物种时也要考虑环境。水生物需要合适的水域，飞行行为需要相应的导航能力。`zombie` 有日照豁免，其他物种沿用自身的日照逻辑。
