# Sprint 3 软件测试缺陷报告（第四轮）

> 负责人：肖俊（xiaojun0204） ｜ 生成时间：2026-12-04 ｜ 方式：实际执行测试后记录缺陷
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

1. HTTP 接口黑盒测试：以真实账号调用社区接口，覆盖容量边界、时间边界与不存在资源。
2. 前后端状态流核对：对照接口能力、列表过滤条件与详情页调用条件。
3. 错误路径测试：观察资源不可用时前端是否给出可恢复的反馈。

---

## 三、缺陷清单（3 项，均已实测复现）

| 报告编号 | GitHub Issue |
| --- | --- |
| ISSUE-R4-01 | #40 |
| ISSUE-R4-02 | #41 |
| ISSUE-R4-03 | #42 |

### ISSUE-R4-01 ｜ P1 ｜ 约球人数上限可修改至低于已报名人数

- **测试类型**：HTTP 接口黑盒测试（业务约束边界）
- **复现步骤**：
  1. 使用作者账号 `POST /api/v1/play-posts` 创建约球帖，`maxParticipants=2`；
  2. 两个不同账号分别调用 `POST /api/v1/play-posts/{id}/participants` 报名；
  3. 作者调用 `PUT /api/v1/play-posts/{id}`，将 `maxParticipants` 改为 1；
  4. 再次调用详情与报名接口。
- **实际结果**：
  - 步骤 3 返回 `200 OK`，修改被接受；
  - `GET /api/v1/play-posts/{id}` 返回 `max_participants=1`、`participant_count=2`，已报名人数超过上限；
  - 第三名用户报名返回 `409 PLAY_POST_FULL`。
- **预期结果**：当已报名人数大于新上限时应拒绝修改并返回 4xx，或同步处理超额报名；不应产生「人数已超额但接口仍判定满员」的不可恢复状态。
- **根因**：`CommunityController.updatePlayPost()` 的 UPDATE 语句仅按 `post_type` 与 `status` 过滤，未像 `CompetitionController.update()` 那样校验新容量与已报名人数的关系。
- **影响**：组织者一次误操作即可让约球帖进入数据不一致状态，已报名者名单与展示名额冲突，后续报名永久被拒且无提示。
- **建议修复**：在 `updatePlayPost()` 中读取当前有效报名人数（`count(*)`），当 `r.maxParticipants() < count` 时返回 `422 VALIDATION_ERROR`，与比赛模块的 `COMPETITION_CAPACITY_BELOW_ENTRIES` 规则保持一致；补充对应单元测试。

### ISSUE-R4-02 ｜ P2 ｜ 过期帖子列表不可见但详情接口仍可访问

- **测试类型**：HTTP 接口黑盒测试（时间边界 + 列表/详情一致性）
- **复现步骤**：
  1. 创建约球帖，`expiresAt` 设为 `2020-01-01T00:00:00Z`；
  2. 调用 `GET /api/v1/play-posts` 查看列表；
  3. 使用返回的帖子 id 直接调用 `GET /api/v1/play-posts/{id}`。
- **实际结果**：
  - 列表不含该帖子（列表条件包含 `expires_at is null or expires_at>current_timestamp`）；
  - 详情接口返回 `200 OK`，`title=探测用过期约球`，内容完整可读。
- **预期结果**：列表与详情是同一资源的两种视图，可见性规则应一致；已过期内容不应通过直链继续访问，或者列表也应保留展示并标记「已过期」。
- **根因**：`CommunityController.posts()` 在 SQL 中过滤 `expires_at`，而 `detail()` 只按 `id` 查询，仅检查 `visible()`（成员可见性），未检查 `status` 与 `expires_at`。
- **影响**：已过期内容可通过分享链接或猜测 id 继续访问，列表与详情口径不一致，运营上无法真正下线内容。
- **建议修复**：将 `detail()` 的查询条件补充 `status <> 'DELETED'` 与 `expires_at is null or expires_at>current_timestamp`，不满足时返回 404；列表与详情共用同一套可见性判断以避免后续漂移。

### ISSUE-R4-03 ｜ P2 ｜ 社区详情加载失败后永久停留加载态

- **测试类型**：HTTP 接口测试 + 前端错误路径核对
- **复现步骤**：
  1. 请求 `GET /api/v1/announcements/00000000-0000-0000-0000-000000000000`，确认返回 `404 COMMUNITY_POST_NOT_FOUND`；
  2. 在前端进入公告详情路由 `/pages/community/announcement-detail?id=<上述 id>`；
  3. 二手详情路由 `/pages/community/market-detail?id=<不存在的 id>` 做同样观察。
- **实际结果**：
  - 后端正确返回 404 与业务错误码；
  - `announcement-detail.vue` 的 `onLoad` 直接 `item.value = await api.get(...)`，无 `try/catch`，异常后 `item` 始终为 `null`；
  - 模板只有 `LoadingState v-if="!item"`，没有错误态与重试按钮，页面永久显示「正在加载」；`market-detail.vue` 存在同样问题。
- **预期结果**：接口失败时应展示明确的错误态与重试入口，或返回列表；不能让页面停在无出口的加载状态。
- **根因**：详情页面的加载逻辑未处理 Promise 拒绝，且模板缺少 `ErrorState` 分支。
- **影响**：用户点击已删除公告、失效二手链接或在网络异常时无法得到反馈，只能强制返回；与论坛详情页已有的错误态处理不一致。
- **建议修复**：两个详情页均用 `try/catch` 捕获加载异常，引入 `ErrorState` 并在重试时重新调用加载函数；参照 `post-detail.vue` 的实现。

---

## 四、已通过的测试（对照组）

| 测试 | 结果 |
| --- | --- |
| `./mvnw.cmd test` | 134 run / 0 fail / 0 skipped |
| `npx tsc --noEmit -p tsconfig.json` | 0 错误 |
| `npm run build:h5` | 构建成功，Sass 告警 0 条 |
| 非法查询参数 `?size=abc` | 400 `INVALID_PARAMETER`（前一轮缺陷已修复） |
| 已隐藏帖子 `reports/me` | 200，返回 `HIDDEN` 与处理说明（前一轮缺陷已修复） |
| 约球帖报名重复提交 | 409 `PLAY_ALREADY_JOINED`，无重复记录 |
| 不存在的公告详情接口 | 404 `COMMUNITY_POST_NOT_FOUND`，错误码正确 |
| 过期约球帖列表过滤 | 列表正确排除 `expiresAt` 已过期的帖子（详情口径不一致见 R4-02） |

> 记录原则：仅收录「已执行测试、有实际输出」并经复现确认的问题，每项缺陷均给出复现命令与证据位置，便于独立验证。
