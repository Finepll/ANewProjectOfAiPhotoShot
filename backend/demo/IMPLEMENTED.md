# 后端实现清单

> 模块：`backend/demo`（Spring Boot 4 · JDK 21 · JdbcTemplate · JWT · BCrypt）
> 统计口径：当前工作区代码，HTTP 接口 **71** 个，MySQL 表 **29** 张，自动化测试 **91** 个（15 个测试类）。

## 一、一句话定位

后端不仅提供账号与权限底座，还包含素材上传留痕与公开下发、会员 / 订单 / mock 支付与 mock 退款、管理后台真实读写、AI 计划（规则降级）、电脑本机人像抠图与照片质检代理，以及基于私有 OSS + Qwen-Image-Edit 的云端生成任务与删除审计。真实微信资金通道仍未实现。

---

## 二、已实现能力

| 模块 | 已实现内容 | 代码位置 |
| --- | --- | --- |
| C 端登录 | 邮箱验证码登录 / 未注册自动注册；保留手机号验证码登录；JWT 7 天 | `user/service/UserAuthService`、`EmailCodeService` |
| 验证码 | 邮箱 / 短信验证码哈希存储、有效期、60 秒重发、单日上限、一次性消费；开发模式固定 `888888` | `user/service/SmsCodeService`、`EmailCodeService` |
| 隐私标识 | 邮箱 / 手机号只存哈希与掩码，明文不落库 | `user/service/PhoneCodec` 等 |
| 协议存证 | 三类协议签署 / 撤回 / 重签、版本管理、存证指纹 | `user/service/ConsentService` |
| 隐私开关 | 本地模式、云授权、是否保留人脸特征、自动清理天数 | `UserAuthService#updatePrivacy` |
| 额度体系 | 账户 + 流水双表，`biz_no` 幂等，退款回退流水 | `user/service/QuotaService` |
| 管理员 | 分配制（无注册接口）、BCrypt、错 5 次锁 30 分钟、首登 / 重置后强制改密 | `admin/service/AdminAuthService` |
| 审计 | 登录日志、操作日志、管理员分配 / 启停 / 重置 / 改密审计 | `AdminAuditController` |
| 模板 / 贴纸 | 列表、新增、编辑、上下架、删除；封面 `preview_key` 必须来自 OSS 留痕 | `admin/template/`、`admin/sticker/` |
| 公开素材 | `GET /api/materials/manifest` 返回已上架模板与贴纸、排序和实时留痕 URL | `material/controller/PublicMaterialController` |
| OSS 留痕 | 公共素材上传 OSS 并写 `app_oss_object`（URL、对象键、ETag、哈希、上传人） | `oss/AdminOssFileController` |
| 会员支付 | 会员规格 CRUD、下单、openid、JSAPI 下单骨架、mock 支付结算、查单 / 列表 / 关闭、人工补发 | `payment/`、`admin/member/` |
| 退款 | mock 退款（同事务写 `app_refund`、回收未消费额度、回滚会员有效期，幂等）；退款审批 | `payment/`、`admin/member/` |
| 管理端读取 | 看板、模板、用户与额度流水、会员规格、订单、退款、云任务、权益流水、通知汇总 | `admin/read/AdminReadController` |
| 用户管理 | 用户列表、封禁 / 解封、人工额度调整（写审计） | `admin/user/` |
| AI 计划 | `POST /api/ai/plan` 解析自然语言为步骤：统一 `ApiResult`、单用户 10 次/分钟限流、模型不可用或输出非法时降级规则；规则支持虚化 / 风格包 / 贴纸 / 证件照，小程序已接入映射 | `plan/` |
| 本机视觉 | `POST /api/ai/matte`、`POST /api/ai/quality`、`GET /api/ai/matte/health`：调用 `127.0.0.1:5001` 做透明抠图与照片质检，限大小 / 并发 / 超时，校验返回签名与指标，不落库、不写 OSS | `matte/` |
| 云端生成 | 逐次授权与隐私开关校验；私有 OSS 存原图与结果；Qwen-Image-Edit 调用；并发 4 / 队列 20；429/5xx 重试 2 次；取消 / 失败回滚额度；原图任务结束即删；结果私有保留 30 天并定时清理审计 | `cloud/` |
| 鉴权与响应 | 用户令牌与管理令牌跨端隔离；`ApiResult{code,message,data,timestamp}`；参数校验与全局异常兜底 | `security/AuthInterceptor`、`common/` |
| 运行模式 | MySQL（手动建表）/ H2（测试与部分账号链路） | `application.yml`、`application-h2.yml` |

