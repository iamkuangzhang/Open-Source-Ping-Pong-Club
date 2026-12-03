# Sprint 3 软件测试缺陷报告（第三轮）

> 负责人：肖俊（xiaojun0204） ｜ 生成时间：2026-12-03 ｜ 方式：实际执行测试后记录缺陷
> 本报告记录 3 项经实测复现的缺陷，每项含测试类型、复现命令、实际结果、根因、影响与修复建议。

## 一、测试环境

| 项 | 版本 / 配置 |
| --- | --- |
| OS | Windows 11 |
| JDK | OpenJDK 21.0.12.1 |
| Node / npm | v22.22.2 / 10.9.7 |
| 数据库 | PostgreSQL 17.12（127.0.0.1:5432，`opensource_pingpong_dev`） |
| 缓存 | Redis 5.0（127.0.0.1:6379） |
| 后端 | Spring Boot 3.5.11，`http://127.0.0.1:8080`，health = UP |
| 前端 | uni-app / Vue 3 / Vite 5.2.8，`http://127.0.0.1:5176` |

## 二、测试方法

1. HTTP 接口黑盒测试：`curl` 直连后端，覆盖状态流转、分页与非法参数。
2. 前后端状态流核对：对照接口返回能力与前端页面调用条件。
3. 输入边界测试：分页、枚举、长度、token 复用。

---

## 三、缺陷清单（3 项，均已实测复现）

### ISSUE-R3-01 ｜ P1 ｜ 帖子隐藏后举报人无法查看处理结果（US-19 验收缺口）

- **测试类型**：HTTP 接口测试 + 前后端状态流核对
- **复现步骤**：
  1. 用户举报帖子，管理员执行 `HIDE`；
  2. 举报人再次进入该帖子详情页。
- **实际结果**：
  - `GET /api/v1/forum/posts/{postId}` 返回 404 `FORUM_POST_NOT_FOUND`；
  - `GET /api/v1/forum/posts/{postId}/reports/me` 返回完整结果：`status=HIDDEN`、`review_note`、`reviewed_at`、`reviewed_by`；
  - 但 `frontend/src/pages/community/post-detail.vue` 的 `onLoad` 仅在 `store.forumPostStatus === 'success'` 时才调用 `loadMyForumReport()`，404 空态下不调用，导致举报人看不到「已处理，内容已隐藏」及处理说明。
- **根因**：举报状态查询与帖子详情加载被错误地设为依赖关系；帖子隐藏恰恰是举报处理的一种结果，此时更应展示处理状态。
- **影响**：US-19 验收标准「举报可追踪」在内容被隐藏这一最典型场景下失效；举报人无从得知处理结果。
- **建议修复**：`onLoad` 无条件调用 `loadMyForumReport(postId)`（未登录时跳过），并在帖子 404 空态中渲染举报处理状态卡片。

### ISSUE-R3-02 ｜ P2 ｜ 删除评论后分页数据不可见

- **测试类型**：HTTP 接口测试 + 前端状态流核对
- **复现条件**：帖子有 3 条评论，前端每页 2 条（后端验证 `page=1&size=2` 返回 2 条、`total=3`、`pages=2`；`page=2&size=2` 返回 1 条）。
- **实际结果**：`store.removeForumComment()` 删除后仅做本地 `filter` 和 `total-1`，不重新加载列表，也不更新 `forumCommentsPages`；若在第 1 页删除一条，当前页剩 1 条，`hasMoreComments`（`page < pages`）仍为 false（pages 未变），第 2 页剩余评论无法加载，用户看不到。
- **根因**：删除操作采用本地数组变更而非以服务端为准重载，分页元数据未同步。
- **影响**：多页评论场景下删除后数据丢失（视觉上），违反分页一致性。
- **建议修复**：删除成功后调用 `loadForumComments(postId, 当前页)` 重新拉取，或统一重载评论尾页并同步 `page/pages/total`。

### ISSUE-R3-03 ｜ P2 ｜ 非法枚举参数返回 500 而非 4xx

- **测试类型**：HTTP 接口黑盒测试（非法输入）
- **复现命令**：
  - `GET /api/v1/admin/forum/reports?status=INVALID`（管理员令牌）
  - `PUT /api/v1/admin/forum/reports/{reportId}` body `{"action":"INVALID","note":"x"}`
- **实际结果**：两者均返回 `HTTP 500` + `{"code":"INTERNAL_ERROR","message":"服务器内部错误"}`。
- **预期结果**：客户端参数错误应返回 400 或 422，并给出明确错误码。
- **根因**：Spring 枚举绑定失败抛 `MethodArgumentTypeMismatchException`（`MethodArgumentNotValidException` 的兄弟类型），`ApiExceptionHandler` 仅处理 `BusinessException` 与 `MethodArgumentNotValidException`，其余落入通用 `Exception` 处理器变成 500。
- **影响**：所有枚举参数接口在非法输入下都报服务器错误，误导调用方、污染监控（客户端错误被记为服务端故障），且掩盖真实问题。
- **建议修复**：在 `ApiExceptionHandler` 增加 `@ExceptionHandler(MethodArgumentTypeMismatchException.class)` 返回 400/422；同时评估 `HttpMessageNotReadableException`（非法 JSON 枚举）等同类异常。

---

## 四、已通过的测试（对照组）

| 测试 | 结果 |
| --- | --- |
| `./mvnw.cmd test` | 133 run / 0 fail / 0 skipped |
| `npx tsc --noEmit -p tsconfig.json` | 0 错误 |
| `npm run build:h5` | 构建成功，Sass 告警 0 条 |
| 分页边界 `size=0`、`size=101`、`page=-1` | 均返回 422 `VALIDATION_ERROR` |
| 分类超长 / 举报理由超长 | 分别返回 422 / 400 |
| refresh token 复用 / 无效 token | 均返回 401，轮换机制正确 |
| 通知接口未登录访问 | 返回 401 |
| US-22 报名占位与已通过人数 | 前端分别展示，与后端计满规则一致 |

> 记录原则：仅收录「已执行测试、有实际输出」并经复现确认的问题，每项缺陷均给出复现命令与证据位置，便于独立验证。
