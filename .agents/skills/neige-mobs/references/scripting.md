# 脚本与变量

## 内置节点不足时怎么选

- 多个输入共同决定是否触发、选谁或调用哪个技能时，把缺少的判断写进对应的 JS 条件、选择器、过滤器或动作。用 `ctx.cast` 复用已有技能。[同步结算和濒死](../../../../docs/combat-events.md)可用只读 JS 条件，修改伤害或复活仍用该事件允许的原生动作。
- [刷怪点条件](../../../../docs/spawning.md)在生成前判断，此时没有施法者。用 `ctx.spawnLevel` 读最终等级，区分 `ctx.players` 为 0 和无法计数的 `null`。只需计算数值时，先核对字段是否支持下方的 NI Evaluator，其 `js:` 表达式具有完整服务端权限。
- 高频筛选参考[警戒犬](../../../../examples/ai/mobs/watchdog.yml)，先用 `entity-type` 排除无关候选，再用 JS 按是否已锁定目标选择不同血线。与候选无关的判断放到外层条件，只声明用到的 `inputs`。查 `server-plugin:combat.HurtSkills#matches` 的过滤顺序。
- 默认 JS 复用编译后的函数，每次调用仍需构造快照。先用 `/neigemobs check` 检查编译，再在隔离服验证命中、拒绝和缺值。评估高频逻辑时固定怪物数、候选数和触发频率，对比改动前后的每刻耗时，检查是否出现 `JS_BUSY`。

## 执行上下文

- 编译、单测和 `mobTool` 通过根任务 `relocateNashorn` 使用改版 Nashorn 15.11.10。先按[构建说明](../../../../docs/source-guide.md)安装 JAR 和 POM。实服从 NeigeItems 完整插件加载同包名的类，用 1.22.3 对齐版本。检查两版服务端和离线预演，发行包不得嵌入 Nashorn 或 ASM。

- [NI Evaluator](../../../../docs/state-and-variables.md#evaluator) 查 `server-plugin:definition.DynamicValue#compile`、`server-plugin:definition.DynamicValue#context` 和 `server-plugin:definition.DefinitionCompiler#dynamicNumber`。怪物等级写 `<level>` 或 `js: global.level`，`level()` 是 NI 的玩家函数。显式输入用 `<input-名字>` 或 `global.inputs.get("名字")`，在 JS 节点中通过 `type: evaluator` 输入向 `ctx.read` 提供标量。只用可信配置，检查 `full-java-access` 清单，离线预演不执行 NI 求值。
- `choose` 子动作把 `weight` 写在 `type` 旁。需要按输入加权时，在这个子动作声明 `inputs`。按 `server-plugin:combat.HurtSkills#branch` 检查先判条件再算权重，选中后随机输入和脚本输入都只读取一次。
- 从[配置配方](../../../../docs/recipes.md)和[JavaScript](../../../../docs/javascript.md)选最小例子。[四类 JS 节点](../../../../examples/api/mobs/guardian.yml)覆盖动作、条件、选择器和过滤器。默认 `mode: api` 使用表达式或立即调用函数。局部变量用 `const` 或 `let`。`inputs` 与 `params` 同级，先声明输入，再用 `ctx.read("stage")` 等字面量访问，考虑缺值。
- 组合已有技能时对照[保留选中目标的守卫](../../../../examples/script-cast/mobs/guardian.yml)和[两条技能](../../../../examples/script-cast/skills/counter.yml)。`with-targets` 选人，动作内的 `ctx.cast("ruins:enrage")` 与 `ctx.cast("ruins:counter")` 按顺序提交。使用直接调用和单个技能 ID 字符串字面量，调用链、引用及事件适用性由编译器检查。
- 查 `server-plugin:script.ApiSyntax#check` 与 `server-plugin:script.ScriptProgram#execute`。条件、过滤器只返回布尔值，不能提交动作。实体选择器返回当前上下文的 UUID 数组，最多 128 项，重复项合并。坐标选择器返回三个数值。动作单次至多提交 64 条命令。查 `server-plugin:script.ScriptCall#targets`、`server-plugin:script.ScriptCall#point`、`server-plugin:script.ScriptCall#commands`。
- [Java 权限示例](../../../../examples/trusted/mobs/guardian.yml)仅用于确需完整服务端权限且来源可信的场景。核对 `full-java-access`，该模式无法用预演验证。需要 Java 扩展时按 [API](../../../../docs/server-api.md) 注册，只为无外部副作用且可模拟的处理器启用预演。

## 保存范围

- 按[状态和变量](../../../../docs/state-and-variables.md)在 `variables/` 声明 ID、类型、`scope` 和 `lifetime`。变量 ID 含命名空间与冒号最长 64 字符。`neigemobs:phase` 内置，修改阶段用 `set-phase`。
- [怪物变量](../../../../server-plugin/src/main/resources/variables/guardian.yml)分别验证实例卸载、重启和过期后的值。区分读取实值和读取默认值，查 `server-plugin:entity.MobVariables#getValue` 与 `server-plugin:entity.MobVariables#getValueOrDefault`。[施法、刷怪点、世界和服务端变量](../../../../server-plugin/src/main/resources/variables/scopes.yml)从 `server-plugin:variable.VariableService#cast`、`server-plugin:variable.VariableService#spawner` 追踪归属。
- [玩家变量](../../../../server-plugin/src/main/resources/variables/players.yml)区分本服与共享持久化。查 `server-plugin:variable.VariableService#playerState` 与 `server-plugin:variable.PlayerStorage#save`，对照 `schema/` 的[数据表](../../../../server-plugin/src/main/resources/schema/mysql.sql)。只在当前玩家会话 READY 时取句柄，切服或重新登录后重取。存储不可用不能当作值缺失。
