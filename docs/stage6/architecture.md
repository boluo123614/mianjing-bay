# 面经湾架构与关键流程

## 1. 系统上下文

```mermaid
flowchart LR
    U[校招/实习用户与审核者] --> W[Spring MVC / Thymeleaf<br/>Web + REST + 小程序 API]
    W --> A[文章与互动服务]
    W --> E[结构化面经领域服务]
    W --> S[面经检索服务]
    W --> N[订阅与通知服务]
    A --> DB[(MySQL 8+)]
    E --> DB
    N --> DB
    E --> MQ[(MySQL Outbox)]
    MQ --> IDX[Outbox 消费者]
    IDX --> ES[(Elasticsearch 7.17.29 + IK)]
    S --> ES
    S --> DB
    N --> RMQ[(RabbitMQ)]
    RMQ --> CON[通知消费者]
    CON --> DB
    CON --> WS[既有站内通知 / WebSocket]
    A --> R[(Redis)]
    W --> R
```

MySQL 是业务事实来源。ES 负责全文召回、相关度与高亮候选；RabbitMQ 负责解耦发布与通知投递；Redis 保留会话、统计、站点地图等原能力，没有在证据不足时新增两级缓存。

## 2. Maven 模块和职责

- `mianjing-bay-web`：启动类 `MianjingBayApplication`、前台/后台控制器、Liquibase 资源、执行时可执行 JAR 打包。
- `mianjing-bay-service`：文章、面经、搜索、通知、用户等业务服务、持久层和 Outbox 消费者。
- `mianjing-bay-core`：权限、工具、WebSocket、Redis 等基础能力。
- `mianjing-bay-api`：DTO、VO、请求、受控枚举、业务状态码。
- `mianjing-bay-ui`：Thymeleaf 模板、Markdown 编辑器资源和静态 JS/CSS。

依赖方向保持 `web → service → core → api` 与 `web → ui`；未拆微服务、未替换 Java 8/Spring Boot 2.7.1。

## 3. 领域关系

```mermaid
erDiagram
    ARTICLE ||--o| EXPERIENCE_META : "文章最多一行面经元数据"
    EXPERIENCE_META ||--o{ EXPERIENCE_ROUND : "多轮面试"
    COMPANY ||--o{ EXPERIENCE_META : "公司引用"
    JOB_POSITION ||--o{ EXPERIENCE_META : "岗位引用"
    ARTICLE ||--o{ ARTICLE_DETAIL : "正文版本"
    ARTICLE ||--o{ ARTICLE_TAG : "标签"
    ARTICLE ||--o{ COMMENT : "复用评论"
    USER ||--o{ EXPERIENCE_SUBSCRIPTION : "订阅"
    EXPERIENCE_META ||--o| EXPERIENCE_PUBLISH_EVENT : "首次上线唯一事件"
    EXPERIENCE_PUBLISH_EVENT ||--o{ EXPERIENCE_NOTIFY_DELIVERY : "接收人幂等投递"
```

核心取舍：一次应聘经历继续以 `article` 承载正文、状态、标签、评论、收藏、阅读统计和 Slug；结构化信息用 `experience_meta` 一对一关联，轮次用 `experience_round`。普通文章不迁移、不插入元数据，是否存在元数据即可区分。这样历史 URL、权益、互动不需要第二套实现。

`experience_meta.version` 是显式业务版本；`first_published_at` 仅在首次上线时写；`published_once` 保留旧文章兼容语义。轮次阶段用受控代码，阶段内序号由服务端按提交顺序推导，并有全过程顺序与阶段内序号两组唯一约束。

## 4. 面经写入与并发

```mermaid
sequenceDiagram
    participant U as 作者/审核者
    participant S as ExperienceWriteService
    participant M as MySQL
    participant O as Outbox
    U->>S: 保存/提交/审核/删除 + expectedVersion
    S->>M: SELECT article FOR UPDATE
    S->>M: SELECT experience_meta FOR UPDATE
    S->>S: 比较版本、校验权限/字段/停用项
    alt 版本不一致
        S-->>U: 100409001 冲突，无写入
    else 版本一致
        S->>M: 文章/正文/标签/Slug、元数据、轮次、版本
        S->>O: 事务内写检索事件；首次上线写通知事件
        S->>M: COMMIT
        S-->>U: 成功
        Note over S: afterCommit 才派发文章派生事件
    end
```

“行锁 + 显式版本”分别解决并发写串行化和过期客户端覆盖。固定锁顺序文章→元数据，减少死锁。外部领域服务拥有事务边界，调用原文章写入能力时不另起事务；最后一轮插入失败可回滚全部文章、正文、标签、Slug 和事件，已通过真实数据库触发器测试。

