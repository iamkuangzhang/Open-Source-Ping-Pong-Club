<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useCompetitionBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useCompetitionBoundary()
import { computed, ref } from 'vue'
import { onHide, onLoad, onShow, onUnload } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import { adminError } from '../../services/memberAdmin'
import { api } from '../../services/api'
import { useAppStore } from '../../stores/app'
import { go, registrationStage } from '../../utils/ui'
import { usePageClock } from '../../utils/pageClock'

const store = useAppStore()
const now = usePageClock()
const id = ref('')
const detail = computed(() => store.selectedCompetition?.id === id.value ? store.selectedCompetition : null)
const loading = ref(true)
const loadError = ref('')
const exportError = ref('')
const exporting = ref(false)
const entriesKnown = computed(() => ['success', 'empty'].includes(store.entriesStatus))
const scheduleKnown = computed(() => ['success', 'empty'].includes(store.scheduleStatus))
const registrationClosed = computed(() => detail.value?.status === 'REGISTRATION' && registrationStage(detail.value, now.value) === 'closed')
const deadlineLabel = computed(() => {
  if (!registrationClosed.value) return undefined
  if (!entriesKnown.value) return '已截止 · 名单待核实'
  if (store.pendingEntryCount > 0) return '已截止 · 待处理报名'
  return store.approvedEntryCount < 2 ? '已截止 · 人数不足' : '报名已截止'
})

onLoad((query) => {
  store.success = ''
  store.error = ''
  id.value = String(query?.id || '')
})
let monitor: ReturnType<typeof setInterval> | undefined
let checkingProgress = false
let visit = 0
function stopMonitoring() {
  visit++
  if (monitor !== undefined) clearInterval(monitor)
  monitor = undefined
}
onShow(() => {
  stopMonitoring()
  void load()
  monitor = setInterval(() => { void refreshProgress() }, 4000)
})
onHide(stopMonitoring)
onUnload(stopMonitoring)

async function refreshProgress() {
  const current = detail.value
  if (!current || loading.value || checkingProgress || store.loading
      || !['READY','RUNNING','RESULT_CONFIRMING'].includes(current.status)) return
  const ticket = visit
  checkingProgress = true
  try {
    const live = await api.get<{ status: string; completed_matches: number }>(`/admin/competitions/${current.id}`)
    if (ticket !== visit || store.loading || detail.value?.id !== current.id) return
    const completed = store.schedule.filter(match => match.status === 'COMPLETED').length
    if (live.status !== current.status || live.completed_matches !== completed) await load()
  } catch {
    // Keep the last confirmed state on transient failures; the next check can recover.
  } finally { checkingProgress = false }
}

async function load() {
  loading.value = true
  loadError.value = ''
  store.initApi()
  try {
    if (!id.value) throw new Error('missing competition')
    await store.selectCompetition(id.value, true)
  } catch (error) {
    loadError.value = adminError(error, '暂时无法加载赛事，请稍后重试')
  } finally {
    loading.value = false
  }
}

async function exportExam() {
  if (exporting.value || !detail.value?.can_export_exam) return
  exporting.value = true
  exportError.value = ''
  try {
    const file = await api.download(`/admin/competitions/${id.value}/exam-results`)
    // #ifdef H5
    const anchor = document.createElement('a')
    anchor.href = file
    anchor.download = '开源乓协-考试赛成绩.xlsx'
    document.body.appendChild(anchor)
    anchor.click()
    anchor.remove()
    setTimeout(() => URL.revokeObjectURL(file), 1000)
    // #endif
    // #ifndef H5
    await new Promise<void>((resolve, reject) => uni.openDocument({
      filePath: file, fileType: 'xlsx', showMenu: true, success: () => resolve(), fail: reject
    }))
    // #endif
  } catch (error) {
    exportError.value = adminError(error, '暂时无法导出成绩，请检查网络或使用 H5 下载')
  } finally {
    exporting.value = false
  }
}

const actions = computed(() => {
  const status = detail.value?.status
  return [
    {
      key: 'entries',
      title: '参赛名单',
      desc: entriesKnown.value ? `${store.approvedEntryCount} 人已通过 · ${store.pendingEntryCount} 人待审核` : '报名人数暂不可用',
      enabled: ['REGISTRATION', 'ARRANGING', 'READY', 'RUNNING', 'RESULT_CONFIRMING', 'FINISHED', 'COMPLETED'].includes(status || '')
    },
    {
      key: 'arrange',
      title: '赛事编排',
      desc: '预览并生成正式赛程',
      enabled: status === 'ARRANGING'
    },
    {
      key: 'control',
      title: status === 'DRAFT' ? '发布赛事' : status === 'REGISTRATION' ? '关闭报名' : '开始比赛',
      desc: '',
      enabled: ['DRAFT', 'REGISTRATION', 'READY'].includes(status || '')
    },
    {
      key: 'score',
      title: '比分管理',
      desc: scheduleKnown.value ? `${store.completedMatches}/${store.schedule.length} 场已完成` : '场次统计暂不可用',
      enabled: status === 'RUNNING'
    },
    {
      key: 'result',
      title: '结果确认',
      desc: detail.value?.competition_type === 'RATED' ? '核对赛果与预计积分变化' : '核对赛果与排名',
      enabled: ['RUNNING', 'RESULT_CONFIRMING'].includes(status || '')
    },
    {
      key: 'settings',
      title: '赛事设置',
      desc: '编辑基础资料',
      enabled: ['DRAFT', 'REGISTRATION'].includes(status || '')
    }
  ]
})

