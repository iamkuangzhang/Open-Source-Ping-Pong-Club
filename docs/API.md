# API 设计 V1.0

统一前缀：`/api/v1`

## 1. 返回格式

成功：
```json
{
  "success": true,
  "code": "OK",
  "message": "success",
  "data": {}
}
```

失败：
```json
{
  "success": false,
  "code": "MATCH_VERSION_CONFLICT",
  "message": "比赛数据已被其他管理人员修改",
  "data": null
}
```

## 2. HTTP Status

- 400 参数格式错误
- 401 未登录或 Access Token 无效
- 403 已登录但无权限
- 404 资源不存在
- 409 状态或版本冲突
- 422 业务规则不满足
- 500 未处理服务端异常

## 3. Authentication

- POST `/auth/register`：`{phone,nickname,password}`；中国大陆手机号和昵称唯一，无须验证码。昵称去首尾空格且不区分大小写。
- POST `/auth/login`：`{identifier,password}`。`identifier` 必须是已登记的手机号或已验证的邮箱；不接受自定义账号登录。
- POST `/auth/recovery/code`：`{address}`；无论账号是否存在均返回同样格式。只向已验证的联系方式发送。
- POST `/auth/recovery`：`{address,challengeId,code,password}`；成功后旧 Access / Refresh Token 作废，须重新登录。
- POST `/auth/refresh`
- POST `/auth/logout`
- PUT `/auth/password`（登录后提交 `currentPassword` 和 `newPassword`；成功后旧 Access / Refresh Token 均失效）

Access Token：15 分钟  
Refresh Token：30 天

## 4. 用户

- GET `/users/me`
- GET `/users/me/login-contacts`：本人脱敏后的手机号、邮箱和 `phoneVerified` 状态；不要求加入组织。
- POST `/users/me/login-contacts/code`：`{address}`；为当前账号发送绑定验证码。
- PUT `/users/me/login-contacts`：`{address,challengeId,code,password}`；同时校验当前密码和验证码，联系方式不可与其他账号重复。
- PUT `/users/me`：客户端提交 `nickname` 和 `bio`，不提交旧身份字段。省略 `realName`、`college`、`major`、`grade` 时保留原值。
- POST `/users/me/with-avatar`：登录后以 multipart 提交 `file`、`nickname`、`bio`，旧身份字段省略时与 PUT 一样保留原值。支持不超过 3 MB 的 JPG、PNG 和 WebP。选择图片但尚未保存不会改变头像。
- GET `/public/avatars/{id}`（仅返回被当前公开个人资料引用的头像图片）
- GET `/users/{userId}/public`
- GET `/users/me/activity/{section}?page=1`（本人记录；`competitions` 报名、`play` 发起或加入的约球、`posts` 发布的约球/二手/论坛，每页 20 条）
- GET `/users/me/activity/upcoming-matches?page=1`（登录后读取本人的待完成场次，每页 20 条。返回赛事与场次、对手公开昵称及 `availability`：`CAN_REPORT`、`WAITING_EVENT`、`WAITING_OPPONENT`，按此顺序优先展示。没有逐场排期或球台字段。）

公开资料不得返回手机号、微信号、QQ、完整学号等敏感信息。

## 5. 成员

- POST `/membership/applications`：`{realName,reason?}`，申请说明选填。
- GET `/membership/me`（本人当前成员状态、编号、职务；未有成员记录返回 null）
- GET `/membership/me/access`（本人职务、有效权限、成员记录；仅成功响应内 `membership: null` 表示未有成员记录，不能把请求失败当成普通账号）
- GET `/membership/applications/me`
- POST `/membership/applications/{id}/withdraw`（仅申请人本人、仅待审核）
- POST `/membership/me/qr`
- GET `/public/member-verifications/{token}`

管理：
- GET `/admin/membership/applications`
- GET `/admin/membership/applications/{id}`
- POST `/admin/membership/applications/{id}/approve`
- POST `/admin/membership/applications/{id}/reject`

审核列表可按状态查询，只返回简要信息。仅有审核权限的账号可查询单份申请详情，包含申请姓名、昵称与申请说明，不再返回学号、院系或手机号。审核可提交不超过 500 字的 `comment`，随通知发给申请人。成员身份码有效期 60 秒；成员资格失效后，旧码不会因恢复资格而重新有效。身份展示以审核通过的资料为准。

## 6. 组织职务

- GET `/organization/roles`
- GET `/members/{userId}/roles`
- GET `/admin/members?query=&page=1`
- PUT `/admin/members/{userId}/roles`
- GET `/admin/members/{userId}/role-options`（返回当前唯一职务 `roles` 和该成员可选职务 `assignableRoles`）
- POST `/admin/members/{userId}/remove`（管理人员移除普通正式成员，必须提交 `reason`；不删除账号、历史赛果或积分）
- POST `/admin/members/{userId}/restore`（会长或指导老师恢复失效成员，必须提交 `reason`；不恢复管理职务、不重置积分）

