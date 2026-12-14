# Sprint 5：PR 后端回归与 H5 构建检查

## 任务归属

| 项 | 内容 |
|---|---|
| 负责人 | 肖俊 |
| 用户故事 | 作为团队开发者，我希望在合并前看到检查结果，以便及时发现构建错误 |
| 开发任务（P1，TO DO） | 为 PR 增加后端回归和 H5 构建检查，复用现有项目命令 |
| 测试任务（P1，TO DO） | 验证正常提交能通过，测试或构建失败时 PR 能看到失败结果 |
| 开发分支 | `codex/sprint5-xiaojun-pr-check` |
| PR | `base = main`，`head = codex/sprint5-xiaojun-pr-check` |

## 现状核对（动手前）

- 最新 `main`（`2615081`）的 `.github/` 目录不存在，仓库没有任何 GitHub Actions 工作流；开放 PR 为 0，仓库内没有与本任务相关的 issue 或 PR。属于真实缺口。
- 项目已有可复用命令：后端 `backend/mvnw.cmd test`（Maven Wrapper 3.9.12），前端 `frontend/package.json` 的 `build:h5`（`uni build -p h5`），类型检查 `npx tsc --noEmit -p tsconfig.json`。
- 后端集成测试依赖 PostgreSQL 与 Redis，版本和库名由根目录 `compose.yaml`（`postgres:17-alpine`、`redis:7-alpine`、`opensource_pingpong_dev`）与 `backend/src/test/resources/application-test.yml` 约定。
- `AGENTS.md` 要求不改比赛、积分、权限规则，不改已执行 Flyway Migration。本任务仅在 `.github/`、`.scripts/`、`docs/` 增加文件，不触碰上述业务内容。

## 交付文件

| 文件 | 作用 |
|---|---|
| `.github/workflows/pr-checks.yml` | PR 检查工作流：面向 `main` 的 PR 触发，两个 job（后端回归、H5 构建） |
| `scripts/pr-checks.test.mjs` | 契约测试：校验工作流触发条件、job、命令、服务版本、无硬编码密钥 |
| `docs/SPRINT5_PR_CHECKS.md` | 本文：设计、命令来源、验证记录与已知限制 |

## 工作流设计

- **触发**：`pull_request` 且 base 为 `main`，类型 `opened / synchronize / reopened / ready_for_review`；草稿 PR 也检查，保证任何待合并代码都有结果。
- **去重**：`concurrency` 按 PR 编号分组，`cancel-in-progress: true`，同一 PR 多次推送只跑最新一次。
- **后端回归 job（backend-tests）**：
  - `services` 启动 `postgres:17-alpine` 与 `redis:7-alpine`，带健康检查，版本与 `compose.yaml` 一致。
  - 环境变量 `SPRING_DATASOURCE_*`、`SPRING_DATA_REDIS_*` 与 `application-test.yml` 默认值对齐，无需改测试配置。
  - 用 JDK 21（Temurin），与 `pom.xml` 的 `java.version=21` 一致。
  - 执行命令（工作目录 `backend`）：
    ```
    java -Dmaven.multiModuleProjectDirectory="$GITHUB_WORKSPACE/backend" \
      -classpath ".mvn/wrapper/maven-wrapper.jar" \
      org.apache.maven.wrapper.MavenWrapperMain -B -ntp test
    ```
    该命令直接调用仓库自带 Maven Wrapper jar，与本地 `mvnw.cmd test` 使用同一 Maven 3.9.12；因 Linux 无 `mvnw.cmd`，用 wrapper jar 等价调用，避免系统 Maven 版本漂移。
- **H5 构建 job（h5-build）**：Node 20 + `npm ci`（锁文件 `frontend/package-lock.json`，lockfileVersion 3）+ `npm run build:h5`。

### 为什么 H5 检查不含 `tsc --noEmit`

当前 `main` 的 `frontend/src/stores/app.ts` 中 `Post` 类型存在两处 `visibility` 字段声明（第 150 行 `visibility?: string`、第 163 行 `visibility?: 'PUBLIC' | 'MEMBERS_ONLY'`），导致 `npx tsc --noEmit` 报 `TS2300 Duplicate identifier`。该问题在 `main` 上已存在，与本任务无关。若把它加入 PR 检查，会使所有正常提交都失败，违反「正常提交能通过」。因此本次 H5 检查只用项目现有的 `npm run build:h5`（已验证通过）；类型错误的修复应作为独立缺陷另行处理。

## 验证记录

本机环境：Windows 11 / Java 21 (Temurin 21.0.12) / Node 22.23.4。本机未安装 PostgreSQL、Redis 与 Docker，故依赖真实数据库的全量集成测试无法在本地完整复现；CI 通过 `services` 提供依赖，命令等价性与失败语义在本地实测。

| 验证项 | 命令 | 结果 |
|---|---|---|
| 工作流 YAML 语法与结构 | `yaml` 解析器解析 `.github/workflows/pr-checks.yml` | PASS：解析成功，jobs=backend-tests/h5-build，触发分支 main |
| 工作流契约测试 | `node --test scripts/pr-checks.test.mjs` | PASS：6 tests / 6 pass / 0 fail |
| 后端 wrapper 命令（正常路径） | `java ... MavenWrapperMain -B -ntp test -Dtest=ApiExceptionHandlerTest` | PASS：Tests run 5, Failures 0, Errors 0；BUILD SUCCESS；exit 0 |
| 后端失败传播（负向对照） | 同上，`-Dtest=NoSuchTestClass` | PASS：BUILD FAILURE；exit 1（CI 将标红 job） |
| H5 构建（正常路径） | `npm run build:h5` | PASS：DONE Build complete；exit 0 |
| 类型检查现状（说明用，不作为检查项） | `npx tsc --noEmit -p tsconfig.json` | 已知失败：`app.ts` 既有 `visibility` 重复声明，exit 2；未纳入 PR 检查 |

## 失败可见性说明

- 后端测试或 H5 构建任一失败，对应 job 的 shell 命令返回非零退出码，GitHub Actions 将 job 标记为 failure，并在 PR 的 Checks 面板和提交状态中显示失败结果；`concurrency` 保证显示的是最新一次推送的结果。
- 未使用 `continue-on-error` 或基于草稿的条件跳过，避免失败被隐藏。

## 未完成 / 未验证

- 依赖 PostgreSQL 17 与 Redis 7 的全量后端集成测试未在本机运行（本机无相应服务与 Docker），需在 CI 的 `services` 环境中执行确认；本次已在本地验证 wrapper 命令与退出码语义，且所用镜像、环境变量与项目既有 `compose.yaml` / `application-test.yml` 完全一致。
- `frontend/src/stores/app.ts` 的既有 `visibility` 重复声明未在本 PR 修复（超出本任务范围），故未纳入 H5 检查项。

## 安全与边界

- 未包含任何 Token、密码或本地配置：数据库口令为 `compose.yaml` 中的本地开发默认值，JWT 等密钥沿用 `application-test.yml` 默认，工作流不含 `secrets` 硬编码。
- 未修改任何 Java 业务代码、Flyway Migration、比赛 / 积分 / 权限规则、前端页面或依赖版本。
