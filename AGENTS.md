# 面经湾开发约定

本仓库的开发基线来自技术派。来源和基础提交见 README。

- 使用 Java 8 和多模块 Maven 工程。在根目录运行 mvn -Pdev -pl mianjing-bay-web -am -DskipTests compile。
- 沿用 Spring Boot、Thymeleaf 和 Liquibase。数据库变更通过 changeset，公开基线使用独立空库。
- 使用 mianjing-bay-* 模块、mianjingbay.forum 包前缀和 MianjingBayApplication。未明确要求时避免 mvn clean。
- 调试 HTTP 接口时使用本地 /doc.html 的前台接口分组。
- 本地凭据只从环境变量读取。按 .env.example 提供所需变量。
