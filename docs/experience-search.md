# 面经全文检索与同步（阶段 4.1）

## 1. 范围和开关

阶段 4.1 为结构化面经增加独立于原文章索引的 Elasticsearch 检索。服务端仍以 MySQL 为事实来源，ES 只负责全文召回、相关度排序和候选片段。

需要同时满足：

- `PAICODING_ES_OPEN=true`，并配置现有的 `PAICODING_ES_HOSTS`、`PAICODING_ES_SCHEME` 等 ES 客户端变量；
- `MIANJING_BAY_EXPERIENCE_SEARCH_ENABLED=true`。

新增配置默认值：

| 配置 / 环境变量 | 默认 |
|---|---|
| `mianjing-bay.experience-search.enabled` / `MIANJING_BAY_EXPERIENCE_SEARCH_ENABLED` | `false` |
| `MIANJING_BAY_EXPERIENCE_SEARCH_POLL_MS` | `1500` |
| `MIANJING_BAY_EXPERIENCE_SEARCH_BATCH_SIZE` | `50` |
| `MIANJING_BAY_EXPERIENCE_SEARCH_MAX_ATTEMPTS` | `5` |
| `MIANJING_BAY_EXPERIENCE_SEARCH_INDEX_PREFIX` | `mianjing_experience` |
| `MIANJING_BAY_EXPERIENCE_SEARCH_READ_ALIAS` | `mianjing_experience_read` |

关闭面经检索不改变阶段 3 的 MySQL 多维列表；原 `paicoding_article_v1` 及普通文章搜索链路也不修改。没有引入 RabbitMQ。

## 2. 文档模型与索引

每次写入生成唯一的物理索引名 `前缀_毫秒时间`。读别名默认 `mianjing_experience_read`，始终指向当前活动代次。映射在代码中的 `ExperienceSearchEsGateway`，使用已有的 `ik_max_word` / `ik_smart` 分词。

公开文档包含：文章 ID、业务版本、`publicVisible=true`、标题/短标题/摘要/正文、规范 URL、作者、首次上线时间、公司与岗位及 ID、招聘类型、批次年份、季节、结果、难度、标签和轮次。轮次为 `nested`，字段为阶段代码、阶段内序号、本轮结果，防止不同轮次字段交叉命中。

非公开状态只写版本墓碑：`articleId`、`businessVersion`、`publicVisible=false`，不包含标题、摘要、正文或业务维度。写请求使用 ES `version_type=external_gte`；旧版本或乱序事件返回 409 并按幂等成功处理，不会覆盖新墓碑。

## 3. 同事务 Outbox 和重试

第 55 个 Liquibase migration 新增：

- `experience_search_outbox`：文章 ID、业务版本、是否处理、尝试次数、下次重试时间、租约截止、最后错误、创建时间；`(article_id,business_version)` 唯一，公司和岗位改名时重新激活对应的当前版本，撤销旧领取，避免过时写入被标记完成。
- `experience_search_index_history`：索引名、状态（`BUILDING/ACTIVE/STANDBY/FAILED`）、文档数、构建开始时观测到的 Outbox 最大 ID（仅作诊断）、错误和激活时间。

领域写入服务在文章、元数据、轮次、版本更新所在事务内同时插入一条事件；失败回滚不会留下事件。普通草稿、通过、重新送审、下架、删除以及小程序发布都走同一路径。

应用定时消费 Outbox：

1. 查询到期的未处理事件，通过条件更新取得 30 秒租约并增加尝试次数，多实例只有一个能取得同一事件。
2. 读取 MySQL 当前状态构造最新文档，写入当前读别名；先查当前状态，不直接重放事件里的旧正文。
3. 成功后记录 `processed_at`；ES 不可达或写入失败记录错误，按轮询间隔指数退避，达到最大尝试次数后暂停，等待管理员手工重试。
4. 管理员 `retry` 重置失败事件后重新投递；重复投递由 ES 外部版本和 MySQL 读取前复核保持幂等。

## 4. 全量重建和回切

`POST /api/admin/experience/search/rebuild`：

1. 在独立 MySQL 连接上通过 `GET_LOCK` 串行化消费、重建和回切。各实例必须连接同一 MySQL 主库，连接池还要有余量执行普通查询。
2. 保留旧读别名，创建新索引和 `BUILDING` 记录。按文章 ID 每批读取 100 行，逐篇组装当前文档或隐藏墓碑，分批调用 `_bulk`。部分写入失败时不切换。
3. 刷新目标并一次切换别名，保留旧索引。业务事务在构建期间仍可提交，由待处理事件更新新索引。退出时释放会话锁。
4. 自增 ID 的分配顺序和事务提交顺序可能不同。定时任务继续处理所有到期未完成事件，达到重试上限的失败事件仍需人工重试。

`POST /api/admin/experience/search/rollback` 携带 `targetIndex`，仅允许本面经前缀且已成功构建的保留索引。回切前同样分批重读业务数据并对账。大库回切耗时随数据量增加，应监控积压和锁连接状态。若锁连接因断网丢失，必须核对实际别名、历史记录和未处理事件。

管理 API 和页面：

