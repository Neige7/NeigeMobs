# 刷新、装备和掉落

## 逐项定位未刷新的原因

1. 查[刷新](../../../../docs/spawning.md)和 `spawners/` 下的[哨位](../../../../server-plugin/src/main/resources/spawners/sentry.yml)。`/neigemobs spawner ruins:post` 只查询状态。示例默认停用，先把世界与坐标换成已加载、可站立的安全位置，再启用、检查、重载。`activation: manual` 要用 `activate-spawner` 或附属请求生成。
2. 从 `server-plugin:entity.SpawnService#request` 和 `server-plugin:entity.SpawnService#attempt` 看结果原因，确认世界、区块、区域归属和前置条件。默认示例容量一只，确认首次生成、重复请求被拒和死亡后冷却 30 秒。追踪 `server-plugin:entity.SpawnLedger#reserve`、`server-plugin:entity.SpawnLedger#birth`、`server-plugin:entity.SpawnLedger#finish`，区分卸载和销毁。核对冷却和 `server-plugin:entity.Encounters#removed` 的进度在同一事务落盘。
3. 自然替换查 `server-plugin:entity.SpawnService#replace`。`natural` 和 `encounter` 均不走普通手动请求。排查人数对等级的影响时对照 `level`、`scaling-range`、`level-per-player` 和 `world-scaling`，记录实际出生等级。

## 奖励核对

- 1.3.0 起依次区分 `server-plugin:event.NeigeMobDyingEvent`、`server-plugin:event.NeigeMobDeathEvent` 和 `server-plugin:event.NeigeMobDeathSettledEvent`。需要提交后发奖的附属只监听最后一项，按操作 UUID 去重。核对 `server-plugin:event.NeigeMobLootEvent` 改量、取消、无掉落、死亡与管理清除交错，不把提交成功当作物品已送达。

- 1.2.1 起用 `server-plugin:entity.ActiveMobs#resolve` 核对死亡操作 ID，普通卸载在派发前撤销预留。检查 `server-plugin:entity.MobService#prepare` 的两条路径，区块恢复既可能重建实例也可能复用对象。写锁下并发清除，验证同一个体只结算一次，卸载期间按 UUID 清除后不能重新激活。

- [装备和掉落](../../../../docs/loot.md)的物品 ID 先在 NeigeItems 中验证。`server-plugin:entity.MobItems#equip` 负责穿戴。`server-plugin:entity.MobService#dying` 可取消死亡，`server-plugin:entity.MobService#settle` 在预留确认后结算，账本提交成功才调度额外奖励。
- `drop-tables/` 下的[补给表](../../../../server-plugin/src/main/resources/drop-tables/sentry.yml)按相等权重抽一次，抽到 `nothing` 不重抽。检查 `server-plugin:entity.MobItems#roll` 与 `server-plugin:entity.MobItems#plan`。经验球追加到死亡处，保留原版奖励。验证分支时在隔离服用单一候选固定结果。
- 给 `weighted` 表的每个候选在 `type` 旁写 `weight`，默认 1，0 跳过。旧的 `params.weights` 不与新写法混用。`weight`、`chance`、`amount` 支持 [NI Evaluator](../../../../docs/state-and-variables.md#evaluator)，注意先抽后判概率，数量只算一次。确认零权重、空结果、越界数量、取消死亡和重复回调。
- 区分物品的 `ground`、`killer`、`contributors` 和 `highest-contributor`。贡献按实际贡献记录取人，仇恨排序无法代替。没有有效收件人、掉落区块卸载和复活取消均要单独核对。
