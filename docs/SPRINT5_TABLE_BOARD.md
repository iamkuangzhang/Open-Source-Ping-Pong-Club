# Sprint 5 裁判球台看板（李佳奇）

> 历史交付记录。本功能已被取消：现行版本不再安排逐场时间或球台；赛事开始后从完整赛程直接报分。下文中的页面与 API 不再提供。

对应《Sprint 5 用户故事与任务清单》中李佳奇负责的两项任务：

| 任务 | 优先级 | 验收标准 | 对应实现 / 证据 |
| --- | --- | --- | --- |
| 开发：在赛事管理中新增只读球台看板 | P0 | 复用现有场次详情与录分入口 | `TableBoardController`、`TableBoardService`、`pages/competition/table-board.vue` |
| 测试：核对进行中、待开赛和未安排分组，并验证能打开对应场次 | P0 | 三类场次分组正确，点击可进入对应页面 | `TableBoardServiceTest`、`TableBoardPermissionWebTest` |

用户故事：作为裁判，我希望按球台看到待打和正在进行的场次，以便现场调度。

## 1. 设计要点

- **只读**：看板只有 `GET /admin/competitions/{id}/table-board`，不调用任何写接口，
  也不改变场次状态；开赛、录分、改期继续走 `MatchController` 已实现的写接口。
- **数据口径**：只取状态为 `READY`（待打）或 `PLAYING`（进行中）、且双方选手都已确定的场次。
  已完成场次不再出现；等待晋级选手的场次（对手未定）不进入看板，避免裁判看到无法开打的场次。
- **分组**：按 `table_number` 聚合成球台；`table_number` 为空的场次单独返回在 `unscheduled`。
  `1号台`、`1 号台` 这类写法差异合并为同一球台（卡片标题取首次出现的写法），
  与改期时按 `lower(table_number)` 判重的口径一致。
- **排序**：球台按数字前缀升序（`2 号台` 在 `10 号台` 之前）；同一球台内进行中的场次排在最前，
  其余按 `scheduled_at` 升序，未填时间的排最后，最后用轮次与场序兜底。
- **权限**：具备 `COMPETITION_MANAGE`（赛事管理）或 `MATCH_SCORE_EDIT`（录入比分）任一权限即可查询，
  其余账号返回 `403 PERMISSION_DENIED` 且不访问业务数据；未登录返回 `401`。
- **入口复用**：赛事管理 → 赛事工具 → 球台看板（`READY` / `RUNNING` 状态可用）。
  点开场次时，具备录分权限且该场可录入比分则进入 `/pages/match/scoring`，否则进入 `/pages/match/detail`，
  与对阵图、小组赛页面的跳转规则一致。

## 2. 接口

`GET /api/v1/admin/competitions/{id}/table-board`

```json
{
  "competition_id": "…",
  "title": "冬季积分赛",
  "competition_status": "RUNNING",
  "playing_count": 1,
  "ready_count": 3,
  "unscheduled_count": 2,
  "tables": [
    { "table_number": "1 号台", "playing": [ … ], "ready": [ … ] }
  ],
  "unscheduled": [ … ]
}
```

- 单个场次沿用赛程接口的字段（`id`、`round_number`、`match_number`、`status`、`scheduled_at`、
  `table_number`、`player_*`、`player_*_games`、`best_of`、`version`），另加 `group_name` 便于区分小组。
- 赛事不存在、草稿或草稿取消时返回 `404 COMPETITION_NOT_FOUND`。

## 3. 前端

- 新页面 `frontend/src/pages/competition/table-board.vue`，已在 `pages.json` 注册。
- 统计条展示进行中、待打、使用球台、未安排四类数量。
- 每个球台一张卡片，卡片头显示「进行中 N · 待打 M」，行内展示轮次/场次（或小组名）、
  状态徽章、双方选手（进行中显示当前局分）和开打时间。
- 未安排球台的场次单独分区，并提示补齐球台后会归入对应球台。
- 页面进入与从录分页返回时自动刷新，页头另提供「刷新」。
- 加载中、加载失败、无待打场次三种状态都有独立提示，不使用空白页。

## 4. 测试与验证

单元测试 `TableBoardServiceTest`（9 项）：

| 用例 | 覆盖点 |
| --- | --- |
| `groupsPendingAndLiveMatchesByTable` | 按球台分组、进行中与待打计数 |
| `tableNumbersSortNumerically` | `1 / 2 / 10 号台` 的排序 |
| `sameTableIgnoringSpacingIsMerged` | `1 号台` 与 `1号台` 合并为同一球台 |
| `liveMatchLeadsTheTableQueue` | 进行中排在待打之前 |
| `queuedMatchesSortByStartTimeWithUnsetLast` | 待打按开打时间排序、未填时间排最后 |
| `matchesWithoutTableAreReportedSeparately` | 空球台归入 `unscheduled` |
| `onlyUndecidedAndUnplayedMatchesAreQueried` | SQL 过滤条件（状态、双方已确定、非草稿） |
| `draftOrMissingCompetitionIsNotFound` | 赛事不存在返回 404 且不查场次 |
| `boardNeverWrites` | 只读：不产生任何写操作 |

权限测试 `TableBoardPermissionWebTest`（3 项）：

| 用例 | 覆盖点 |
| --- | --- |
| `ordinaryUserCannotReadTableBoard` | 无权限返回 403，且不访问业务数据 |
| `scorekeeperCanReadTableBoard` | 有录分权限可读，返回统计字段 |
| `unauthenticatedReadIsRejectedWith401` | 未登录返回 401 |

## 5. 兼容性与影响面

- 无数据库 Migration，无既有接口签名或响应结构变更。
- 未新增权限常量，沿用 `COMPETITION_MANAGE` / `MATCH_SCORE_EDIT`。
- 新增 2 个后端类、1 个前端页面、1 条路由、赛事管理页 1 个入口。

## 6. 手动验收步骤

1. 以赛事管理员登录，进入赛事管理 → 赛事工具 → 球台看板。
2. 在「场次详情」为两场待打场次分别安排 `1 号台` 与 `2 号台`，其中一场保持不变，回到看板：
   已安排的场次出现在对应球台卡片，未安排的场次留在「未安排球台」分区。
3. 在录分页开始一场比赛后返回看板：该场出现在球台卡片顶部，状态为「进行中」并显示当前局分。
4. 点开场次行：有录分权限进入录分页，无录分权限进入场次详情页。
5. 用无权限账号直接请求 `/api/v1/admin/competitions/{id}/table-board`，确认返回 `403 PERMISSION_DENIED`。
