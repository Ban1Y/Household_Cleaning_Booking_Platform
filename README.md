# 净家 · 家政保洁预约平台

雇主在微信小程序选择房屋与服务项目、预约阿姨，阿姨接单并提交报价，雇主确认后开始服务，完工后验收评价；运营人员通过 Vue 管理端维护保洁项目目录、阿姨排班与证书审核、账号和订单视图。

## 技术栈

- 后端：Java 21、Spring Boot 4、Spring Security、JWT、MyBatis、MySQL 8.4、Flyway。
- 管理端：Vue 3 + Vite。
- 小程序：原生微信小程序（按登录角色进入雇主/阿姨工作区）。
- AI：Spring AI 调用聊天与向量模型（可选，默认关闭）。

## 本地运行

> 详细步骤将在收尾阶段完善，以下为最小启动流程（Windows PowerShell，仓库根目录执行）。

```powershell
# 1) 构建后端
mvn -f backend/pom.xml -DskipTests clean package

# 2) 生成 .env（随机密钥与演示密码，打印演示账号）
.\backend\deploy\New-DemoEnv.ps1

# 3) 启动数据库 + 应用（AI 关闭模式）
docker compose up -d --build --wait

# 4) 验证服务存活（未登录应返回 401 UNAUTHENTICATED 信封）
curl.exe -i http://127.0.0.1:18080/api/v1/me
```

演示账号：`admin1`（运营后台）、`employer1` / `employer2`（雇主）、`cleaner1` / `cleaner2`（阿姨），密码见 `.env` 的 `JINGJIA_DEMO_PASSWORD`。
