# 文章发布与 URL 规则

Web、文章发布 API 和小程序的草稿发布共用文章写入服务。新文章首次保存时即可分配 Slug，保存草稿和直接发布采用同一规则。发布、审核、下线和重新发布继续沿用原有状态流转。文章发布无需配置 DeepSeek。后台单独请求的 AI SEO 建议和专栏 AI 功能仍按各自配置运行。

## Slug 格式

- 留空时优先使用短标题，其次使用标题。中文转为无声调拼音，英文转小写并去掉变音符号，中英文混合时保留两部分。空格、标点和 Emoji 分隔词。缺少可用文本时使用 `article` 作为主体。
- 新文章通过已有的 MySQL `AUTO_INCREMENT` 主键取得文章 ID。自动 Slug 将该 ID 加在标题主体后。长度最多 100 字符，截短主体时保留完整 ID 后缀。遇到历史占用时追加序号。
- 可手动填写小写字母、数字和单连字符组成的地址。服务会去掉首尾空白并转小写。纯数字、系统保留路径、格式不合法和已占用的地址会返回明确错误。
- Slug 保存后固定，标题修改、状态流转和重新发布保留地址。此前就只有数字地址的文章，日常编辑继续使用数字地址。管理员现有的显式补全入口只能为缺少 Slug 的文章分配地址，原数字链接仍可访问。无需为本阶段运行历史批量补全。
- 编辑页展示已保存的 Slug。小程序仍按文章 ID 发布草稿并访问详情，与 Web 共用相同的地址规则。

## 并发和升级

文章、专栏的根级短地址共用 `content_slug_claim`。写入时先检查旧表中的地址，再由登记表的唯一主键判定并发竞争。手动地址发生碰撞时返回业务错误，自动地址可尝试下一个候选。分配与内容写入处于同一事务。软删除文章的旧地址也保留，避免旧链接误指向新文章。

Liquibase 第 52 项只创建空的登记表。它保留已有 ID、Slug 及历史重复行。上线前使用只读副本或一致性快照查看历史重复和文章与专栏同名情况。下列查询只返回数量。升级期间需要排空仍使用旧版写入逻辑的实例。

```sql
SELECT COUNT(*) AS duplicate_slug_groups, COALESCE(SUM(n), 0) AS affected_rows
FROM (SELECT COUNT(*) AS n FROM article WHERE url_slug <> ''
      GROUP BY url_slug HAVING COUNT(*) > 1) historical;

SELECT COUNT(*) AS article_rows_sharing_a_column_slug
FROM article a
WHERE a.url_slug <> '' AND EXISTS (
    SELECT 1 FROM column_info c WHERE c.url_slug = a.url_slug
);
```
