# 面经湾（Mianjing Bay）

面向校招与实习求职者的结构化面经社区：用公司、岗位、面试轮次和结果组织真实应聘经历，让读者能多条件筛选、全文检索并订阅关心的公司或岗位。

**技术栈：** Java 8 · Spring Boot · MyBatis · MySQL · Redis · Elasticsearch · RabbitMQ · Thymeleaf · Liquibase

## 项目亮点

- **结构化面经**：一篇面经对应一次应聘，按公司、岗位、招聘类型、批次、难度、轮次和结果组合筛选，在同一个面经库表单内完成。
- **MySQL 稳定筛选**：列表按首次上线时间和文章 ID 游标翻页；不依赖 Elasticsearch、RabbitMQ 或缓存也能使用。
- **Elasticsearch 全文检索**：ES 负责召回与排序，返回前回查 MySQL 的最新可见性和业务版本；索引写操作经 Outbox 同步，支持失败重试、隐藏墓碑、版本化重建和别名回切。
- **订阅与实时通知**：公司、岗位均可订阅；发布事件驱动 RabbitMQ 分发，接收人级幂等去重，站内信持久化并通过 WebSocket 实时提醒。
- **工程质量**：Liquibase 管理 58 个迁移变更集；Java 8 核心回归 206 项，隔离环境 7 个套件 249 项验收通过，并保留索引对照与缓存决策记录。详细数据见[验收与源码路线](docs/stage6/final-review.md)。

## 来源与二次开发

