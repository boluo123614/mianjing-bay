# 结构化面经（阶段 3）

阶段 3 把“一次完整应聘经历”建立在现有文章体系上。正文、摘要、标签、评论、收藏、阅读统计、审核和链接继续使用文章模块；结构化数据只保存场景、轮次和并发控制信息。

## 一、领域模型

```text
article 1 ── 0..1 experience_meta 1 ── * experience_round
                    │
                    ├── company（草稿允许暂缺）
                    └── job_position（独立于公司，草稿允许暂缺）
```

- `company`：展示名、规范化名称、启用状态和时间。规范化采用 NFKC、Unicode 小写、去首尾空白并折叠空白，规范化名唯一；名称相同但说法不同的公司首版不自动合并。不物理删除，停用后名称仍被保留。
- `job_position`：岗位名、规范化唯一名、岗位大类代码、启用状态和时间。岗位可跨公司复用，不保存公司外键。
- `experience_meta`：`article_id` 既是主键也是指向文章的外键，因此一篇文章最多一行面经元数据；`company_id`、`job_position_id` 可空以支持草稿，其他业务字段也允许草稿缺失。另有招聘类型、批次年份、季节、整体结果、1～5 难度、首次上线时间、业务版本、创建和更新时间。
- `experience_round`：文章外键、全过程序号 `display_order`、阶段代码 `stage_code`、阶段内序号 `stage_order`、可选本轮结果。唯一约束分别保证全过程序号唯一和阶段内序号唯一，另有筛选索引。

阶段 3 的新增迁移是 `006_experience_domain.xml` 中的单个 changeset；阶段 4.1、4.2 分别追加检索与订阅迁移后追加 009 登录名唯一约束和 010 发布租约令牌，`master.xml` 合计 58 个 changeset。006 只新增四张领域表，不回填、不修改任何普通文章或历史 changeset。普通文章不插入面经元数据；是否存在 `experience_meta` 就是是否面经的判定依据。

受控代码在 API 枚举中，以稳定字符串代码入库：

| 维度 | 代码和含义 |
|---|---|
| 招聘类型 | `internship` 实习、`campus` 校招、`social` 社招 |
| 季节 | `spring` 春招、`summer` 暑期、`fall` 秋招、`other` 其他 |
| 整体/本轮结果 | `in_progress` 进行中、`passed` 通过、`rejected` 未通过、`withdrawn` 主动放弃、`unknown` 未知；本轮结果允许为空 |
| 面试阶段 | `written` 笔试、`technical` 技术面、`hr` HR 面、`manager` 主管面、`other` 其他面 |
| 岗位大类 | `backend`、`frontend`、`algorithm`、`data`、`qa`、`ops`、`security`、`product`、`design`、`other` |

批次年份须在 2000～2100，难度须在 1～5；数据库也对难度、年份、版本、轮次序号和启用状态设置检查约束，但 API 服务层始终先做校验。招聘季节是独立维度，年份不与“春招/秋招”混成一个字段。

## 二、写入、状态和权限

### 1. 草稿、审核与上线

- 新建面经先创建普通文章和 `experience_meta`（版本 v1），正文、标签、Slug 与元数据处于同一事务。草稿允许结构化字段缺项和零轮次；提交审核或发布时必须补全公司、岗位、招聘类型、批次年份、季节、整体结果、难度，并至少有一轮面试。
- 轮次由服务端按提交顺序生成 `display_order = 1..n`；每个阶段单独计数。例如提交顺序为“技术、HR、技术”，生成技术一面、HR 一面、技术二面。客户端不提交这两个序号。编辑轮次在事务中整体替换。
- 普通作者提交后状态为 2（待审核），公开列表、详情、评论、Sitemap 和 llms.txt 均不可见；作者可通过面经编辑接口或文章详情预览，管理员/运营通过现有后台文章详情预览正文和结构化信息。
- 管理员、运营和现有文章发布白名单作者沿用原有可信发布规则：新建满足完整性的面经可直接上线；编辑已上线内容且原文章不要求强制审核时也可保持上线。普通作者修改已上线内容会回到待审核并暂停公开。
- 管理员/运营下架后文章 `review_required=1`。作者可编辑保存草稿，但再次提交只会进入待审核，不能直接恢复公开。后台审核通过才恢复上线。
- 删除是文章软删除并保留元数据/轮次；删除后公开详情、编辑、我的面经和普通入口都不再使用它。删除、上下架、退回审核和通过均增加业务版本。
- 普通文章不能通过面经保存接口转成面经；新面经首版只使用普通公开阅读规则，不挂载专栏，不提供新的付费或会员配置。历史专栏、会员、付费文章的既有行为不变。

