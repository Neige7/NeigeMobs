---
name: neige-mobs
description: 配置、开发和排查 NeigeMobs 怪物、AI、BOSS、技能、JS、刷新、掉落、可选客户端和附属 API。Use for NeigeMobs YAML, combat and scripting, server add-ons, source checks and bilingual guides on Paper/Folia 26.3 or Paper 1.20.1.
---

# NeigeMobs 1.5.0

## English

For 1.5.0 check `extensions[].argument` in `/neigemobs describe` before writing an extension. [Map handlers](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/server-api.md#map-arguments) accept YAML mappings. Existing text handlers keep their original format.

In 1.4.0, use [skill extension validation](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/server-api.md#validate-skill-extension-arguments) for static argument and input-name checks. Use [the registration and lifecycle guide](references/runtime.md) to distinguish `EXTENSION_ARGUMENT`, `EXTENSION_VALIDATOR` and `unverified`. Existing add-ons require no manual migration.

For 1.3.1, check the same [scripted skill](references/scripting.md) in `mobTool` and on a backend with the full NeigeItems 1.22.3 plugin. Both use Nashorn 15.11.10.

For 1.3.0 add-ons use [getApi() and Bukkit events](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/server-api.md). Check the owner thread, cancellation and the difference between confirmed and committed deaths. The legacy services remain available.

For [bStats](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/getting-started.md#bstats) in 1.2.2, check backend project `36294` and the shared setting in `plugins/bStats/config.yml`.

For recovery, check the [upgrade guide](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/upgrading.md), ledger readiness and the saved world together. Allow registration and death to span ticks. Check the registration limit and audit all worlds offline before considering an orphan. Age alone cannot justify deletion.

Use the user's language. For an English request, follow the relevant manual links here and open only the matching source map. The maps contain Chinese notes and searchable Java symbols. Keep YAML keys, namespaced IDs and commands unchanged.

| Task and source map | English manual |
| --- | --- |
| [Install, upgrade, clients and add-ons](references/runtime.md) | [Setup](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/getting-started.md) · [Platforms](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/compatibility-1201.md) · [Client effects](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/client-effects.md) · [API](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/server-api.md) · [Upgrades](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/upgrading.md) |
| [Species, attributes, levels, AI and bosses](references/mobs.md) | [First mob](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/first-mob.md) · [Species](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/mob-types.md) · [Stats](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/attributes-and-levels.md) · [AI](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/ai-goals.md) · [Bosses](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/bosses.md) |
| [Skills, events, targeting and damage](references/combat.md) | [Skills](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/skill-system.md) · [Combat](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/combat-events.md) · [Conditions and targets](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/conditions-and-targets.md) |
| [JavaScript, inputs and variable lifetime](references/scripting.md) | [Scripts](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/javascript.md) · [Variables](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/state-and-variables.md) · [Recipes](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/recipes.md) |
| [Spawners, equipment and drops](references/world.md) | [Spawning](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/spawning.md) · [Loot](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/loot.md) |
| [Build, check and diagnose](references/verify.md) | [Sources](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/source-guide.md) · [Troubleshooting](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/troubleshooting.md) |

Confirm the Minecraft version and backend before choosing an example. Resolve `server-plugin:definition.DefinitionStore#preview` under `pers.neige.mobs` in this checkout. Check the corresponding loader, node contract and caller before changing behavior. Keep combat on the server and make visuals optional. If only a release is available, use its manual and flag any unverified source details.

Start with built-in YAML nodes. If they cannot express the requested behavior or require many repeated branches, follow the [scripting guide](references/scripting.md) and write the missing logic in [JavaScript](../../../docs/i18n/en/docusaurus-plugin-content-docs/current/javascript.md) even if the user did not mention JS. Prefer `type: js` with the default `mode: api`. Reuse named skills and apply cheap native filters before running JS per candidate. Measure frequent calls under representative load before claiming a speedup.

Return file paths, an explicit replacement or insertion point, and checks for both activation and rejection. Distinguish static validation from a live run. To check this skill in a checkout, run `python -B .agents/skills/neige-mobs/scripts/check_sources.py` from the project root.

## 中文

1.5.0 起先用 `/neigemobs describe` 的 `extensions[].argument` 确认每个扩展的参数类型。[映射参数扩展](../../../docs/server-api.md#映射参数扩展)使用 YAML 映射，原字符串附属沿用自己的格式。

1.4.0 的[技能扩展参数校验](../../../docs/server-api.md#校验技能扩展参数)只检查参数原文和输入名。按[注册与生命周期](references/runtime.md)区分 `EXTENSION_ARGUMENT`、`EXTENSION_VALIDATOR` 和 `unverified`。原有附属无需手动迁移。

1.3.1 用 `mobTool` 和安装 NeigeItems 1.22.3 完整插件的后端分别验证同一项[脚本技能](references/scripting.md)，两边均使用 Nashorn 15.11.10。

1.3.0 的附属从 [getApi() 和 Bukkit 事件](../../../docs/server-api.md) 接入。验证实体线程归属、取消、死亡确认和提交后的通知。保留原服务入口。

1.2.2 起后端接入 [bStats](../../../docs/getting-started.md#bstats)，核对项目 ID `36294` 与 `plugins/bStats/config.yml` 中的共享开关。

处理死亡或回档时，先核对[升级说明](../../../docs/upgrading.md)、登记容量和世界备份。生成登记与死亡确认可跨刻，按[刷新和掉落](references/world.md)核对卸载、预留和奖励。孤儿候选必须停服核对全部世界，不能按时间清除。

根据用户要改的行为选择一页。先确认游戏版本、服务端平台、现有定义 ID 和实际加载的依赖。仅有安装包时按同版手册操作，标注无法从源码核实的细节。

| 任务 | 源码入口 |
| --- | --- |
| 安装、升级、可选客户端、附属接口 | [runtime](references/runtime.md) |
| 物种、属性、等级、AI 与主从首领 | [mobs](references/mobs.md) |
| 技能绑定、事件结算与选取目标 | [combat](references/combat.md) |
| JS、输入与变量持久化 | [scripting](references/scripting.md) |
| 刷新、装备与掉落 | [world](references/world.md) |
| 构建、检查、定位错误和维护手册 | [verify](references/verify.md) |

1. 在检出的 NeigeMobs 根目录查 `gradle.properties`、对应模块和 `server-plugin/src/main/resources/`。符号 `模块:包.类#成员` 相对 `pers.neige.mobs`。例如 `server-plugin:definition.DefinitionStore#preview` 指向 `server-plugin/src/main/java/pers/neige/mobs/definition/DefinitionStore.java` 的 `preview`。平台差异看 `server-plugin/src/modern/java` 与 `server-1201/src/main/java`。
2. 配置时先用 `/neigemobs describe` 确认节点类别、参数和事件。保留现有 ID，用 YAML 组织触发器、选择器、输入和独立技能。NeigeItems 负责物品，NeigeEngine 提供可选表现，战斗结算由服务端决定。
3. **内置节点无法表达需求，或需要大量重复分支时，主动按[脚本指引](references/scripting.md)编写 JS 补足逻辑，无需用户点名 JS。** 优先用 `type: js` 的默认 `mode: api`，复用已有技能。逐候选执行 JS 前先用低成本原生过滤器缩小范围。高频逻辑在代表性负载下实测后再判断性能收益。
4. 给出文件路径、插入位置或完整替换文件。字段使用 kebab-case，配置项逐项附单行中文注释。先检查再重载，写清触发方式、不应触发的反例及还原办法。确认实际效果时分开说明静态检查、预演和隔离服实测的结果。
5. 更新本技能后从仓库根执行 `python -B .agents/skills/neige-mobs/scripts/check_sources.py`，核对源码引用、手册、配置目录和示例。
