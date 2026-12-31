# 双版本安装与功能对照

下表以 [GitHub Releases](https://github.com/Neige7/NeigeMobs/releases) 的 1.4.0 版为例。其他发行版按游戏版本和组件名称选择，NeigeMobs 各端使用同一发行版。每个后端另装兼容的完整 NeigeItems，数据库配置见[快速开始](getting-started.md)。

| 环境 | 发行文件 | 放置位置 |
| --- | --- | --- |
| 26.3 · Paper / Folia | `NeigeMobs-MC26.3-ServerPlugin-Paper-Folia-v1.4.0.jar` | 后端 `plugins/` |
| 26.3 · NeoForge 26.3.0.117 | `NeigeMobs-MC26.3-ClientMod-NeoForge-v1.4.0.jar` | 可选，客户端 `mods/` |
| 1.20.1 · Paper build 117 | `NeigeMobs-MC1.20.1-ServerPlugin-Paper-v1.4.0.jar` | 后端 `plugins/` |
| 1.20.1 · Forge 47.3.0、47.4.1 | `NeigeMobs-MC1.20.1-ClientMod-Forge-v1.4.0.jar` | 可选，客户端 `mods/` |
| Velocity | `NeigeMobs-Velocity-ProxyPlugin-v1.4.0.jar` | 代理 `plugins/` |
| MySQLSaferModified | `MySQLSaferModified-1.2.7.jar` | 每个后端 `plugins/` |

26.3 的后端与客户端使用 Java 25，1.20.1 使用 Java 17。Velocity 两版共用，使用 Java 25。只给代理安装代理插件。两个游戏版本各用自己的世界和数据库，NeigeMobs 不转换游戏协议或世界数据。

两个游戏版本均支持[技能扩展参数校验](server-api.md#校验技能扩展参数)。1.4.0 保留原有附属的注册和执行接口，客户端与代理协议不变。在目标后端加载提供扩展的附属后再运行 `/neigemobs check`。

## 从 26.3 移植配置到 1.20.1

1. 把定义复制到目标后端的独立配置目录，保留子目录结构。两版共用 YAML、默认 JS、变量归属和技能调用规则。
2. 先执行 `/neigemobs describe mob wolf` 查看当前平台的字段。两版共有 79 种[基础生物](mob-types.md)。26.3 另有 11 种，例如 `breeze` 与 `copper-golem`。在 1.20.1 使用这些名称会校验失败。若需替代物种，新建 ID，避免旧存档与新物种冲突。
3. 逐项检查[属性](attributes-and-levels.md)、物品、附魔、药水、粒子与音效。26.3 提供 40 个属性键，1.20.1 提供 13 个。向牛设置攻击力不会自动补上近战行为。物品 ID 要在目标后端的 NeigeItems 中定义。
4. 执行 `/neigemobs check`，确认没有失败项，再执行 `/neigemobs reload`。在目标环境生成一只怪，检查实际选敌、命中和掉落。Folia 跨区域时，超出当前区域的候选可能无法读取。先让施法者、目标与刷怪点处于同一个已加载区域复核。

## 客户端需要装什么

| 玩家环境 | 可用能力与检查方式 |
| --- | --- |
| 原版游戏 | 能参与服务端战斗，看见原版生物和可用的原版预警。玩家查询 `/neigemobs status` 时 `client-ready: false` 属正常结果。 |
| 仅 NeigeMobs Mod | 握手完成后 `client-ready` 和 `views-ready` 应为 `true`。可接收逻辑类型、阶段与预警。 |
| 仅 NeigeEngine | 引擎独立协商。若后端和客户端均已接入且资源可用，可应用引擎模型。NeigeMobs 的客户端计数不因此增加。 |
| 两个 Mod | 分别核对两组连接和资源。收到阶段信息仍需正确的模型预设才能换模。 |

切服后在新后端重新执行 `/neigemobs status`。`clients` 是本后端完成 NeigeMobs 握手的人数。`neige-engine` 只报告后端引擎是否启用。详见[客户端表现](client-effects.md)和[常见问题](troubleshooting.md)。