### 2. 首次上线时间

`experience_meta.first_published_at` 与创建时间、修改时间、现有 `article.published_once` 表达不同事实。

- 草稿和待审核期间为空。
- 普通作者在管理员首次通过时写入；可信作者或管理员直接发布时在新文章事务内写入。使用数据库 `CURRENT_TIMESTAMP(3)`，同一事务内的元数据更新同时发生。
- 在线编辑、重新送审、重新通过、下架后重发都只保留原值。重复通过一个已经上线的当前版本是幂等成功，不改版本，不重复触发上线事件。
- 历史普通文章没有首次上线时间，不批量回填。

### 3. 业务版本与并发

`experience_meta.version` 是显式业务版本，不以时间戳代替。创建时为 1；编辑、通过、下架、退回审核、删除等修改在成功提交时只增加一次。

- 修改已有面经、审核动作、删除都必须携带 `expectedVersion`。缺少版本属于参数错误；版本不一致返回业务码 `100409001`（面经已被其他操作更新），不写入任何表。
- 写事务固定按“文章行 `FOR UPDATE` → 面经元数据行 `FOR UPDATE`”加锁，在锁内重读并比较版本。两个并发请求携带同一版本时只有一个能提交，另一个得到冲突；等待锁释放不会让过期请求静默覆盖新版本。
- 审核也带版本，避免审核员看到旧内容后批准作者刚提交的新版本。普通保存先校验版本和元数据，再更新文章/正文/标签/Slug、元数据与轮次；任何一步失败都回滚整笔事务。
- 文章写入服务原来有 `TransactionTemplate` 并默认加入调用方事务。面经领域服务是外层事务边界，不会为新写入单独提交。文章事件的提交后回调只有在外层事务真正提交成功后才触发。

### 4. 旧入口和共享链路

- Web 原发帖接口、小程序原草稿发布、管理员旧文章保存/更新/删除在识别到 `experience_meta` 后不再按普通文章处理，防止绕过完整性、版本和状态规则。
- 小程序原草稿发布接口遇到面经时调用面经领域发布流程：读取已保存的当前正文、标签、元数据和轮次，服务端以当前版本提交，不丢失元数据，也不会把管理员下架标记清掉。
- 专栏绑定和专栏批量上线显式排除面经；专栏规则、试看、已购全文和历史文章行为保持不变。
- Web、REST、专栏、小程序共用的 `ArticleAccess` 仍负责阅读、试看与拒绝；评论、划线、收藏和 AI 公开正文检查继续调用文章读写服务，不另建互动表。
- 详情 `ArticleDTO.experience` 包含 `meta` 与 `rounds`，普通文章该字段为空；旧文章详情页在存在结构化信息时追加展示公司、岗位、批次、结果、难度、首次上线时间和轮次。

### 5. 停用公司和岗位

- 停用后不再出现在新建/编辑的公开可选项，也不能被新面经选择或从其他值改为该停用项。
- 已经关联的草稿/面经保留历史可追溯性：不改变该引用时仍可保存、送审、通过和公开展示；筛选、详情和编辑页显示“已停用”。主动换掉后不能再次选择停用项。
- 不物理删除公司或岗位，避免历史文章失去名称；停用后的唯一名称仍保留。

