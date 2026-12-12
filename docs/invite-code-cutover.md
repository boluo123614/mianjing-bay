# 历史邀请码停兑与轮换

注册与知识星球人工绑定经由 `POST /login/register`。空字符串和缺省值表示没有邀请码。任何其他值受全局开关约束。开放后，服务只接受大写 `R` 加 13 个合法字符，并核对未删除的记录及该邀请码的签发摘要。

`MIANJING_BAY_INVITE_REDEMPTION_ENABLED` 缺省为 `false`。也可在部署使用的 Spring 配置文件或启动参数中设置 `mianjing-bay.invite.redemption-enabled`。每个实例在启动时读取一次部署配置，后台修改 `global_conf` 和动态刷新都无法改变本次启动的值。修改部署值后重启全部实例。免邀请码注册、密码登录和微信登录保持可用。

## 上线前核验

1. 用生产只读副本或一致性快照运行 [汇总审计 SQL](../scripts/audit-invite-code-cutover.sql)。脚本适用于 MySQL 8 及以上，同时覆盖第 51 项迁移之前和之后的 schema。可用 `mysql --login-path=invite-audit --database=<审计库> --batch` 从标准输入运行；Windows 可在客户端使用 `source E:/.../scripts/audit-invite-code-cutover.sql`。只保存汇总结果和结构元数据。核对副本滞后，切换前在写入已排空的数据库再次核验。
2. 核对邀请码格式分布、唯一索引、历史关系数量、重复数据和缺失账号状态。多个空字符串也会阻塞第 50 项迁移。发现重复码、同一账号多条有效记录或无法解释的异常时，暂停并单独审核数据处理。历史计数与当前边数可能不一致，记录差异并保留原值。
3. 运营白名单接口仍返回邀请码和邀请次数。仓库中的站内个人中心和小程序公开接口不展示邀请码。由生产负责人检查独立后台前端、运营导出、外部集成、数据库触发器及作业。结构查询只覆盖审计账号能看到的对象。
4. 注册和绑定请求的访问日志仅记录固定路由、追踪 ID 和耗时。异常日志记录错误码、异常类型和追踪 ID。确认网关、APM、JDBC 参数日志、MySQL general/audit 日志以及 CLI 执行环境不会向报告或普通可见日志输出邀请码或映射。数据库复制日志及备份按生产敏感数据管理。
5. 运维窗口内先停用入口并停止或排空全部旧版本实例、任务和写入方，等待在途事务完成。旧版本不支持新开关。以关闭状态部署 R2，确认第 49、50、51 项迁移已应用后，再启动轮换工具。轮换窗口内暂停后台重置以及其他直接修改 `user_ai` 的写入方。

## 步骤一：Dry Run

先用 Java 8 构建服务模块。下面的 PowerShell 命令使用服务模块 class 目录和本次 Maven 构建解析的 MySQL Connector/J JAR。环境变量由运维环境注入。使用独立库验证时，核对 JDBC URL 中的库名、地址和端口。

```powershell
mvn -Pdev -pl mianjing-bay-service -am -DskipTests compile
$mysqlConnectorJar = Read-Host 'MySQL Connector/J JAR 的绝对路径'
$rotationClasspath = "mianjing-bay-service/target/classes;${mysqlConnectorJar}"
$rotationMain = 'mianjingbay.forum.service.user.service.help.InviteCodeRotation'
& "$env:JAVA_HOME/bin/java.exe" -cp $rotationClasspath $rotationMain --dry-run 500
```

连接参数为 `INVITE_ROTATION_JDBC_URL`、`INVITE_ROTATION_DB_USER`、`INVITE_ROTATION_DB_PASSWORD`。Dry Run 使用只读账号，默认运行模式即 Dry Run。它按一致性快照统计 null、空串、纯空白、历史十六进制、旧 M 格式、R1 格式和其他类型，以及待轮换数。工具不启动 Spring 或连接 Redis。

## 步骤二：核对后执行正式轮换

由实施人员逐项核对并记录结果，有差异时暂停：

- JDBC 连接指向本次批准的生产环境和数据库。
- 所有在役实例的实际邀请码兑换状态均为关闭。
- 所有旧版本实例和直接写入方已经停止或排空，在途事务已完成。
- Dry Run 的待轮换数量与同一数据基线的生产只读审计结果一致。格式统计包含来源尚未确认的 R 码，使用签发证明区分应保留与待轮换的记录。
- 已记录历史邀请关系、邀请次数、策略、会员状态和有效期，以及 Redis 日用量基线。

核对完成后，另行切换到正式窗口使用的最小权限账号。权限限定为读取所需列、更新 `user_ai.invite_code` 和保持原值的 `update_time`，以及写签发证明表所需权限。再次核对连接目标后执行：

```powershell
& "$env:JAVA_HOME/bin/java.exe" -cp $rotationClasspath $rotationMain --apply 500 10
```

`--apply 500 10` 每页最多读取 500 条记录，本次最多提交 10 个实际写入的批次。省略最后一个数字时持续到扫描结束。工具只保留当前值与签发摘要一致的 R1 格式记录。第 51 项迁移创建空签发表，因此以前只凭格式可识别的 R 码仍需轮换。新应用签发、工具轮换都在同一个事务里写入签发证明。

更换时按主键和原值的字节匹配进行条件更新，唯一索引冲突时重新生成，原值已变化时回滚当前批次并停止。批次提交后，签发证明就是断点。重跑会从主键起点扫描并跳过所有已完成记录，不需要导出账号或邀请码。遇到 `scan_complete=false` 或进程中断时，用相同命令继续。轮换期间只运行一个工具实例。

## 重新开放与回滚

- Dry Run 完整扫描且 `pending=0` 后，核对邀请关系、邀请次数、策略位、会员状态和过期时间的前后一致性。可以在受控环境对一致性快照逐行做内部比对，对外仅报告差异数量。确认 Redis 用量状态没有被轮换过程写入，保留既有历史计数。
- 验证旧码、无签发证明的 R 格式码和已软删除的码均拒绝，正常新码只在首次绑定时记一次。确认外部调用已经兼容后，才统一开放兑换。
- 失败时保持兑换关闭，修复并继续剩余批次。保留已轮换的邀请码、唯一索引、签发证明和既得邀请关系。不得回退到仍能兑换旧码的版本后开放流量，也不要用整表还原覆盖上线后产生的关系与计数。
