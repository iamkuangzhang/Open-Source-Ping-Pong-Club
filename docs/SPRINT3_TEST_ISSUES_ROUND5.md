# Sprint 3 软件测试缺陷报告（第五轮）

> 负责人：肖俊（xiaojun0204） ｜ 生成时间：2026-12-05 ｜ 方式：实际执行测试后记录缺陷
> 本报告记录 3 项经实测复现的缺陷，每项含测试类型、复现命令、实际结果、根因、影响与修复建议。

## 一、测试环境

| 项 | 版本 / 配置 |
| --- | --- |
| OS | Windows 11 |
| JDK | OpenJDK 21.0.12.1 |
| 数据库 | PostgreSQL 17.12（127.0.0.1:5432，`opensource_pingpong_dev`） |
| 缓存 | Redis 5.0（127.0.0.1:6379） |
| 后端 | Spring Boot 3.5.11，`http://127.0.0.1:8080`，health = UP |
| 前端 | uni-app / Vue 3 / Vite 5.2.8，`http://127.0.0.1:5176` |

## 二、测试方法

1. HTTP 接口黑盒测试：构造管理员 JWT 与真实普通用户账号，覆盖赛事状态与报名范围变更。
2. 状态流转核对：对照 `docs/IMPLEMENTATION_SPEC.md` 的状态机与 `docs/PERMISSIONS.md` 的报名范围语义。
3. HTTP 方法边界测试：对只支持单一方法的公开端点使用其他方法请求，观察错误码语义。

---

## 三、缺陷清单（3 项，均已实测复现）

| 报告编号 | GitHub Issue |
| --- | --- |
| ISSUE-R5-01 | #43 |
| ISSUE-R5-02 | #44 |
| ISSUE-R5-03 | #45 |

### ISSUE-R5-01 ｜ P1 ｜ 草稿状态赛事对匿名访客可见

- **测试类型**：HTTP 接口黑盒测试（状态边界 + 未授权访问）
- **复现步骤**：
  1. 管理员调用 `POST /api/v1/admin/competitions` 创建赛事，状态为 `DRAFT`；
  2. 不携带任何令牌调用 `GET /api/v1/competitions`；
  3. 不携带任何令牌调用 `GET /api/v1/competitions/{id}`。
- **实际结果**：
  - 匿名列表中出现该 `DRAFT` 赛事；
  - 匿名详情请求返回 `200 OK`，`status=DRAFT`，标题、项目、人数上限、地点等字段完整。
- **预期结果**：`DRAFT` 是未发布的草稿状态，按状态机 `DRAFT → REGISTRATION` 的语义，不应出现在公开列表与公开详情中；只有已发布赛事对匿名访客可见。
- **根因**：`CompetitionController.list()` 与 `detail()` 的 SQL 仅按 `id` 或创建时间查询，未过滤 `status`；而 `SecurityConfiguration` 将 `GET /api/v1/competitions/**` 全部设为 `permitAll`。
- **影响**：未发布的赛事安排、人数上限、场地信息提前泄露；草稿内容在管理员还在编辑时就可能被外部看到或传播。
- **建议修复**：公开列表与详情统一增加状态过滤（如 `status <> 'DRAFT'`），或引入显式的公开状态白名单；管理员接口保持可读取草稿。

### ISSUE-R5-02 ｜ P1 ｜ 报名范围改为 MEMBERS_ONLY 后已有非成员报名未被处理

- **测试类型**：HTTP 接口黑盒测试（业务规则变更一致性）
- **复现步骤**：
  1. 管理员创建 `scope=PUBLIC` 的赛事并发布，赛事进入 `REGISTRATION`；
  2. 普通用户（非正式成员）调用 `POST /api/v1/competitions/{id}/entries` 报名，返回 200；
  3. 管理员调用 `PUT /api/v1/admin/competitions/{id}`，将 `scope` 改为 `MEMBERS_ONLY`，返回 200；
  4. 管理员调用 `GET /api/v1/admin/competitions/{id}/entries` 查看名单；另一普通用户尝试报名。
