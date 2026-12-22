# AI 照相馆（AI PhotoShot）

面向课程设计与本机开发调试的 AI 照相馆原型：微信小程序端提供邮箱验证码登录、协议签署、2D 引导拍摄、模板套用、人像抠图合成、贴纸 / 风格 / 虚化、证件照换底、导出与多份交付、会员与 mock 支付；管理后台提供真实数据看板与模板 / 贴纸 / 用户 / 额度 / 会员规格 / 订单 / 退款 / 审计管理；Spring Boot 后端提供账号、协议、额度、素材、支付、AI 计划与抠图代理；另有电脑本机 Python 人像抠图微服务。

> 本项目仅用于课程验收与本机调试，**不上线、不接真实资金通道**。支付与退款当前走 mock 结算，真实微信支付骨架已预留但未联调。

## 一、隐私与边界（先读）

- 服务端**不存用户照片、蒙版、工程与成品**，也不存人脸特征向量；用户原图与成品不进入数据库、不上传 OSS。公共 OSS 桶只存放背景 / 贴纸素材，每次上传都在 `app_oss_object` 留 URL、对象键、ETag、哈希与上传人记录。
- 真实人像抠图由**电脑本机 Python 服务**（FastAPI + rembg + `u2net_human_seg`）完成：小程序选图 → 局域网 → Spring Boot `/api/ai/matte` 代理 → 本机 `127.0.0.1:5001/matte` → 透明 PNG。图片只在本机内存与短暂临时文件中处理，不上云、不落库、不写 OSS。
- 该抠图服务**不是微信小程序端侧模型**，照片会经局域网离开手机，不能宣称“照片不出设备”；协议与页面文案已统一为“照片不上云、不落库；真实抠图经局域网送到电脑本机服务处理”。
- 服务未启动、超时或上游异常时，小程序自动回退椭圆羽化，并显示“近似抠图”、降级原因与重试入口。
- 云增强与删除审计、真实人脸检测 / 质检、真实 LLM Key 联调、生成式图像编辑 / 换装、真实微信支付退款仍未闭环，详见 `项目未完成项清单.md`。

## 二、仓库结构

| 目录 | 内容 | 技术栈 |
| --- | --- | --- |
| `backend/demo` | 后端服务（账号、协议、额度、素材、支付、AI 代理、后台管理） | Spring Boot 4 + JdbcTemplate + JWT + BCrypt |
| `frontend` | 运营管理后台（可视化看板 + 管理页） | Vue3 + Element Plus + ECharts + Pinia |
| `miniprogram` | 微信小程序（用户端全流程） | 微信小程序原生（WXML / WXSS / JS） |
| `matting-service` | 电脑本机人像抠图微服务 | FastAPI + rembg + `u2net_human_seg` |
| `../docs` | 功能报告、需求报告、数据库设计与 ER 图 | — |

相关文档：`项目进度报告.md`、`项目未完成项清单.md`、`backend/demo/IMPLEMENTED.md`、`backend/demo/TESTING.md`、`miniprogram/README.md`、`frontend/README.md`。

## 三、当前基线

| 项 | 当前值 |
| --- | --- |
| 功能点 | 39 个（《功能报告》V3.4，10 个模块） |
| 后端接口 | 66 个 |
| MySQL 表 | 29 张 |
| 后端自动化测试 | 68 / 68 通过（14 个测试类） |
| 管理后台 | 11 个页面（登录 + 10 个业务页） |
| 小程序 | 12 个页面 + 自定义底部导航 |
| 本地抠图服务 | 2 个接口（`GET /health`、`POST /matte`） |
| OSS 公共素材 | 13 个（6 张背景 + 7 张透明 PNG 贴纸） |
| 支付 / 退款 | mock 通道已闭环；真实微信支付与退款回调未接 |

## 四、快速启动

### 1. MySQL（首次或清库重建）

```powershell
cd backend/demo
mysql -uroot -p -e "CREATE DATABASE IF NOT EXISTS photoshot DEFAULT CHARSET utf8mb4"
cmd /c "mysql -uroot -p photoshot < src\main\resources\db\schema.sql"
cmd /c "mysql -uroot -p photoshot < src\main\resources\db\data.sql"
```

- `schema.sql` 含 `DROP TABLE`，重跑等于清库重建，仅用于本地开发库；
- 旧库升级可重复执行：`src/main/resources/db/migration/20261216_oss_material_catalog.sql`；
- H2 profile 仅覆盖账号登录等部分表，完整后台与素材链路请使用 MySQL。

