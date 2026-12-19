# 面经湾运行与交付手册

本手册对应 v2.1 阶段 5。所有验证只使用隔离临时环境，不是生产部署授权。

## 1. 交付物与环境

Web 模块现在声明 `spring-boot-maven-plugin`，可生成自包含可执行 JAR：

```text
mianjing-bay-web/target/mianjing-bay-web-0.0.1-SNAPSHOT.jar
```

构建和运行仍使用 Java 8；`package` 不执行 `clean`。发布前先运行完整核心回归，再构建包，记录提交 SHA、JAR 大小和 SHA-256。不要把 `target/`、`.env`、`.runtime/`、日志、备份或真实数据库加入 Git。

基础依赖：MySQL 8+（本机验证 9.6.0）、Redis（本机验证 3.2.100，需密码）、JVM。可选依赖：

- Elasticsearch 7.17.29 + 配套 `analysis-ik`。验证版 IK 必须从插件 zip 解压出配置和词典，不能只拷贝原实验目录里缺字典的 `plugins/analysis-ik`。
- RabbitMQ（本机真实验证 4-management，AMQP 端口和独立账号）。

默认关闭可选能力；只启用已验证的依赖。不要直接使用仓库根目录旧的 `launch.sh`：它会 `git pull`、执行 `mvn clean`、假定 root 存在 JAR，并不适合作为可审计发布脚本。

## 2. 配置和密钥

凭据只通过运行环境注入，参照 [.env.example](../.env.example)。最低要求：

- `PAICODING_DB_ADDRESS`、`PAICODING_DB_NAME`、`PAICODING_DB_USERNAME`、`PAICODING_DB_PASSWORD`
- `PAICODING_REDIS_HOST`、`PAICODING_REDIS_PORT`、`PAICODING_REDIS_PASSWORD`
- `PAICODING_JWT_SECRET`、`PAICODING_PASSWORD_SALT`（密码盐必须与目标数据库既有账号一致）
- `MIANJING_BAY_SITE_URL` 等展示配置按部署域名设置
- 可选 ES：`PAICODING_ES_OPEN=true`、`PAICODING_ES_SCHEME=http|https`、`PAICODING_ES_HOSTS=host:port`、用户名/密码、`MIANJING_BAY_EXPERIENCE_SEARCH_ENABLED=true`；跨机房或生产使用 TLS 时不要开启 `INSECURE_TRUST_ALL_CERTIFICATES`
- 可选 RabbitMQ：`PAICODING_RABBITMQ_USERNAME/PASSWORD`、`MIANJING_BAY_EXPERIENCE_NOTIFY_ENABLED=true`；当前 `rabbitmq.port` 由配置/启动参数覆盖，默认 5672。通知使用独立面经交换机和队列，不复用旧点赞消费者。

数据库账号按最小权限原则，不授予建库/删库权限；应用启动时 Liquibase 需要目标 schema 的 DDL 权限。生产凭据、JWT、密码盐、测试 Cookie 和备份均不得进入日志或仓库。不要给仓库内测试脚本传入现有数据库地址，它们只创建临时回环环境。

## 3. 构建、验收和发布

PowerShell 参考：

```powershell
$env:JAVA_HOME='E:\java\temurin-8\jdk8u512-b09'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
$maven='E:\java\apache-maven-3.9.4\bin\mvn.cmd'

# 1) 代码质量门：核心清单和报告完整性检查
$tests=(Get-Content scripts/core-tests.txt) -join ','
& $maven -Pdev "-Dtest=$tests" '-Dsurefire.failIfNoSpecifiedTests=false' '-DfailIfNoTests=false' test
python -X utf8 scripts/check-core-reports.py

# 2) 可发布构件
& $maven -Pdev -DskipTests package
Get-FileHash 'mianjing-bay-web/target/mianjing-bay-web-0.0.1-SNAPSHOT.jar' -Algorithm SHA256
```

发布步骤：

1. 在独立同名预发库上先运行数据库备份和 `verify-content.py --upgrade`/必要迁移检查，记录当前应用 SHA、JAR、schema 版本、数据备份。
2. 将新 JAR 放到版本目录，例如 `releases/<sha>/mianjing-bay.jar`；配置放运行环境，不写进版本目录。
3. 停接新流量并等待旧实例优雅停止（`server.shutdown=graceful`），确保旧写实例、旧消费者和旧重建任务都退出后再启动唯一目标版本。HTTP 入口、ES 索引同步和通知消费者需要明确同一发布批次。
4. 启动 `java -Dspring.devtools.restart.enabled=false -jar <release>/mianjing-bay.jar`。开发配置优先使用端口环境/参数；生产必须显式确认 `server.port`、`env.name` 和配置 profile，不依赖 dev 自动换端口。
5. 检查启动日志只出现预期的 58 个 Liquibase changeset、健康端口只绑本机管理地址、公开页与登录可用、数据库/Redis 连接正常，再逐步放流量。记录验证时间和部署 SHA。

