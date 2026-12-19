# 面经湾学习版验收与源码路线

## 从一次应聘开始

假设一位同学投了 Java 后端，依次经历技术一面、HR 面和技术二面。读者筛选“技术二面通过”时，三个条件必须在同一轮成立。推荐从这个例子开始，先把一条业务链讲完整，再往里加中间件。

| 顺序 | 从哪里读 | 读完能回答什么 |
|---|---|---|
| 1 | [面经入口](../../mianjing-bay-web/src/main/java/mianjingbay/forum/web/front/experience/rest/ExperienceRestController.java) → [写入服务](../../mianjing-bay-service/src/main/java/mianjingbay/forum/service/experience/service/ExperienceWriteService.java) | 草稿、送审、上线分别写哪些表？两个人同时改同一版本会怎样？ |
| 2 | [列表 SQL](../../mianjing-bay-service/src/main/resources/mapper/ExperienceMetaMapper.xml) → [读取服务](../../mianjing-bay-service/src/main/java/mianjingbay/forum/service/experience/service/ExperienceReadService.java) | 为什么用 EXISTS？同一毫秒发布的文章如何连续翻页？ |
| 3 | [计数服务](../../mianjing-bay-service/src/main/java/mianjingbay/forum/service/statistics/service/impl/CountServiceImpl.java) → [Guava 本地缓存](../../mianjing-bay-core/src/main/java/mianjingbay/forum/core/cache/GuavaCacheConfig.java) | Redis 清空后旧阅读量从哪里来？两个 JVM 有没有共用本地缓存？ |
| 4 | [通知发布](../../mianjing-bay-service/src/main/java/mianjingbay/forum/service/experience/notify/ExperienceNotificationRabbitService.java) → [接收人事务](../../mianjing-bay-service/src/main/java/mianjingbay/forum/service/experience/notify/ExperienceNotificationDeliveryService.java) | 为什么同时订阅公司和岗位只生成一条站内信？发消息后进程退出会怎样？ |
| 5 | [检索同步](../../mianjing-bay-service/src/main/java/mianjingbay/forum/service/experience/search/ExperienceSearchIndexService.java) → [重建与降级](../experience-search.md) | 文章下架后 ES 还没更新怎么办？为什么不能只记最大的事件 ID？ |
| 6 | [账号密码](../../mianjing-bay-service/src/main/java/mianjingbay/forum/service/user/service/help/UserPwdEncoder.java) → [登录服务](../../mianjing-bay-service/src/main/java/mianjingbay/forum/service/user/service/user/LoginServiceImpl.java) | 为什么同一密码每次产生的摘要不同？两个并发登录如何避免覆盖新密码？ |

按[演示脚本](demo-script.md)走一遍，再用[面试追问](interview-guide.md)检查理解。面试时说明技术派提供的基础、面经湾新增部分、AI 协作方式，以及自己实际复现的实验。

## 用户能看到的变化

- 首页 `/` 展示最新面经、常见岗位、公司排行和技术专题。技术文章移到 `/?tab=articles`。
- 面经库 `/article/experience` 支持同一表单筛选和全文检索。未填写关键词时使用 MySQL 游标。填写关键词时由 ES 召回，降级时明确告知关键词未生效。旧搜索地址沿用同一页面。
- 公司库 `/article/experience/companies` 展示启用的公司和公开面经数。还没有面经的公司也可订阅。详情正文前展示轮次、结果、订阅和相关面经入口。
- 个人主页增加草稿、待审、订阅等本人入口。服务层校验阅读历史归属。通知按当前可见性展示标题，既往已经发到客户端的提醒无法撤回。

## 启动新版前

1. 先备份当前库，核对恢复能力和旧密码盐。只对面经湾独立库执行迁移。历史数据建设之前的备份不包含后来新增的模拟面经。
2. 检查有效非空登录名是否存在重复。下面的查询沿用原列的排序规则。若有结果，停止升级并报告，逐组核实归属，禁止自动合并账号或权益。

```sql
SELECT COUNT(*) AS duplicate_groups
FROM (
  SELECT user_name
  FROM `user`
  WHERE deleted = 0 AND TRIM(user_name) <> ''
  GROUP BY user_name
  HAVING COUNT(*) > 1
) duplicates;
```

