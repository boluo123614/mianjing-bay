# 真实浏览器验收与界面收尾

本页保留初版截图与记录。当前页面与回归范围见[定版验收](final-review.md)。

日期：2026-12-15。使用真实 Chrome（Playwright Core 1.55 驱动 headless 浏览器），应用运行在全新临时 MySQL 9.6、Redis 3.2.100、Elasticsearch 7.17.29+IK、RabbitMQ 4 环境；没有连接生产。测试账号是临时库内的作者、读者、管理员，密码为一次性随机值。

## 验收结果：15/15

- 管理员在后台表单创建公司、岗位。
- 作者在编辑器填写标题、摘要、标签、结构化场景，向 CodeMirror 写入 Markdown，添加三个轮次并保存草稿；刷新后正文仍存在。
- 普通读者看不到草稿；作者提交后管理员列表出现待审核，预览能展示真实正文与轮次。
- 管理员点击通过上线，作者“我的面经”显示已上线。
- 读者从公开面经库点开详情，通过真实按钮订阅公司和岗位，按钮切换为取消订阅。
- 读者页面真实打开 `/notify` WebSocket，发送 STOMP `CONNECT` 和订阅 `/user/msg`；作者发布第二篇同公司、同岗位新面经并经管理员通过后，读者实际 WebSocket 收到包含文章标题和 `system` 类型的通知，页面显示绿色提醒；数据库通知随后能在 `/notice/system` 看到。
- 读者通过公开页面选择公司、岗位、批次、季节、结果、难度、面试阶段、阶段内序号和本轮结果，返回两篇匹配面经。
- 实际 Elasticsearch 搜索页提交 “Redis + 公司 + 技术面第2轮”，页面显示 ES 来源、2 条结果与高亮。
- 浏览器控制台无未捕获 JavaScript 错误；390px 宽度下面经库和全文搜索页无横向溢出。

断言与运行结果保存在 [checks.json](browser-evidence/checks.json)。测试脚本是 [scripts/verify-browser.mjs](../../scripts/verify-browser.mjs)；需要先准备隔离应用和三个测试账号，并用环境变量提供地址、密码、截图目录。浏览器驱动只安装在被忽略的 `.runtime`，不进入仓库。

## 实拍截图

- [管理员创建公司/岗位并进入审核页](browser-evidence/01-admin-company-position.png)
- [作者草稿列表](browser-evidence/02-author-draft-mine.png)
- [读者面经详情与订阅按钮](browser-evidence/03-reader-experience-detail.png)
- [读者实际收到在线订阅提醒](browser-evidence/04-reader-real-websocket-toast.png)
- [公开面经库组合筛选](browser-evidence/05-filtered-experience-library.png)
- [真实 Elasticsearch 全文搜索](browser-evidence/06-fulltext-search.png)
- [站内通知列表](browser-evidence/07-notice-list.png)
- [390px 移动宽度面经库](browser-evidence/08-mobile-experience-library.png)

截图里的标题、作者、公司均为随机后缀的合成验收数据。原有展示层会转换某些中文词/数字字形，脚本用纯字母后缀测试以保持稳定匹配；这不是本次引入的转换。

## 本轮发现并修复的问题

1. **管理员预览打不开**：`admin.html` 把 jQuery 对象传给 `UI.appendText`，点击“预览”时接口已返回，但浏览器报 `appendChild is not a function`，遮罩不显示。改为传原生 DOM 元素；真实点击流程现在通过。
2. **空首页未捕获 JS 错误**：推荐卡片脚本默认 `cover0` 存在，空站无封面时设置 `crossOrigin` 抛错。增加 `if (img)` 保护，本轮所有验证页面无未捕获 JS 错误。
3. **面经页面导航仍高亮首页**：原来的导航域判断不认识面经管理和面经库，文章详情也没有区分普通文章/面经。为面经路径和面经详情设置独立 `experience` 域，导航正确高亮“面经库”。
4. **深色导航栏品牌文字对比度低**：原 SVG 文字为深蓝，在深色栏上不清楚；改为浅色加粗文字，保留图标，截图已体现。

## 已知边界

- 本轮是 Chrome 自动化真实浏览器操作，未做 Firefox/Safari、微信内置浏览器和屏幕阅读器手工验收。
- 真实在线通知验证的是单实例、单读者页面；没有做多端重连、跨实例路由或长时间消息压力。
- 订阅入口位于已公开面经详情；全新公司/岗位的第一篇面经尚无公开详情可供用户发现和订阅，因而不会在首次发布时给“尚未能订阅”的用户发消息。演示通知需要用已有公开面经订阅后发布第二篇。这是当前产品入口限制，本轮未新增公司目录/关注页。
- 视觉调整为止于修复可读性、导航选中和异常；没有重做商业 UI 设计。评论/收藏/点赞交互仍由共享文章组件承接，本轮主路径未逐一点击这些旧按钮。
