# 编译、诊断和维护

- 从[源码与构建](../../../../docs/source-guide.md)确认平台依赖。JDK 25 驱动仓库 Wrapper，1.20.1 运行目标为 Java 17。用 `bash gradlew buildBoth` 构建，Windows 可换成 `.\gradlew.bat`。只查配置时可直接运行相应的 `mobTool`。
- 看[排错](../../../../docs/troubleshooting.md)。`server-plugin:definition.MobTool#main` 的工作目录是项目根。以下命令检查 26.3 离线语义，替换任务前缀为 `:server-1201:mobTool` 核对 1.20.1。

```bash
bash gradlew -q :server-plugin:mobTool --args="describe action damage"
bash gradlew -q :server-plugin:mobTool --args="fragment action server-plugin/src/main/resources/drafts/damage.yml hurt"
bash gradlew -q :server-plugin:mobTool --args="check examples/script-cast"
bash gradlew -q :server-plugin:mobTool --args="preview examples/script-cast ruins:guardian half-health"
```

- `server-plugin:definition.NodeCatalog#describe` 提供类别、类型和参数。`drafts/` 的[伤害片段](../../../../server-plugin/src/main/resources/drafts/damage.yml)用 `/neigemobs check action damage hurt`，单独检查时显式传入事件。正式定义目录见 `server-plugin:definition.DefinitionCompiler#DIRS`，用 `/neigemobs check` 核对整个候选。离线无法确认在线物品或附属时记录 `unverified`，在目标后端复核。
- `server-plugin:definition.DefinitionStore#preview` 编译磁盘候选。`server-plugin:combat.HalfHealth#preview` 仅适用于 100 点生命的固定反击场景，检查 100 → 51 → 50 → 49 → 70 → 48 的阶段和两名目标受伤记录。示例目录各自独立，重复的 `ruins:guardian` 定义不能合并加载。
- `/neigemobs reload` 后看 `applied` 与 `active-revision`。失败时核对上轮定义仍可用。修复或回退文件后重新检查和重载。隔离服按目标平台验证真实结算、重载和清理。文档改动要同步同 ID 中英页面及侧栏，用本技能的 `scripts/check_sources.py` 检查引用，再运行站点构建。