const canCancel = computed(() => !!detail.value?.status && !['FINISHED', 'CANCELLED'].includes(detail.value.status))
const nextStep = computed(() => {
  switch (detail.value?.status) {
    case 'DRAFT':
      return { key: 'control', label: '发布赛事', title: '赛事草稿已就绪', desc: '发布后，球友可以查看赛事及报名时间。' }
    case 'REGISTRATION':
      if (!entriesKnown.value) return undefined
      if (store.pendingEntryCount > 0) return {
        key: 'entries', label: '处理报名', title: `${store.pendingEntryCount} 条报名待审核`,
        desc: '先处理待审核报名，再关闭报名。',
      }
      if (store.approvedEntryCount < 2) return registrationClosed.value ? {
        key: 'settings', label: '调整报名时间', title: '报名已截止，参赛人数不足',
        desc: '至少需要 2 人通过审核。可延长报名时间，或取消赛事。',
      } : undefined
      return { key: 'control', label: '关闭报名', title: '可以关闭报名', desc: '关闭后不再接受新报名，即可开始编排。' }
    case 'ARRANGING':
      return { key: 'arrange', label: '预览编排', title: '报名已结束', desc: '先预览对阵，再确认生成正式赛程。' }
    case 'READY':
      return { key: 'control', label: '提前开赛', title: '正式赛程已生成', desc: '到计划时间自动开赛，无需手动操作。赛事开始后，双方已确定的场次可以直接开打。' }
    case 'RUNNING':
      return scheduleKnown.value && store.schedule.length && store.completedMatches === store.schedule.length
        ? { key: 'result', label: '核对赛果', title: '全部场次已完成', desc: '核对比赛结果后，再确认结束赛事。' }
        : { key: 'score', label: '管理场次', title: '比赛进行中', desc: '查看对阵，录入已完成场次的比分。' }
    case 'RESULT_CONFIRMING':
      return detail.value.competition_type === 'RATED'
        ? { key: 'result', label: '核对积分', title: '比赛已打完，等待结算积分', desc: '核对每位选手的积分变化后再确认。确认后赛果锁定。' }
        : { key: 'result', label: '确认赛果', title: '比赛已打完，等待确认', desc: '确认后将锁定赛果。' }
    default:
      return undefined
  }
})
const otherActions = computed(() => actions.value.filter(item => item.enabled && item.key !== 'control'
  && item.key !== nextStep.value?.key))

async function act(key: string) {
  const status = detail.value?.status
  if (key === 'entries') return go('/pages/competition/entries', { id: id.value })
  if (key === 'arrange') return go('/pages/competition/arrange', { id: id.value })
  if (key === 'score') return go(detail.value?.format === 'ROUND_ROBIN' ? '/pages/competition/groups' : '/pages/competition/bracket', { id: id.value, manage: 1 })
  if (key === 'settings') return go('/pages/competition/create', { id: id.value })
  if (key === 'control') return command(status === 'DRAFT' ? 'publish' : status === 'REGISTRATION' ? 'close-registration' : 'start')
  if (key === 'result') return go('/pages/competition/results-review', { id: id.value })
  if (key === 'cancel') return command('cancel')
}

