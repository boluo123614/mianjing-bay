# 公司与岗位订阅通知（阶段 4.2）

## 开关与队列

通知默认关闭。设置 `MIANJING_BAY_EXPERIENCE_NOTIFY_ENABLED=true`，并配置现有 `rabbitmq.host/port/username/passport/virtualhost`（凭据来自 `PAICODING_RABBITMQ_USERNAME/PASSWORD`）。关闭时订阅关系仍可保存，但不会写首次上线事件或消费消息，不影响阶段 4.1 检索。

新增配置前缀 `mianjing-bay.experience-notify.*`：`poll-ms=1000`、`retry-ttl-ms=1000`、`max-consumer-retries=3`、`max-publish-attempts=5`、`publisher-batch-size=20`、`subscriber-batch-size=100`。独立资源默认名：

- direct 交换机 `mianjing.experience.notify`，路由键 `experience.published`
- 主队列 `mianjing.experience.notify.q`
- TTL 重试队列 `mianjing.experience.notify.retry`，过期后回到主交换机
- 死信交换机 `mianjing.experience.notify.dlx` 和死信队列 `mianjing.experience.notify.dead`

## 数据模型和业务口径

第 56 个 Liquibase migration 新增三张表：

- `experience_subscription`：`user_id,target_type,target_id` 唯一，`target_type=company|job_position`。保持激活时重复提交保留 `subscribed_at`，取消后重订才刷新时间，取消只置 `active=0`。
- `experience_publish_event`：`article_id` 唯一，保存公司、岗位、作者、首次上线时间和发布状态；不含标题、摘要或正文。状态 `PENDING/PUBLISHED/DEAD`，含有限发布重试字段。
- `experience_notify_delivery`：`(article_id,user_id)` 唯一，关联事件和生成的 `notify_msg`，记录幂等投递。

订阅、取消、我的订阅接口（均需登录）：

- `GET /article/experience/api/subscriptions`
- `POST /article/experience/api/subscriptions/subscribe`
- `POST /article/experience/api/subscriptions/unsubscribe`，请求体 `{targetType,targetId}`

只能订阅启用中的公司或岗位。取消不存在/已经取消的关系幂等；同一用户重复订阅同一目标仍是一行，当前连续订阅的起始时间用于判断未来首次上线事件是否有资格通知，不补发过去文章。

只有从“从未上线”进入公开状态的事务写首次上线事件：普通作者首次审核通过、可信作者/管理员直接上线会写；重新送审后再次通过、编辑后发布、重复通过都不写，事件表 `article_id` 唯一再从数据库兜底。插入事件与文章/元数据/状态同事务，事务回滚不留事件。事件不存正文。

通知条件在消费时按数据库计算：接收人必须在首次上线时已经生效（`subscribed_at <= published_at`）、当前仍 `active=1`、不是文章作者；公司和岗位订阅者合并去重，因此同时订阅同一文章的公司与岗位也只收到一条。上线后新增订阅、取消订阅、重新订阅均不会收到已经首次上线文章的补发通知。通知落库保存关联和通用文案，在线推送在复核后带上当时的标题。

消费前复核文章当前仍公开（在线、未删、非离线专栏）；不满足则确认消息但不产生通知。消息发送成功后文章随后下架/删除，再次查询站内通知时按当前可见性显示通用文案，已经发送到浏览器的历史提醒无法撤回。

## 可靠发布与消费

应用直接使用已有 `com.rabbitmq:amqp-client`：

