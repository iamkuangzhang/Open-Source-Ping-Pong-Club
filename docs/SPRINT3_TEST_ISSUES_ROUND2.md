# Sprint 3 软件测试缺陷报告（第二轮）

> 负责人：肖俊（xiaojun0204） ｜ 生成时间：2026-12-02 ｜ 方式：实际执行测试后记录缺陷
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

1. HTTP 接口黑盒测试：`curl` 直连后端，覆盖权限、状态流转、边界值与业务语义。
2. 构建测试：`npm run build:h5`，收集编译告警。
3. 配置一致性核对：对照 `compose.yaml`、`.env.example`、`README.md` 与本地启动脚本。
4. 前后端状态流核对：对照接口返回语义与前端消费字段。

---

## 三、缺陷清单（3 项，均已实测复现）

### ISSUE-R2-01 ｜ P2 ｜ 构建产生 13 条 Dart Sass legacy-js-api 弃用告警

- **测试类型**：构建测试
- **复现命令**：`cd frontend && npm run build:h5`
- **实际结果**：输出 13 条 `DEPRECATION WARNING [legacy-js-api]: The legacy JS API is deprecated and will be removed in Dart Sass 2.0.0.`
- **根因**：项目使用 Dart Sass 的 legacy JS API，未显式声明现代 API；uni-app 编译器间接调用旧接口。
- **影响**：Dart Sass 2.0 移除旧 API 后构建将失败；当前构建日志被告警淹没，真实错误不易识别。
- **建议修复**：在构建配置中显式指定 `api: 'modern-compiler'`，或升级 uni-app 编译器版本以使用现代 Sass API。

### ISSUE-R2-02 ｜ P2 ｜ 数据库配置库名不一致，新用户按文档无法启动

- **测试类型**：配置一致性核对 + 启动验证
- **复现**：对照以下文件的默认库名：
  - `compose.yaml`：`POSTGRES_DB: ${POSTGRES_DB:-opensource_pingpong}`
  - `.env.example`：`SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/opensource_pingpong`
  - `README.md`：`jdbc:postgresql://127.0.0.1:5432/opensource_pingpong_dev`
  - `scripts/run-phase0-local.ps1`：连接 `opensource_pingpong_dev`
- **实际结果**：容器/.env 使用 `opensource_pingpong`，文档/脚本使用 `opensource_pingpong_dev`，两者不一致；`run-phase0-local.ps1` 只对已有角色执行 `ALTER ROLE opensource_pingpong PASSWORD ...`，不创建角色与数据库。
- **影响**：新开发者按 `.env.example` 或 `compose.yaml` 启动会连接不存在的库，Flyway 迁移无法执行；按 README 手动配置则与容器默认值冲突。
- **建议修复**：统一所有配置中的库名为一个值（例如 `opensource_pingpong_dev`），并让本地脚本在不存在时创建角色与数据库；`compose.yaml` 与 `.env.example` 同步该默认值。

### ISSUE-R2-03 ｜ P2 ｜ 名单满员提示语义与后端校验不一致（US-22）

- **测试类型**：HTTP 接口黑盒测试 + 前后端状态流核对
- **复现命令**：
  1. 创建上限 2 人、需审核的赛事并发布；
  2. 两名用户报名，此时名单为 `2 PENDING / 0 APPROVED`；
  3. 第三名用户报名。
- **实际结果**：后端对第三人返回 `409 COMPETITION_FULL`，说明后端按「PENDING + APPROVED 总数」判定满员；而 `frontend/src/pages/competition/entries.vue` 的 `quotaWarning` 与通过按钮禁用条件仅基于 `approved`（已通过人数），此时显示 `0 / 2`，不提示满员，管理员仍认为可以审核。
- **根因**：前后端对「参赛名额」的定义不同——后端报名即占位，前端只统计审核通过者。
- **影响**：管理员在名单页看到的人数与后端实际占位不一致，可能误判可审核名额；验收标准「已批准人数与赛事人数一致」在满员场景下缺乏明确反馈。
- **建议修复**：统一口径——若报名即占位，则前端统计 `PENDING + APPROVED` 并展示待审核占位；若仅通过者占位，则后端改为仅按 APPROVED 判定满员。两种方案择一并在接口文档中明确。

---

## 四、已通过的测试（对照组）

| 测试 | 结果 |
| --- | --- |
| `./mvnw.cmd test` | 131 run / 0 fail / 0 skipped（第二轮修复后） |
| `npx tsc --noEmit -p tsconfig.json` | 0 错误 |
| `npm run build:h5` | 构建成功（告警见 ISSUE-R2-01） |
| 举报接口权限 / 状态流转 | 403、404、409、隐藏后详情 404 均符合预期 |
| 分页边界 `size=0`、`page=-1` | 均返回 422 `VALIDATION_ERROR` |
| US-22 人数一致性闭环 | 2 人报名 → 2 人通过 → 关闭报名成功，人数一致 |

> 记录原则：仅收录「已执行测试、有实际输出」并经复现确认的问题，每项缺陷均给出复现命令与证据位置，便于独立验证。
