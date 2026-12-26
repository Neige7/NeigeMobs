# NeigeMobs 中文手册

**简体中文** · [English](README.en.md) · [在线阅读](https://neige7.github.io/NeigeMobs/) · [赞助致谢](../README.md#赞助致谢) · [GitHub](https://github.com/Neige7/NeigeMobs)

NeigeMobs 是 Neige 开发的免费开源 Minecraft 生物插件。先按[版本对照](compatibility-1201.md)选择服务端，再跟着[第一个生物](first-mob.md)验证召唤、受伤与技能。玩家可按需安装客户端 Mod。

交流 QQ 群 **1136761585**。遇到使用问题，可让自己的 Agent 加载[项目 Skill](../.agents/skills/neige-mobs/SKILL.md) 并结合源码回答。缺少的功能请在 [Issues](https://github.com/Neige7/NeigeMobs/issues) 描述用途。也可[在爱发电支持 Neige](https://ifdian.net/a/Neige)。

## 按功能查阅

- **开始使用**　[安装与启动](getting-started.md) · [版本与依赖](compatibility-1201.md) · [制作第一个生物](first-mob.md) · [配置实例](recipes.md)
- **生物与刷新**　[生物类型](mob-types.md) · [属性与等级](attributes-and-levels.md) · [AI 目标](ai-goals.md) · [首领与随从](bosses.md) · [刷怪点](spawning.md) · [装备与掉落](loot.md)
- **技能与战斗**　[技能系统](skill-system.md) · [战斗事件](combat-events.md) · [条件与目标](conditions-and-targets.md) · [状态与变量](state-and-variables.md) · [JavaScript 脚本](javascript.md) · [客户端表现](client-effects.md)
- **开发与维护**　[服务端 API](server-api.md) · [升级与迁移](upgrading.md) · [排查问题](troubleshooting.md) · [源码导读](source-guide.md)

## 本地预览

请在完整仓库的 `docs/` 目录运行命令。Docusaurus 会从根目录的 `gradle.properties` 读取插件版本，从服务端资源生成示例。构建文档无需启动游戏或数据库。使用 Node.js 22 及以上版本，建议与工作流一样使用 Node.js 24。

```bash
npm ci
npm start
```

默认预览简体中文，英文预览使用 `npm start -- --locale en`。开发服务器每次预览一种语言。运行 `npm run build` 同时生成两种语言的页面和独立的本地搜索索引，然后运行 `npm run serve`，通过 HTTP 检查语言菜单、锚点和搜索结果。简体中文位于站点根路径，英文位于 `en/`。

部署到子目录时，`DOCS_URL` 填站点来源，`DOCS_BASE_URL` 填首尾均带斜杠的路径。在 Git Bash 中可这样构建。

```bash
MSYS2_ENV_CONV_EXCL=DOCS_BASE_URL DOCS_URL=https://neige7.github.io DOCS_BASE_URL=/NeigeMobs/ npm run build
```

## GitHub Pages

[NeigeMobs Pages](../.github/workflows/pages.yml) 在推送到 `main` 或手动选择 `main` 运行时更新文档。只改 `README.md`、`README.en.md`、`docs/**` 和 `.agents/skills/**` 下的内容仍会更新 Pages，插件无需为此发版。

1. 工作流先检查手册与 Skill 的引用，再用 Node.js 24 构建站点，按仓库所有者和名称计算访问地址。首页、示例页和中英文搜索索引通过检查后，将 `build/` 及 `.nojekyll` 发布到独立的 `gh-pages` 分支。
2. 初次生成分支后，在仓库 **Settings → Pages → Build and deployment** 中选择 **Deploy from a branch**，选择 `gh-pages` 和 `/(root)`，保存。需要时重新运行工作流。
3. 后续只在 `main` 修改文档或源资源。工作流会核对 Pages 的发布来源并请求更新。仓库须允许 Actions 写入发布分支并触发 Pages 构建。

## 维护中英文站点

- 将中文正文放在本目录，英文同名文件放到[英文手册目录](i18n/en/docusaurus-plugin-content-docs/current/)。两种语言共用 [sidebars.js](sidebars.js) 中的页面 ID。正文之间使用相对 `.md` 链接，锚点按各自语言的标题填写。发布新版本时同步维护双语 [升级与迁移](upgrading.md)。
- [主页](src/pages/index.js) 使用 Docusaurus 的 `translate`。英文译文分别放在 [code.json](i18n/en/code.json)、[导航与页脚](i18n/en/docusaurus-theme-classic/)和[侧栏与示例标题](i18n/en/docusaurus-plugin-content-docs/current.json)。两种语言共用[首页样式](src/pages/index.module.css)和[正文样式](src/css/custom.css)。
- [示例目录](scripts/catalog.js) 指定随包 YAML 目录和对应的用法页。[脚本](scripts/samples.js) 在启动或构建时生成两套 `samples/`，也可用 `node scripts/samples.js` 单独生成。手册链接到[真实源文件](../server-plugin/src/main/resources/mobs/sentry.yml)，站内自动跳到当前语言的示例页。为方便复制和比对，两种语言均保留 YAML 原文。修改示例后重启开发服务器。
- 提交前从仓库根目录执行 `python -B .agents/skills/neige-mobs/scripts/check_sources.py`，再到 `docs/` 执行 `npm run build` 检查链接、锚点和资源。不要提交 `node_modules/`、`.docusaurus/`、两处 `samples/` 或 `build/`。
