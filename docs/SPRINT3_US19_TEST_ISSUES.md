# Sprint 3 · US-19 内容治理｜软件测试缺陷报告

> 负责人：肖俊（xiaojun0204） ｜ 生成时间：2026-12-01 ｜ 方式：**实际执行测试后记录缺陷**，非静态推测
> 本报告记录 4 项经实测复现的缺陷，每项含复现命令、实际结果、根因、影响与修复建议，并附测试环境、测试方法与已通过项对照。

## 一、测试环境

| 项 | 版本 / 配置 |
| --- | --- |
| OS | Windows 11 |
| JDK | OpenJDK 21.0.12.1 |
| Node / npm | v22.22.2 / 10.9.7 |
| 数据库 | PostgreSQL 17.12（127.0.0.1:5432，`opensource_pingpong_dev`） |
| 缓存 | Redis 5.0（127.0.0.1:6379） |
| 后端 | Spring Boot 3.5.11，`http://127.0.0.1:8080`，health = UP |
| 前端 | uni-app / Vue 3 / Vite 5.2.8，`http://127.0.0.1:5176`（`/api` 已代理到 8080） |
| 代码基线 | `main` @ `ca20f20` + 本次 US-19 提升提交 `c4fd5ef` |

## 二、测试方法

1. **静态类型检查**：`npx tsc --noEmit -p tsconfig.json`
2. **构建测试**：`npm run build:h5`
3. **单元 / 集成测试**：`./mvnw.cmd test`，并单独复现被跳过的测试类
4. **HTTP 接口黑盒测试**：`curl` 直连后端，覆盖权限、状态流转、边界值、分页
5. **前后端状态流核对**：对照接口返回字段与 store / 页面消费字段

---

## 三、缺陷清单（4 项，均已实测复现）

### ISSUE-US19-01 ｜ P1 ｜ 前端类型检查整体失败（22 个 TS 错误）

- **测试类型**：静态类型检查
- **复现命令**：`cd frontend && npx tsc --noEmit -p tsconfig.json`
- **实际结果**：22 个错误
  `TS2304 ×12`（找不到 `uni` / `getCurrentPages`）、`TS2683 ×5`（`this` 隐式 any）、`TS7006 ×2`（回调参数隐式 any）、`TS2503`（找不到命名空间 `UniApp`）、`TS2339`（`ImportMeta` 上没有 `env`）、`TS2307`（找不到模块 `./App`）
- **证据**：`src/main.ts(1,17)`、`src/services/api.ts(16,25)/(23,29)/(25,5)`、`src/stores/app.ts`、`src/utils/ui.ts`
- **根因**：仓库内**不存在任何 `.d.ts` 类型声明文件**；`tsconfig.json` 未配置 `types`，也没有 `declare module '*.vue'`。uni-app 全局对象、Vue SFC、`import.meta.env` 均无声明。
- **影响**：类型检查 Gate 不通过，IDE 全量飘红；`npm run build:h5` 之所以能过，是 uni 编译器绕过了 tsc，属于「构建绿、类型红」的假绿状态。
- **建议修复**：新增 `src/env.d.ts`（`/// <reference types="@dcloudio/types" />`、`declare module '*.vue'`、`ImportMeta.env`、`uni` / `getCurrentPages` 全局声明），并在 `tsconfig.json` 的 `compilerOptions.types` 中显式引入；回调参数补类型标注。

### ISSUE-US19-02 ｜ P1 ｜ 5 个晋级集成测试默认静默跳过，测试报告假绿

- **测试类型**：单元 / 集成测试执行
- **复现命令**：`cd backend && ./mvnw.cmd test`
- **实际结果**：`Tests run: 131, Failures: 0, Errors: 0, Skipped: 5` — **BUILD SUCCESS**
- **根因**：`MatchAdvancementIntegrationTest` 标注
  `@EnabledIfEnvironmentVariable(named = "SPRING_DATASOURCE_URL", matches = ".+")`，默认环境未注入该变量，整类 5 个用例被跳过。
