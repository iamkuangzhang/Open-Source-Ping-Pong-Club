// Sprint 5 / 罗锐
// 备份恢复脚本的契约测试：不依赖 PostgreSQL，可在任何开发者/CI 环境重复运行。
// 运行：node --test scripts/backup-restore.test.mjs
import assert from 'node:assert/strict'
import test from 'node:test'
import { spawnSync } from 'node:child_process'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const here = path.dirname(fileURLToPath(import.meta.url))
const ps1 = path.join(here, 'backup-restore.ps1')
const source = fs.readFileSync(ps1, 'utf8')
const isWindows = process.platform === 'win32'

function runPs(args) {
  return spawnSync(
    'powershell.exe',
    ['-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-File', ps1, ...args],
    { encoding: 'utf8', timeout: 120000 }
  )
}

function outputOf(result) {
  return `${result.stdout || ''}\n${result.stderr || ''}`
}

const maybeTest = isWindows ? test : test.skip

test('静态契约：隔离库命名规则与四张核对表', () => {
  assert.match(source, /\^restore_verify_\[a-z0-9_\]\{6,40\}\$/, '必须声明隔离库名正则')
  for (const table of ['flyway_schema_history', 'competitions', 'rating_ledger', 'rating_accounts']) {
    assert.ok(source.includes(table), `缺少核对表 ${table}`)
  }
  assert.match(source, /never targets a remote or production database/,
    '必须显式拒绝远程/生产实例')
  assert.match(source, /never overwrites an existing database/,
    '必须拒绝覆盖已存在的库')
  assert.match(source, /Assert-IsolatedTarget \$target/,
    'drop 之前必须再次确认目标库是隔离库')
  assert.match(source, /drop database if exists/, '必须清理本次创建的隔离库')
  assert.doesNotMatch(source, /--clean\b/, 'pg_restore 不得使用 --clean 破坏目标库对象')
  assert.doesNotMatch(source, /db\/migration/, '脚本不得改写已执行的 Flyway Migration')
  assert.doesNotMatch(source, /\$env:PGPASSWORD\s*=\s*['"][^'"]+['"]/,
    '不得硬编码数据库密码')
  assert.doesNotMatch(source, /Write-Output[^\n]*Password/i, '不得回显密码')
})

maybeTest('动态契约：非法/危险目标库名一律被拒绝', () => {
  const unsafe = [
    'opensource_pingpong_dev',
    'postgres',
    'template1',
    'opensource_pingpong_prod',
    'restore_verify_prod_backup',
    'restore_verify_x',
    'restore_verify_UPPER_0001',
    'restore_verify_a;drop database postgres',
    'my_backup'
  ]
  for (const name of unsafe) {
    const result = runPs([
      '-Action', 'Restore', '-DryRun',
      '-TargetDatabase', name,
      '-BackupFile', path.join(os.tmpdir(), 'contract-nonexistent.dump')
    ])
    const out = outputOf(result)
    assert.notEqual(result.status, 0, `应拒绝目标库 '${name}'，实际输出：${out}`)
    assert.match(out, /REFUSED:/, `拒绝原因必须明确，目标库 '${name}' 输出：${out}`)
  }
})

maybeTest('动态契约：远程或非本机主机被拒绝', () => {
  for (const host of ['db.prod.internal', '10.0.0.5', '0.0.0.0']) {
    const result = runPs([
      '-Action', 'Verify', '-DryRun',
      '-DbHost', host,
      '-TargetDatabase', 'restore_verify_ci_0001'
    ])
    const out = outputOf(result)
    assert.notEqual(result.status, 0, `应拒绝主机 ${host}`)
    assert.match(out, /REFUSED:/)
  }
})

maybeTest('动态契约：合法隔离库名的 Verify dry-run 输出完整计划与报告', () => {
  const reportPath = path.join(os.tmpdir(), `backup-restore-contract-${Date.now()}.json`)
  const outDir = path.join(os.tmpdir(), `backup-restore-dryrun-${Date.now()}`)
  try {
    const result = runPs([
      '-Action', 'Verify', '-DryRun',
      '-TargetDatabase', 'restore_verify_ci_0001',
      '-OutputDir', outDir,
      '-ReportPath', reportPath
    ])
    const out = outputOf(result)
    assert.equal(result.status, 0, `合法 dry-run 应成功：${out}`)
    assert.match(out, /\[PLAN\] 1 pg_dump/, '计划应包含备份步骤')
    assert.match(out, /flyway_schema_history, competitions, rating_ledger, rating_accounts/,
      '计划应列出四项核对对象')
    assert.match(out, /\[PLAN\] 3 create isolated database restore_verify_ci_0001/,
      '计划应明确只创建隔离库')
    assert.match(out, /\[PLAN\] 6 drop isolated database/, '计划应包含清理步骤')
    assert.match(out, /Result: DRY_RUN_ONLY/, 'dry-run 不得谎报 PASS')

    const report = JSON.parse(fs.readFileSync(reportPath, 'utf8'))
    assert.equal(report.result, 'DRY_RUN_ONLY')
    assert.equal(report.owner, '罗锐')
    assert.equal(report.target, 'restore_verify_ci_0001')
    assert.equal(report.checks.length, 4)
    assert.equal(report.dryRun, true)
    assert.equal(fs.existsSync(outDir), false, 'dry-run 不得创建备份目录或备份文件')
  }
  finally {
    if (fs.existsSync(reportPath)) fs.unlinkSync(reportPath)
    if (fs.existsSync(outDir)) fs.rmSync(outDir, { recursive: true, force: true })
  }
})

maybeTest('动态契约：Doctor dry-run 只自检，不连接数据库', () => {
  const result = runPs(['-Action', 'Doctor', '-DryRun', '-TargetDatabase', 'restore_verify_doctor_01'])
  const out = outputOf(result)
  assert.equal(result.status, 0, out)
  assert.match(out, /Doctor OK/)
  assert.match(out, /dryRun=True/)
})