- `GET /api/admin/experience/search/status`
- `POST /api/admin/experience/search/rebuild`
- `POST /api/admin/experience/search/rollback`，请求体 `{"targetIndex":"..."}`
- `POST /api/admin/experience/search/retry`，可带 `id` 指定失败事件

管理页 `/admin-view/experience` 的“面经全文检索索引”区域显示开关、ES 可达性、当前别名、待处理/失败数，并提供重建、回切和重试操作。

## 5. 查询、复核、聚合和降级

`GET /article/experience/api/search`：

- `keyword`，最长 100 字符；
- 阶段 3 的结构化条件：公司、岗位、招聘类型、批次年份、季节、整体结果、难度、阶段、阶段内序号、本轮结果；
- `page`（从 1 开始）和 `size`（1～50）。

ES 查询要求 `publicVisible=true`，关键词用 `multi_match` 搜索允许公开的标题、短标题、摘要、正文、公司名和岗位名，轮次过滤使用 `nested` 查询，同一轮次对象内同时满足阶段、序号和可选结果。

为避免陈旧索引泄露，召回候选不直接返回：

1. ES 最多返回 `2000` 个候选 ID、版本、分数和高亮；`track_total_hits` 获取 ES 命中总数；超过窗口时结果标 `partial=true`。
2. 用 `ExperienceMetaMapper.listPublicByIds` 按当前公开可见性和 `experience_meta.version` 批量重查 MySQL。
3. 只保留当前仍公开且业务版本与 ES 候选完全一致的条目；已经送审、下架、删除或版本变化的条目连同高亮一起剔除。
4. 排序、分页和聚合都基于重查后的集合。聚合为公司、岗位、难度、整体结果的计数，不使用可能含陈旧文档的 ES 聚合桶。
5. 页面只以文本节点渲染高亮片段，识别 `<em>` 标记，不把片段直接作为 HTML 注入。

结果返回 `source`（`elasticsearch` 或 `mysql`）、`degraded`、`keywordApplied`、`total/page/pageSize/hasMore/partial`、`list` 和 `aggregations`。

降级边界：

- 检索未启用、别名不存在、连接异常或 ES 响应异常时，`source=mysql`、`degraded=true`。
- 有关键词时明确返回 `keywordApplied=false`，只执行结构化筛选，不把未应用关键词的结果冒充全文命中。
- MySQL 降级只读取当前公开数据，最多提供前 50 条的页码窗口；超过时返回 `partial=true` 和提示。高亮为空，聚合为空。
- 没有关键词时可直接使用 MySQL 结构化查询，不标记为故障。

## 6. 真实隔离验收

本机已有 `E:\java\canal-es-lab\downloads\elasticsearch-7.17.29-windows-x86_64.zip` 和 IK 插件 zip。不要直接用原实验目录的数据。先准备一份被 Git 忽略的程序副本；必须从 IK zip 解压出 `config` 字典，原实验目录里的已安装插件目录缺少这些字典：

```powershell
$runtime = 'E:\javaweb_code\InterviewPrepBay-Public\.runtime'
New-Item -ItemType Directory -Path $runtime -Force | Out-Null
tar.exe -xf 'E:\java\canal-es-lab\downloads\elasticsearch-7.17.29-windows-x86_64.zip' -C $runtime
Rename-Item -LiteralPath "$runtime\elasticsearch-7.17.29" -NewName 'es-stage41'
$plugin = "$runtime\es-stage41\plugins\analysis-ik"
New-Item -ItemType Directory -Path $plugin -Force | Out-Null
tar.exe -xf 'E:\java\canal-es-lab\downloads\elasticsearch-analysis-ik-7.17.29.zip' -C $plugin
```

然后设置 `MYSQL_BIN`、`REDIS_SERVER`、`JAVA_HOME`，用 Java 8 编译并先跑核心测试生成 Surefire classpath，再执行：

```powershell
python -X utf8 scripts/verify-experience-search.py
```

脚本自己创建临时 ES 配置、data、logs、随机 HTTP/transport 端口、MySQL、Redis 和应用端口；用本机 JDK 8 运行应用，用 ES 自带 JDK 22 运行 ES，不读取 `canal-es-lab` 数据。

实际验收 25 项通过，包含公司改名后同版本再次索引和以下场景。

- 独立 ES 7.17.29 + IK 加载、55 个 MySQL migration；
- 真实关键词搜索、嵌套轮次过滤、无跨轮次误命中、高亮、聚合；
- 草稿隐藏墓碑无正文、送审/更新后即时从搜索消失、删除后隐藏；
- ES 拒绝更低版本的在线快照、重放旧 Outbox 仍读取 MySQL 当前状态；
- ES 停机时审核仍提交、Outbox 失败有次数/错误、搜索明确降级且不声称关键词生效；
- 重启 ES 后管理员手工重试恢复搜索；重复投递幂等；
- 全量重建新索引并切换别名、重建期间更新补齐、旧索引保留、回切并追平、再次向前回切。

这一轮没有生产数据、生产 ES 或 `canal-es-lab` 写入；临时 ES 数据仅位于测试目录。真实生产 ES 版本/认证、长时稳定性和容量需要部署前另行验证。
