# 常见问题与排障

先在出问题的后端运行 `/neigemobs status` 和 `/neigemobs check`。记下平台、`active-revision`、磁盘配置的 `revision` 和第一条诊断的位置。两个版本号不同通常表示磁盘上有尚未发布的修改。下文命令均按游戏内格式书写，控制台去掉开头的 `/`。

## 插件没有启用

| 症状 | 检查与处理 |
| --- | --- |
| 管理命令不存在 | 在对应后端控制台查启动时第一条插件报错。按[安装包对照](compatibility-1201.md)核对后端、Java、插件目录和重复 JAR。不要在代理控制台执行后端命令。 |
| 前置缺失或数据库未就绪 | 确认安装完整 NeigeItems，MySQLSaferModified 已启用且能创建和访问表。修复前置后完整重启后端。 |
| `PERMISSION_REQUIRED` | 状态查询需要 `neigemobs.status`，清除怪物需要 `neigemobs.kill`，检查和重载需要 `neigemobs.admin`。 |
| `INVALID_TARGET`、`KILL_FAILED` | 前者检查完整 UUID 或命名空间定义 ID。后者先查后端日志、`deaths.sqlite` 写权限和磁盘空间。清除标记可能已经提交，重试前确认是否有新生成的怪物。 |
| `LEDGER_UNAVAILABLE`、`LEDGER_BUSY` | 查看 `/neigemobs status` 的 `ledger`。关注 `ready`、`failed`、队列长度 `queued`、最老请求耗时 `oldest-ms`、拒绝次数 `rejected` 和预留数 `claims`。积压时减少生成和清除，排查外部写锁和磁盘。失败后停服检查成套备份，修复后重启，勿手动清空表。 |
| `LEDGER_CAPACITY` | 存活登记达到新生上限。先等结算及后台回收完成，再查看 `ledger.lives` 和 `ledger.life-limit`。异常关服后持续偏高时[停服核对完整存档](upgrading.md)。 |
| `PLAYER_OR_PERMISSION_REQUIRED` | 以持有 `neigemobs.spawn` 权限的玩家执行生成命令。 |

## 找到报错的 YAML

1. 运行 `/neigemobs describe action damage` 查看字段、单位和事件限制。可用 `/neigemobs check action damage hurt` 单独检查 [`drafts/damage.yml`](../server-plugin/src/main/resources/drafts/damage.yml)。这个目录不会参与重载。片段引用按当前生效的定义检查。
2. 运行 `/neigemobs check` 编译磁盘上全部文件，按 `diagnostics` 中的文件、路径、行和列修正。检查期间不会执行 JS。`failed` 会阻止发布。`unverified` 表示仍有无法验证的引用或行为，需在实际环境核对。
3. 若保留了[默认守卫](../server-plugin/src/main/resources/mobs/guardian.yml)，运行 `/neigemobs preview ruins:guardian half-health`。这五步要求守卫在 51 → 50 时仅反击最高仇恨者一次。换成只发预警的怪物时，场景断言不成立。该预演用于特定行为，不能覆盖任意世界交互。
4. 修复后运行 `/neigemobs reload`，等最终答复。`applied: false` 时继续使用已有定义。`BUSY` 表示已有编译在进行，等它结束再决定是否重试。若启动时没有任何有效定义，先修复并发布，再重启确认版本提示。

| 诊断 | 处理 |
| --- | --- |
| `YAML_SYNTAX`、`UNKNOWN_FIELD` | 先检查缩进和上一行引号，再比对字段所在层级。例如将 `seletor` 改回 `selector`。 |
| `INVALID_ID`、`DUPLICATE_ID` | 使用小写的 `namespace:name`。同类定义含子目录也不能重名。变量 ID 最长 64 个字符，其他定义 ID 最长 128 个。 |
| `UNKNOWN_REFERENCE` | 确认被引用文件在正确目录、ID 完全一致。`ctx.cast` 的每个分支都要能找到技能。把备份移出定义目录。 |
| `EXTENSION_ARGUMENT` | [技能扩展](server-api.md#校验技能扩展参数)拒绝了参数。按诊断检查 `params.argument` 及当前节点的 `inputs`。缺少参数时，诊断定位到 `params.id`，在同一层补上 `argument`。 |
| `EXTENSION_VALIDATOR` | 校验器运行异常或校验期间注册已变动。确认附属版本、加载顺序和注册状态，检查校验器是否依赖了启用后才可用的服务。 |
| `EVENT_MISMATCH`、`NO_SELECTION` | 沿调用链检查外层事件。`spawn` 没有受击来源。用 `with-targets` 先选择实体，再让子动作读取 `selected`。 |
| `CYCLIC_SKILL`、`CYCLIC_DROP_TABLE` | 找到回到上级的引用并断开。JS 中永远走不到的分支也会检查。 |
| `JS_CAST`、`JS_RESULT` | 查看 [JS 规则](javascript.md)。`ctx.cast` 只供默认动作使用，接收一个字面量 ID。条件与过滤器必须返回布尔值，动作不返回值。 |

## 配置通过但行为不同

- **找不到怪物**。`UNKNOWN_MOB` 检查活动定义、ID 和所在后端。已有空目录会影响[默认示例](getting-started.md)的生成。`SPAWN_REJECTED` 时换到合适空地，并检查其他插件是否取消生成。
- **改了生命上限但旧怪不变**。以新生成的个体核对。重载不会批量重置存活怪物的基础属性和阶段。`BASE_MISMATCH` 表示存档物种与定义冲突，恢复原定义后重新载入区块。新物种用新 ID。
- **刷怪点不出怪**。用 `/neigemobs spawner ruins:post` 查看 `active` 与 `last`。默认点位停用，手动模式需要显式请求。`CAPACITY` 时核对存活、等待恢复和预留的占位，`COOLDOWN` 时等冷却后再次请求。检查落点、世界、已加载区块与 Folia 区域。详见[配置实例](recipes.md)。
- **死亡后没有奖励**。先确认死亡未被取消，再检查抽取权重、概率、空结果、归属和 NeigeItems 的物品 ID。移除实体不等于击杀。详见[掉落](loot.md)。
- **切服后变量缺失**。核对玩家 UUID、数据库、稳定的后端标识和 `storage`。`local` 与 `shared` 有不同的可见范围。等待加载与加锁完成，不能把 `BUSY`、`NOT_LOADED`、`LOCK_LOST` 当作零值发奖。
- **看不到模型或预警**。由玩家本人运行 `/neigemobs status`。分别检查 `client-ready`、`views-ready`、引擎连接和资源。用原版生物与预警文本先确认技能确实执行。参见[客户端表现](client-effects.md)。

## 需要恢复或报告问题

先保留当前现场。只有 YAML 变动时，恢复上次可用的完整定义集，检查后重载。若涉及世界、占位、玩家或死亡记录，请按[升级与回退](upgrading.md)恢复同一批备份。

向 [GitHub Issues](https://github.com/Neige7/NeigeMobs/issues) 提交问题时，附上平台、插件版本、最小可复现配置、触发步骤、期望与实际结果及相关诊断。仅保留排查所需的信息，隐去玩家身份和连接信息。
