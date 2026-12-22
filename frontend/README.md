# AI 照相馆 · 管理后台

Vue 3 + Vite + Element Plus + ECharts + Pinia 搭建的运营管理后台，页面与导航按《AI 照相馆 · 功能报告 V3.4》的 F-ADM / F-SRV 模块划分。账号登录、看板、模板 / 贴纸、用户额度、会员规格、订单补发、退款审批、管理员与审计均已连接 Spring Boot 后端；云任务重试 / 取消、导出与批量操作仍为演示交互。

## 快速启动

```bash
cd frontend
npm install          # 首次运行
npm run dev          # 默认 http://localhost:5173
npm run build        # 产物输出到 dist/
npm run preview      # 预览构建产物
```

`vite.config.js` 中 `/api` 已代理到 `http://127.0.0.1:3000`（需先启动后端）。后端默认处于本地开发模式，邮箱验证码固定 `888888` 并随响应回传。

## 演示账号

管理人员账号由开发人员分配，**系统不提供自助注册**。演示环境账号来自后端引导配置：

| 账号 | 密码 | 角色 |
| --- | --- | --- |
| `admin` | `admin123` | 超级管理员（全部菜单） |
| `ops` | `ops123` | 运营专员（首次登录强制改密） |

退出登录在右上角头像菜单。

## 菜单与功能点对应

| 菜单 | 路由 | 功能点 | 当前数据来源 |
| --- | --- | --- | --- |
| 运营看板 | `/dashboard` | F-ADM-04 云任务处置与运营看板 | 真实后端聚合 |
| 模板与素材 | `/templates` | F-ADM-01 模板与主题素材包管理 | 模板上传 / CRUD 真实；素材包只读 |
| 用户与额度 | `/users` | F-ADM-02 用户与额度管理 | 真实后端读写 |
| 会员与支付 / 会员规格 | `/member/plans` | F-ADM-05 会员规格与权益配置 | 真实后端 CRUD |
| 会员与支付 / 订单与账单 | `/member/orders` | F-ADM-06 订单与账单管理 | 真实读 + 人工补发；导出未实现 |
| 会员与支付 / 退款与售后 | `/member/refunds` | F-ADM-07 退款与售后处理 | 真实审批 + mock 退款联动 |
| 云增强任务 | `/cloud-tasks` | F-CLD-01 / F-CLD-02 云增强提交与即时删除 | 真实读；重试 / 取消为演示 |
| 支付权益流水 | `/service/ledger` | F-SRV-04 / F-SRV-05（只读视图） | 真实后端 |
| 系统管理 / 管理员与权限 | `/system/admins` | F-ADM-03 管理员与权限管理 | 真实后端 |
| 系统管理 / 操作审计 | `/system/audit` | F-ADM-03 操作审计 | 真实后端 |

## 设计规范

品牌四色（`src/style.css` 中的 CSS 变量，同时映射到 Element Plus 主题）：

| 变量 | 色值 | 用途 |
| --- | --- | --- |
| `--c-primary` | `#99B6B4` | 主色：侧边栏、主按钮、图表系列 1 |
| `--c-primary-light` | `#BACFCE` | 浅底、hover、图表系列 4 |
| `--c-accent` | `#D48982` | 强调 / 危险：退款、删除、图表系列 2 |
| `--c-warm` | `#DFB199` | 次强调：待办、提示、图表系列 3 |

派生色仅用于文字与语义（成功 `#7FA382`、警告 `#D9A05B`），不引入蓝紫系；整体为直角风格，不使用胶囊圆角。

交互细节：

- 侧边栏：宽屏常驻，手动展开 / 收起为 **224px ↔ 68px 图标栏**；**≤767px 改为覆盖式抽屉**（浮在内容上，不挤占正文宽度，配半透明遮罩，点遮罩或点完菜单自动收起）。窗口宽度跨过 1180px 时自动收起，回宽屏后还原用户自己的选择。
- 卡片 hover 上浮 4px；表格行 hover 变色；菜单 hover 位移 2px 并变底色；当前所在页在菜单里显示左侧色条。
- 图表点击联动提示（看板环形图点击弹出「某类目共生成 N 张，占 X%」，操作审计柱状图点击弹出次数）。
- 弹窗校验：额度调整原因必填、退款审批理由必填、版权来源未登记禁止上架。

## 数据对接说明

- 所有请求封装在 `src/api/admin.js`，经 `src/utils/request.js` 的 axios 实例携带管理员 JWT；401 跳转登录页。
- 模板 / 贴纸上传调用 `POST /api/admin/files/upload`（`AssetUploadField.vue` 支持选图、上传进度、预览与失败重试），上传成功后写 `app_oss_object` 留痕，再把 `objectKey` 保存到模板 `preview_key` 或贴纸明细。
- 模板 CRUD / 上下架、贴纸 CRUD / 上下架、用户封禁与额度调整、会员规格 CRUD、订单人工补发、退款审批均调用真实后端并写审计，刷新后状态一致。
- OSS 上传需要在启动后端时注入 `OSS_ACCESS_KEY_ID` / `OSS_ACCESS_KEY_SECRET`；未配置时接口返回配置错误。
- mock 支付与 mock 退款不产生真实资金流水；真实微信支付 / 退款通道未联调。

## 目录结构

```
src/
├─ layouts/AdminLayout.vue        # 侧边栏 + 顶栏 + 内容区（面包屑、通知、用户菜单）
├─ views/                         # 11 个页面：Login + 10 个业务页
├─ components/                    # ChartBox、StatCard、PageHeader、AssetUploadField
├─ api/admin.js                   # 后端接口封装（模板 / 贴纸 / 上传 / 用户 / 会员 / 订单 / 退款等）
├─ mock/index.js                  # 演示 / 占位数据
├─ stores/                        # Pinia：auth（登录态）、app（侧边栏收起）
├─ router/index.js                # 路由 + 登录守卫 + 页面标题
└─ utils/                         # request（axios）、chartTheme（图表主题）、log
```

## 当前边界

- 云任务页“重试 / 取消”和批量重试仍为当前视图演示，真实处置 / 删除审计写接口未接。
- 用户脱敏 CSV、账单 / 对账导出与批量操作未实现。
- 主题素材包、模型包仍以只读展示为主；细粒度读接口权限待逐接口核查。
- 管理后台自动化组件测试与端到端测试尚未覆盖。