---

## 三、接口清单（71 个）

### 3.1 公共（3）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/health` | 服务与数据库连通性 |
| POST | `/api/log/save` | 前端日志上报 |
| GET | `/api/materials/manifest` | 已上架模板 / 贴纸公开清单 |

### 3.2 C 端账号（11）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/user/auth/code` | 手机号验证码（兼容 / 测试） |
| POST | `/api/user/auth/email/code` | 邮箱验证码 |
| POST | `/api/user/auth/login` | 手机号登录 / 自动注册 |
| POST | `/api/user/auth/email/login` | 邮箱登录 / 自动注册 |
| GET | `/api/user/auth/me` | 资料 + 额度 + 隐私 + 协议状态 |
| GET | `/api/user/auth/agreement/list` | 协议列表与存证指纹 |
| POST | `/api/user/auth/agreement` | 补充签署单个协议 |
| POST | `/api/user/auth/agreement/revoke` | 撤回协议 |
| PUT | `/api/user/auth/privacy` | 更新隐私开关 |
| GET | `/api/user/auth/quota/flows` | 额度流水 |
| POST | `/api/user/auth/logout` | 退出登录 |

### 3.3 支付与会员（10）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/pay/plans` | 已上架会员规格 |
| GET | `/api/pay/member` | 当前会员状态 |
| POST | `/api/pay/wechat/openid` | 绑定微信 openid |
| POST | `/api/pay/wechat/jsapi` | JSAPI 下单（mock / 真实微信骨架） |
| POST | `/api/pay/wechat/mock-success` | mock 支付成功结算 |
| GET | `/api/pay/orders/{orderNo}` | 查询单笔订单 |
| GET | `/api/pay/orders` | 订单列表 |
| POST | `/api/pay/orders/{orderNo}/close` | 关闭订单 |
| POST | `/api/pay/orders/{orderNo}/mock-refund` | mock 退款 |
| POST | `/api/pay/wechat/notify` | 微信支付回调入口（未联调真实验签） |

### 3.4 AI（4）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/ai/plan` | 文本 → 步骤计划：统一响应、10 次/分钟限流、规则降级，已接入小程序编辑器 |
| POST | `/api/ai/matte` | C 端令牌；multipart `file`，代理本机抠图并返回 Base64 PNG |
| POST | `/api/ai/quality` | C 端令牌；multipart `file`，代理本机照片质检（人脸数、多人脸、清晰度、亮度/曝光），不落库 |
| GET | `/api/ai/matte/health` | C 端令牌；本机视觉服务可用性（含抠图 `available` 与质检 `qualityReady`、`qualityEngine`） |

### 3.5 云端生成（4）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/cloud/tasks` | 用户令牌；multipart `file` + `capability` / `prompt` / `paramsJson` / `authScope` / `authorized`；需隐私总开关与本次确认 |
| GET | `/api/cloud/tasks/{taskNo}` | 查询本人任务；成功后返回短期签名 `resultUrl` 与 `resultExpiresAt` |
| GET | `/api/cloud/tasks?limit=20` | 本人云端生成记录 |
| POST | `/api/cloud/tasks/{taskNo}/cancel` | 取消本人任务并回滚额度 |

### 3.6 管理端（39）