### 2. 启动本机抠图服务（演示真实抠图时需要）

```powershell
cd matting-service
.\.venv\Scripts\uvicorn.exe main:app --host 127.0.0.1 --port 5001
```

模型放在 `matting-service/models/u2net_human_seg/u2net_human_seg.onnx`，约 168 MB，不随 Git 分发；详见 `matting-service/README.md`。未启动该服务时，小程序自动回退椭圆羽化。

### 3. 启动后端（默认端口 3000）

```powershell
cd backend/demo
.\mvnw.cmd spring-boot:run
```

常用环境变量（按需注入，勿写进仓库）：

```powershell
$env:MAIL_PROVIDER = 'smtp'                 # 默认 log，不真实发信
$env:MAIL_PASSWORD = '<QQ 邮箱 SMTP 授权码>'
$env:OSS_ACCESS_KEY_ID = '<AccessKey ID>'   # 后台上传封面 / 贴纸时需要
$env:OSS_ACCESS_KEY_SECRET = '<AccessKey Secret>'
$env:MATTING_BASE_URL = 'http://127.0.0.1:5001'
```

配置说明：

- `app.mail.dev-mode=true` 时验证码固定为 `888888` 并随响应回传，仅用于本地调试；
- `app.wxpay.mock=true`、`WXPAY_ENABLED=false` 时支付与退款不联网、不产生真实扣款；
- `LLM_BASE_URL` / `LLM_MODEL` / `LLM_API_KEY` 配置 OpenAI 兼容文本模型，`LLM_TIMEOUT_MS` 默认 6000；模型不可用、超时或输出非法时 `POST /api/ai/plan` 降级到规则解析；小程序编辑器已接入，支持把背景虚化、风格包、图像贴纸与证件照规格映射为本机动作，云端生成步骤只展示、不执行；
- 未注入 OSS 凭证时上传接口返回配置错误，不会伪造成功。

### 4. 启动管理后台（默认端口 5173）

```powershell
cd frontend
npm install
npm run dev
```

### 5. 打开微信小程序

用微信开发者工具导入 `miniprogram` 目录，勾选「详情 → 本地设置 → 不校验合法域名」。真机预览需在控制台设置后端地址：

```js
wx.setStorageSync('ap_api_base', 'http://<电脑局域网IP>:3000/api')
```

## 五、账号体系

### C 端用户：邮箱验证码登录，未注册自动注册

- 小程序登录页调用 `POST /api/user/auth/email/code` 取验证码 → `POST /api/user/auth/email/login` 登录；
- 首次登录即创建账号，并一次性落签三类协议（肖像权授权承诺 / 隐私政策 / 用户服务协议），服务端只存编号、版本与签署指纹；
- 首次登录赠送 5 次额度，走 `app_quota_flow` 的 `biz_no` 幂等入账；
- 邮箱只存哈希与掩码（如 `3***@qq.com`）；开发模式验证码固定 `888888` 并随响应回传；
- 原手机号验证码接口保留用于兼容与自动化测试，手机号只存 `HMAC-SHA256` 与掩码，不存明文。

### 后台管理员：分配制，没有注册入口

- 账号来源：① 启动引导配置 `app.admin.bootstrap-accounts`（已存在则不覆盖）；② 超管在「管理员与权限」页分配（`POST /api/admin/admins`）；
- 密码 BCrypt 存储；连续失败 5 次锁定 30 分钟；被分配账号首次登录必须先改密（错误码 `30007`）；
- 每次登录尝试写 `sys_admin_login_log`，分配 / 停用 / 重置密码 / 改密均写 `sys_operation_log`。

| 演示账号 | 密码 | 角色 | 说明 |
| --- | --- | --- | --- |
| `admin` | `admin123` | 超级管理员 | 全权限，含管理员分配与审计 |
| `ops` | `ops123` | 运营专员 | 首次登录强制改密 |

## 六、已实现能力速览

**后端**