## 三、页面和接口

### 页面

| 页面 | 地址 | 权限 |
|---|---|---|
| 面经库与筛选 | `/article/experience` | 公开；草稿/待审不在结果中 |
| 我的面经 | `/article/experience/mine` | 登录；只查询当前用户 |
| 写/编辑面经 | `/article/experience/edit`、`?articleId=` | 登录；编辑已有面经只允许作者 |
| 管理页面 | `/admin-view/experience` | 管理员/运营；API 同样校验 |
| 文章详情 | 原 `/{urlSlug}` 或 `/article/detail/{id}` | 原文章访问规则；结构化信息只随允许的详情返回 |

写面经继续使用项目已有 editormd Markdown 编辑器，结构化字段和轮次单独收集。管理页面提供公司/岗位维护、待审过滤、后台详情预览、通过上线、下架、退回审核、删除。

### JSON 接口

- `GET /article/experience/api/list`：公开多维筛选。参数 `companyId`、`jobPositionId`、`recruitType`、`batchYear`、`season`、`overallResult`、`difficulty`、`roundStage`、`roundOrder`、`roundResult`、`cursor`、`size`。阶段和阶段内序号须同时给出；本轮结果只能和轮次一起用；每页 1～50，默认 10。
- `GET /article/experience/api/options`：启用的公司和岗位，以及受控选项。
- `GET /article/experience/api/mine?bucket=&cursor=&size=`：登录用户自己的面经；`bucket` 为 `all`、`draft`、`review`、`online` 或 `offline`（管理下架/强制审核）。
- `GET /article/experience/api/edit?articleId=`：作者读取面经原 Markdown、当前元数据、轮次和版本；不产生阅读副作用。
- `POST /article/experience/api/save`：`ExperiencePostReq` 继承文章字段，新增 `expectedVersion`、`experience`、`rounds` 和 `actionType`（`save` 或 `post`）。创建时忽略期望版本；修改时必须提供。
- `POST /article/experience/api/delete`：请求含 `articleId`、`expectedVersion`，只允许作者删除自己的面经。
- 管理接口前缀 `/api/admin/experience/`：`GET company/list|job/list|list`、`POST company/save|job/save|review|delete`。`review.action` 为 `approve`、`offline` 或 `review`，同样需要当前版本。
- 原 `/article/api/data/detail/{articleId}` 返回的 `article` 中新增可选 `experience` 字段。旧客户端忽略新增字段即可继续使用。

## 四、MySQL 筛选与分页

MySQL 列表和降级路径不经过 Elasticsearch，也不复用旧关键词回退的内存分页。`ExperienceMetaMapper.xml` 中公开列表和总数共用同一组可见性/筛选 SQL 片段：

1. 关联 `experience_meta` 与文章，只保留 `article.deleted=0`、`status=1`、`first_published_at IS NOT NULL`，并排除离线专栏关系（与现有文章公开列表一致）。
2. 公司、岗位、招聘类型、批次年份、季节、整体结果、难度均为MySQL等值条件。
3. 轮次条件在同一条 `experience_round` 行上同时匹配阶段、阶段内序号和可选的本轮结果，并使用 `EXISTS`。一篇面经有多条符合或部分符合的轮次时仍只返回一行，不靠内存去重。
4. 默认排序 `first_published_at DESC, article_id DESC`。下一页游标是不透明 Base64URL 的 `(毫秒时间, 文章ID)`，SQL 条件为时间更早或时间相同且 ID 更小。切换筛选重新查询时不带旧游标；非法游标、阶段与序号不成对、非法枚举、难度越界等返回参数错误。
5. 列表多取一条判断 `hasMore`，返回最后一条的 `nextCursor`；总数用同样条件单独统计，二者处于同一只读事务。
6. 公司、岗位由主查询关联；标签、轮次、作者通过批量 `IN` 查询装配，避免逐条 SQL。摘要仍遵循阅读权限规则，不对受限文章返回摘要。

