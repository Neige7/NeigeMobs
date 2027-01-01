# NeigeMobs 1.5.0

**简体中文** · [English](README.en.md)

**NeigeMobs 是免费开源的 Minecraft 怪物插件，支持 26.3 和 1.20.1。** 用 YAML 和 JavaScript 配置怪物、AI、技能、刷新和掉落。战斗由服务端结算，客户端 Mod 可选。

[在线手册](https://neige7.github.io/NeigeMobs/) · [中文手册](docs/README.md) · [Codex Skill](.agents/skills/neige-mobs/SKILL.md) · [赞助致谢](#赞助致谢) · [GPLv3](LICENSE)

| 章节 | 文档 |
| --- | --- |
| 开始使用 | [快速安装](docs/getting-started.md) · [双版本对照](docs/compatibility-1201.md) · [第一只怪物](docs/first-mob.md) · [配置实例](docs/recipes.md) |
| 生物与刷新 | [生物类型](docs/mob-types.md) · [属性与等级](docs/attributes-and-levels.md) · [AI 目标](docs/ai-goals.md) · [首领与随从](docs/bosses.md) · [刷怪点](docs/spawning.md) · [装备与掉落](docs/loot.md) |
| 技能与战斗 | [技能系统](docs/skill-system.md) · [战斗事件](docs/combat-events.md) · [条件与目标](docs/conditions-and-targets.md) · [状态与变量](docs/state-and-variables.md) · [JavaScript](docs/javascript.md) · [客户端表现](docs/client-effects.md) |
| 开发与维护 | [服务端 API](docs/server-api.md) · [升级与回退](docs/upgrading.md) · [排障](docs/troubleshooting.md) · [源码与构建](docs/source-guide.md) |

1.5.0 新增[映射参数扩展](docs/server-api.md#映射参数扩展)。附属用 `SkillExtensions.registerMap` 接收只读的 YAML 映射。用 `/neigemobs describe` 查看各扩展接受的参数类型，修改后运行 `/neigemobs check`。现有字符串附属[无需手动迁移](server-plugin/src/main/resources/migrations/1.5.0.md)。

1.3.1 的编译、测试和离线工具使用与 NeigeItems 1.22.3 相同的 Nashorn 15.11.10。后端由 NeigeItems 完整插件提供脚本引擎，[无需手动迁移](server-plugin/src/main/resources/migrations/1.3.1.md)。

1.3.0 为附属提供 [Java API 和 Bukkit 事件](docs/server-api.md)。用 `getApi()` 查找、生成和调度怪物，干预战斗和技能，按死亡操作 UUID 处理已提交的结算。保留既有服务入口，[无需手动迁移](server-plugin/src/main/resources/migrations/1.3.0.md)。

## 安装

从 [GitHub Releases](https://github.com/Neige7/NeigeMobs/releases) 下载匹配游戏版本的 `ServerPlugin`。按需下载同一发行版的 `ClientMod` 和两个游戏版本共用的 `Velocity-ProxyPlugin`。升级前先[备份配置与存档](docs/upgrading.md)，移出旧 JAR。

| Minecraft | 后端 | 可选客户端 | 游戏与后端 Java |
| --- | --- | --- | --- |
| 26.3 | Paper 或 Folia | NeoForge 26.3.0.117 | 25 |
| 1.20.1 | Paper build 117 | Forge 47.3.0、47.4.1 | 17 |

1.2.2 后端通过 NeigeItems 内置的 [bStats](docs/getting-started.md#bstats) 上报基础统计，项目 ID 为 `36294`。[升级无需手动迁移](server-plugin/src/main/resources/migrations/1.2.2.md)。如需关闭，在后端 `plugins/bStats/config.yml` 中设置 `enabled: false` 并重启。此设置由多个插件共用。

支持[按 UUID、定义或全服清除](docs/getting-started.md#清除怪物)和[存活登记容量保护与停服核对](docs/upgrading.md)。请成套备份世界和插件数据。死亡事件可能跨刻，异常中断的未决死亡按无奖励移除处理。

在 Forge 47.3.0 上遇到 `ResourceLocation.parse` 启动错误时，请将客户端 Mod 更新至 1.0.1 或更高版本。

每个后端的 `plugins/` 放入 NeigeMobs、另行下载的 [NeigeItems 完整插件](https://github.com/Neige7/NeigeItems-Kotlin/releases)和 `MySQLSaferModified-1.2.7.jar`。后者在同一 Release 的 **Assets** 与[仓库](libs/MySQLSaferModified-1.2.7.jar)中均可取得。每个前置只放一份。先配置好 MySQLSaferModified 的数据库，两个前置就绪后 NeigeMobs 才能启用。

通过 Velocity 连接时，将代理插件放入代理的 `plugins/`，代理使用 Java 25。需要同步怪物类型、阶段和预警时，可将客户端 Mod 放入对应游戏实例的 `mods/`。自定义模型与动画由可选的 [NeigeEngine](https://github.com/Neige7/NeigeEngine/releases) 提供。详见[双版本对照](docs/compatibility-1201.md)和[客户端表现](docs/client-effects.md)。

## 使用问题请问自己的 Agent

本项目由 **Neige（QQ 2468629609）纯 AI 开发**。欢迎加入 **QQ 群 1136761585** 交流。使用和配置问题请先问自己的 Agent，作者不提供私聊答疑。

用 Codex 或其他支持 Skill 的 Agent 打开完整仓库，加载 [`$neige-mobs`](.agents/skills/neige-mobs/SKILL.md)。说明游戏版本、使用场景和预期效果，让它对照当前源码和手册给出配置与验证方法。

建议选用 OpenAI、Anthropic 或 Google 的前沿模型来读源码和修改配置。不建议使用 DeepSeek（DS）、豆包、GLM 等模型操作本项目。

如果现有功能确实无法满足需求，请在本仓库的 [Issues](https://github.com/Neige7/NeigeMobs/issues) 提交使用场景、预期行为和已尝试的方案。报告故障时附上版本、最小复现步骤和脱敏后的报错。常见问题可先看[排障手册](docs/troubleshooting.md)。

## 赞助致谢

感谢以下朋友的慷慨捐赠！每笔捐赠同时支持 NeigeEngine、NeigeMobs、NeigeDungeon 和 [NeigeAttribute](https://github.com/Neige7/NeigeAttribute) 的开发与维护。

| 赞助者 | 赞助金额 |
| --- | ---: |
| ki | 2200 元 |
| 11 | 500 元 |
| fake | 426 元 |
| 今夕 | 100 元 |
| 扎啤奶蛙 | 100 元 |
| 云 | 100 元 |
| 午夜 | 100 元 |
| 枕头 | 100 元 |
| 绝世嘉豪 | 100 元 |

也感谢提供使用反馈、复现步骤和配置示例的朋友。如果 NeigeEngine、NeigeMobs、NeigeDungeon 或 NeigeAttribute 对你有帮助，欢迎[在爱发电支持 Neige](https://ifdian.net/a/Neige)。

## 开发

- 按[源码指南](docs/source-guide.md)准备游戏编译库，将改版 Nashorn 15.11.10 和 POM 安装到本地 Maven。用 JDK 25 执行 `bash gradlew buildBoth`，Windows 使用 `gradlew.bat buildBoth`。各模块的 JAR 位于对应的 `build/libs/` 目录。
- Gradle 从 Maven 获取 NeigeItems API，[依赖准备脚本](.github/scripts/prepare-platforms.py)获取两版 NeigeEngine。仓库 `libs/` 提供 MySQLSaferModified。构建时重定位的 Nashorn 仅供编译、单测与离线工具使用，五个成品和发行附件均不附带。运行时直接使用 NeigeItems 自带的 Nashorn。附属开发见[服务端 API](docs/server-api.md)。
- 在 `docs/` 下执行 `npm ci`，用 `npm start` 预览中文，`npm start -- --locale en` 预览英文，`npm run build` 一次构建两种语言。

## GitHub 自动构建

推送到 `main` 时，如果只改动根目录的 `README.md`、`README.en.md`、`docs/` 或 `.agents/skills/`，Pages 仍会更新文档，跳过插件构建与发布。

同一次推送若还改动了其他文件，[Release 工作流](.github/workflows/release.yml)会准备游戏编译库，并用项目 Wrapper 执行 `buildBoth`。检查通过后，GitHub Release 提供两套服务端插件与客户端 Mod、共用的 Velocity 插件和独立的 MySQLSaferModified 前置。文件名见[安装包对照表](docs/compatibility-1201.md)。

正式发布前更新 `gradle.properties` 的 `version`。每个版本首次发布使用版本号作标签，例如 `1.0.0`。同一版本的其他提交使用 `1.0.0-build.<提交号>` 预发布，保留正式版。重复运行已发布的提交会跳过发布。

[文档工作流](.github/workflows/pages.yml)独立更新 `gh-pages`。首次启用时在 [GitHub Pages 设置](docs/README.md#github-pages)中选择该分支的根目录。两个工作流都可以在 Actions 中选择 `main` 手动运行。

## 许可

NeigeMobs 采用 [GNU 通用公共许可证第 3 版](LICENSE)（`GPL-3.0-only`）。随附的第三方组件保留各自的许可和版权声明。