- 邮箱验证码登录、JWT 双端隔离、三类协议签署 / 撤回 / 版本存证、隐私开关、额度账户与流水；
- 管理员分配、强制改密、登录 / 操作审计；
- 模板与单张贴纸 CRUD / 上下架、OSS 公共素材上传与 `app_oss_object` 留痕、公开素材 `GET /api/materials/manifest`；
- 会员规格 CRUD、订单创建 / 查询 / 关闭 / 人工补发、mock 支付结算、mock 退款与权益回滚；
- 管理端看板与真实读接口、用户封禁 / 解封与额度调整；
- `POST /api/ai/plan` 文本解析（统一 `ApiResult`、单用户 10 次/分钟限流，无模型 Key 时规则降级；规则模式支持背景虚化、风格包、贴纸、证件照）；
- `POST /api/ai/matte` 与 `GET /api/ai/matte/health` 本机抠图代理（C 端令牌、限并发、限超时与大小，Base64 返回，不落库、不写 OSS）。

**管理后台**

- 登录、看板、模板与素材、用户与额度、会员规格、订单、退款、云任务、权益流水、管理员、审计共 11 个页面；
- 模板 / 贴纸 CRUD 与 OSS 上传、用户封禁 / 额度调整、会员规格、订单补发、退款审批均可真实写库并写审计；
- 云任务重试 / 取消、CSV 导出、批量操作仍为演示交互。

**微信小程序**

- 首页影棚、模板市场、2D 引导拍摄、编辑器、证件照、结果、记录、我的、会员、订单、登录、协议共 12 个页面；
- 登录、协议、隐私、额度、会员规格、下单、mock 支付、订单查询关闭、mock 退款、公开素材 manifest 已接真实后端；
- 影棚与证件照已接真实透明 PNG 抠图；服务异常时回退椭圆羽化并提示重试；
- 编辑器“一句话编排”已接 `POST /api/ai/plan`：明确展示 `LLM / RULE` 来源与 `planNo`，可把背景虚化、风格包、图像贴纸和证件照规格 / 底色映射为编辑器动作或页面跳转；云端生成步骤只展示、不执行，照片不会上传；
- 人脸检测 / 质检仍为模拟；真实 LLM Key 联调与云增强未完成。

## 七、关键接口速览

| 方法 | 路径 | 鉴权 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/health` | 无 | 健康检查 |
| POST | `/api/user/auth/email/code` / `email/login` | 无 | 邮箱验证码下发 / 登录自动注册 |
| GET | `/api/user/auth/me` | 用户令牌 | 资料 + 额度 + 隐私 + 协议状态 |
| POST | `/api/user/auth/agreement` / `agreement/revoke` | 用户令牌 | 签署 / 撤回协议 |
| PUT | `/api/user/auth/privacy` | 用户令牌 | 隐私开关 |
| POST | `/api/admin/auth/login` | 无 | 管理员登录 |
| POST | `/api/admin/files/upload` | 管理令牌 | 上传公共素材到 OSS 并留痕 |
| GET | `/api/materials/manifest` | 无 | 已上架模板 / 贴纸清单与实时 URL |
| POST | `/api/ai/plan` | 用户令牌 | 自然语言 → 步骤计划（统一响应、10 次/分钟限流、无 Key 规则降级，已接入小程序编辑器） |
| POST | `/api/ai/matte` | 用户令牌 | 本机抠图代理，返回 Base64 透明 PNG |
| GET | `/api/ai/matte/health` | 用户令牌 | 本机抠图服务可用性 |
| GET | `/api/pay/plans` / `member` | 用户令牌 | 会员规格与当前会员状态 |
| POST | `/api/pay/wechat/mock-success` | 用户令牌 | mock 支付结算 |

完整 66 个接口清单见 `backend/demo/IMPLEMENTED.md`。统一响应体 `{code, message, data, timestamp}`，`code=0` 为成功；业务错误使用 HTTP 200 + 非 0 `code`。

## 八、合规与质量

1. 服务端不存用户照片、蒙版、工程与成品，不存人脸特征向量；日志与审计禁止出现验证码与密码；
2. 云增强必须先写入逐次授权快照才能上行，回传后立即删除并写审计——此链路尚未实现，仅有表结构与入口文案；
3. 额度、权益、退款必须带业务号做幂等，禁止裸改余额；
4. 后端自动化测试 68 项通过（14 个测试类），`MatteApiTest` 覆盖抠图成功、鉴权与参数校验、超大文件、上游失败 / 超时 / 断连、健康检查及不落库断言，`PlanApiTest` / `PlanLlmApiTest` 覆盖规则动作映射、证件照规格、云端确认、限流、LLM 来源与非法输出降级；
5. 开发配置中的占位密钥、数据库密码、邮件授权码与 OSS 凭证仅限本机调试，不得直接部署。
