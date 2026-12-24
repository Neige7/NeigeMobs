# 实体、AI 和首领

## 物种与属性

- 按[第一只怪物](../../../../docs/first-mob.md)从 `mobs/` 的[哨狼](../../../../server-plugin/src/main/resources/mobs/sentry.yml)开始。绑定的[护盾](../../../../server-plugin/src/main/resources/skills/last-stand.yml)和掉落表须同时存在。用 `/neigemobs spawn ruins:sentry` 生成。确认从高于 20 点降到 20 点时切为阶段 2、增加 4 点吸收，再次越线不重复。
- [物种](../../../../docs/mob-types.md)由 `gradle/mob-types.gradle` 基于 [26.3](../../../../server-plugin/src/modern/mob-types.txt) 和 [1.20.1](../../../../server-1201/src/main/mob-types.txt) 两份清单生成。先核对目标服 `describe mob`，再看 `server-plugin:entity.NmsAccess#create` 与 `server-1201:entity.NmsAccess#create`。访问 Bukkit 实体用 `server-plugin:entity.MobInstance#getMob`。
- [等级和属性](../../../../docs/attributes-and-levels.md)从 `server-plugin:entity.MobService#spawn` 到 `server-plugin:entity.MobInstance#configure`。区分首次生成的等级覆盖、基础属性和恢复存档。检查 `common:common.MobSnapshot#decode` 及两个版本的 `server-plugin:entity.NmsAttribute#install`、`server-1201:entity.NmsAttribute#install`。附属依赖的外部数值变化后用 `server-plugin:entity.MobInstance#invalidateAttribute` 使缓存失效。

## AI 与主从

- [AI 目标](../../../../docs/ai-goals.md)中 `append` 与原版共同调度，`replace` 暂停两组原版目标，仍保留 Brain 和物种逻辑。查 `server-plugin:entity.MobAi#install`、`server-plugin:entity.MobAi#close`。按[巡逻](../../../../examples/ai/mobs/scout.yml)替换绝对坐标，按[猎犬](../../../../examples/ai/mobs/hunter.yml)检查移动权抢占、追击和近战的优先级。相同控制权下较小优先级值在前。
- [警戒犬](../../../../examples/ai/mobs/watchdog.yml)先筛村民，再以 `candidate` 读取生命百分比。新目标最多 50%，当前目标容许到 75%。等一次重新评估再确认换目标。检查无效目标、同阵营、视线和区域，追到 `server-plugin:entity.MobAi#attackable`、`server-plugin:entity.MobInstance#canTarget`。`must-reach` 只比较路径终点 XZ，不能据此保证能登高。单独的 `look` 不发起攻击。
- [首领协作](../../../../docs/bosses.md)对照[守门人](../../../../examples/boss/mobs/warden.yml)。先检查左右五格落点。`before-damage` 保底后由 `hurt` 下穿血线，先切阶段再召唤。把直接召唤者、主人和实际发信者分开检查。区分 `threat: share` 和 `threat: copy`。核对 `server-plugin:entity.MobInstance#signal`、`server-plugin:entity.MobInstance#getChildren`。最后一个子代死亡、超时消失和载入后子代缺失分别检查 `child-death`、`timer` 和 `load` 的退场条件。
