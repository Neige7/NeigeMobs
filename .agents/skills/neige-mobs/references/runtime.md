# 安装、连接和附属

## 服务端

- 1.3.0 的 [Java API 与 Bukkit 事件](../../../../docs/server-api.md)从 `server-plugin:api.NeigeMobsApi#runIfReady`、`server-plugin:api.NeigeMobsApi#cast` 及 `server-plugin:event.NeigeMobSpawnEvent` 入手。按目标版引入 NeigeItems 事件基类，注册具体事件类。验证取消释放占位、读档重新激活、跨区域调度和旧附属二进制兼容。

- 先核对[安装](../../../../docs/getting-started.md)和[兼容表](../../../../docs/compatibility-1201.md)。26.3 Paper 和 Folia 共用 `server-plugin`，1.20.1 Paper 使用 `server-1201`。每个后端各装一份 NeigeItems 和 MySQLSaferModified。按[插件声明](../../../../server-plugin/src/main/resources/plugin.yml)核对依赖和权限。`server-plugin:NeigeMobsPlugin#onEnable` 还检查数据库就绪状态。
- [bStats](../../../../docs/getting-started.md#bstats) 从 `server-plugin:NeigeMobsPlugin#onEnable` 到 `server-plugin:MobMetrics#start` 和 `server-plugin:NeigeMobsPlugin#onDisable`。两版后端复用 NeigeItems 运行包中的 bStats，项目 ID 为 `36294`。Paper 走 Bukkit 入口，Folia 在 `server-plugin:MobMetrics#startFolia` 使用全局区域调度器。用本地接收端验证共享开关、重载不重复注册和停服释放，避免测试数据进入线上项目。
- [升级](../../../../docs/upgrading.md)前备份配置、世界和变量存储。按 `server-plugin:migration.UpgradeCheck#prepare` 和 `server-plugin:NeigeMobsPlugin#onServerLoad` 核对 `migrations/` 的[版本索引](../../../../server-plugin/src/main/resources/migrations/index.yml)与启动提示。已有安装缺少新装示例时只合入所需定义，保留用户 ID。定义检查失败时先修复，再重启确认版本记录。
- [附属接入](../../../../docs/server-api.md)从 `server-plugin:NeigeMobsPlugin#onLoad` 到 `server-plugin:entity.MobService#find`，仅在插件已启用且当前区域拥有实体时访问。按需求选择 `server-plugin:script.SkillExtensions#register`、`server-plugin:entity.MobGoals#register`、`server-plugin:entity.MobNavigation#register` 或 `server-plugin:entity.AttributeOverrides#register`。保留并关闭注册句柄，核对 `server-plugin:entity.MobService#disabled`。

## 技能扩展参数

- 1.4.0 的 `SkillExtensions.Handler.validate` 默认留空，保留 `register`、`run` 和原有 lambda。按[条件示例](../../../../docs/server-api.md#校验技能扩展参数)核对 `action`、`selector`、`condition`、`filter`，`goal` 仍用 AI 目标接口。附属在 `onLoad` 注册后，首次校验可能早于其 `onEnable`。
- 1.5.0 的 `server-plugin:script.SkillExtensions#registerMap` 向 `MapHandler.validate` 和 `run` 传入同一份只读参数树，省略时为空表。`register` 仍接收字符串或 null。两种接口共用分类和 ID，不能重复注册。用 [Map 示例](../../../../docs/server-api.md#映射参数扩展)检查类型不匹配时的拒绝和重载回滚。
- 从 `server-plugin:definition.DefinitionCompiler#rule` 跟到 `server-plugin:script.SkillExtensions#validateArgument`。输入名集合只读。只做静态检查，不获取实体、不展开变量、不调用 `run`。外部引用在编译末尾检查。`server-plugin:definition.DefinitionStore#reloadAsync` 在发布线程完成该检查，`server-plugin:definition.DefinitionCompiler#checkNode` 在调用线程同步检查。预演权限仅影响执行。
- 核对注册关闭与批量释放后的 `unverified`，校验期间注册变化应报告 `EXTENSION_VALIDATOR`。旧附属、客户端和代理协议继续兼容，[无需手动迁移](../../../../docs/upgrading.md)。

## 清除怪物

- 从 1.2.0 起检查 `/neigemobs status` 的 `ledger.ready` 和 `server-plugin:entity.LedgerWriter#submit`。区域和全局线程不得等待写库，附属在所属区域检查 `server-plugin:entity.MobInstance#isReady`。旧快照看 `server-plugin:entity.SpawnLedger#restore` 的首次接管和历史排除。缺库时核对整套备份。
- 1.2.1 起比较 `ledger.lives` 与 `ledger.life-limit`，按[升级说明](../../../../docs/upgrading.md)运行 `:server-plugin:ledgerAudit`。源码在 `server-plugin/src/audit/java/pers/neige/mobs/entity/LedgerAudit.java`。只读检查全部世界，复核后仅生成副本。缺少维度、区块或外部存储时保留原库。

- [清除命令](../../../../docs/getting-started.md)要求独立权限 `neigemobs.kill`。在目标后端核实 UUID 或 NM 定义 ID。执行前确认范围和备份，`killall` 影响本后端所有世界。附属用 `server-plugin:entity.MobService#kill`、`server-plugin:entity.MobService#killType` 和 `server-plugin:entity.MobService#killAll`，完成后再调度新一批生成。
- 从 `server-plugin:entity.ActiveMobs#invalidate`、`server-plugin:entity.SpawnLedger#invalidate` 到 `common:common.MobSnapshot#decode` 和 `server-plugin:entity.MobService#prepare` 核对活动索引与存档标记。检查卸载、重启、重新加载和同类型新生怪物，区分已加载命中数与实际移除时间。旧占位限制见[刷新](../../../../docs/spawning.md)。

## 可选增强

- 参考[观察者示例](../../../../examples/views/mobs/guardian.yml)和[客户端表现](../../../../docs/client-effects.md)。`/neigemobs status` 中 `client-ready` 反映当前连接握手，`views-ready` 反映状态同步能力。`server-plugin:network.ClientLinks#onPluginMessageReceived` 核对会话和回包。`common:common.network.ClientViews#receive` 按连接接受状态，旧连接的包无效。
- 按 `client-mod:client.NeigeMobsMod#register`、`client-1201:client.NeigeMobsMod#receive` 和 `proxy-plugin:proxy.NeigeMobsProxyPlugin#onInitialize` 核对 NeoForge、Forge 与 Velocity。重连、换服和停止追踪后检查状态清除。
- 模型和动画另查 `server-plugin:network.EngineViews#update` 及 NeigeEngine 的模型 ID、资源与连接。分别验证无增强、仅状态同步和引擎外观可用的玩家，检查预警文本、阶段和实际显示。客户端诊断不参与伤害或奖励判定。