回退原则：

- 应用回退优先使用前一版本 JAR，不执行 `git reset --hard`。本阶段所有 schema 变更是新增列/表，旧应用通常可忽略新增结构；但阶段 2.2.3 的强制审核语义和阶段 4.1 的旧索引并不完全向后兼容，回退前必须核对未审稿、关闭新面经检索/通知开关、停止新消费者和写入，避免旧实例重新公开内容或重复消费。
- Redis 不保存唯一业务事实；可丢弃可重建缓存/Sitemap 热数据，但阅读计数、会话、Outbox、订阅和通知以 MySQL 为准。不要把清 Redis 作为首选故障处理。
- Elasticsearch 回退用 `/api/admin/experience/search/rollback` 切回保留索引；不要直接删活动索引。灰度和尾差由 Outbox 追平。
- RabbitMQ 发布失败保留 MySQL 事件；不要删除 Outbox 或死信来“清空错误”。先修依赖，再用管理员重试/死信重放。
- 数据库恢复只从经批准的备份进行；恢复期间停应用与所有写入方，防止丢新数据。任何生产写操作另行审批。

## 4. 故障行为

| 故障 | 当前行为 | 恢复 |
|---|---|---|
| Redis 不可用 | 应用依赖的缓存/会话/统计可能失败，不视为可静默丢失的事实源 | 恢复 Redis；检查会话、计数落库、统计定时任务 |
| MySQL 不可用 | 写事务、通知 Outbox、应用查询无法保证 | 恢复数据库，检查连接池与迁移状态，不要绕开事务 |
| Elasticsearch 关闭/不可用 | 面经检索显式降级为 MySQL 结构化筛选，`keywordApplied=false`；同步事件保留重试 | 恢复 ES、重试失败 Outbox、必要时重建并切别名 |
| 单个索引文档失败/乱序 | ES `external_gte` 与隐藏墓碑防止旧版本复活；MySQL 返回前复核剔除陈旧高亮 | 管理员重试/重建；脚本验证旧事件与回切 |
| RabbitMQ 不可用 | 面经提交仍成功，首次上线事件待发布并有限退避，达到上限 `DEAD` | 恢复 broker，管理员 `notify/retry` 重发；消费者 TTL 重试/死信重放补齐缺失接收人 |
| 单个接收人通知写失败 | 独立事务只回滚该人，已提交接收人保留；唯一投递键跳过重复 | 死信重放，不需要手工删通知 |
| 已发布通知指向下架/删除文章 | 通知历史保留，详情按当前 `ArticleAccess` 拒绝；不撤回历史消息 | 不直接删除历史通知；如需产品撤回另行设计 |

后台任务、Outbox 和消息去重均以 MySQL 记录为依据；一次性清空 Outbox、投递记录或历史索引会造成不可逆的一致性风险。

## 5. 验证入口和本轮证据

`scripts/verify-deployment.py` 使用构建后的可执行 JAR，在全新临时 MySQL 和 Redis 上启动，检查空库 58 个迁移、公开页面、读取数据库数据、执行带 `--single-transaction --routines --triggers --set-gtid-purged=OFF --no-tablespaces` 的备份，制造变更后停止应用、重建空 schema 并恢复备份，再启动 JAR 确认迁移与数据恢复并正常服务。实际 **7/7 通过**，所有由脚本启动的进程已停止。

各子系统可分别复跑（详见对应文档）：

```powershell
python -X utf8 scripts/verify-content.py
python -X utf8 scripts/verify-content.py --upgrade
python -X utf8 scripts/verify-experience.py
python -X utf8 scripts/verify-experience.py --benchmark
python -X utf8 scripts/verify-experience-search.py
python -X utf8 scripts/verify-experience-subscriptions.py
python -X utf8 scripts/verify-deployment.py
```

它们都只面向临时隔离资源；ES/Rabbit 脚本使用随机端口和临时数据目录，Rabbit 临时容器结束后删除。不要把测试日志中的临时凭据或数据库备份公开分享。

## 6. 未完成或仍需生产验证

- 本阶段没有真实生产或公网部署，没有生产迁移、DNS/TLS、反向代理、监控告警、备份异地复制和容量测试结果。
- 本阶段实际演练的是同版本 JAR 启动、停止、数据库备份恢复后重启；没有执行“上一提交 JAR 在新 schema 上运行”的二进制版本回退，因此上线前仍需在预发环境做一次真实上一版本回退演练并记录结果。
- 真实企业微信/微信支付/云视频、远端 CI 状态和真实在线 WebSocket 消息帧未在本阶段重新验证；在线订阅消息帧随后由阶段 6 的真实 Chrome 验收补齐，见 [浏览器验收](stage6/browser-acceptance.md)。
- 部署前阅读[账号迁移和回退说明](stage6/final-review.md)。已升级的密码无法由旧程序验证。
