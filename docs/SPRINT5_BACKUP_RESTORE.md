# Sprint 5：PostgreSQL 备份与隔离库恢复演练

## 任务归属

| 项 | 内容 |
|---|---|
| 负责人 | 罗锐 |
| 用户故事 | 作为维护人员，我希望验证备份能恢复，以便上线出问题时保留业务数据 |
| 开发任务（P1，TO DO） | 增加 PostgreSQL 备份及恢复到隔离库的脚本，不覆盖生产库 |
| 测试任务（P1，TO DO） | 在隔离库恢复一次，核对 Flyway 版本及赛事、积分记录数量 |
| 开发分支 | `codex/sprint5-luorui-backup-restore` |
| PR | `base = main`，`head = codex/sprint5-luorui-backup-restore` |

## 现状核对（动手前）

- 最新 `main` 的 `scripts/` 下已有 17 个验证脚本，但**没有任何**备份 / 恢复脚本；`docs/` 无备份恢复文档；仓库内搜索「备份 / pg_dump / pg_restore」的 issue 与 PR 为 0 条。属于真实缺口，需要新增实现，不重复造轮子。
- `docs/IMPLEMENTATION_SPEC.md` 第 19 节「Phase 11：最终验收」把「数据库备份恢复演练」列为 Gate；本交付把该 Gate 固化为可重复执行的脚本与测试。
- `AGENTS.md` 要求：开始实现前先阅读 `docs/README.md` 与 `docs/IMPLEMENTATION_SPEC.md`；已执行 Migration 不得重写，只能新增。本任务不新增 Migration、不改任何业务规则。
- 复用既有约定：`scripts/` 下 PowerShell 脚本、连接参数从 `backend/.env.local` 读取（与 `scripts/verify-hardening-local.ps1` 一致）、`docs/` 下 Markdown 文档。`compose.yaml` 说明 PostgreSQL 服务与 `POSTGRES_*` 变量。

## 交付文件

| 文件 | 作用 |
|---|---|
| `scripts/backup-restore.ps1` | `Backup` / `Restore` / `Verify` / `Doctor` 四个动作，含安全约束与核对逻辑 |
| `scripts/backup-restore.test.mjs` | 契约测试：安全拒绝、计划输出、报告结构；不需要 PostgreSQL 即可运行 |
| `docs/SPRINT5_BACKUP_RESTORE.md` | 本文：规格、用法、约束、验收记录 |

不新增后端接口、前端页面、Flyway Migration 或依赖；不修改比赛、积分、权限规则。

## 安全约束（对应「不覆盖生产库」）

1. **隔离库命名**：目标库必须匹配 `^restore_verify_[a-z0-9_]{6,40}$`，且不等于源库，且不含 `prod / production / live / main / master / template / postgres` 等保护词。`opensource_pingpong_dev`、`postgres`、`template1`、含大写或分号的名字都会被 `REFUSED`。
2. **只允许本机**：`-DbHost` 仅允许 `127.0.0.1` / `localhost` / `::1`；拒绝远程地址，避免误连生产实例。
3. **绝不覆盖已有库**：恢复前检查 `pg_database`，目标库已存在立即失败；不使用 `pg_restore --clean`；`drop database` 之前再次执行隔离名校验，且只针对本次创建的目标库。
4. **不改写迁移**：恢复后不运行 Flyway migrate，不改 `backend/src/main/resources/db/migration/` 下任何文件，只读取 `flyway_schema_history` 做版本核对。
5. **凭证不落地**：密码只从 `backend/.env.local` 或环境变量读取，经 `PGPASSWORD` 传给客户端；不打印、不写入 manifest / 报告、不进版本库。`.env.local` 已在 `.gitignore` 中。
6. **产物隔离**：备份 dump 与报告默认写入系统临时目录（可 `-OutputDir` / `-ReportPath` 覆盖），不提交进仓库；`-DryRun` 不创建任何备份文件、不连接数据库。

## 核对项（对应测试任务）

| 核对项 | 取值 | 说明 |
|---|---|---|
| Flyway 版本串 | `select version \|\| ':' \|\| success ... order by installed_rank` | 恢复前后逐字一致，含 `success` 全为 true，确认迁移历史完整 |
| 赛事记录数 | `select count(*) from competitions` | 赛事主表行数 |
| 积分记录数 | `select count(*) from rating_ledger` | 积分流水（逐场积分记录） |
| 积分账户数 | `select count(*) from rating_accounts` | 积分账户，附加核对 |

`Backup` 时把上述基线写入 `<dump>.manifest.json`（含 dump 的 SHA-256）；`Restore` / `Verify` 在隔离库上重新采集并逐项比对，任一不一致即报告 `FAIL` 并以非零退出码结束。

## 使用方法

前置：本机可用 `psql` / `pg_dump` / `pg_restore`（同版本，PostgreSQL 17+）；`backend/.env.local` 配置 `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD`（不要提交）。也可用 `-PsqlPath` / `-PgDumpPath` / `-PgRestorePath` 显式指定工具，或设置 `PG_BIN_DIR`。

