import assert from 'node:assert/strict'
import test from 'node:test'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, resolve } from 'node:path'

const here = dirname(fileURLToPath(import.meta.url))
const workflowPath = resolve(here, '..', '.github', 'workflows', 'pr-checks.yml')
const workflow = readFileSync(workflowPath, 'utf8')

test('工作流在面向 main 的 PR 上触发', () => {
  assert.match(workflow, /name:\s*PR Checks/)
  assert.match(workflow, /pull_request:/)
  assert.match(workflow, /branches:\s*\[main\]/)
  for (const t of ['opened', 'synchronize', 'reopened', 'ready_for_review']) {
    assert.match(workflow, new RegExp(t), `缺少触发类型 ${t}`)
  }
})

test('包含后端回归测试 job', () => {
  assert.match(workflow, /backend-tests:/)
  assert.match(workflow, /name:\s*后端回归测试/)
  // 复用仓库自带 Maven Wrapper，而非系统 Maven，避免版本漂移。
  assert.match(workflow, /maven-wrapper\.jar/)
  assert.match(workflow, /MavenWrapperMain/)
  assert.match(workflow, /-B\s+-ntp\s+test/)
  assert.match(workflow, /java-version:\s*['"]?21/)
})

test('后端 job 提供 PostgreSQL 17 与 Redis 7 服务', () => {
  assert.match(workflow, /image:\s*postgres:17-alpine/)
  assert.match(workflow, /image:\s*redis:7-alpine/)
  // 数据源与本地测试配置 application-test.yml 对齐。
  assert.match(workflow, /POSTGRES_DB:\s*opensource_pingpong_dev/)
  assert.match(workflow, /SPRING_DATASOURCE_URL:\s*jdbc:postgresql:\/\/127\.0\.0\.1:5432\/opensource_pingpong_dev/)
  assert.match(workflow, /SPRING_DATA_REDIS_HOST:\s*127\.0\.0\.1/)
  // 健康检查保证测试启动前依赖已就绪，避免偶发连接失败造成的假失败。
  assert.match(workflow, /pg_isready/)
  assert.match(workflow, /redis-cli ping/)
})

test('包含 H5 构建检查 job', () => {
  assert.match(workflow, /h5-build:/)
  assert.match(workflow, /name:\s*H5 构建检查/)
  assert.match(workflow, /node-version:\s*['"]?20/)
  assert.match(workflow, /cache-dependency-path:\s*frontend\/package-lock\.json/)
  assert.match(workflow, /npm ci/)
  assert.match(workflow, /npm run build:h5/)
  // 不引入 tsc --noEmit：当前 main 存在既有类型错误，会让无关 PR 假失败。
  assert.doesNotMatch(workflow, /npx tsc --noEmit/)
})

test('两个 job 都在 main 的 PR 检查中运行且未设置跳过', () => {
  // 未使用 pull_request 的 draft 跳过、条件跳过等会让检查缺失的写法。
  assert.doesNotMatch(workflow, /if:\s*github\.event\.pull_request\.draft/)
  assert.doesNotMatch(workflow, /continue-on-error:\s*true/)
  // 同一 PR 去重，保证最新提交总会触发检查。
  assert.match(workflow, /concurrency:/)
  assert.match(workflow, /cancel-in-progress:\s*true/)
})

test('工作流不包含硬编码令牌或密钥', () => {
  assert.doesNotMatch(workflow, /ghp_[A-Za-z0-9]{20,}/)
  assert.doesNotMatch(workflow, /secrets:\s*BUILD_TOKEN/)
  // 数据库口令与本地开发默认值一致，不是私有凭据。
  assert.match(workflow, /POSTGRES_PASSWORD:\s*pingpong_local_dev/)
})