首次上线时间在同一事务写数据库时间；编辑、重新送审、下架重发都保留。管理员下架保留强制审核标记，作者可修改送审但不能直接上线。新的面经仍使用普通公开阅读规则，历史付费/会员/专栏文章继续走原 `ArticleAccess`。

## 5. 多维筛选与游标

MySQL 列表条件覆盖公司、岗位、招聘类型、批次、季节、结果、难度、阶段、阶段内序号和本轮结果。轮次用同一条 `experience_round` 的 `EXISTS`，避免多轮命中重复；所有条件在同一条组织好的动态 SQL 中，列表与总数共用可见性/筛选片段。

默认顺序 `first_published_at DESC, article_id DESC`，游标编码“毫秒时间 + 文章 ID”。同一时间的多条结果靠 ID 稳定排序，下一页比较更早时间或同时间更小 ID。数据 `total` 与页面行处于同一只读事务，避免同请求口径不一致。

可执行 JAR 对 20,000 条合成面经实测：已有公司联合索引把平均值从约 107.55 ms 降到 28.27 ms，首页和 `total=400` 一致。该测试只证明该环境该路径，不等同全站 SLA；无稳定缓存收益证据，阶段 4.3 因此不增加缓存。

## 6. 面经全文检索一致性

```mermaid
sequenceDiagram
    participant T as 面经事务
    participant D as MySQL
    participant P as 发布消费者
    participant E as ES 新索引
    participant Q as 查询服务
    T->>D: 同事务写业务数据 + search_outbox(article,version)
    P->>D: 租约领取事件
    P->>D: 读取当前版本和可见性
    P->>E: PUT _doc/articleId version=version external_gte
    E-->>P: 成功；旧版本冲突则安全忽略
    P->>D: 标记已处理
    Q->>E: 关键词/嵌套轮次筛选，召回候选与高亮
    Q->>D: 按文章 ID 重查当前公开行与 version
    Q->>Q: 剔除下线/删除/版本不一致候选，分页和聚合基于当前集合
    Q-->>Q: 返回高亮或降级到 MySQL 结构化筛选
```

新索引前缀 `mianjing_experience`，读别名 `mianjing_experience_read`；不碰原文章索引。文档只用公开字段，下架/删除写只有 ID、版本、`publicVisible=false` 的墓碑，ES `external_gte` 阻止旧在线快照复活。草稿不可搜。

增量消费、重建和回切在同一 MySQL 实例上共用一个按库区分的会话锁。重建与回切按文章 ID 每批读 100 行，重新计算可见性和版本，再用 Bulk 写到目标索引。旧读别名继续提供查询，换别名后再消费待处理事件。业务写入能继续提交。举例来说，事件 101 先拿到编号，事件 102 却先提交，按最大 ID 跳过 101 会漏数据。这里让 101 提交后仍可被消费。代价是重建期间增量更新会延迟，失败事件需要告警与重试。 搜索最多复核 2000 个候选，超过窗口标记为部分结果。降级时返回 `keywordApplied=false`。

## 7. 首次上线通知与幂等

```mermaid
sequenceDiagram
    participant T as 首次上线事务
    participant D as MySQL
    participant P as Rabbit 发布器
    participant R as RabbitMQ
    participant C as 通知消费者
    participant U as 用户/既有通知
    T->>D: 状态上线 + 唯一 experience_publish_event
    P->>D: 租约领取事件
    P->>R: persistent + mandatory + publisher confirm
    R-->>P: confirm ack 且无路由退回
    P->>D: 标记 PUBLISHED
    C->>R: basicGet 手动确认
    C->>D: 复核文章仍公开；按用户游标取订阅者
    C->>D: 每接收人独立事务：插入唯一 delivery + notify_msg
    C->>U: 提交后尽力 WebSocket 推送
    C->>R: 全部接收人处理后 ack
    Note over C,R: 失败消息进 TTL retry；超次数进 dead，管理员重放补齐
```

订阅唯一键是 `(user_id,target_type,target_id)`；重订刷新 `subscribed_at`。消费时要求订阅在首次上线时已生效（`subscribed_at <= published_at`）且当前 active，不是作者。公司岗位重复命中只通知一次。业务唯一键 `(article_id,user_id)` 保证重投和部分失败后最多一条通知。事件不存正文；内容撤回后历史通知保留，但详情始终按当前 `ArticleAccess` 拒绝。
