# 飞飞酒店预订网站

使用 Spring Boot 2、Vue 2 与 H2/MySQL 的轻量酒店预订演示项目。包含酒店、房型、收藏、预订、入住退房和酒店评价。

```powershell
mvn spring-boot:run
```

需要 JDK 17 和 Maven，启动后访问 http://127.0.0.1:8098。默认使用本地 H2 文件数据库；切换 MySQL 可设置 `DB_URL`、`DB_USER`、`DB_PASSWORD`。操作步骤见 [设计文档](设计文档.md)。
