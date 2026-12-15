# 阶段 3 查询优化记录

记录日期：2026-12-15（Asia/Shanghai）。数据来自隔离的临时 MySQL、临时 Redis 和本地回环应用，不是生产或公网压测。

## 1. 环境和口径

| 项目 | 实际值 |
|---|---|
| 主机 | Intel Core i7-11800H，8 核 16 线程，约 16 GB 内存 |
| 操作系统 | Windows 10 家庭中文版 10.0.19045，64 位 |
| Java | Temurin OpenJDK 1.8.0_512-b09，64 位 |
| MySQL / Redis | 本机 MySQL 9.6.0 / Redis 3.2.100，临时随机端口 |
| 自动化 | Python 3.13.9；单 JVM、单线程串行请求，Elasticsearch 关闭 |
| 数据集 | 20,000 篇合成为公开面经；8 家公司、5 个岗位、每篇 1 条面试轮次；目标公司 400 篇（2%） |
| 时间分布 | 基准面经的首次上线时间每条相差 1 分钟，覆盖约 13.9 天；目标公司在时间上分散 |
| 请求 | 公开列表接口 `GET /article/experience/api/list?companyId=<目标公司>&size=20`，含总数统计以及公司/岗位/作者/标签/轮次的批量装配 |
| 测量 | 3 轮；每轮每个变体先预热 8 次，再测 30 次；三轮共每个变体 90 个有效样本。耗时是客户端本地回环端到端耗时 |
| 错误率 | 两个变体均 0 个错误；每页 `total=400`，第一页 20 个文章 ID 始终相同 |

`--benchmark` 先完成 42 项功能验收，再追加上述数据集。为了构造同数据的“没有公司联合索引”基线，脚本只在临时库中暂时移除该索引及依赖它的公司外键，测完立即按迁移原定义加回；没有修改迁移文件或任何已有数据库。

## 2. 对照结果

优化前：保留默认发布时间索引，但没有 `(company_id, first_published_at, article_id)` 联合索引。优化后：恢复该索引和外键，数据、接口、应用版本、过滤条件完全不变。

| 轮次 | 无公司联合索引 平均 ms | 无索引 P95 ms | 无索引 吞吐 req/s | 有联合索引 平均 ms | 有索引 P95 ms | 有索引 吞吐 req/s |
|---|---:|---:|---:|---:|---:|---:|
| 1 | 105.414 | 115.759 | 9.49 | 24.818 | 36.063 | 40.28 |
| 2 | 103.807 | 114.277 | 9.63 | 26.163 | 44.360 | 38.21 |
| 3 | 100.479 | 111.788 | 9.95 | 26.274 | 32.387 | 38.05 |
| 三轮均值 | **103.233** | **113.941** | **9.690** | **25.752** | **37.603** | **38.847** |

按三轮均值计算：

- 平均耗时下降约 **75.05%**，即约 **4.01 倍**加速；吞吐均值从 9.690 提高到 38.847 req/s，也约 **4.01 倍**。耗时和吞吐是同一批请求的两面，不应相加当作两项独立收益。
- P95 降到约 33.0%（37.603 / 113.941），单个最慢本地观测值仍有波动；三轮的原始值都保留在上表，不用单次最好成绩代表结果。
- 该结论只适用于这里的 2% 公司选择性、数据分布和本机环境。公司占比很高、返回字段更少、更大数据量、并发或冷缓存下收益会不同，不能直接当作生产 SLA。

## 3. 执行计划

`EXPLAIN FORMAT=TRADITIONAL` 的代表查询为：

```sql
SELECT a.id, em.first_published_at, em.company_id
FROM experience_meta em
INNER JOIN article a ON a.id = em.article_id
WHERE a.deleted = 0 AND a.status = 1 AND em.first_published_at IS NOT NULL
  AND em.company_id = ?
ORDER BY em.first_published_at DESC, a.id DESC
LIMIT 20;
```

### 公司筛选，无公司联合索引

| table | type | possible_keys | key | key_len | rows | filtered | Extra |
|---|---|---|---|---:|---:|---:|---|
| a | ALL | PRIMARY | NULL | NULL | 19424 | 1.00 | Using where; Using temporary; Using filesort |
| em | eq_ref | PRIMARY, idx_experience_published | PRIMARY | 8 | 1 | 5.00 | Using where |

MySQL 先扫描约 1.99 万行文章，再逐篇按主键找元数据并过滤公司，最后对匹配结果临时排序。

### 公司筛选，恢复 `(company_id, first_published_at, article_id)`

| table | type | possible_keys | key | key_len | rows | filtered | Extra |
|---|---|---|---|---:|---:|---:|---|
| em | range | PRIMARY, idx_experience_published, idx_experience_company_published | idx_experience_company_published | 17 | 400 | 100.00 | Using where; Using index; Using temporary; Using filesort |
| a | eq_ref | PRIMARY | PRIMARY | 8 | 1 | 5.00 | Using where |

优化后先以覆盖索引范围扫描把候选从约 1.99 万行缩小到 400 行，再按主键补齐文章，最后对 400 行排序。`Extra` 仍显示临时表和 filesort 是真实情况：它排序的是较小的候选集，不能描述成“完全消除了 filesort”。`rows` 是优化器估算，不是精确返回行数；实际接口 `total=400`、每页 20 条。

### 其他关键查询的实际计划

同一 20,000 条数据、公开条件齐全时，MySQL 对这些语句选择了如下计划（不是强制索引提示）：

| 查询 | table | type | key | rows | Extra |
|---|---|---|---|---:|---|
| 默认最新（无筛选） | a | ALL | NULL | 19888 | Using where; Using temporary; Using filesort |
| 默认最新（无筛选） | em | eq_ref | PRIMARY | 1 | Using where |
| 技术二面且本轮通过（`EXISTS`） | a | ALL | NULL | 19888 | Using where; Using temporary; Using filesort |
| 同上 | er | eq_ref | uk_experience_round_stage | 1 | Using where |
| 同上 | em | eq_ref | PRIMARY | 1 | Using where |

在这份“所有文章都是公开面经”的合成分布里，优化器对默认最新和轮次筛选从文章表扫描并用主键逐篇校验，轮次 `EXISTS` 使用 `(article_id, stage_code, stage_order)` 唯一键；它没有选 `idx_experience_published` 或 `idx_experience_round_filter` 作为驱动。`idx_experience_round_filter` 是待真实分布验证的候选，本报告不声称它已在列表查询中带来收益。阶段 4 若增加全文或更大规模数据，应重新测量是否需要调整 SQL/连接顺序，而不是继续堆组合索引。

## 4. 复现

在独立机器、隔离服务上执行：

```powershell
$env:MYSQL_BIN = 'E:\java\mysql-9.6.0-winx64\bin'
$env:REDIS_SERVER = 'E:\java\redis\Redis-x64-3.2.100\redis-server.exe'
$env:JAVA_HOME = 'E:\java\temurin-8\jdk8u512-b09'
python -X utf8 scripts/verify-experience.py --benchmark
```

脚本输出 `RUN_DIRECTORY` 和 `BENCHMARK_SUMMARY`，并在临时目录写 `outcome.json`，其中有每轮原始耗时、吞吐、P50/P95、样本数量和 EXPLAIN 文本。临时目录可能包含测试数据和日志，不应公开分享。脚本不接受现有数据库地址，也不应针对生产环境运行。