“我的面经”按当前登录用户过滤，使用 `update_time DESC, id DESC` 的独立游标，不套用公开列表的首次上线时间。管理端审核列表保留页码分页。

当前迁移中的索引：

- `experience_meta`：`(first_published_at, article_id)`、`(company_id, first_published_at, article_id)`、`(job_position_id, first_published_at, article_id)`。
- `experience_round`：唯一 `(article_id, display_order)`、唯一 `(article_id, stage_code, stage_order)`，以及筛选候选 `(stage_code, stage_order, round_result, article_id)`。
- 公司、岗位规范化名称唯一索引；外键由 InnoDB 校验。

索引不是越全越好。公司筛选索引已在 20,000 条合成数据和三轮同环境请求中验证：平均端到端耗时约从 103.23 ms 降到 25.75 ms，P95 三轮均值约从 113.94 ms 降到 37.60 ms，结果与总数始终一致。完整执行计划、口径和局限见 [阶段 3 查询优化记录](stage3-performance.md)。

## 五、隔离验收

前置：JDK 8 全模块构建/核心测试已运行，生成 `SeoInjectServiceTest` 的 Surefire 报告，供脚本从真实构建类路径启动应用。

```powershell
$env:JAVA_HOME = 'E:\java\temurin-8\jdk8u512-b09'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
$maven = 'E:\java\apache-maven-3.9.4\bin\mvn.cmd'
& $maven -Pdev -DskipTests compile

$env:MYSQL_BIN = 'E:\java\mysql-9.6.0-winx64\bin'
$env:REDIS_SERVER = 'E:\java\redis\Redis-x64-3.2.100\redis-server.exe'
python -X utf8 scripts/verify-experience.py
python -X utf8 scripts/verify-experience.py --benchmark
```

`verify-experience.py` 每次新建临时 MySQL 数据目录、临时 Redis、随机回环端口和随机测试凭据；不使用已有数据库。它验证：58 个迁移、草稿缺项/提交完整性、普通作者审核、重复通过幂等、首次上线时间稳定、公司停用语义、版本冲突与两个并发请求只有一个成功、普通/小程序旧入口防护、管理员直接上线、评论收藏、旧详情兼容、55 条同时间游标无重无漏、真实触发器导致最后一轮写入失败时全部表回滚、管理员软删除。核心业务验收为 45 项；加 `--benchmark` 时另有 1 项同结果对照。

原有阶段 2 回归仍执行：

```powershell
python -X utf8 scripts/verify-content.py
python -X utf8 scripts/verify-content.py --upgrade
```

`--upgrade` 已改为从上一交付基线 53 个 changeset 升级到 54，并验证历史普通文章、数字地址、会员和已购内容不变。脚本保留临时目录和 `outcome.json` 供核查；其中含测试日志和临时配置，不应公开分享。

## 六、本阶段边界

- 阶段 3 本身不引入 Elasticsearch、RabbitMQ、两级缓存或订阅通知；阶段 4.1 的面经专用检索与 MySQL Outbox 见 [面经全文检索与同步](experience-search.md)。订阅、可靠消息和按需缓存仍属于后续阶段。
- 不迁移普通文章，不提供普通文章与面经互转，不把新面经挂入专栏，不新增支付、会员、匿名发布或审核角色。
- 页面验收覆盖服务端模板渲染、HTTP 接口与浏览器脚本语法检查；阶段 6 后补真实 Chrome 点击验收，见 [浏览器验收](stage6/browser-acceptance.md)。真实微信/支付/云视频等外部环境仍不在自动化结果内。
- 本轮只操作临时隔离数据库，没有执行生产迁移、生产数据修改或生产部署。