成员名单仅有审核权限的管理人员可查，按姓名、昵称或成员编号搜索，每页 30 条。只返回有效正式成员的基本身份和当前职务，不返回申请资料。成员可读自己的职务，查询其他成员职务须有审核权限。

职务调整按当前操作者、目标现职和新职务校验，见《权限设计》。目标必须是正常账号且为有效正式成员。请求体：`{"roles":["MINISTER"],"expectedRoles":["MEMBER"],"reason":"负责赛事组织"}`。每个数组有且仅有一项，分别表示新职务和开始编辑时的职务。越权返回 403；职务已变更时可返回 409 `MEMBER_ROLE_CONFLICT`。交接会长或指导老师时，原任者自动改为副会长。名单中的 `canEditRole` 和 `canRestoreMembers` 分别控制职务调整与成员恢复入口。

## 7. 比赛

公开：
- GET `/competitions`
- GET `/competitions/{id}`
- GET `/competitions/{id}/schedule`
- GET `/competitions/{id}/bracket`

赛程和淘汰赛签表的 `player_a_name`、`player_b_name` 为选手公开昵称，不包含考试报名姓名或学号。空选手位置只有在 `result_type=BYE` 时表示轮空，否则表示对手尚未确定。
- GET `/competitions/{id}/groups`
- GET `/competitions/{id}/group-standings`（服务器计算排名；并列待裁定不分配不同名次）

管理：
- GET `/admin/competitions`（包括草稿；仅有赛事管理权限的账号可查）
- GET `/admin/competitions/{id}`（包括草稿）
- POST `/admin/competitions`
- PUT `/admin/competitions/{id}`（提交管理详情返回的 `version`；未提供返回 400 `COMPETITION_VERSION_REQUIRED`，过期返回 409 `COMPETITION_VERSION_CONFLICT`。重新核对最新资料后再保存。）
- POST `/admin/competitions/{id}/publish`
- POST `/admin/competitions/{id}/close-registration`
- POST `/admin/competitions/{id}/arrange`
- GET `/admin/competitions/{id}/arrangement-preview?seed=&groupCount=&method=`（确认可携带预览返回的 `fingerprint`）
- POST `/admin/competitions/{id}/start`（管理人员手动开赛；已编排赛事到计划时间会自动开赛，无需调用）
- POST `/admin/competitions/{id}/enter-result-confirming`（单淘汰决赛及其他必打场次完成后自动进入；小组赛保留此入口，已进入时重复调用不改变状态）
- GET `/admin/competitions/{id}/result-preview`（只读：赛果与预计积分，不写入积分流水）
- POST `/admin/competitions/{id}/finalize`
- POST `/admin/competitions/{id}/cancel`（可附 `reason`；已报名球友接收站内通知）
- PUT `/admin/competitions/{id}/groups/{groupId}/tie-break`（提交同一并列名次的全部 `orderedUserIds` 和 `reason`）
- GET `/admin/competitions/{id}/exam-results`（已完成的考试赛；仅具备赛事管理权限的创建者或指导老师可下载 XLSX）


## 8. 比赛报名

- POST `/competitions/{id}/entries`

考试赛报名须提交 `{"realName":"姓名","studentNumber":"学号"}`。资料随该赛事的报名保存，不出现在公开接口；普通赛事不保存此类报名字段。
- 满员报名返回 `409 COMPETITION_FULL`；管理员审核批准时名额已满返回 `422 COMPETITION_FULL`，两者以 HTTP 状态区分。
- 当前用户已有未取消的报名记录（`PENDING` / `APPROVED` / `REJECTED`）时，无论赛事是否满员均返回 `409 COMPETITION_ALREADY_REGISTERED`。
- GET `/competitions/{id}/entries/me`
- DELETE `/competitions/{id}/entries/me`
- GET `/admin/competitions/{id}/entries`
- POST `/admin/competition-entries/{entryId}/approve`
- POST `/admin/competition-entries/{entryId}/reject`

## 9. 单场比赛

- GET `/matches/{id}`（包括 `competition_status` 与赛事计划时间 `competition_start_time`）
- POST `/admin/matches/{id}/start`（兼容显式标记在打，不是正常录分前置条件）
- PUT `/matches/{id}/score`（仅本场两名选手；示例 `{"version":0,"aGames":4,"bGames":0}`。`aGames`、`bGames` 对应赛程 A、B；可附完整的 `games`，每局为 `{ "a": 11, "b": 5 }`。）
- PUT `/admin/matches/{id}/score`（管理人员代录；兼容只给 `games` 推算大比分的旧请求）
- POST `/admin/matches/{id}/walkover`
- POST `/admin/matches/{id}/retirement`
- PUT `/admin/matches/{id}/correct-score`（提交 `version`、新比分与 `reason`；赛事进行中或待最终确认时可用。若更换胜者不得影响已经开打的后续场次；保留审计记录）

