# 缺陷修复报告（第六轮）

> 提交人：周佳睿 ｜ 基线：`main` @ `20532b6` ｜ 修复分支：`fix/sprint4-bugfix`
> 本轮共提交 7 项缺陷，均先在 GitHub 建单、再改代码，改动范围仅限下列文件。
> 分支最初基于 `004300f` 开发，PR 提交后 `main` 已合入 #56（论坛详情与评论的响应乱序保护），因此变基到 `20532b6` 并做了合并：`forum.ts` 保留 #56 的 `detailRevision`/`commentsRevision`/`activePostId` 守卫，再叠加本轮的去重与加载态。

## 一、缺陷清单

| 编号 | 级别 | 标题 | Issue | 相关文件 |
| --- | --- | --- | --- | --- |
| BUG-01 | P1 | 二手信息帖未校验积分区间，触发数据库约束后返回 500 | #57 | `community/CommunityController.java` |
| BUG-02 | P1 | 论坛评论列表公开接口对帖子行加排他锁 | #58 | `community/ForumController.java` |
| BUG-03 | P2 | 报名直接通过时 `approved_at` 为空，重新报名还会清空 | #59 | `competition/CompetitionController.java` |
| BUG-04 | P2 | 赛事地点缺长度校验，超长写入返回 500 | #60 | `competition/CompetitionController.java` |
| BUG-05 | P1 | 赛事详情加载失败后子状态永久停留在加载中 | #61 | `frontend/src/stores/app.ts` |
| BUG-06 | P1 | 参赛名单页未校验赛事标识，可能审错赛事 | #62 | `frontend/src/pages/competition/entries.vue` |
| BUG-07 | P2 | 列表「加载更多」可重复追加同一页且失败无提示 | #63 | `frontend/src/stores/app.ts`、`frontend/src/stores/forum.ts` |

## 二、修复要点

### BUG-01 积分区间校验

公告、约球、二手共用 `Create` 记录，区间校验原本只挂在约球分支。现将校验下沉到共用创建方法 `create()`，并补到 `updateMarket()`；违反区间时返回 `422 VALIDATION_ERROR`，不再等数据库约束报错。

### BUG-02 评论列表去锁

`comments()` 由 `visiblePost(postId, true)` 改为 `visiblePost(postId, false)`。写路径（编辑、删除、发评论、举报）仍保留 `for update`。

### BUG-03 `approved_at` 语义

`enter()` 按最终状态决定 `approved_at`：`APPROVED` 写入当前时间，`PENDING` 写 SQL NULL；重新报名（`CANCELLED` 恢复）不再无条件清空。与 `reviewEntry()` 的既有写法保持一致。

### BUG-04 地点长度

`Create.location` 增加 `@Size(max=200)`，对齐 `V4__competitions.sql` 中 `competitions.location VARCHAR(200)`。

### BUG-05 详情失败态

`loadCompetitionDetail()` 在详情请求被拒时，先清空 `selectedCompetition`/`schedule`/`entries`/`myEntry`，把 `scheduleStatus`、`entriesStatus`、`myEntryStatus` 置为 `error`，再向上抛出。管理端不再因 `entriesStatus` 卡在 `loading` 而无法关闭报名。

### BUG-06 名单页赛事绑定

`detail` 改为仅在 `store.selectedCompetition.id` 与路由参数一致时返回；`review()` 在 `detail` 为空时拒绝提交。

### BUG-07 加载更多

两个 store 增加 `forumPostsLoadingMore` / `commentsLoadingMore` 守卫，追加时按 id 去重（新增 `frontend/src/utils/list.ts`），按钮绑定 `disabled`，失败时给出提示并保留已加载内容。

其中论坛详情的评论乱序问题已由 #56 通过 `commentsRevision`/`activePostId` 处理，本轮只补「重复点击导致同页追加两次」「追加失败整页退化成错误态」两处缺口，变基时与 #56 的守卫合并保留。

## 三、验证

```bash
# 后端（JDK 21）
cd backend && mvnw -B -Dtest=CommunityControllerTest,ForumControllerTest,CompetitionControllerTest,CompetitionCreateValidationTest test

# 前端
cd frontend && npm run build:h5
```

| 项 | 结果 |
| --- | --- |
| 受影响的 4 个单元测试类 | `Tests run: 49, Failures: 0, Errors: 0` |
| 全部单元测试 | `Tests run: 174, Failures: 0, Errors: 0` |
| 前端 H5 构建 | `DONE Build complete.` |
| 集成测试（12 个类、34 个用例） | 未通过：本机未运行 PostgreSQL/Redis，`@SpringBootTest` 上下文启动失败（`Connection refused`），与本次改动无关 |

新增测试：`CompetitionCreateValidationTest`（Bean Validation，不依赖数据库），以及 `CommunityControllerTest`、`ForumControllerTest`、`CompetitionControllerTest` 中的 6 条用例。

## 四、未在本次处理的相关问题

下列问题在排查中发现但属设计取舍或需产品确认，本轮未改，留待后续评估：

- 多个列表接口（公告、约球、二手、通知、积分流水）没有分页，与 `docs/API.md` 第 16 节的分页契约不一致；
- `AuthorizationService.allows()` 的 `switch` 两个分支完全相同，权限矩阵在代码层没有区分度；
- 登出后未清空赛事、榜单、社区列表缓存；
- 退出约球接口对不存在的帖子仍返回 200。