| 分组 | 方法 | 路径 |
| --- | --- | --- |
| 登录（4） | POST / GET / POST / POST | `/api/admin/auth/login`、`/me`、`/change-password`、`/logout` |
| 管理员（5） | GET / GET / POST / PUT / POST | `/api/admin/admins`、`/roles`、`/admins`、`/admins/{id}/status`、`/admins/{id}/reset-password` |
| 审计（2） | GET | `/api/admin/audit/login-logs`、`/api/admin/audit/operation-logs` |
| 看板与读取（10） | GET | `/api/admin/dashboard/overview`、`/templates`、`/users`、`/users/{id}/quota-flows`、`/member/plans`、`/member/orders`、`/member/refunds`、`/cloud-tasks`、`/service-ledger`、`/notifications/summary` |
| 模板（4） | POST / PUT / PUT / DELETE | `/api/admin/templates`、`/{templateCode}`、`/{templateCode}/status`、`/{templateCode}` |
| 贴纸（4） | POST / PUT / PUT / DELETE | `/api/admin/stickers`、`/{stickerCode}`、`/{stickerCode}/status`、`/{stickerCode}` |
| 用户（2） | PUT | `/api/admin/users/{id}/status`、`/api/admin/users/{id}/quota` |
| 会员规格（4） | POST / PUT / PUT / DELETE | `/api/admin/member/plans`、`/{planCode}`、`/{planCode}/status`、`/{planCode}` |
| 订单（1） | POST | `/api/admin/member/orders/{orderNo}/redeliver` |
| 退款（1） | POST | `/api/admin/member/refunds/{refundNo}/review` |
| 文件（2） | POST / GET | `/api/admin/files/upload`、`/api/admin/files/traces` |

---

## 四、数据模型使用情况

MySQL 脚本共 **29 张表**，覆盖：

- 账号与合规：`app_user`、`app_sms_code`、`app_email_code`、`app_user_consent`、`app_user_privacy`；
- 额度：`app_quota_account`、`app_quota_flow`；
- 后台与审计：`sys_admin`、`sys_admin_role`、`sys_role`、`sys_role_permission`、`sys_permission`、`sys_admin_login_log`、`sys_operation_log`、`sys_config`；
- 素材：`app_studio_template`、`app_sticker_item`、`app_oss_object`；
- 会员与支付：`app_member_plan`、`app_user_member`、`app_order`、`app_refund`；
- 云端生成与审计：`app_cloud_task`（任务、对象键、文件指纹、授权快照、30 天过期字段）与 `app_deletion_audit`（INPUT / RESULT 物理删除留痕）；
- 其余预留 / 辅助：`app_model_package`、`app_id_spec`、`app_daily_stat` 等。

数据库没有图片二进制、作品、工程与人脸特征表；本机抠图与质检只在内存中转发，不写数据库、不写 OSS；云端生成仅在私有 OSS 暂存原图并在任务结束即删，结果保留 30 天，数据库只记录对象键、哈希、生命周期与审计信息。

---

## 五、关键配置

| 配置项 | 默认值 | 作用 |
| --- | --- | --- |
| `server.port` | `3000` | 后端端口 |
| `app.mail.provider` | `${MAIL_PROVIDER:log}` | `log` 不发信；`smtp` 走 QQ 邮箱 SMTP |
| `app.mail.password` | `${MAIL_PASSWORD:}` | SMTP 授权码，仅环境变量注入 |
| `app.mail.dev-mode` | `true` | 开发模式验证码固定 `888888` 且随响应回传 |
| `app.sms.dev-mode` | `true` | 短信兼容接口开发模式 |
| `app.wxpay.enabled` / `mock` | `false` / `true` | 默认 mock 支付，不联网、不产生真实扣款 |
| `app.oss.*` | 桶 `photoshot-assets`，凭证为空 | 公共素材上传；凭证通过 `OSS_ACCESS_KEY_ID` / `OSS_ACCESS_KEY_SECRET` 注入 |
| `app.cloud.private-bucket` | `${CLOUD_PRIVATE_BUCKET:ai-photo-shot}` | 私有桶，存任务原图与结果；凭证复用 `OSS_*`，可用 `CLOUD_OSS_*` 覆盖 |
| `app.cloud.max-concurrent` / `queue-capacity` | `4` / `20` | 云端生成并发与有界队列；单用户活动任务上限 2 |
| `app.cloud.result-retention-days` | `30` | 结果保留天数，到期由定时任务清理并写审计 |
| `app.cloud.qwen.*` | 地址从 `LLM_BASE_URL` 推导，Key 复用 `LLM_API_KEY`，模型 `qwen-image-3.0-pro` | 可用 `QWEN_IMAGE_API_URL` / `QWEN_IMAGE_API_KEY` / `QWEN_IMAGE_MODEL` 覆盖 |
| `app.matting.base-url` | `${MATTING_BASE_URL:http://127.0.0.1:5001}` | 电脑本机抠图服务地址 |
| `app.matting.max-concurrent` | `2` | 代理并发上限 |
| `app.matting.request-timeout-ms` | `30000` | 本机视觉服务（抠图 / 质检）请求超时 |
| `llm.model` / `llm.api-key` | 空 | 为空时 `/api/ai/plan` 走规则解析；配置后走 OpenAI 兼容接口，异常或非法输出自动降级 |
| `llm.timeout-ms` | `${LLM_TIMEOUT_MS:6000}` | 单次模型请求超时，默认 6000ms |
| `app.jwt.user-ttl-minutes` / `admin-ttl-minutes` | `10080` / `720` | 用户 7 天 / 管理员 12 小时 |
| `app.admin.bootstrap-accounts` | `admin/admin123`、`ops/ops123` | 引导账号，`ops` 首登必须改密 |