1. 定时用条件更新领取 DB 发布事件（有限租约，010 增加领取令牌，成功和失败回写都核对令牌），发送持久化 JSON 到独立交换机，开启 publisher confirm、`mandatory=true` 并注册 `ReturnListener`。
2. 只有 broker ack 且没有路由退回才标 `PUBLISHED`；连接失败、nack、超时或不可路由记录错误并指数退避，达到最大次数标 `DEAD`，等待管理员重试。`retry` 接口重置死信事件后重新投递。
3. 消费者手动 `basicGet`、处理成功后 ack。单个接收人用 `REQUIRES_NEW` 独立事务：先插入唯一投递记录，再写现有 `notify_msg`，再把消息 ID 写回投递记录；任一失败只回滚该接收人。已提交的接收人重放时被唯一键跳过。
4. 处理异常时，消息转发到 TTL 重试队列。重试和死信重放都使用 mandatory 和发布确认，确认成功后才 ack 原消息；TTL 到期回主队列，重试次数达到上限后 `basicNack(requeue=false)` 进入死信队列。管理员 `replay-dead` 把死信重新发布到主交换机，不直接插通知表。重复投递不会重复落库。
5. 所有接收人事务提交/跳过完成后才 ack 主消息；提交后的在线提醒复用 `NotifyService.notifyToUser(userId,SYSTEM,text)` 和既有 WebSocket 用户隔离通道。WebSocket 推送失败不回滚通知，离线用户仍可在现有 `/notice/api/list?type=system`、通知页面和未读计数查看；读取逻辑沿用既有已读更新。

RabbitMQ 不可用时文章提交不受影响，事件留在 MySQL 并按次数重试；已发布事件的消息在 broker durable queue 中持久化。测试 RabbitMQ 4 容器重启后，死信事件经管理员重试能恢复发布和投递。

管理 API（管理员/运营）：

- `GET /api/admin/experience/notify/status`
- `POST /api/admin/experience/notify/retry`
- `POST /api/admin/experience/notify/replay-dead`

## 界面

- 面经详情底部在登录后显示“订阅公司/订阅岗位”并切换为“取消订阅公司/岗位”。
- `/article/experience/subscriptions` 展示我的有效订阅、目标停用状态和取消按钮；我的面经页面提供入口。
- 通知展示复用现有站内通知页面的系统通知标签，不新建消息系统。

## 验收

真实验收脚本 `scripts/verify-experience-subscriptions.py` 需要已编译的 Java 8 类路径，以及本机 Docker 中可用的 `rabbitmq:4-management` 镜像、`MYSQL_BIN`、`REDIS_SERVER`、`JAVA_HOME`。脚本每次创建临时 MySQL/Redis、随机应用/AMQP 端口、唯一临时 RabbitMQ 容器和临时凭据，结束后删除容器，不连接生产。

实际 **13 项通过**：

- 58 个迁移与三张订阅/事件/投递表；
- 重复订阅唯一 upsert、我的订阅、下架后隐藏历史通知标题；
- 首次上线事件唯一、公司+岗位合并去重、作者/已取消/未订阅者排除；
- 既有 `/notice/api/list?type=system` 可查离线通知并标记已读；
- 相同事件重复发布不重复通知，重新审批不产生第二次首次上线事件；
- 首次上线后取消、重新订阅和新增订阅的生效边界；
- 插入某接收人通知时真实数据库触发器失败：其它接收人保留，失败消息经 TTL 重试后进入真实 RabbitMQ 死信队列；
- 删除故障源后管理员重放死信只补齐缺失接收人，不重复已有通知；
- RabbitMQ 停机时文章仍提交，发布事件耗尽次数进入 `DEAD`；
- RabbitMQ 重启并就绪后管理员重试，事件发布、消费落库恢复，离线查询仍可看到通知。

验证脚本通过数据库、既有通知 API 和 RabbitMQ 管理状态验证在线提交后的通知落库与离线查询；既有 WebSocket 通道由阶段 2 回归验证。后续真实 Chrome 浏览器验收已实际打开 `/notify`、订阅 `/user/msg` 并收到订阅通知帧，见 [浏览器验收](stage6/browser-acceptance.md)。未进行真实生产 broker 的凭证/TLS/高可用和长时压力测试；推送瞬时失败按设计不回滚已持久化通知，后续可补未读提醒补偿。