3. [009](../../mianjing-bay-web/src/main/resources/liquibase/changelog/009_active_login.xml) 添加函数唯一索引，要求数据库支持表达式索引。空登录名和软删除行不占用有效名称。[010](../../mianjing-bay-web/src/main/resources/liquibase/changelog/010_publish_lease.xml) 为发布任务增加领取令牌，过期任务不能用旧令牌覆盖后续领取者。旧工作进程不识别令牌，切换时应先停止旧进程。空库共 58 个变更集。
4. 新密码采用 PBKDF2-HMAC-SHA256、60 万次迭代、16 字节独立随机盐，摘要带版本号。旧摘要只在验证成功后按原值条件更新，竞争失败则重查。可识别的第三方系统默认密码停用，首次星球授权不再自动分配密码。授权登录和会员、订单数据保留。若旧用户主动选择了与系统默认口令相同的值，仅凭旧摘要无法区分来源，需要通过授权方式重新设密。
5. 回退应用必须保留新版验密能力。删除索引或新列不能还原旧密码。旧程序无法验证已升级的摘要，不能直接覆盖运行。需要恢复备份时先评估备份之后的业务写入。
6. 上传、转存和二维码读取校验实际格式、首帧解码和尺寸。图片上限 5 MiB，单边不超过 8192 像素，首帧最多 1600 万像素。外部资源抓取网络策略、动图全部帧和恶意文件扫描仍需上线前专项检查。

## 隔离环境验收

使用 Java 8、Maven 3.9.4、MySQL 9.6、Redis 3.2.100、Elasticsearch 7.17.29 与 IK、RabbitMQ 4。浏览器账号和内容均为临时合成数据。以下各套件有重复场景，按套件分别计数。

| 验收入口 | 通过项 | 验证范围 |
|---|---:|---|
| [核心测试清单](../../scripts/core-tests.txt) | 206 | 全新构建副本，40 个测试类，含边界批次、密码、图片和连接移除 |
| [内容回归](../../scripts/verify-content.py) | 65 | 空库、错误密码、并发登录升级、双实例同名注册和内容访问 |
| 同脚本加 `--upgrade` | 73 | 55 升至 58，历史文章、会员及已购访问规则 |
| [结构化面经](../../scripts/verify-experience.py) | 45 | 非法字典无副作用、真实技术二面筛选、审核、事务回滚、阅读量 169 恢复后增加至 170 |
| [ES 回归](../../scripts/verify-experience-search.py) | 25 | 公司改名、隐藏墓碑、停机降级、并发编辑、重建及回切 |
| [通知回归](../../scripts/verify-experience-subscriptions.py) | 13 | 普通读者双订阅、下架隐藏历史标题、部分失败、停机重订和恢复补发 |
| [打包部署](../../scripts/verify-deployment.py) | 7 | 新 JAR 启动、备份、修改、恢复和重启 |
| [Chrome 回归](../../scripts/verify-browser.mjs) | 21 | 发布、筛选请求、检索、订阅、单帧提醒、多标签页、本人及他人阅读历史、390 像素首屏 |

### 公司联合索引对照

`verify-experience.py --benchmark` 包含上述 45 项和 1 项索引对照。隔离库额外构造 2 万篇面经，目标公司占 400 篇。每种配置三轮，每轮预热 8 次、串行测量 30 次。全部 180 次返回的总数与首屏 ID 顺序一致。取各组 90 次的原始耗时汇总。

| 条件 | 平均耗时 | P95 |
|---|---:|---:|
| 移除公司联合索引 | 114.59 ms | 142.51 ms |
| 保留公司联合索引 | 35.84 ms | 48.97 ms |

查询计划使用实际列表投影、关联与可见条件。保留索引时仍能观察到临时表和排序。这次测量只能说明本机单并发公司筛选的差异，不能推算生产吞吐、详情页热点或缓存收益。面经列表继续直接查询 MySQL。

## 面试中需要说清的边界

- Outbox 是在业务事务中记录待办事件的做法。搜索和通知分别记录。前者由应用同步 ES，后者由 RabbitMQ 分发，当前没有引入 Canal。Guava 用于单 JVM 本地缓存，Redis 用于共享状态和统计。
- 通知采用可重投和接收人唯一约束。数据库落库去重，无法承诺网络只传输一次。在线连接映射只在当前 JVM 内，跨实例在线转发、真实断网时每个确认窗口都没有完整验证。
- ES 在重建期间允许写入，消费可能积压。分批 Bulk 仍需逐篇组装数据。超出候选窗口标记部分结果。无主库故障切换或超大规模压力验证。
- 阅读量按周期写回。可以从数据库已保存值恢复，Redis 在下一次写回前丢失的新增量无法完全找回。
- 本轮完成本机隔离验收。共享演示库升级、真实第三方回调、生产 TLS、高可用、旧版二进制回退和公网开放均未执行。