async function command(action: Parameters<typeof store.competitionCommand>[0]) {
  if (store.loading) return
  let reason: string | undefined
  if (action === 'cancel') {
    const draft = detail.value?.status === 'DRAFT'
    const result = await uni.showModal({
      title: draft ? '取消这份草稿？' : '说明赛事取消原因',
      content: draft ? '取消后不能再发布这份草稿。' : undefined,
      editable: !draft,
      placeholderText: '取消原因会通知所有已报名球友',
      confirmText: '确认取消'
    })
    if (!result.confirm) return
    reason = result.content?.trim()
    if (!draft && !reason) { uni.showToast({ title: '请填写取消原因', icon: 'none' }); return }
  }
  if (action === 'close-registration' && !entriesKnown.value) {
    uni.showToast({ title: '请先重试读取参赛名单', icon: 'none' })
    return
  }
  if (action === 'finalize') {
    const confirmed = await new Promise<boolean>((resolve) => uni.showModal({
      title: '确认完成赛事？',
      content: '最终确认后将锁定比赛结果，并统一结算积分。',
      confirmText: '确认结算',
      success: (result) => resolve(result.confirm)
    }))
    if (!confirmed) return
  }
  if (action === 'close-registration' && store.approvedEntryCount < 2) {
    uni.showToast({ title: '已通过人数不足 2 人，无法关闭报名', icon: 'none' })
    return
  }
  if (action === 'close-registration' && store.pendingEntryCount > 0) {
    uni.showToast({ title: '请先处理待审核报名', icon: 'none' }); return
  }
  try {
    await store.competitionCommand(action, undefined, reason)
    await load()
  } catch {
    // Store renders the API error in context.
  }
}
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs">
    <AppHeader title="赛事管理" backable />
    <LoadingState v-if="loading" text="正在加载赛事" />
    <ErrorState v-else-if="loadError" title="无法打开赛事" :description="loadError" @retry="load" />
    <template v-else-if="detail">
      <view class="manage-head"><text class="card-title">{{ detail.title }}</text><StatusBadge :status="deadlineLabel ? 'READY' : detail.status" :label="deadlineLabel" /></view>
      <view v-if="store.success" class="notice notice-success">{{ store.success }}</view>
      <view v-if="store.error" class="notice notice-error">{{ store.error }}</view>
      <ErrorState v-if="store.entriesStatus === 'error'" title="暂时无法读取参赛名单" description="名单恢复前不能核对人数或关闭报名。" @retry="load" />
      <view v-if="nextStep" class="section-panel next-step">
        <text class="next-label">下一步</text>
        <text class="row-title">{{ nextStep.title }}</text>
        <text class="row-meta">{{ nextStep.desc }}</text>
        <button class="btn btn-primary btn-block" :disabled="store.loading" @click="act(nextStep.key)">{{ nextStep.label }}</button>
      </view>
      <view v-if="otherActions.length" class="section">
        <text class="section-title">赛事工具</text>
        <view class="manage-list">
          <button v-for="item in otherActions" :key="item.key" class="manage-row" @click="act(item.key)">
            <view class="manage-copy"><text class="row-title">{{ item.title }}</text><text class="row-meta">{{ item.desc }}</text></view>
            <AppIcon name="chevron-right" />
          </button>
        </view>
      </view>
      <view class="section">
        <text class="section-title">赛程概览</text>
        <view class="stat-strip">
          <view class="stat-item"><text class="stat-value">{{ entriesKnown ? store.approvedEntryCount : '—' }}</text><text class="stat-label">参赛人数</text></view>
          <view class="stat-item"><text class="stat-value">{{ scheduleKnown ? store.schedule.length : '—' }}</text><text class="stat-label">总场次</text></view>
          <view class="stat-item"><text class="stat-value">{{ scheduleKnown ? store.completedMatches : '—' }}</text><text class="stat-label">已完成</text></view>
        </view>
        <button v-if="detail.format === 'ROUND_ROBIN' && ['RUNNING','RESULT_CONFIRMING','FINISHED'].includes(detail.status)" class="btn btn-secondary section-action"
          @click="go('/pages/competition/groups', { id, manage: 1 })">查看小组排名与裁定</button>
      </view>
      <view v-if="detail.can_export_exam" class="section">
        <text class="section-title">考试成绩</text>
        <text class="row-meta">导出文件含姓名和学号，请仅用于本次考试。</text>
        <button class="btn btn-secondary section-action" :disabled="exporting" @click="exportExam">{{ exporting ? '正在导出…' : '导出成绩 Excel' }}</button>
        <view v-if="exportError" class="notice notice-error">{{ exportError }}</view>
      </view>
      <view v-if="canCancel" class="cancel-section">
        <button class="btn btn-text danger-text" :disabled="store.loading" @click="act('cancel')">{{ detail.status === 'DRAFT' ? '取消草稿' : '取消赛事' }}</button>
      </view>
    </template>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.manage-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 1rem; padding: 1rem 0 1.25rem; }
.manage-head .card-title { min-width: 0; overflow-wrap: anywhere; }
.next-step { margin-top: .75rem; background: #f0f5f2; border-color: #d9e5de; }
.next-label { display: block; margin-bottom: .35rem; color: #365148; font-size: .8125rem; font-weight: 700; }
.next-step .btn, .section-action { margin-top: .875rem; }
.manage-list { margin-top: .625rem; padding: 0 1rem; background: #fff; border: 1px solid #e2e7e3; border-radius: .875rem; }
.manage-row { display: flex; width: 100%; min-height: 3.75rem; align-items: center; gap: .75rem; margin: 0; padding: .65rem 0; background: transparent; border: 0; border-bottom: 1px solid #e7eae8; border-radius: 0; text-align: left; line-height: 1.4; }
.manage-row::after { border: 0; }
.manage-copy { min-width: 0; flex: 1; }
.manage-row:last-child { border-bottom: 0; }
.cancel-section { display: flex; margin-top: 1.5rem; padding-top: .5rem; border-top: 1px solid #e2e7e3; }
</style>
