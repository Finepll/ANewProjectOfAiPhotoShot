# AI 照相馆（AI PhotoShot）

面向课程设计与本机开发调试的 AI 照相馆原型：微信小程序端提供邮箱验证码登录、协议签署、2D 引导拍摄、真实照片质检、模板套用、人像抠图合成、真实背景虚化、贴纸 / 风格、证件照换底、导出与多份交付、会员与 mock 支付，以及经逐次授权后调用 Qwen-Image-Edit 的云端生成；管理后台提供真实数据看板与模板 / 贴纸 / 用户 / 额度 / 会员规格 / 订单 / 退款 / 审计管理；Spring Boot 后端提供账号、协议、额度、素材、支付、AI 计划、本机抠图 / 质检代理与云端生成任务；另有电脑本机 Python 视觉微服务。

> 本项目仅用于课程验收与本机调试，**不上线、不接真实资金通道**。支付与退款当前走 mock 结算，真实微信支付骨架已预留但未联调。

## 一、隐私与边界（先读）

- 本机能力不向云端上传照片，数据库不存用户照片、蒙版、工程或人脸特征向量。公共 OSS 桶只存放背景 / 贴纸素材；云端生成单独使用私有桶 `ai-photo-shot`：任务结束即删原图、结果保留 30 天后自动清理，均写删除审计，仅通过短期签名 URL 访问。
- 真实人像抠图与照片质检由**电脑本机 Python 服务**（FastAPI + rembg + `u2net_human_seg`；OpenCV Haar 人脸检测 + 拉普拉斯清晰度 + 亮度/过曝分析）完成：小程序选图 → 局域网 → Spring Boot `/api/ai/matte` 或 `/api/ai/quality` 代理 → 本机 `127.0.0.1:5001/matte` 或 `/quality`。图片只在本机内存与短暂临时文件中处理，不上云、不落库、不写 OSS。
- 该本机视觉服务**不是微信小程序端侧模型**，照片会经局域网离开手机，不能宣称“照片不出设备”；协议与页面文案已统一为“照片不上云、不落库；真实抠图与质检经局域网送到电脑本机服务处理”。
- 服务未启动、超时或上游异常时，小程序抠图自动回退椭圆羽化并显示“近似抠图”与重试入口；拍摄质检项显示“未检测”并可重新检测，不做模拟结果。
- 云端生成已接入 Qwen-Image-Edit（`qwen-image-3.0-pro`）；不做活体检测与身份比对。真实微信支付 / 退款、后台云任务重试 / 取消、真机端到端回归仍未闭环，详见 `项目未完成项清单.md`。

## 二、仓库结构

| 目录 | 内容 | 技术栈 |
| --- | --- | --- |
| `backend/demo` | 后端服务（账号、协议、额度、素材、支付、AI 代理、云端生成、后台管理） | Spring Boot 4 + JdbcTemplate + JWT + BCrypt |
| `frontend` | 运营管理后台（可视化看板 + 管理页） | Vue3 + Element Plus + ECharts + Pinia |
| `miniprogram` | 微信小程序（用户端全流程） | 微信小程序原生（WXML / WXSS / JS） |
| `matting-service` | 电脑本机视觉微服务（人像抠图 + 照片质检） | FastAPI + rembg + OpenCV |
| `../docs` | 功能报告、需求报告、数据库设计与 ER 图 | — |

相关文档：`项目进度报告.md`、`项目未完成项清单.md`、`backend/demo/IMPLEMENTED.md`、`backend/demo/TESTING.md`、`miniprogram/README.md`、`frontend/README.md`。

## 三、当前基线

