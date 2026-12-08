# Sprint 5 · US-22 满员赛事报名反馈复测记录

> 负责人：周佳睿 ｜ 复测基线：`main` @ `6bf7cd8` ｜ 关联 Issue：#64、PR #65
> 结论：后端报错语义已在 PR #65 修复，本次复测未发现新的功能缺陷；补齐 7 条缺失的自动化用例，并修正两处前端反馈问题。

## 一、复测范围与用户故事

用户故事：作为用户，我希望满员赛事中的报名反馈清楚，以便知道自己是否已报名。

任务表对应的两项工作：

| 类型 | 任务 | 本次处理 |
| --- | --- | --- |
| 开发 | 复测满员且已报名的提示，未修则修复，已修则补缺失的自动化用例 | 功能已由 PR #65 修复，补 7 条用例 |
| 测试 | 对比已报名用户与新用户的反馈，并归档相关 Issue 的复测结果 | 逐场景对比，结果回写 Issue #64 |

## 二、基线核查

`CompetitionController.enter()` 在 `main` 上的执行顺序已是：

1. 锁定赛事行并校验报名时间窗口；
2. 查询当前用户的报名记录，状态不是 `CANCELLED` 即返回 `409 COMPETITION_ALREADY_REGISTERED`；
3. 校验 `MEMBERS_ONLY` 报名范围；
4. 校验考试赛身份资料；
5. 统计 `PENDING + APPROVED` 人数，满员返回 `409 COMPETITION_FULL`；
6. 恢复 `CANCELLED` 记录或插入新记录。

第 2 步先于第 5 步，因此「我已报名」不再被「名额已满」掩盖。这与 Issue #64 的验收标准一致，不需要重复实现。

## 三、场景对比（复测结果）

| 场景 | 预期反馈 | 复测结论 | 证据 |
| --- | --- | --- | --- |
| 满员，本人 `APPROVED` 再次报名 | `409 COMPETITION_ALREADY_REGISTERED` | 符合 | 单测、Web 测试 |
| 满员，本人 `PENDING` 再次报名 | `409 COMPETITION_ALREADY_REGISTERED` | 符合 | 单测 |
| 满员，本人 `REJECTED` 再次报名 | `409 COMPETITION_ALREADY_REGISTERED` | 符合，原有测试未覆盖 | 新增单测 |
| 未满，本人 `APPROVED` 再次报名 | `409 COMPETITION_ALREADY_REGISTERED`，且不再查名额 | 符合，原有测试仅覆盖唯一键异常路径 | 新增单测 |
| 满员，本人已退出（`CANCELLED`） | `409 COMPETITION_FULL` | 符合 | 原有单测 |
| 满员，新用户报名 | `409 COMPETITION_FULL` | 符合 | 新增 Web 测试 |
| 管理员在名额已满时审核通过 | `422 COMPETITION_FULL` | 符合 | 新增 Web 测试 |

## 四、本次发现并处理的缺口

### 4.1 验收标准中的场景缺测试

Issue #64 明确要求覆盖 `APPROVED`、`PENDING`、`REJECTED` 三种状态与 `CANCELLED` 重报，但既有测试只覆盖前两种与 `CANCELLED`，`REJECTED` 与「未满员重复报名」没有用例。补 4 条单测后，该验收标准全部有测试锁定。

### 4.2 校验顺序无测试保护

「已报名」的判断先于报名范围与考试赛资料校验，是这段代码的关键顺序。此前没有任何测试能发现顺序被调换。新增两条用例：报名范围限定正式成员、身份已失效的用户重复报名，以及考试赛用户不带资料重复报名，都必须得到「你已提交报名」，而不是权限或资料错误。

### 4.3 满员提示文案混用审核口径

`COMPETITION_FULL` 同时用于报名（409）与管理员审核（422）。前端只有一条文案「已通过人数已达赛事人数上限，无法再通过新的报名」，报名者看到的是管理员视角的描述。现按 HTTP 状态区分：

- 409：`报名名额已满，暂时无法提交报名`；
- 422：`已通过人数已达赛事人数上限，无法再通过新的报名`。

### 4.4 重复报名后页面状态不同步

用户在多端或旧页面提交报名被拒后，页面只弹出提示，按钮仍是「立即报名」，与「你已经报名」的提示自相矛盾。现于收到 `COMPETITION_ALREADY_REGISTERED` 时静默刷新本人报名状态，按钮随服务端记录切换为「退出报名」，提示文案保留。

## 五、改动清单

| 文件 | 改动 |
| --- | --- |
| `backend/src/test/java/.../CompetitionControllerTest.java` | 新增 4 条单测：`REJECTED` 满员、未满重复报名、报名范围顺序、考试赛资料顺序 |
| `backend/src/test/java/.../CompetitionRegistrationFeedbackWebTest.java` | 新增 3 条 Web 层用例，走安全过滤链与统一异常处理，断言状态码、`code`、`message` |
| `frontend/src/stores/app.ts` | 满员文案按 409/422 区分；重复报名被拒后刷新本人报名状态 |
| `docs/API.md` | 补充 `COMPETITION_FULL` 两种 HTTP 状态的说明 |

未改动任何 Flyway Migration、比赛规则、积分规则与权限矩阵；未新增接口，未改动响应结构。

## 六、验证

```bash
# 后端相关测试
cd backend
mvnw.cmd -Dtest=CompetitionControllerTest,CompetitionRegistrationFeedbackWebTest test

# 前端构建
cd frontend
npm run build:h5
```

结果：

- `CompetitionControllerTest`：30 条通过，0 失败；
- `CompetitionRegistrationFeedbackWebTest`：3 条通过，0 失败；
- 合计 `Tests run: 33, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`；
- 前端 `npm run build:h5` 输出 `DONE Build complete.`。

## 七、未覆盖与限制

- 本机没有 PostgreSQL 与 Docker，34 条集成测试无法启动上下文，因此没有跑真实数据库下的并发报名；本轮结论来自代码走查、单元测试与 MockMvc 层的 HTTP 断言。
- 未在真机或浏览器里手工点击报名按钮；前端只做了构建校验，状态同步逻辑依据代码路径与类型检查。
- 管理员审核接口的 422 文案不在本次分工范围，仅作为「同一错误码两种状态」的对照用例，未改动其行为。
- 列表页「已报名」角标属于另一条用户故事，本次未实现；卡片仍以「已报名 X / Y 人」展示人数，不带个人报名状态。
