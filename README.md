# AI 照相馆（AI PhotoShot）

端侧为主、云端可选的 AI 照相馆：证件照、虚拟影楼、轻量编辑与多份交付在**手机本机**完成，照片不出本机；
只有「云增强」（超分 / 模型级风格化 / 生成式背景）在**逐次显式授权**后上行一张图，结果回传即物理删除并留删除审计。

> 公共素材（背景图、贴纸）可存入阿里云 OSS；每次上传都会在 `app_oss_object` 留下 URL、对象键、ETag、哈希与上传人记录。
> 用户照片仍遵循端侧红线，不进入 OSS，也不在数据库存二进制。

## 一、仓库结构

| 目录 | 内容 | 技术栈 |
| --- | --- | --- |
| `backend/demo` | 后端服务（账号、协议存证、额度、云任务元数据、后台管理） | Spring Boot 4 + JdbcTemplate + JWT + BCrypt |
| `frontend` | 运营管理后台（可视化看板 + 管理页） | Vue3 + Element Plus + ECharts + Pinia |
| `miniprogram` | 微信小程序（用户端全流程） | 微信小程序原生（WXML/WXSS/JS） |
| `../docs` | 功能报告、需求报告、数据库设计与 ER 图 | — |

数据库脚本与 ER 图说明见 `../docs/db/README.md`。

后端接口与回归测试指南见 `backend/demo/TESTING.md`。

后端已实现能力清单见 `backend/demo/IMPLEMENTED.md`。

## 二、快速启动

### 1. 后端（两种方式二选一）

```bash
cd backend/demo

# A. 免装 MySQL：内存 H2，自动建表 + 灌初始化数据（推荐先跑这个）
mvn spring-boot:run -Dspring-boot.run.profiles=h2

# B. MySQL 8：先手动导入脚本（脚本含 DROP TABLE，不会随启动执行）
#   mysql -uroot -p -e "CREATE DATABASE photoshot DEFAULT CHARSET utf8mb4"
#   mysql -uroot -p photoshot < src/main/resources/db/schema.sql
#   mysql -uroot -p photoshot < src/main/resources/db/data.sql
mvn spring-boot:run

# C. 已导入旧版 schema 的库：补建 OSS 留痕表（可重复执行）
#   mysql -uroot -p photoshot < src/main/resources/db/migration-oss-object.sql

# D. 启用 OSS 上传（凭证只进环境变量，不写入仓库）
#   $env:OSS_ACCESS_KEY_ID='<AccessKey ID>'
#   $env:OSS_ACCESS_KEY_SECRET='<AccessKey Secret>'
#   mvn spring-boot:run
```

默认端口 **3000**；若被占用（如与其它本地服务冲突），可临时换端口（示例 8090）：

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=h2 -Dspring-boot.run.arguments=--server.port=8090
```

换端口后记得同步改 `frontend/vite.config.js` 的代理与 `miniprogram/utils/request.js` 的 `BASE_URL`。

### 2. 管理后台

```bash
cd frontend
npm install
npm run dev     # 打开 http://localhost:5173
```

### 3. 微信小程序

用微信开发者工具打开 `miniprogram` 目录，勾选「详情 → 本地设置 → 不校验合法域名」（后端是 http 本地地址）。

## 三、账号体系（本版重点）

### C 端用户：手机号验证码登录，未注册自动注册

- 入口：小程序 `pages/login`，调 `POST /api/user/auth/code` 取验证码 → `POST /api/user/auth/login` 登录；
- 首次登录即创建账号，并**一次性落签三类协议**（肖像权授权承诺 / 隐私政策 / 用户服务协议），服务端只存编号、版本与签署指纹；
- 首次登录赠送 5 次云增强额度，走 `app_quota_flow` 的 `biz_no` 幂等入账（重复调用不会重复发）；
- 手机号**不存明文**：只存 `HMAC-SHA256(号码 + 密钥)` 与掩码（`139****2888`）；验证码同样只存哈希；
- 「我的」页面可查看额度、隐私开关、协议状态，并支持撤回授权（撤回肖像权后拍摄/导出入口关闭）。

### 后台管理员：分配制，没有注册入口

- 账号来源只有两条：① 部署引导配置 `app.admin.bootstrap-accounts`（启动时用 BCrypt 创建，已存在则不覆盖）；② 超管在「管理员与权限」页分配（`POST /api/admin/admins`）；
- 密码 BCrypt 存储；连续失败 5 次锁定 30 分钟；被分配的账号**首次登录必须先改密**（服务端硬拦截，错误码 `30007`）；
- 每次登录尝试都写 `sys_admin_login_log`（含失败原因），分配账号 / 停用 / 重置密码 / 改密都写 `sys_operation_log`。

| 演示账号 | 密码 | 角色 | 说明 |
| --- | --- | --- | --- |
| `admin` | `admin123` | 超级管理员 | 全权限，含管理员分配与审计 |
| `ops` | `ops123` | 运营专员 | 首次登录强制改密 |

短信验证码在开发模式（`app.sms.dev-mode=true`）固定为 `888888`，且会随接口响应回传以便联调；**正式环境必须关闭并接真实短信通道**。

## 四、接口速览

| 方法 | 路径 | 鉴权 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/health` | 无 | 健康检查（白名单） |
| POST | `/api/user/auth/code` | 无 | 下发登录验证码 |
| POST | `/api/user/auth/login` | 无 | 登录 / 自动注册 + 协议存证 |
| GET | `/api/user/auth/me` | 用户令牌 | 资料 + 额度 + 隐私 + 协议 |
| POST | `/api/user/auth/agreement` / `/agreement/revoke` | 用户令牌 | 签署 / 撤回协议 |
| PUT | `/api/user/auth/privacy` | 用户令牌 | 隐私开关 |
| GET | `/api/user/auth/quota/flows` | 用户令牌 | 额度流水 |
| POST | `/api/admin/auth/login` | 无 | 管理员登录 |
| GET | `/api/admin/auth/me` | 管理令牌 | 当前管理员与权限点 |
| POST | `/api/admin/auth/change-password` | 管理令牌 | 改密 |
| GET/POST/PUT | `/api/admin/admins` | 超管 | 列表 / 分配 / 启停 / 重置密码 |
| GET | `/api/admin/audit/login-logs`、`/operation-logs` | 超管 / 审计员 | 登录日志与操作审计 |
| POST | `/api/admin/files/upload` | 管理令牌 | 上传公共素材到 OSS，并写入 `app_oss_object` URL 留痕 |
| GET | `/api/admin/files/traces` | 管理令牌 | 查询 OSS 上传留痕（可按 `category` 筛选） |

统一响应体 `{code, message, data, timestamp}`，`code=0` 为成功；`401` 只用于登录态失效，业务错误一律 `200 + 非 0 code`。

## 五、合规红线（改代码前请先读）

1. 服务端**不存用户照片**、蒙版、工程与成品，也不存人脸特征向量；仅允许无用户数据的背景/贴纸素材进入 OSS，并在 `app_oss_object` 留 URL 痕迹；
2. 日志与审计**禁止**出现手机号明文、验证码与密码；
3. 云增强必须先写入逐次授权快照（`app_cloud_task.auth_scope` / `authorized_at`）才能上行，回传后立即物理删除并写 `app_deletion_audit`；
4. 额度、权益、退款都必须带业务号做幂等与对账，禁止裸改余额。
