# 技能绑定、目标和事件

- Java 事件见[服务端 API](../../../../docs/server-api.md)。从 `server-plugin:entity.MobInstance#cast` 经 `server-plugin:combat.HurtSkills#cast` 核对独立施法和 YAML、JS 嵌套调用。检查 `server-plugin:event.NeigeMobSkillCastEvent` 的取消、选择器过滤与离线预演隔离。API 施法不能假造濒死或伤害上下文。

- 1.2.0 的死亡入口见双版 `mob.java.template`、`server-plugin:entity.MobInstance#beginDeath` 与 `server-plugin:entity.MobService#claim`。用直接设零血、伤害、图腾、取消和清除交错验证。死亡事件在预留提交后执行，取消后等 `server-plugin:entity.SpawnLedger#cancel` 提交才解冻。强停后未决死亡不发奖、不计击杀。

- [技能系统](../../../../docs/skill-system.md)的入口分为 `mobs/` 下的事件绑定与 `skills/` 下的动作定义。按[守卫](../../../../server-plugin/src/main/resources/mobs/guardian.yml)中的 `trigger: hurt` 找到[半血反击](../../../../server-plugin/src/main/resources/skills/half-health.yml)。动作 `cast` 通过 `params.skill` 引用独立 ID。组合节点 `sequence` 的条件全部通过才按顺序运行。核对 `server-plugin:definition.DefinitionCompiler#rule` 与 `server-plugin:combat.HurtSkills#dispatch`。
- [条件与目标](../../../../docs/conditions-and-targets.md)先确认事件是否提供攻击者、候选和坐标。施法者条件用 `conditions`，逐候选筛选用 `filters`。区分实体列表和位置，用 `with-targets` 保存选择，内部用 `selected` 消费。查 `server-plugin:combat.TargetGeometry#contains` 及 `server-plugin:combat.HurtSkills#highest`。仇恨最高者、当前攻击目标和贡献最高者可以是不同实体。
- [战斗事件](../../../../docs/combat-events.md)从 `server-plugin:entity.MobService#damage` 分别查攻击方 `before-attack`、受击方 `before-damage`，注意取消、基础伤害与减免后血线保底。治疗拦截看 `server-plugin:entity.MobService#heal`。核对实际生命变化时跟到 `server-plugin:entity.MobInstance#finishDamage` 和 `server-plugin:combat.HurtSkills#hurt`。攻击通知看 `server-plugin:entity.MobEvents#attack`。
- 单次半血反击应同时约束 `phase` 与 `health-crossing`。先过线再切阶段，随后对有效仇恨目标提交 8 点基础伤害。测试恰好落在阈值、已低于阈值、回血再穿线和无有效目标。无目标时尤其要确认先执行的阶段写入是否符合设计。
