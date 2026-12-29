# 源码、构建与 Codex

本页从检出 [NeigeMobs 仓库](https://github.com/Neige7/NeigeMobs) 开始。安装已构建的插件见[快速开始](getting-started.md)。编写附属从[服务端 API](server-api.md)入手。

## 从问题找到实现

表中 `模块:包.类#成员` 相对 Java 包 `pers.neige.mobs`。例如 `server-plugin:entity.MobService#spawn` 指向 `server-plugin/src/main/java/pers/neige/mobs/entity/MobService.java` 的 `spawn`。这些是定位实现的线索，包含包内和私有方法。

| 问题 | 入口 | 继续追踪 |
| --- | --- | --- |
| 定义读取与发布 | `server-plugin:definition.DefinitionStore#reloadAsync` | `server-plugin:definition.DefinitionCompiler#rule`、`server-plugin:definition.NodeCatalog#describe` |
| 生成、存档和属性 | `server-plugin:entity.MobService#spawn` | `server-plugin:entity.MobInstance#configure`、`common:common.MobSnapshot#decode` |
| AI 和技能 | `server-plugin:entity.MobAi#install` | `server-plugin:combat.HurtSkills#dispatch`、`server-plugin:script.ScriptProgram#execute` |
| 受伤与掉落 | `server-plugin:entity.MobService#damage` | `server-plugin:entity.MobService#onDeath`、`server-plugin:entity.MobItems#drop` |
| 刷怪点与变量 | `server-plugin:entity.SpawnService#request` | `server-plugin:entity.SpawnLedger#reserve`、`server-plugin:variable.VariableService#spawner` |
| 连接和模型 | `server-plugin:network.ClientLinks#onPluginMessageReceived` | `common:common.network.ClientViews#receive`、`server-plugin:network.EngineViews#update` |

- `common` 保存数据模型和协议。其编译结果已包含在各安装包内。
- 两版服务端共用 `server-plugin/src/main` 的代码和资源。26.3 的 NMS 适配在 `server-plugin/src/modern`，1.20.1 在 `server-1201/src/main`。`gradle/mob-types.gradle` 从两边各自的 `mob-types.txt`、`attributes.txt` 和 `mob.java.template` 生成类。修改输入文件后重新构建，避免直接编辑 `build/generated/`。
- `client-mod` 对应 NeoForge，`client-1201` 对应 Forge。`proxy-plugin` 提供共用的 Velocity 桥。协议变更要同时检查两种客户端和没有安装 Mod 的玩家。见[兼容表](compatibility-1201.md)。

## 构建两版

安装 JDK 25、JDK 17 和 Python 3.10 或更新版本。将 `JAVA_HOME` 指向 JDK 25，`JAVA_HOME_17_X64` 指向 JDK 17。项目 Wrapper 使用 JDK 25，`common` 和两个 `-1201` 模块以 Java 17 为目标。准备 Forge 开发依赖时，脚本另用 JDK 17 运行 Forge MDK 自带的 Wrapper。

首次构建前，在仓库根目录用 JDK 21、Git、Ant 和 Maven 构建与 NeigeItems 1.22.3 相同的[改版 Nashorn](https://github.com/Neige7/nashorn/tree/f6ab51eee21cd3ebee41027669feb932d2749e3a)。安装时保留 POM 中的 ASM 9.11.1 依赖。已安装同一版本时可跳过此步。

```bash
git clone https://github.com/Neige7/nashorn.git build/nashorn-source
(
  cd build/nashorn-source
  git checkout --detach f6ab51eee21cd3ebee41027669feb932d2749e3a
  ant -f make/nashorn/build.xml artifacts
  artifact=build/nashorn/artifacts/nashorn-core-15.11.10
  mvn -B install:install-file -Dfile="$artifact.jar" -DpomFile="$artifact.pom"
)
```

切回 JDK 25 后构建。根任务 `relocateNashorn` 用 Shadow 将 Nashorn 和 ASM 重定位到 NeigeItems 的包名，供两版编译、单元测试和 `mobTool` 使用。

在仓库根执行。Windows 的项目构建命令可改为 `.\gradlew.bat --no-daemon --max-workers=2 buildBoth`。若 Python 命令名为 `python`，相应替换 `python3`。

```bash
python3 .github/scripts/prepare-platforms.py
bash gradlew --no-daemon --max-workers=2 buildBoth
```

准备脚本需要联网下载编译依赖，使用 `build/ci/` 放置工具，写入仓库下的 `platforms/`。请使用独立的构建目录，避免把运行实例作为下载目标。已有相同结构的依赖时可跳过准备步骤，给 Gradle 传 `-Pplatform_root=绝对路径`。该参数仅改变 Gradle 读取的位置。主要输入如下。

```text
platforms/
  26.3/
    paper-resource-server/
      versions/26.3/paper-26.3.jar
      libraries/
      plugins/NeigeEngine.jar
    client/.minecraft/libraries/
    velocity-proxy/velocity.jar
  1.20.1/
    paper/
      versions/1.20.1/paper-1.20.1.jar
      libraries/
      plugins/NeigeEngine.jar
    client/libraries/
    compile/forge-mapped.jar
    compile/srg_to_official.tsrg
    compile/renamer.jar
```

Gradle 从 Maven 解析 NeigeItems API，从仓库 `libs/` 读取 MySQLSaferModified。五个 NeigeMobs 安装包及发行附件均不包含 Nashorn 或 ASM。NeigeEngine 在编译时需要，运行时可选。

部署时把完整的 NeigeItems 和 MySQLSaferModified 放进后端 `plugins/`。服务端直接使用 NeigeItems 自带的 Nashorn，无需单独安装脚本引擎。依赖配置见 `gradle/server-dependencies.gradle`。

`buildAll` 构建 26.3，`build1201` 构建 1.20.1，两者都包含代理模块。`buildBoth` 执行两组构建和相应单元测试。各模块成品在自身 `build/libs/` 下。Forge 使用 `reobfJar` 生成的成品，`build/dev/` 下的 JAR 仅供开发。发布流程在 `build/release/` 为平台包副本添加清晰的版本和平台名称。

## 用 mobTool 验证配置

`mobTool` 用模块的编译类路径离线运行，参数路径相对项目根。先查询动作，再检查单个[伤害片段](../server-plugin/src/main/resources/drafts/damage.yml)，最后检查整组独立定义并预演。

```bash
bash gradlew -q :server-plugin:mobTool --args="describe action damage"
bash gradlew -q :server-plugin:mobTool --args="fragment action server-plugin/src/main/resources/drafts/damage.yml hurt"
bash gradlew -q :server-plugin:mobTool --args="check examples/script-cast"
bash gradlew -q :server-plugin:mobTool --args="preview examples/script-cast ruins:guardian half-health"
```

将任务名替换为 `:server-1201:mobTool` 可验证另一版。`check` 的参数是包含 `mobs/`、`skills/` 等子目录的根。`examples/` 下各示例目录单独使用，合并时核对重复 ID。`fragment` 的文件参数可换成 `-` 读取标准输入。

结果是一行 JSON。`failed` 会令任务失败，`unverified` 还需在能提供依赖的环境核对。`half-health` 预演针对 100 点生命的守卫，检查首次越过半血线时切换阶段、对目标反击 8 点，以及回血后再次越线不重复。预演范围以外的世界行为需在目标后端验证。看[排错](troubleshooting.md)区分编译、发布和实际执行。

## 维护双语手册与技能

在 Codex 中用 `$neige-mobs` 选择项目技能。例如请它从现有定义找到守卫首次跌到半血时反击的条件，说明改动位置，并核对两个版本的预演结果。`.agents/skills/neige-mobs/SKILL.md` 按任务列出源码、示例和手册入口。

同一文档 ID 的中文页在 `docs/`，英文页在 `docs/i18n/en/docusaurus-plugin-content-docs/current/`。新增文档时同步更新 `docs/sidebars.js` 和技能中的两种语言链接。随包示例由 `docs/scripts/catalog.js` 分类，源文件在 `server-plugin/src/main/resources/`。修改原始 YAML 后重新构建网站。使用 Node.js 22 或更新版本，从仓库根检查。

```bash
python3 -B .agents/skills/neige-mobs/scripts/check_sources.py
cd docs
npm ci
npm run build
```

版本号由 `gradle.properties` 提供。发布时核对仓库说明、两种语言的手册、随包 `migrations/index.yml` 和对应版本的迁移说明，按[升级流程](upgrading.md)写清受影响的配置、验证和回退步骤。只更新站点正文时无需重打游戏包。
