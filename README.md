# 面经湾（Mianjing Bay）

面经湾以开源社区项目技术派（PaiCoding）为基础，计划逐步改造为校招与实习面经社区。当前保留上游社区的文章、用户、评论、搜索和通知能力，新的结构化面经、公司岗位筛选与订阅功能尚未交付。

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

## 内容访问与可选入口

- [文章审核、阅读规则与隔离库回归](docs/content-access.md) 说明了普通投稿、重新送审、专栏试看和历史已购内容的处理方式。
- 登录弹窗指向 /legal/terms 和 /legal/privacy。两页是待核定草案，不依赖文章编号。公开运营前请负责人核定条款、隐私处理范围、保存期限、联系方式及同意流程。
- AI 互动默认关闭。显式设置 MIANJING_BAY_AI_INTERACTIONS_ENABLED=true 并重启后，才开放聊天、机器人评论、微信 AI 回复和相关接口。普通评论、微信验证和 /notify 通知通道独立可用。管理端手动生成 SEO 或专栏说明等独立能力不属于该开关。
- 已有视频的播放沿用 PAICODING_VOD_ENABLED 和原服务凭据。新上传和刷新上传凭证还要求 MIANJING_BAY_VOD_UPLOAD_ENABLED=true。仅配置播放不会显示上传面板。切换入口后重启所有实例。
- 回退时优先关闭可选开关并重启。回退到未提供开关的旧程序前，应先在网关限制非核心入口，避免恢复旧聊天及上传行为。不会删除既有视频、绑定信息、聊天记录或历史订单。

## 核心回归

本地与 GitHub Actions 使用同一份 [核心测试清单](scripts/core-tests.txt)。在已选择 Java 8 的 PowerShell 中执行以下命令。Maven 的 test 阶段包含全模块编译。脚本检查选定测试类的 Surefire 报告，不接受缺失或跳过的测试。

```powershell
$tests = (Get-Content scripts/core-tests.txt) -join ','
mvn -Pdev "-Dtest=$tests" -Dsurefire.failIfNoSpecifiedTests=false -DfailIfNoTests=false test
if ($LASTEXITCODE -ne 0) { throw 'Maven failed' }
python scripts/check-core-reports.py
```

独立 MySQL、Redis 和双实例 HTTP 回归另行执行，见 [隔离回归步骤](docs/content-access.md#隔离回归)。CI 仅运行不需要外部服务的核心测试。