正常录分要求赛事进行中、双方已确定、场次尚未产生赛果；先提交成功者生效，淘汰赛胜者写入下一场。未开赛弃权和开赛后退赛都提交 `version`、`loserUserId` 与 `reason`。未在系统内标记开打时，管理人员登记退赛须明确提交 `startedOnCourt: true`；可附上已完成的 `games`，默认允许计入积分，可用 `ratingEligible: false` 明确排除。未开赛弃权不可填写局分且永不计积分。

比分更新必须提交 `version`。

版本冲突：
- HTTP 409
- `MATCH_VERSION_CONFLICT`

## 10. 积分

- GET `/ratings/leaderboard`
- GET `/ratings/leaderboard/paged?page=1&query=`（每页 20 条；搜索保留原榜单排名）
- GET `/ratings/me`
- GET `/ratings/me/history`
- GET `/ratings/users/{userId}`
- GET `/ratings/users/{userId}/history`

## 11. 公告

- GET `/announcements`
- GET `/announcements/{id}`
- GET `/admin/announcements`
- POST `/admin/announcements`
- PUT `/admin/announcements/{id}`
- PUT `/admin/announcements/{id}/pin`（`{"pinned":true}` 或 false；不改变可见范围）
- DELETE `/admin/announcements/{id}`

## 12. 约球

- GET `/play-posts`
- GET `/play-posts/{id}`
- POST `/play-posts`
- PUT `/play-posts/{id}`
- DELETE `/play-posts/{id}`（发起人取消未开始约球，保留已取消状态）
- POST `/play-posts/{id}/participants`
- DELETE `/play-posts/{id}/participants/me`
- GET `/play-posts/{id}/participants`（仅发起人）

公开列表不返回联系方式；约球详情仅发起人与当前参与者可见联系方式。

## 13. 二手信息

- GET `/market-posts`
- GET `/market-posts/{id}`
- POST `/market-posts`
- PUT `/market-posts/{id}`
- DELETE `/market-posts/{id}`（发布者下架，历史记录保留）
- POST `/market-posts/{id}/mark-sold`
- POST `/market-posts/{id}/relist`（仅发布者可重上架已下架且未售出的信息）

公开列表不返回联系方式，登录后可从可见商品的详情获取。

V1 不存在支付、订单、退款 API。

## 14. 通知

- GET `/notifications`
- POST `/notifications/{id}/read`
- POST `/notifications/read-all`

## 15. 图片

- POST `/files/images`（已登录；multipart 的 `file` 字段）
- GET `/public/market-images/{id}`（仅在公开、可显示商品引用该图时可读）

限制：
- jpeg / png / webp
- 单图上限 4 MB，校验文件格式；商品写入时用 `imageId` 引用本人上传的图片。

论坛举报记录：GET `/forum/reports/me?page=1&size=20` 仅返回本人记录；原帖被隐藏后仍可查看处理结果。
- 服务端验证 MIME、文件魔数和大小

## 16. 分页

请求：
- page
- size

约束：
`1 <= size <= 100`

返回：
```json
{
  "items": [],
  "page": 1,
  "size": 20,
  "total": 123,
  "pages": 7
}
```

## 17. 错误码

至少：
- AUTH_INVALID_CREDENTIALS
- AUTH_TOKEN_EXPIRED
- AUTH_ACCOUNT_DISABLED
- USER_NOT_FOUND
- MEMBERSHIP_ALREADY_ACTIVE
- MEMBERSHIP_APPLICATION_EXISTS
- MEMBERSHIP_APPLICATION_NOT_FOUND
- MEMBERSHIP_APPLICATION_ALREADY_REVIEWED
- PERMISSION_DENIED
- COMPETITION_NOT_FOUND
- COMPETITION_INVALID_STATE
- COMPETITION_REGISTRATION_CLOSED
- COMPETITION_FULL
- COMPETITION_CAPACITY_BELOW_ENTRIES
- COMPETITION_ALREADY_REGISTERED
- COMPETITION_INSUFFICIENT_PARTICIPANTS
- COMPETITION_ALREADY_FINALIZED
- ENTRY_NOT_FOUND
- MATCH_NOT_FOUND
- MATCH_INVALID_STATE
- MATCH_INVALID_SCORE
- MATCH_VERSION_CONFLICT
- RATING_ACCOUNT_NOT_FOUND
- RATING_ALREADY_SETTLED
- PLAY_POST_FULL
- PLAY_POST_NOT_OPEN
- PLAY_ALREADY_JOINED
- MARKET_POST_NOT_FOUND
- MARKET_POST_NOT_OWNER
- QR_TOKEN_INVALID
- QR_TOKEN_EXPIRED
- VALIDATION_ERROR
- INTERNAL_ERROR

前端业务逻辑判断 `code`，不得依赖中文 message。
