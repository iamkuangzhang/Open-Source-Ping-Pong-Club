<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useCompetitionBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useCompetitionBoundary()
import { computed, ref } from 'vue'
import { onHide, onLoad, onShow, onUnload } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import type { Match } from '../../stores/app'
import { api } from '../../services/api'
import { useAppStore } from '../../stores/app'
import { formatDate, go } from '../../utils/ui'
import { matchLabel, matchSide, playerCanReport, scoringAvailable } from '../../utils/matchDisplay'

const store = useAppStore()
const item = ref<Match | null>(null)
const id = ref('')
const status = ref<'loading' | 'success' | 'error'>('loading')
const canReport = computed(() => !!item.value && playerCanReport(item.value, store.me?.id))
const canManageScore = computed(() => !!item.value && store.hasPermission('MATCH_SCORE_EDIT') && scoringAvailable(item.value, item.value.competition_status))
const startTime = computed(() => item.value?.competition_start_time)
const matchLabelText = computed(() => item.value ? (item.value.status === 'READY' && !players.value.some(side => side.vacant)
  ? item.value.competition_status === 'RUNNING' ? '可以开打'
    : item.value.competition_status === 'CANCELLED' ? '赛事已取消' : '等待赛事开始' : matchLabel(item.value)) : '')
let startTimer: ReturnType<typeof setInterval> | undefined
let refreshing = false

async function load() {
  status.value = 'loading'
  try {
    item.value = await api.get<Match>(`/matches/${id.value}`)
    status.value = item.value ? 'success' : 'error'
  } catch {
    item.value = null
    status.value = 'error'
  }
}

async function watchForStart() {
  if (refreshing || item.value?.competition_status !== 'READY') return
  if (startTime.value && Date.now() < Date.parse(startTime.value)) return
  refreshing = true
  try {
    const updated = await api.get<Match>(`/matches/${id.value}`)
    if (startTimer !== undefined) item.value = updated
  } catch { /* Keep the current screen while retrying the background refresh. */ }
  finally { refreshing = false }
}

function stopWatching() {
  if (startTimer !== undefined) clearInterval(startTimer)
  startTimer = undefined
}

onLoad((query) => {
  id.value = String(query?.id || '')
})
onShow(() => {
  store.initApi()
  if (store.signedIn && !store.me) void store.loadPrivate()
  else if (store.signedIn && store.accessStatus !== 'success') void store.loadAccess()
  stopWatching()
  startTimer = setInterval(() => { void watchForStart() }, 2000)
  void load()
})
onHide(stopWatching)
onUnload(stopWatching)

const players = computed(() => item.value ? [matchSide(item.value, 'a'), matchSide(item.value, 'b')] : [])
const resultText = (value?: string) => ({ NORMAL: '正常完赛', WALKOVER: '未开赛弃权', RETIREMENT: '开赛后退赛', BYE: '轮空晋级' } as Record<string, string>)[value || ''] || '等待比赛'
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs">
    <AppHeader title="场次详情" backable />
    <LoadingState v-if="status === 'loading'" />
    <ErrorState v-else-if="status === 'error'" title="暂时无法加载场次" description="对阵可能已被重新编排" @retry="load" />
    <template v-else-if="item">
      <view class="match-title"><text>第 {{ item.round_number }} 轮 · 第 {{ item.match_number }} 场</text><StatusBadge :status="item.status" :label="matchLabelText" /></view>
      <view class="versus">
        <view :class="{ winner: players[0].winner }"><text class="name">{{ players[0].name }}</text><text class="score">{{ players[0].score }}</text></view>
        <text class="versus-mark">:</text>
        <view :class="{ winner: players[1].winner }"><text class="name">{{ players[1].name }}</text><text class="score">{{ players[1].score }}</text></view>
      </view>
      <view class="detail-list"><view class="list-row"><text>赛制</text><text>{{ item.best_of }} 局制</text></view><view class="list-row"><text>比赛结果</text><text>{{ resultText(item.result_type) }}</text></view></view>
      <view v-if="item.competition_status === 'READY' && item.status !== 'COMPLETED' && startTime" class="notice">
        赛事将于 {{ formatDate(startTime) }}（北京时间）自动开赛。
      </view>
      <view v-if="canReport || canManageScore" class="section">
        <button class="btn btn-primary btn-block" @click="go('/pages/match/scoring', canReport ? { id } : { id, manage: 1 })">填写比分</button>
      </view>
      <view v-else-if="item.result_type === 'NORMAL'" class="notice">本场只记录了大比分。</view>
      <view v-if="item.games?.length" class="section">
        <text class="section-title">逐局比分</text>
        <view v-for="game in item.games" :key="game.game_number" class="list-row">
          <text>第 {{ game.game_number }} 局</text><text>{{ game.player_a_score }} : {{ game.player_b_score }}</text>
        </view>
      </view>
      <button v-if="store.hasPermission('COMPETITION_FINALIZE') && ['RUNNING','RESULT_CONFIRMING'].includes(item.competition_status || '') && item.status === 'COMPLETED' && item.result_type === 'NORMAL'"
        class="btn btn-secondary" @click="go('/pages/match/scoring', { id, correction: 1 })">更正比分</button>
    </template>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.match-title { display: flex; align-items: center; justify-content: space-between; padding: 1rem 0; font-size: .875rem; font-weight: 700; }
.versus { display: grid; align-items: center; padding: 2rem 0 2.25rem; background: #fff; border-top: 1px solid #e2e7e3; border-bottom: 1px solid #e2e7e3; grid-template-columns: 1fr 2rem 1fr; text-align: center; }
.versus view { display: flex; min-width: 0; flex-direction: column; gap: 1rem; }
.name { overflow: hidden; font-size: 1rem; font-weight: 700; text-overflow: ellipsis; white-space: nowrap; }
.score { font-size: 2rem; font-weight: 800; }
.winner .name, .winner .score { color: #173f35; }
.versus-mark { color: #9aa19e; }
.detail-list { margin-top: 1.5rem; }
</style>