- **实际结果**：
  - 步骤 3 修改成功，名单中该非成员报名仍然存在；
  - 另一普通用户报名返回 `403 PERMISSION_DENIED`；
  - 同一赛事中，先报名的非成员被保留，后报名的非成员被拒绝，规则不一致。
- **预期结果**：报名范围收紧为 `MEMBERS_ONLY` 时应拒绝变更，或明确处理已有非成员报名（移除/转为待审核），使名单与范围约束一致。
- **根因**：`CompetitionController.update()` 仅校验状态合法性与容量，不比较 `registration_scope` 变更前后对已有报名者的影响；`enter()` 只在报名发生时校验成员资格。
- **影响**：正式成员专属赛事中混入非成员参赛者，影响比赛资格与积分结算条件（积分赛要求双方均为有效正式成员）。
- **建议修复**：在 `update()` 中检测 `scope` 从 `PUBLIC` 变为 `MEMBERS_ONLY`，若存在非 ACTIVE 成员的报名则返回 422；或在同一事务中清理这些报名并记录审计日志。

### ISSUE-R5-03 ｜ P2 ｜ HTTP 方法不匹配返回 500 而非 405

- **测试类型**：HTTP 接口黑盒测试（错误语义）
- **复现命令**：
  - `GET /api/v1/auth/login`
  - `GET /api/v1/auth/register`
  - `PUT /api/v1/auth/login`
- **实际结果**：三者均返回 `HTTP 500` + `{"code":"INTERNAL_ERROR","message":"服务器内部错误"}`；同端点使用正确方法（POST）时返回正常业务响应。
- **预期结果**：请求方法与端点不匹配应返回 `405 METHOD_NOT_ALLOWED`，并给出明确错误码，避免客户端把调用错误当作服务端故障。
- **根因**：Spring 抛出 `HttpRequestMethodNotSupportedException`，`ApiExceptionHandler` 未声明对应 `@ExceptionHandler`，异常落入通用 `Exception` 兜底处理器变为 500。该异常与已修复的 `MethodArgumentTypeMismatchException` 属于不同异常类型。
- **影响**：客户端错误被计为服务端错误，污染监控与告警；调试时无法从响应判断是方法用错还是服务异常。
- **备注**：需认证端点（如 `POST /api/v1/competitions`）因安全过滤器先于方法匹配执行，会先返回 401，不在本缺陷范围内。
- **建议修复**：在 `ApiExceptionHandler` 增加 `@ExceptionHandler(HttpRequestMethodNotSupportedException.class)`，返回 405 与 `METHOD_NOT_ALLOWED` 错误码，并补充单元测试。

---

## 四、已通过的测试（对照组）

| 测试 | 结果 |
| --- | --- |
| `./mvnw.cmd test` | 140 run / 0 fail / 0 skipped |
| `npx tsc --noEmit -p tsconfig.json` | 0 错误 |
| `npm run build:h5` | 构建成功，Sass 告警 0 条 |
| 管理员创建赛事并发布 | 200，`DRAFT → REGISTRATION` 合法 |
| 普通用户报名 PUBLIC 赛事 | 200 `OK`，无重复报名 |
| 普通用户报名 MEMBERS_ONLY 赛事 | 403 `PERMISSION_DENIED`，拦截正确 |
| 非法枚举/类型参数（前轮缺陷） | 400 `INVALID_PARAMETER`，已修复 |
| 过期帖详情（前轮缺陷） | 404 `COMMUNITY_POST_NOT_FOUND`，已修复 |
| 编排预览与确认逐场一致（US-24） | 8 人/13 人含轮空/4 人循环三组集成测试通过 |

> 记录原则：仅收录「已执行测试、有实际输出」并经复现确认的问题，每项缺陷均给出复现命令与证据位置，便于独立验证。缺陷处理状态以对应 GitHub issue 为准。
