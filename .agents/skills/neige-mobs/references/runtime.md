# 安装、连接和附属

## 服务端

- 先核对[安装](../../../../docs/getting-started.md)和[兼容表](../../../../docs/compatibility-1201.md)。26.3 Paper 和 Folia 共用 `server-plugin`，1.20.1 Paper 使用 `server-1201`。每个后端各装一份 NeigeItems 和 MySQLSaferModified。按[插件声明](../../../../server-plugin/src/main/resources/plugin.yml)核对依赖和权限。`server-plugin:NeigeMobsPlugin#onEnable` 还检查数据库就绪状态。
- [升级](../../../../docs/upgrading.md)前备份配置、世界和变量存储。按 `server-plugin:migration.UpgradeCheck#prepare` 和 `server-plugin:NeigeMobsPlugin#onServerLoad` 核对 `migrations/` 的[版本索引](../../../../server-plugin/src/main/resources/migrations/index.yml)与启动提示。已有安装缺少新装示例时只合入所需定义，保留用户 ID。定义检查失败时先修复，再重启确认版本记录。
- [附属接入](../../../../docs/server-api.md)从 `server-plugin:NeigeMobsPlugin#onLoad` 到 `server-plugin:entity.MobService#find`，仅在插件已启用且当前区域拥有实体时访问。按需求选择 `server-plugin:script.SkillExtensions#register`、`server-plugin:entity.MobGoals#register`、`server-plugin:entity.MobNavigation#register` 或 `server-plugin:entity.AttributeOverrides#register`。保留并关闭注册句柄，核对 `server-plugin:entity.MobService#disabled`。

## 可选增强

- 参考[观察者示例](../../../../examples/views/mobs/guardian.yml)和[客户端表现](../../../../docs/client-effects.md)。`/neigemobs status` 中 `client-ready` 反映当前连接握手，`views-ready` 反映状态同步能力。`server-plugin:network.ClientLinks#onPluginMessageReceived` 核对会话和回包。`common:common.network.ClientViews#receive` 按连接接受状态，旧连接的包无效。
- 按 `client-mod:client.NeigeMobsMod#register`、`client-1201:client.NeigeMobsMod#receive` 和 `proxy-plugin:proxy.NeigeMobsProxyPlugin#onInitialize` 核对 NeoForge、Forge 与 Velocity。重连、换服和停止追踪后检查状态清除。
- 模型和动画另查 `server-plugin:network.EngineViews#update` 及 NeigeEngine 的模型 ID、资源与连接。分别验证无增强、仅状态同步和引擎外观可用的玩家，检查预警文本、阶段和实际显示。客户端诊断不参与伤害或奖励判定。
