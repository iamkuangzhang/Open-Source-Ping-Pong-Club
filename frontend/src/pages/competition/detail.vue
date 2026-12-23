<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useCompetitionBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useCompetitionBoundary()
import { computed, reactive, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import { useAppStore } from '../../stores/app'
import AppHeader from '../../components/AppHeader.vue'
import SectionHeader from '../../components/SectionHeader.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import MatchCard from '../../components/MatchCard.vue'
import EmptyState from '../../components/EmptyState.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import { competitionType, formatDate, go, registrationStage, signInFor } from '../../utils/ui'
import { usePageClock } from '../../utils/pageClock'
import { hasPlayers, playerCanReport } from '../../utils/matchDisplay'

const store = useAppStore()
const now = usePageClock()
const id = ref('')
const failed = ref(false)
const loading = ref(true)
const showExamForm = ref(false)
const identity = reactive({ realName: '', studentNumber: '' })
const detail = computed(() => store.selectedCompetition?.id === id.value ? store.selectedCompetition : null)
const exam = computed(() => (detail.value?.competition_type || detail.value?.type) === 'EXAM')
const myEntry = computed(() => detail.value ? store.myEntry : null)
const canWithdraw = computed(() => ['PENDING','APPROVED'].includes(myEntry.value?.status || ''))
const entryStatusText = computed(() => ({ PENDING: '报名待审核', APPROVED: '报名已通过', REJECTED: '报名未通过', CANCELLED: '已退出报名' } as Record<string, string>)[myEntry.value?.status || ''] || '已提交报名')
const registration = computed(() => registrationStage(detail.value || undefined, now.value))
const registrationOpen = computed(() => registration.value === 'open')
const joinLabel = computed(() => canWithdraw.value ? '退出报名' : !store.signedIn ? '登录后报名'
  : !exam.value ? '立即报名' : showExamForm.value ? '收起报名表' : '填写报名资料')
const restricted = computed(() => store.signedIn && detail.value?.registration_scope === 'MEMBERS_ONLY' && !store.isMember)
const full = computed(() => !!detail.value?.max_participants && (detail.value.participant_count ?? 0) >= detail.value.max_participants)
const nextMatch = computed(() => {
  const user = store.me?.id
  if (!user || store.scheduleStatus !== 'success' || !['READY', 'RUNNING'].includes(detail.value?.status || '')) return undefined
  const mine = store.schedule.filter(match => ['READY','PLAYING'].includes(match.status) && (match.player_a_user_id === user || match.player_b_user_id === user))
  return mine.find(hasPlayers) || mine[0]
})
const previewMatches = computed(() => {
  const matches = store.schedule
  if (!detail.value || !['RESULT_CONFIRMING','FINISHED'].includes(detail.value.status) || detail.value.format !== 'SINGLE_ELIMINATION') return matches.slice(0, 3)
  return [...matches].sort((a, b) => b.round_number - a.round_number || a.match_number - b.match_number).slice(0, 3)
})
const canApplyHere = computed(() => (!myEntry.value || myEntry.value.status === 'CANCELLED') && !restricted.value && !full.value &&
  (!store.signedIn || ['empty','success'].includes(store.myEntryStatus)))
const closedHint = computed(() => {
  if (detail.value?.status === 'DRAFT' || registration.value === 'upcoming') return '尚未开放报名'
  if (detail.value?.status === 'CANCELLED') return '赛事已取消'
  return detail.value?.status === 'REGISTRATION' ? '报名时间已结束' : '报名已截止'
})

async function load() {
  failed.value = false
  loading.value = true
  store.initApi()
  store.error = ''
  store.success = ''
  try {
    if (store.signedIn && !store.me) await store.loadPrivate().catch(() => undefined)
    else if (store.signedIn && store.accessStatus !== 'success') await store.loadAccess()
    await store.selectCompetition(id.value)
  } catch {
    failed.value = true
  } finally { loading.value = false }
}

onLoad((query) => {
  id.value = String(query?.id || '')
})
onShow(() => { void load() })

async function join() {
  if (registrationStage(detail.value || undefined) !== 'open') { now.value = Date.now(); return }
  if (!store.signedIn) return signInFor(`/pages/competition/detail?id=${encodeURIComponent(id.value)}`)
  if (!canApplyHere.value) return
  if (exam.value) {
    if (!identity.realName) identity.realName = store.me?.realName || ''
    showExamForm.value = !showExamForm.value
    return
  }
  try { await store.joinCompetition(id.value) } catch { /* Store renders the API error. */ }
}

async function joinExam() {
  if (registrationStage(detail.value || undefined) !== 'open') { now.value = Date.now(); return }
  const realName = identity.realName.trim(), studentNumber = identity.studentNumber.trim()
  if (!realName || !studentNumber) return uni.showToast({ title: '请填写姓名和学号', icon: 'none' })
  try {
    await store.joinCompetition(id.value, { realName, studentNumber })
    identity.studentNumber = ''
    showExamForm.value = false
  } catch { /* Keep the form values for retry. */ }
}

async function leave() {
  const { confirm } = await uni.showModal({ title: '退出这场比赛？', content: '退出后将释放你的报名名额。', confirmText: '退出报名' })
  if (!confirm) return
  if (registrationStage(detail.value || undefined) !== 'open') { now.value = Date.now(); return }
  try { await store.leaveCompetition(id.value) } catch { /* Store renders the API error. */ }
}
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs">
    <AppHeader title="比赛详情" backable :action="store.canManage && detail ? '赛事管理' : undefined"
      @action="go('/pages/competition/manage', { id })" />
    <LoadingState v-if="loading && !detail" />
    <ErrorState v-else-if="failed" title="暂时无法加载比赛详情" @retry="load" />
    <template v-else-if="detail">
      <view class="detail-hero">
        <view class="label-line"><text :class="['type', { gold: (detail.competition_type || detail.type) === 'RATED' }]">{{ competitionType(detail.competition_type || detail.type) }}</text><StatusBadge :status="detail.status" :label="detail.status === 'REGISTRATION' && !registrationOpen ? closedHint : detail.status === 'RESULT_CONFIRMING' && detail.competition_type === 'RATED' ? '待结算' : undefined" /></view>
        <text class="detail-title">{{ detail.title }}</text>
        <text class="meta">{{ formatDate(detail.start_time) }}</text>
        <text class="meta">{{ detail.location || '地点待定' }}</text>
        <text class="meta">{{ detail.format === 'ROUND_ROBIN' ? '小组循环' : '单淘汰' }} · {{ detail.best_of || 3 }}局制</text>
        <view class="join-line">
          <view class="join-copy">
            <text>{{ detail.status === 'FINISHED' ? `${detail.participant_count ?? '—'} 人报名` : `${detail.participant_count ?? '—'} / ${detail.max_participants || '—'} 人已报名` }}</text>
            <text v-if="detail.registration_scope === 'MEMBERS_ONLY'" class="row-meta">仅正式成员</text>
            <text v-if="detail.status === 'REGISTRATION' && detail.registration_end" class="row-meta">报名截止 {{ formatDate(detail.registration_end) }}</text>
            <text v-if="myEntry" class="entry-state">{{ entryStatusText }}</text>
          </view>
          <button v-if="registrationOpen && (canApplyHere || canWithdraw)" :class="['btn join-action', canWithdraw || showExamForm ? 'btn-secondary' : 'btn-primary']" :disabled="store.loading" @click="canWithdraw ? leave() : join()">{{ joinLabel }}</button>
          <text v-else-if="registrationOpen && restricted" class="closed-hint">仅正式成员可报名</text>
          <text v-else-if="registrationOpen && full && (!myEntry || myEntry.status === 'CANCELLED')" class="closed-hint">名额已满</text>
        </view>
        <ErrorState v-if="store.myEntryStatus === 'error'" title="无法确认你的报名状态" @retry="load" />
      </view>
      <view v-if="showExamForm && exam && registrationOpen && canApplyHere" class="detail-section">
        <text class="section-title">考试赛报名</text>
        <text class="body-copy">姓名和学号仅用于考试成绩，不会公开。本软件为独立开发项目，并非学校相关学生社团官方专用软件。</text>
        <view class="field"><text class="field-label">姓名</text><input v-model="identity.realName" :maxlength="40" class="input" placeholder-class="form-placeholder" placeholder="输入学籍登记的姓名" /></view>
        <view class="field"><text class="field-label">学号</text><input v-model="identity.studentNumber" :maxlength="40" class="input" placeholder-class="form-placeholder" placeholder="输入完整学号" /></view>
        <button class="btn btn-primary btn-block" :disabled="store.loading" @click="joinExam">提交考试赛报名</button>
      </view>
      <view v-if="store.success" class="notice notice-success">{{ store.success }}</view>
      <view v-if="store.error" class="notice notice-error">{{ store.error }}</view>
      <view v-if="detail.status === 'CANCELLED'" class="notice notice-error">
        赛事已取消。{{ detail.cancel_reason ? `原因：${detail.cancel_reason}` : '请勿按原安排前往。' }}
      </view>
      <view v-if="detail.status === 'RESULT_CONFIRMING'" class="section-panel next-match">
        <text class="section-title">比赛已打完</text>
        <text class="row-meta">{{ detail.competition_type === 'RATED' ? '管理人员确认后，积分会统一更新。' : '最终赛果等待管理人员确认。' }}</text>
        <button v-if="store.hasPermission('COMPETITION_FINALIZE')" class="btn btn-primary" @click="go('/pages/competition/results-review', { id })">{{ detail.competition_type === 'RATED' ? '核对积分' : '核对赛果' }}</button>
      </view>
      <view v-if="nextMatch" class="section-panel next-match">
        <text class="section-title">我的下一场</text>
        <text class="row-meta">第 {{ nextMatch.round_number }} 轮 · 第 {{ nextMatch.match_number }} 场</text>
        <text class="row-meta">{{ !hasPlayers(nextMatch) ? '等待对手' : detail.status === 'RUNNING' ? '双方已确定，可以开打' : '等待赛事开始' }}</text>
        <button v-if="playerCanReport(nextMatch, store.me?.id, detail.status)" class="btn btn-primary" @click="go('/pages/match/scoring', { id: nextMatch.id })">填写比分</button>
        <button v-else class="btn btn-secondary" @click="go('/pages/match/detail', { id: nextMatch.id })">查看这场对阵</button>
      </view>
      <view class="detail-section">
        <SectionHeader :title="['RESULT_CONFIRMING','FINISHED'].includes(detail.status) ? '赛果' : '赛程'" :action="store.scheduleStatus === 'success' ? '完整赛程' : undefined"
          @action="go(detail.format === 'ROUND_ROBIN' ? '/pages/competition/groups' : '/pages/competition/bracket', { id })" />
        <LoadingState v-if="['idle', 'loading'].includes(store.scheduleStatus)" text="正在读取赛程" />
        <ErrorState v-else-if="store.scheduleStatus === 'error'" title="无法读取赛程" @retry="load" />
        <EmptyState v-else-if="!store.schedule.length" title="赛程尚未公布" description="确认对阵后，可在这里查看场次。" />
        <MatchCard v-else v-for="(item, index) in previewMatches" :key="item.id" :item="item"
          :label="index === 0 && ['RESULT_CONFIRMING','FINISHED'].includes(detail.status) && detail.format === 'SINGLE_ELIMINATION' ? '决赛' : undefined"
          @open="go('/pages/match/detail', { id: item.id, competitionId: id })" />
      </view>
      <view v-if="detail.description" class="detail-section"><text class="section-title">比赛介绍</text><text class="body-copy">{{ detail.description }}</text></view>
      <view v-if="store.canManage" class="detail-section">
        <SectionHeader title="参赛名单" :subtitle="['success', 'empty'].includes(store.entriesStatus) ? `${store.entries.length} 条报名记录` : undefined"
          action="查看名单" @action="go('/pages/competition/entries', { id })" />
        <LoadingState v-if="['idle', 'loading'].includes(store.entriesStatus)" text="正在读取参赛名单" />
        <ErrorState v-else-if="store.entriesStatus === 'error'" title="暂时无法读取参赛名单" @retry="load" />
        <EmptyState v-else-if="!store.entries.length" title="暂无参赛选手" />
        <view v-else class="participant-grid"><text v-for="item in store.entries.slice(0, 12)" :key="item.id">{{ item.nickname || item.real_name || `球友 ${item.user_id.slice(0, 4)}` }}</text></view>
      </view>
      <view class="detail-section"><text class="section-title">赛事规则</text><text class="body-copy">{{ (detail.competition_type || detail.type) === 'RATED' ? '本赛事为单打。仅双方均为有效正式成员的有效场次计入积分，赛事确认后统一结算。' : '本赛事为单打，不计入会员积分。赛果与排名在赛事确认后公布。' }}</text></view>
    </template>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.next-match { margin-top: 1rem; }
.next-match button { margin-top: .625rem; }
.detail-hero { padding: .75rem 0 1.25rem; border-bottom: 1px solid #e7eae8; }
.label-line, .join-line { display: flex; align-items: center; justify-content: space-between; gap: .75rem; }
.type { color: #456059; font-size: .75rem; font-weight: 700; }
.type.gold { color: #957516; }
.detail-title { display: block; margin: .7rem 0 .85rem; font-size: 1.5rem; font-weight: 800; line-height: 1.35; overflow-wrap: anywhere; }
.meta { display: block; margin-top: .35rem; color: #52605a; font-size: .875rem; overflow-wrap: anywhere; }
.join-line { margin-top: 1.25rem; font-size: .8125rem; font-weight: 600; }
.join-copy { display: flex; min-width: 0; flex-direction: column; gap: .2rem; }
.join-action { min-height: 2.75rem; flex: 0 0 auto; padding: 0 .75rem; font-size: .875rem; white-space: nowrap; }
.entry-state { color: #2f6a52; font-size: .75rem; font-weight: 700; }
.closed-hint { color: #7a837e; font-size: .75rem; font-weight: 600; }
.detail-section { padding: .85rem 0 1.15rem; border-bottom: 1px solid #e7eae8; }
.body-copy { display: block; margin-top: .65rem; overflow-wrap: anywhere; }
.participant-grid { display: grid; margin-top: .75rem; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: .75rem; color: #444d49; font-size: .875rem; overflow-wrap: anywhere; }
</style>