- 原项目：[技术派（itwanger/paicoding）](https://github.com/itwanger/paicoding)
- 基础提交：[16b7801538f1f7ecac2ada962e8b5c46417d910c](https://github.com/itwanger/paicoding/commit/16b7801538f1f7ecac2ada962e8b5c46417d910c)
- 上游版权：Copyright (c) 2022-2025 技术派（楼仔、沉默王二、一灰、小超、小灰飞）。
- 许可证：[Apache License 2.0](License)。来源说明见 [NOTICE](NOTICE)。第三方文件保留各自原有的声明，见 [第三方声明](THIRD-PARTY-NOTICES.md)。本副本以独立根提交发布，基础提交用于标注来源。

现有改动包括 Java 8 本地构建约定、开发端口选择顺序、MyBatis Mapper 自动配置顺序、日志依赖冲突修正、导航配置及聊天提示调整。本发布副本增加环境变量配置、公开种子数据筛选和发布文件范围整理。

## 本地开发

使用 Java 8 和 Maven 3.9。父工程坐标为 mianjingbay.forum:mianjing-bay，五个子模块分别以 mianjing-bay- 加 api、core、service、ui、web 命名。Java 包统一以 mianjingbay.forum 为前缀，Web 启动类为 MianjingBayApplication。页面继续使用 Thymeleaf，数据库迁移继续使用 Liquibase。

1. 创建独立本地 MySQL 和 Redis 实例。使用新的 MySQL 库（默认 mianjing_bay），为开发账号配置必要权限。
2. 在运行环境中设置 PAICODING_DB_USERNAME、PAICODING_DB_PASSWORD 以及独立生成的 PAICODING_JWT_SECRET 和 PAICODING_PASSWORD_SALT。密码盐须与测试数据库一起保存，已有账号的数据库不要直接更换。其他中间件和第三方服务按 [.env.example](.env.example) 按需配置。示例文件只用于列出变量，运行时请通过系统或 IDE 注入，切勿填入后提交。
3. 在根目录执行 mvn -Pdev -pl mianjing-bay-web -am -DskipTests compile。在 IDE 中用 Java 8 启动 mianjingbay.forum.web.MianjingBayApplication。
4. 在实际监听端口打开 /doc.html 进行接口调试。公开种子不附带原站账号和文章。普通用户可从登录弹窗选择「注册账号」，使用用户名和密码注册。已有知识星球账号仍可使用原入口登录或绑定。文章发布无需配置 DeepSeek。新文章可将 Slug 留空，由站点按标题自动分配；也可填写小写字母、数字和连字符组成的地址。编辑保留已有文章地址。详见 [文章发布与 URL 规则](docs/article-publishing.md)。

部署时通过 MIANJING_BAY_SITE_URL 设置公开站点地址，供 canonical、Sitemap 和 robots.txt 使用。静态资源默认由应用提供。使用订阅号微信登录时，可通过 MIANJING_BAY_WX_LOGIN_QR_URL 提供本站公众号二维码。

邀请码兑换默认关闭。上线前的数据审计、历史换码工具和开放条件见 [邀请码停兑与轮换](docs/invite-code-cutover.md)。

本副本裁剪过旧的种子数据，只用于独立空库初始化；不得直接与原项目已经迁移的数据库共用。公开源码仓库与对外部署、发布可执行包属于不同交付，后者需单独验证运行及第三方许可。

## 学习入口

从首页 `/` 进入面经库 `/article/experience`，输入关键词可全文检索，也可以直接筛选公司、岗位和轮次。公司库 `/article/experience/companies` 允许订阅尚未有公开面经的公司。技术文章保留在 `/?tab=articles`。

首次启动新版前请查看[定版验收、账号迁移与学习路线](docs/stage6/final-review.md)。本版追加 009 和 010 两项迁移，旧密码成功登录后升级。

## 成果与面试材料

阶段 6 将已实现内容和真实验证整理为 [成果与面试材料索引](docs/stage6/README.md)：包含[架构与流程](docs/stage6/architecture.md)、[业务演示脚本](docs/stage6/demo-script.md)、[完成清单与测试证据](docs/stage6/evidence.md)、[个人贡献与简历表述](docs/stage6/resume-and-contribution.md) 和 [面试追问指南](docs/stage6/interview-guide.md)。只陈述实际验证过的能力与数据，明确 AI 协作、上游来源和生产未验证项。
后续用真实 Chrome 完成 [浏览器验收与界面收尾](docs/stage6/browser-acceptance.md)，验证了实际 STOMP 在线通知帧并修复预览、导航、空首页脚本和品牌对比度问题。

## 内容访问与可选入口

- [文章审核、阅读规则与隔离库回归](docs/content-access.md) 说明了普通投稿、重新送审、专栏试看和历史已购内容的处理方式。
- 登录弹窗指向 /legal/terms 和 /legal/privacy。两页是待核定草案，不依赖文章编号。公开运营前请负责人核定条款、隐私处理范围、保存期限、联系方式及同意流程。
- AI 互动默认关闭。显式设置 MIANJING_BAY_AI_INTERACTIONS_ENABLED=true 并重启后，才开放聊天、机器人评论、微信 AI 回复和相关接口。普通评论、微信验证和 /notify 通知通道独立可用。管理端手动生成 SEO 或专栏说明等独立能力不属于该开关。
- 已有视频的播放沿用 PAICODING_VOD_ENABLED 和原服务凭据。新上传和刷新上传凭证还要求 MIANJING_BAY_VOD_UPLOAD_ENABLED=true。仅配置播放不会显示上传面板。切换入口后重启所有实例。
- 回退时优先关闭可选开关并重启。回退到未提供开关的旧程序前，应先在网关限制非核心入口，避免恢复旧聊天及上传行为。不会删除既有视频、绑定信息、聊天记录或历史订单。

## 结构化面经（阶段 3）

- 一篇面经对应一次应聘经历，正文继续存 `article` / `article_detail`，并关联一篇唯一的 `experience_meta` 和多条 `experience_round`。普通文章不需要迁移成面经。
- 入口：面经库 `/article/experience`、写面经 `/article/experience/edit`、我的面经 `/article/experience/mine`；管理员和运营在 `/admin-view/experience` 维护公司岗位并审核、上下架或删除面经。
- 普通作者提交后进入待审核；管理员、运营和现有文章发布白名单作者可直接上线。重新送审期间暂停公开，后台下架后的文章需作者修改并重新送审，首次上线时间不因编辑和重发改变。
- 首版新面经使用普通公开阅读规则，不挂载专栏，不开放新的付费或会员设置。历史普通文章、专栏、会员、已购内容和旧 URL 保持原有规则。现有评论、划线、收藏和阅读权限继续以文章 ID 工作。
- 所有面经修改、审核与删除都携带期望版本，过期请求返回业务冲突，不静默覆盖。公司或岗位停用后不能新选择，既有面经仍可阅读追溯。
- 公开筛选在 MySQL 中完成，按首次上线时间和文章 ID 游标翻页；不依赖 Elasticsearch、RabbitMQ 或两级缓存。详细规则、接口和边界见 [结构化面经](docs/experience.md)，实际查询对照见 [阶段 3 查询优化记录](docs/stage3-performance.md)。

## 面经全文检索（阶段 4.1）

- 默认关闭。设置 `PAICODING_ES_OPEN=true` 且 `MIANJING_BAY_EXPERIENCE_SEARCH_ENABLED=true` 后启动独立客户端。不设置时阶段 3 的 MySQL 筛选完全可用。
- `/article/experience/search` 提供关键词与结构化条件组合搜索、高亮和聚合。ES 只负责召回与排序；结果返回前按当前公开状态和业务版本重新查 MySQL，过期高亮直接剔除。
- 新索引默认前缀 `mianjing_experience`、读别名 `mianjing_experience_read`，不修改原 `paicoding_article_v1`。版本化写入使用 ES `external_gte`；草稿、下架和删除只写不带正文的隐藏墓碑。
- 面经写入事务同时写 `experience_search_outbox`；应用定时消费，有限重试并保留失败。`/admin-view/experience` 可查看状态、手工重试、全量重建并切换读别名，以及回切到保留版本。
- 实现和真实故障验收见 [面经全文检索与同步](docs/experience-search.md)。真实 ES 验收脚本会使用本机已有 7.17.29 的 `.runtime` 独立副本，不读取 `canal-es-lab` 数据。

## 公司与岗位订阅通知（阶段 4.2）

- 默认关闭。`MIANJING_BAY_EXPERIENCE_NOTIFY_ENABLED=true` 且 `rabbitmq.username/passport` 可用时启用；复用的 `rabbitmq.*` 配置由环境变量 `PAICODING_RABBITMQ_USERNAME/PASSWORD` 注入。关闭时订阅接口仍可保存，但不发布或消费。
- 登录用户可订阅/取消公司或岗位，界面入口在面经详情和 `/article/experience/subscriptions`。普通用户可取消，重复请求幂等；公司或岗位停用后不能新订阅。
- 只有面经第一次获准或可信直接上线时，才在文章事务内写唯一的 `experience_publish_event`；不存正文。重新发布、审核重发不再次通知。
- 通知只发给首次上线时已订阅且消费时仍启用、不是作者的用户；同一用户同时订阅公司和岗位也只收到一条。通知复用现有 `notify_msg` 和 WebSocket，离线在站内通知查询。
- RabbitMQ 使用独立交换机/队列、发布确认与 mandatory 退回、TTL 重试队列和死信队列。同一文章与接收人由 `experience_notify_delivery` 唯一约束幂等；单个接收人失败只回滚该接收人的通知，重放补齐缺失项。
- 实现和真实 RabbitMQ 验收见 [公司与岗位订阅通知](docs/experience-subscriptions.md)。
- 阶段 4.3 按需优化的复测结果与“不引入缓存”的决定见 [阶段 4.3 基线与缓存决策](docs/stage43-hotspot-review.md)。
- 可执行 JAR、环境注入、备份恢复、故障行为与回退边界见 [面经湾运行与交付手册](docs/deployment.md)。

## 本地缓存

本地缓存统一使用 Guava 31.1-jre。Redis 继续管理共享会话和统计。面经检索同步与订阅通知沿用 MySQL Outbox。

| 缓存内容 | 每个缓存的容量上限 | 过期规则 |
|---|---:|---|
| 文章 PDF 侧边栏、专栏侧边栏 | 各 200 条 | 写入后 5 分钟 |
| Markdown 渲染结果 | 512 条 | 最后访问后 6 小时 |
| 图片尺寸、查询失败标记、预热中标记 | 依次为 2048、4096、4096 条 | 写入后依次为 7 天、1 天、10 分钟 |
| 代理轮换索引 | 16 条 | 按容量淘汰 |

[GuavaCacheConfig](mianjing-bay-core/src/main/java/mianjingbay/forum/core/cache/GuavaCacheConfig.java) 将两个侧边栏缓存接入 Spring Cache。同一实例上，同一个键的并发请求共享一次加载。保存、删除、上下线运营配置或点击后台刷新会清理当前实例的两个侧边栏缓存。其他实例按各自的过期时间更新。后台刷新不会清空 Redis、验证码或 Markdown 缓存。

## 核心回归

本地与 GitHub Actions 使用同一份 [核心测试清单](scripts/core-tests.txt)。在已选择 Java 8 的 PowerShell 中执行以下命令。Maven 的 test 阶段包含全模块编译。脚本检查选定测试类的 Surefire 报告，不接受缺失或跳过的测试。阶段 3 新增面经规则、游标、写入版本与读取分页单元测试，已加入同一清单。

```powershell
$tests = (Get-Content scripts/core-tests.txt) -join ','
mvn -Pdev "-Dtest=$tests" -Dsurefire.failIfNoSpecifiedTests=false -DfailIfNoTests=false test
if ($LASTEXITCODE -ne 0) { throw 'Maven failed' }
python scripts/check-core-reports.py
```

独立 MySQL、Redis 和双实例 HTTP 回归另行执行，见 [隔离回归步骤](docs/content-access.md#隔离回归)。阶段 3 的真实数据库业务验收和性能对照使用独立临时环境：

```powershell
$env:MYSQL_BIN = '<MySQL 的 bin 目录>'
$env:REDIS_SERVER = '<redis-server.exe 的完整路径>'
$env:JAVA_HOME = '<JDK 8 的安装目录>'
python -X utf8 scripts/verify-content.py
python -X utf8 scripts/verify-content.py --upgrade
python -X utf8 scripts/verify-experience.py
python -X utf8 scripts/verify-experience.py --benchmark
python -X utf8 scripts/verify-experience-search.py
python -X utf8 scripts/verify-experience-subscriptions.py
python -X utf8 scripts/verify-deployment.py
```

这些脚本只创建临时空库和回环端口，不读取现有数据库地址或生产凭据。CI 仅运行不需要外部服务的核心测试；真实数据库集成与索引对照需在隔离环境另行执行。