---

## 六、错误码

| 段位 | 码 | 含义 |
| --- | --- | --- |
| 通用 | `0` / `10001` / `10002` | 成功 / 参数不合法 / 系统异常 |
| 账号 | `20001` / `20002` / `20003` | 未登录 / 令牌过期 / 无权限或跨端 |
| 账号 | `20010`~`20015` | 手机号非法 / 频控 / 单日上限 / 验证码错误 / 过期 / 封禁 |
| 邮箱 | `20021` / `20023` / `20025` | 重发频控 / 验证码错误或已用 / SMTP 发送失败 |
| 后台 | `30001`~`30007` | 登录失败 / 停用 / 锁定 / 账号已存在 / 不存在 / 原密码错 / 必须先改密 |
| 额度 | `40001` / `40002` | 额度不足 / 幂等冲突 |
| 云端生成 | `50001` | 任务忙（单用户活动任务超限或队列已满） |
| 云端生成 | `50002` | 未开启云端授权或未完成本次逐次确认 |
| 云端生成 | `50003` | 云端生成未配置（模型 / 私有 OSS 凭证缺失） |
| 云端生成 | `50004` / `50005` | 任务不存在或越权 / 任务已结束无法取消 |
| 云端生成 | `50006` | 生成失败（任务失败时额度已退回） |
| 本机视觉 | `60001` / `60010` / `60011` / `60012` / `60013` | 抠图：文件不合法 / 服务未启动或不可达 / 抠图失败 / 并发繁忙 / 请求超时 |
| 本机质检 | `60020` / `60021` / `60022` / `60023` | 质检服务不可用 / 质检失败或结果非法 / 质检并发繁忙 / 质检超时 |

---

## 七、质量验证

| 项 | 结果 |
| --- | --- |
| JUnit 集成测试 | **91 / 91 通过**（15 个测试类，真 HTTP + 真 SQL，各测试类独立 H2 内存库） |
| 真实联调 | OSS 素材 manifest、后台模板 / 贴纸 CRUD、邮箱登录、mock 支付退款已实测 |
| 抠图联调 | `/api/ai/matte/health` 在线返回 `available=true`；`/api/ai/matte` 返回透明 PNG；停服返回 `60010` |
| 质检联调 | 本机 `/quality` 与后端 `/api/ai/quality` 已用真实样图校准（单人清晰 / 偏暗 / 过曝 / 模糊 / 双人 / 无人脸 / 空白），返回人数、`blurScore`、`brightness`、`exposure` 与 `passed` |
| 云端生成真实联调 | `qwen-image-3.0-pro` 单张生成成功并转存私有桶 `ai-photo-shot`；1 小时签名 URL 下载 HTTP 200（1760×2352 PNG，约 3.8 MB）；原图任务结束即删并写 `INPUT` 审计；`result_expires_at` 为 30 天后；额度扣减 1 次、无重试 |
| 云端生成自动化测试 | `CloudApiTest` 10 项通过（本地假 Qwen 服务 + 内存私有存储，不产生真实费用） |