```powershell
# 0) 自检：不连库、不需要工具
powershell -ExecutionPolicy Bypass -File scripts\backup-restore.ps1 -Action Doctor -DryRun

# 1) 仅备份（只读源库）
powershell -ExecutionPolicy Bypass -File scripts\backup-restore.ps1 -Action Backup `
  -EnvFile backend\.env.local -SourceDatabase opensource_pingpong_dev -DbPort 5432 `
  -OutputDir "$env:TEMP\opensource-pingpong-backups"

# 2) 仅恢复到隔离库（使用已有的 dump + manifest）
powershell -ExecutionPolicy Bypass -File scripts\backup-restore.ps1 -Action Restore `
  -EnvFile backend\.env.local -BackupFile "$env:TEMP\opensource-pingpong-backups\xxx.dump" `
  -TargetDatabase restore_verify_20261208_0001

# 3) 完整演练：备份 -> 新建隔离库 -> 恢复 -> 核对 -> 清理
powershell -ExecutionPolicy Bypass -File scripts\backup-restore.ps1 -Action Verify `
  -EnvFile backend\.env.local -DbPort 5432 -ReportPath "$env:TEMP\restore-report.json"

# 4) 契约测试（无需 PostgreSQL）
node --test scripts\backup-restore.test.mjs
```

需要人工复核恢复结果时加 `-KeepIsolatedDb`，脚本会保留隔离库并跳过清理。所有动作都可以加 `-DryRun` 只打印计划。

## 演练与验收记录

### 环境

- 本机 Windows（Git Bash + Windows PowerShell 5.1），**没有** Docker，也没有系统安装的 PostgreSQL 客户端。
- 为完成测试任务，临时启用 PostgreSQL 17.5 服务端 + 17.6 客户端便携实例，仅监听 `127.0.0.1:55432`，数据目录 `C:\temp\pgdata-sprint5`；演练结束后停止实例并删除数据目录。该实例与所有备份产物都在仓库外，不进 PR。
- 源库 `opensource_pingpong_dev` 用仓库现有 `V1~V21` 的 19 个 Flyway SQL 从零建表（27 张表），再写入演练样本：Flyway 历史 19 条、赛事 3 条、积分流水 5 条、积分账户 2 条。样本仅用于验证「备份可恢复」，不含真实凭证或生产数据。

### 执行的命令

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\backup-restore.ps1 -Action Verify `
  -DbHost 127.0.0.1 -DbPort 55432 -SourceDatabase opensource_pingpong_dev -DbUser sprint5 `
  -TargetDatabase restore_verify_sprint5_0001 `
  -PsqlPath <PG_BIN>\psql.exe -PgDumpPath <PG_BIN>\pg_dump.exe -PgRestorePath <PG_BIN>\pg_restore.exe `
  -OutputDir C:\temp\sprint5-backups -ReportPath C:\temp\sprint5-restore-report.json

node --test scripts\backup-restore.test.mjs
```

### 结果

| 检查 | 实际输出 | 结果 |
|---|---|---|
| 脚本语法 | `Parser::ParseFile` → `SYNTAX_OK` | PASS |
| 契约测试 | `node --test scripts/backup-restore.test.mjs` → 5 tests / 5 pass / 0 fail | PASS |
| 完整恢复演练 | `Verify` → `Result: PASS`，`EXIT_CODE=0` | PASS |
| Flyway 版本串 | 恢复前后均为 `V1:true,...,V21:true`（19 条，缺 V9/V10 与仓库文件一致） | PASS |
| 赛事记录数 | `competitions` expected=3 actual=3 | PASS |
| 积分记录数 | `rating_ledger` expected=5 actual=5；`rating_accounts` expected=2 actual=2 | PASS |
| 不覆盖生产库 | `-TargetDatabase opensource_pingpong_dev` → `REFUSED`，退出码 1；源库计数仍为 `3\|5\|2` | PASS |
| 拒绝覆盖已有库 | 首次 `Restore -KeepIsolatedDb` → PASS；同库再次 `Restore` → `REFUSED: ... already exists`，退出码 1 | PASS |
| 隔离库清理 | 演练后 `select count(*) from pg_database where datname like 'restore_verify_%'` → 0（保留库已手动 drop） | PASS |
| 备份产物 | 生成 66KB `.dump` 与 `.manifest.json`（含 dump SHA-256），仅位于系统临时目录 | PASS |

演练报告 JSON 关键字段：`owner=罗锐`、`action=Verify`、`dryRun=false`、`result=PASS`、`diffs=[]`、目标 `restore_verify_sprint5_0001`，四项 `checks` 的 expected/actual 完全一致。脚本还输出了 `Restore check ...` 四项逐条比对日志，均可复现。

### 未执行 / 未验证

- **未对真实生产库执行备份**：本机无生产数据，也不应把生产数据复制到临时目录；脚本在真实库上的行为需维护人员在维护窗口按上述命令复跑。
- 演练源库是本机临时实例（真实迁移 DDL + 构造样本数据），不是线上快照；验证的是「备份 → 隔离库恢复 → 核对」链路，**未验证**生产数据量下的耗时、磁盘占用与备份保留策略。
- 改动仅新增 `scripts/*.ps1`、`scripts/*.test.mjs` 与 `docs/*.md`，未改动任何后端 Java、前端、Flyway Migration 或构建配置，因此**未运行** `backend\mvnw.cmd test` 与 `npm run build:h5`（与本次改动范围无关，不标记为通过）。
- 本机 git 协议不可用（直连 TLS 失败、代理返回 502），分支与提交通过 GitHub API 完成；分支确实创建于 `origin/main` 的最新提交，PR diff 可正常评审。

## 未完成 / 边界说明

- 脚本负责「本机 / 维护机上的备份 + 隔离库恢复演练」，不做定时调度、异地存储、加密与保留策略；备份文件由维护人员自行归档。
- 恢复目标是与源库同实例（或 `-TargetPort` 指定的另一本机实例）上的**新库**；脚本不负责把恢复结果切换回生产流量。
- 真实生产库的备份应在维护窗口执行；演练可用开发库或临时实例，避免把生产数据复制到未受控目录。