| 项 | 当前值 |
| --- | --- |
| 功能点 | 39 个（《功能报告》V3.4，10 个模块） |
| 后端接口 | 71 个 |
| MySQL 表 | 29 张 |
| 后端自动化测试 | 91 / 91 通过（15 个测试类） |
| 管理后台 | 11 个页面（登录 + 10 个业务页） |
| 小程序 | 12 个页面 + 自定义底部导航 |
| 本地视觉服务 | 3 个接口（`GET /health`、`POST /matte`、`POST /quality`） |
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
- 旧库升级可重复执行：`src/main/resources/db/migration/20261216_oss_material_catalog.sql`、`src/main/resources/db/migration/20261223_cloud_generation.sql`（后者已应用到本机 MySQL）；
- H2 profile 仅覆盖账号登录等部分表，完整后台与素材链路请使用 MySQL。

### 2. 启动本机视觉服务（演示真实抠图与质检时需要）

```powershell
cd matting-service
.\.venv\Scripts\uvicorn.exe main:app --host 127.0.0.1 --port 5001
```

抠图模型放在 `matting-service/models/u2net_human_seg/u2net_human_seg.onnx`，约 168 MB，不随 Git 分发；质检依赖 OpenCV（见 `matting-service/requirements.txt`）；详见 `matting-service/README.md`。未启动该服务时，抠图自动回退椭圆羽化，质检项标记为“未检测”并提示重试。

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
$env:CLOUD_PRIVATE_BUCKET = 'ai-photo-shot'    # 可省略，默认即 ai-photo-shot
$env:QWEN_IMAGE_API_KEY = '<通义 API Key>'     # 可省略，留空时复用 LLM_API_KEY
$env:CLOUD_MAX_CONCURRENT = '4'              # 可省略，默认并发 4、队列 20
```

配置说明：

- `app.mail.dev-mode=true` 时验证码固定为 `888888` 并随响应回传，仅用于本地调试；
- `app.wxpay.mock=true`、`WXPAY_ENABLED=false` 时支付与退款不联网、不产生真实扣款；
- `LLM_BASE_URL` / `LLM_MODEL` / `LLM_API_KEY` 配置 OpenAI 兼容文本模型，`LLM_TIMEOUT_MS` 默认 6000；模型不可用、超时或输出非法时 `POST /api/ai/plan` 降级到规则解析。含云端步骤的计划可在小程序编辑器勾选本次授权后提交真实生成；
- 云端生成复用 `OSS_ENDPOINT` / `OSS_ACCESS_KEY_ID` / `OSS_ACCESS_KEY_SECRET`（可用 `CLOUD_OSS_*` 覆盖），默认私有桶 `ai-photo-shot`、模型 `qwen-image-3.0-pro`；Qwen 地址优先读 `QWEN_IMAGE_API_URL`，留空则从通义兼容 `LLM_BASE_URL` 推导；并发默认 4、队列 20，429/5xx/网络错误最多重试 2 次，原图任务结束即删，结果 30 天后由定时任务清理；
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
- `POST /api/ai/matte`、`POST /api/ai/quality` 与 `GET /api/ai/matte/health` 本机视觉代理（C 端令牌、限并发、限超时与大小，Base64 PNG 或质检 JSON 返回，不落库、不写 OSS）；
- 云端生成任务：逐次授权与隐私开关校验、私有 OSS 原图 / 结果转存、Qwen-Image-Edit 调用、并发 4 + 队列 20、指数退避重试、取消与失败额度回滚、原图即删、结果 30 天清理与 `app_deletion_audit` 留痕。

**管理后台**

- 登录、看板、模板与素材、用户与额度、会员规格、订单、退款、云任务、权益流水、管理员、审计共 11 个页面；
- 模板 / 贴纸 CRUD 与 OSS 上传、用户封禁 / 额度调整、会员规格、订单补发、退款审批均可真实写库并写审计；
- 云任务重试 / 取消、CSV 导出、批量操作仍为演示交互。

**微信小程序**

- 首页影棚、模板市场、2D 引导拍摄、编辑器、证件照、结果、记录、我的、会员、订单、登录、协议共 12 个页面；
- 登录、协议、隐私、额度、会员规格、下单、mock 支付、订单查询关闭、mock 退款、公开素材 manifest 已接真实后端；
- 影棚与证件照已接真实透明 PNG 抠图；服务异常时回退椭圆羽化并提示重试；
- 拍摄后质检已接后端 `/api/ai/quality`：分辨率在小程序读取，人数、多人脸、拉普拉斯清晰度与亮度/曝光由电脑本机 Python 服务检测；服务不可用时不做模拟，提示重试；
- 编辑器背景虚化利用透明人像分层：背景做真实高斯模糊，人像保持清晰（非深度估计景深）；
- 编辑器“一句话编排”已接 `POST /api/ai/plan`：明确展示 `LLM / RULE` 来源与 `planNo`，可把背景虚化、风格包、图像贴纸和证件照规格 / 底色映射为编辑器动作或页面跳转；含云端步骤时可在下方勾选本次授权并调用 Qwen-Image-Edit，原图任务结束即删、结果私有保留 30 天；
- 记录页新增“云端生成”分段，可查看本人任务状态、30 天内的签名结果图并保存到相册；
- 不做活体检测与身份比对；真实微信支付 / 退款尚未联调。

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
| POST | `/api/ai/quality` | 用户令牌 | 本机照片质检代理，返回人数、多人脸、清晰度、亮度/曝光与 `passed` |
| GET | `/api/ai/matte/health` | 用户令牌 | 本机视觉服务可用性（含质检就绪字段） |
| POST | `/api/cloud/tasks` | 用户令牌 | 提交云端生成任务（需隐私总开关 + 本次 `authorized=true`） |
| GET | `/api/cloud/tasks/{taskNo}` | 用户令牌 | 查询本人任务，成功后返回短期签名 `resultUrl` 与 `resultExpiresAt` |
| GET | `/api/cloud/tasks?limit=20` | 用户令牌 | 本人云端生成记录 |
| POST | `/api/cloud/tasks/{taskNo}/cancel` | 用户令牌 | 取消本人排队中 / 处理中任务并回滚额度 |
| GET | `/api/pay/plans` / `member` | 用户令牌 | 会员规格与当前会员状态 |
| POST | `/api/pay/wechat/mock-success` | 用户令牌 | mock 支付结算 |

完整 71 个接口清单见 `backend/demo/IMPLEMENTED.md`。统一响应体 `{code, message, data, timestamp}`，`code=0` 为成功；业务错误使用 HTTP 200 + 非 0 `code`。

## 八、合规与质量

1. 数据库不存用户照片、蒙版、工程与成品，不存人脸特征向量；日志与审计禁止出现验证码与密码；云端生成原图与结果只存私有 OSS，不保存签名 URL 参数；
2. 云端生成必须同时满足隐私总开关开启与本次 `authorized=true`；提交前落逐次授权快照，任务结束删除原图并写 `INPUT` 审计，结果 30 天后清理并写 `RESULT` 审计；
3. 额度、权益、退款必须带业务号做幂等，禁止裸改余额；
4. 后端自动化测试 91 项通过（15 个测试类）；`CloudApiTest` 10 项用本地假 Qwen 服务与内存私有存储覆盖逐次授权、结果私有转存、原图即删、删除审计、429 重试、失败 / 取消回滚额度、30 天清理与越权拦截，`MatteApiTest` 覆盖抠图 / 质检成功与异常，`PlanApiTest` / `PlanLlmApiTest` 覆盖规则映射、限流与 LLM 降级；
   云端生成另已完成一次真实单张联调：`qwen-image-3.0-pro` 生成成功，结果转存私有桶 `ai-photo-shot`，1 小时签名 URL 下载 HTTP 200（1760×2352 PNG，约 3.8 MB），原图任务结束即删并写 `INPUT` 审计，`result_expires_at` 为 30 天后，额度仅扣减 1 次；文档不记录密钥与签名 URL；
5. 开发配置中的占位密钥、数据库密码、邮件授权码与 OSS 凭证仅限本机调试，不得直接部署。
