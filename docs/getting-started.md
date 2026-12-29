# 快速开始

先让一位管理员用普通客户端进入后端，生成一只哨狼。能看到哨狼、让它在半血时获得护盾，就确认了从配置加载到实战触发的整条路径。自定义模型和动画可以稍后再装。

## 1. 选择安装包

从 [GitHub Releases](https://github.com/Neige7/NeigeMobs/releases) 的 **Assets** 下载同一发行版的文件。按[双版本对照表](compatibility-1201.md)核对完整文件名。

| Minecraft | 后端 | 运行 Java | 可选的客户端 |
| --- | --- | --- | --- |
| 26.3 | Paper 或 Folia | 25 | NeoForge 26.3.0.117 |
| 1.20.1 | Paper | 17 | Forge 47.4.1 或 47.3.0（NeigeMobs 1.0.1 起） |

每个后端的 `plugins/` 都要放以下三个插件。已有前置时核对版本，避免同一插件放两份。

- **[NeigeItems](https://github.com/Neige7/NeigeItems-Kotlin/releases)** 提供物品定义、生成和服务端脚本引擎。请下载适配当前游戏版本的完整插件。1.22.3 内置的改版 Nashorn 15.11.10 与离线预演一致，无需另装脚本引擎。
- **MySQLSaferModified** 提供数据库连接、玩家锁和保存服务。两版均可用本次发行随附的 `MySQLSaferModified-1.2.7.jar`。
- **NeigeMobs** 选择文件名含当前游戏版本和 `ServerPlugin` 的 JAR。

## 2. 准备数据库并启动

1. 已有服务器先按[升级与回退](upgrading.md)备份。首次配置数据库时，可先只装两个前置，启动一次生成它们的目录，再正常停服。
2. 在 MySQLSaferModified 的配置中接入可用的 MySQL 数据库，确认该库允许创建和读写插件表。多后端共享玩家变量时，使用同一数据库、相同的玩家 UUID 体系，每个后端使用独立、稳定的 `server-id`。只有一台后端也需要数据库就绪。
3. 放入 NeigeMobs 的后端插件。通过 Velocity 登录时，在代理的 `plugins/` 另放一份 `Velocity-ProxyPlugin`，代理运行 Java 25。直连跳过代理步骤。
4. 先启动后端，确认两个前置成功启用，再启动代理。新安装会在 `plugins/NeigeMobs/` 生成定义。留意启动结束后的版本提示。
5. 如需增强显示，将匹配加载器的 `ClientMod` 放在玩家实际启动的实例的 `mods/`。自定义模型与动画另需可选的 [NeigeEngine](https://github.com/Neige7/NeigeEngine/releases) 和相应资源。见[客户端表现](client-effects.md)。

### bStats

从 1.2.2 起，Paper 和 Folia 后端使用 NeigeItems 内置的 bStats，项目 ID 为 `36294`。后端启用时注册一次，`/neigemobs reload` 不会重复注册。客户端 Mod 和 Velocity 插件不参与统计。统计初始化失败时，NeigeMobs 仍可运行。

启用后，bStats 定期发送服务器的随机标识、在线人数、在线模式、服务端名称和版本、NeigeMobs 版本、Java 版本、操作系统信息和处理器核心数。NeigeMobs 不添加自定义图表，也不发送玩家姓名、玩家 UUID、聊天内容、怪物定义或死亡记录。

如需关闭，在每个后端的 `plugins/bStats/config.yml` 中设置 `enabled: false`，保留其他字段并重启后端。这会同时影响共用该文件的其他插件。

## 3. 检查并生成

以下命令按游戏内输入书写。控制台去掉开头的 `/`。`spawn` 要由玩家在游戏里执行。命令与权限见[插件声明](https://github.com/Neige7/NeigeMobs/blob/main/server-plugin/src/main/resources/plugin.yml)。

| 命令 | 成功时看到什么 |
| --- | --- |
| `/neigemobs status` | `neige-items`、`database-ready` 都为 `true`，`active-revision` 标识当前定义。未装引擎时 `neige-engine` 为 `false`。 |
| `/neigemobs check` | 编译磁盘上的整套定义。全新安装应得到 `status: passed`。该命令不发布改动。 |
| `/neigemobs spawner ruins:post` | 新装的手动点位 `active: false`，不会自行刷怪。 |
| `/neigemobs spawn ruins:sentry` | 玩家脚下出现一只 40 点生命的狼，命令返回其 `uuid`。 |

站在空旷处，让哨狼从高于 20 点生命降到 20 点或更低，保持存活。第一次跨线会发出预警并增加 4 点吸收。继续攻击不会重复获得护盾。[哨狼](../server-plugin/src/main/resources/mobs/sentry.yml)调用[独立技能](../server-plugin/src/main/resources/skills/last-stand.yml)。已有数据目录可能不含这些示例，可直接按[第一只怪物](first-mob.md)添加自己的定义。

四个权限默认授予管理员。`neigemobs.status` 查询状态，`neigemobs.spawn` 允许在本人位置生成，`neigemobs.admin` 管理检查、查询、预演和重载，`neigemobs.kill` 单独控制清除。出现 `UNKNOWN_MOB` 或没有活动版本时，先看[排查步骤](troubleshooting.md)。要从源码构建，请看[源码指南](source-guide.md)。

## 清除怪物

玩家和控制台均可使用。清除覆盖当前后端的全部世界，包含已卸载的怪物。先在副本验证范围，清除后无法通过重载撤销。

| 目标 | 命令 |
| --- | --- |
| 一只怪物 | `/neigemobs kill <UUID>`，使用 `spawn` 返回的完整 UUID |
| 一个定义 | `/neigemobs kill ruins:sentry`，不影响共用同一原版物种的其他定义 |
| 本后端所有 NM 怪物 | `/neigemobs killall` |

回执 `matched-active` 只统计本次新标记的已加载目标。即使为 0，清除仍覆盖已卸载的目标，已删除配置的类型也能清理。按 UUID 清除会删除对应的存活登记，按类型或全服清除会更换相应的世代标记。旧存档的处理见[升级说明](upgrading.md)。

已加载的目标分批移除，未加载的目标在下次进入世界时移除，不强制加载区块。清除不会触发死亡技能、奖励或死亡冷却，不会关闭刷怪点。要阻止补刷，请先停用相关点位。附属调用见[服务端 API](server-api.md)。