| 测试类 | 用例数 | 覆盖内容 |
| --- | ---: | --- |
| `UserAuthApiTest` | 11 | 手机号登录、频控、协议、额度、隐私、跨端令牌、登出 |
| `EmailAuthApiTest` | 6 | 邮箱验证码下发、频控、自动注册、一次性消费、SMTP 失败 |
| `AdminAuthApiTest` | 9 | 登录、角色权限、分配、强制改密、重置、启停、审计 |
| `AdminMaterialApiTest` | 3 | 模板 / 贴纸 CRUD、OSS 留痕校验、公开 manifest、审计员只读 |
| `AdminUserApiTest` | 2 | 用户封禁 / 解封、额度调整与审计 |
| `AdminMemberPlanApiTest` | 2 | 会员规格 CRUD / 上下架 |
| `AdminOrderRefundApiTest` | 4 | 订单人工补发、退款审批与权益回滚 |
| `PaymentApiTest` | 1 | 下单、mock 支付结算、查单 / 关闭、mock 退款幂等 |
| `PlanApiTest` | 11 | 登录要求、规则映射虚化 / 风格 / 贴纸 / 证件照、云端确认、模糊与违规追问、参数校验、限流 |
| `PlanLlmApiTest` | 6 | OpenAI 兼容请求、LLM 来源与合法步骤、非法能力输出降级规则模式 |
| `PlanValidatorTest` | 13 | AI 计划步骤校验与规则解析 |
| `MatteApiTest` | 8 | 抠图成功、鉴权与参数校验、超大文件、上游失败 / 超时 / 断连、健康检查，以及质检成功、指标校验与上游异常、不落库断言 |
| `CloudApiTest` | 10 | 逐次授权 / 隐私开关、私有转存与签名 URL、原图即删与审计、429 重试、失败退额、处理中取消、30 天清理、越权与非法输入 |
| `ComplianceSchemaTest` | 4 | 无照片 / 人脸表、哈希与掩码、BCrypt、JWT 不含明文 |
| `DemoApplicationTests` | 1 | Spring 上下文加载 |

```powershell
cd backend/demo
.\mvnw.cmd test        # 91 个用例，不需要 MySQL
```

---

## 八、未实现（明确边界）

| 模块 | 现状 |
| --- | --- |
| 云端生成真实联调 | 已完成一次真实单张联调，验证生成、私有转存、签名下载、原图即删审计、30 天到期字段与额度扣减；30 天到期后的真实物理删除未等待 30 天，定时清理由 `CloudApiTest` 覆盖；不做活体检测与身份比对 |
| 真实微信支付与退款 | mock 支付 / 退款闭环；真实商户凭证、回调验签与微信退款 API 未联调 |
| AI 生成限制 | 已接 Qwen-Image-Edit（`qwen-image-3.0-pro`），基于单图编辑；不做人脸身份比对、活体检测与自由 Prompt 绘图 |
| 管理端剩余处置 | 用户端任务取消与删除审计已实现；管理端云任务重试 / 取消、CSV / 账单导出、批量操作、主题素材包 / 模型包编辑未实现 |
| 权限点 | 角色控制菜单与核心写接口，个别读接口细粒度校验待补 |
| 测试 | 管理后台组件 / E2E、小程序真机 / E2E、真实微信支付、30 天到期后的真实等待清理尚未覆盖 |

---

## 九、已知限制（仅本机调试，不部署）

1. 配置中开发占位密钥、数据库密码、邮件授权码与 OSS 凭证不得直接用于部署；
2. 开发模式验证码固定 `888888` 且随响应回传，仅用于本地调试；
3. JWT 无服务端黑名单，登出只清端上令牌；
4. 接口级限流、分页、refresh token 未实现；
5. 本机视觉服务的抠图模型约 168 MB，不随 Git 分发；抠图与质检都是电脑本机服务，不是小程序端侧模型。