- **反向验证**：注入本地 `.env.local` 后执行
  `./mvnw.cmd -Dtest=MatchAdvancementIntegrationTest test` → `Tests run: 5, Failures: 0, Errors: 0, Skipped: 0`（8.558s，BUILD SUCCESS）。即测试本身可用，只是默认不跑。
- **影响**：`TEST_PLAN.md` 要求的「8 人淘汰赛完整推进到唯一冠军」在默认测试报告中未被执行，`IMPLEMENTATION_SPEC.md` 的 Gate 判定失真。
- **建议修复**：CI 显式注入数据源变量，或将 `Skipped > 0` 视为 Gate FAIL；更彻底的做法是改用 Testcontainers 让集成测试自包含。

### ISSUE-US19-03 ｜ P2 ｜ 分页空结果返回 `pages: 0`，与接口契约不一致

- **测试类型**：HTTP 接口黑盒测试（边界值：空结果集）
- **复现命令**：`GET /api/v1/forum/posts?category=不存在的分类`
- **实际结果**：`{"items":[],"page":1,"size":20,"total":0,"pages":0}`
- **预期结果**：`pages >= 1`（`docs/SPRINT3_FORUM_API.md` 约定分页数据含 `pages`，语义为总页数）
- **根因**：`ForumController.page()` 用 `total / size + (total % size == 0 ? 0 : 1)`，`total = 0` 时结果为 `0`。
- **影响**：前端靠 `Math.max(1, result?.pages || 1)` 兜底掩盖；其它客户端可能得到 0 页并出现除零或分页控件异常。
- **建议修复**：后端返回 `Math.max(1, computedPages)`，并补一条空结果集的分页单元测试。

### ISSUE-US19-04 ｜ P2 ｜ 举报人无法查看处理结果说明（US-19「举报可追踪」验收缺口）

- **测试类型**：HTTP 接口测试 + 前后端状态流核对
- **复现 A（接口字段缺失）**：`GET /api/v1/forum/reports/{reportId}` 返回
  `{id, post_id, reason, status, created_at, reviewed_at}`，**不含 `review_note`、`reviewed_by`**；
  而 `frontend/src/stores/app.ts` 的 `ForumReport` 类型与后台管理页 `forum-reports.vue` 都声明/使用了这两个字段。
- **复现 B（前端状态丢失）**：`loadForumPost()` 每次进入详情都执行 `this.forumReport = null`；
  `pages/community/post-detail.vue` 的 `onLoad` 只调 `loadForumPost` + `loadForumComments`，**没有重新拉取本人举报状态**；
  只有 `reportForumPost()`（当次提交举报）才会设置 `forumReport`。
- **实际结果**：用户提交举报后离开详情页再回来，状态徽标消失；后端只提供「按 reportId 查询」，用户并不持有 reportId，无法恢复状态，也永远看不到处理说明 / 处理人。
- **影响**：验收标准「举报可追踪」不成立；PR #25 声称的「用户侧举报状态追踪」仅在单次页面会话内有效。
- **建议修复**：后端新增 `GET /forum/posts/{postId}/reports/me`，返回本人举报状态及 `review_note` / `reviewed_by`；前端 `onLoad` 拉取并渲染处理说明。

---

## 四、已通过的测试（对照组，确认不是环境问题）

| 测试 | 结果 |
| --- | --- |
| `./mvnw.cmd test` | 131 run / 0 fail / 5 skipped（跳过项见 ISSUE-02） |
| `./mvnw.cmd -Dtest=ForumControllerTest test` | 通过（含汇总权限、三态计数、重复处理冲突） |
| `npm run build:h5` | 构建成功（13 条 sass legacy-js-api 弃用告警） |
| US-19 HTTP 闭环 | 举报 → 汇总 403(普通用户) → HIDE → 详情 404 → 汇总计数变化 → 重复处理 409 → 审计留痕，全部符合预期 |
| H5 `/api` 代理 | 实测 200，非缺陷（已排除误报） |

---

> 记录原则：仅收录「已执行测试、有实际输出」并经复现确认的问题，未复现的观察不计入缺陷清单；每项缺陷均给出复现命令与证据位置，便于独立验证。
