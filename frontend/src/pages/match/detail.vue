<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import BeijingDateTimeField from '../../components/BeijingDateTimeField.vue'
import type { Match } from '../../stores/app'
import { api } from '../../services/api'
import { useAppStore } from '../../stores/app'
import { formatDate, go } from '../../utils/ui'
import { adminError } from '../../services/memberAdmin'
import { matchLabel, matchSide } from '../../utils/matchDisplay'
import { beijingDateTime, toBeijingInstant } from '../../utils/beijingTime'

const store = useAppStore()
const item = ref<Match | null>(null)
const id = ref('')
const status = ref<'loading' | 'success' | 'error'>('loading')
const form = ref({ day: '', time: '', table: '' })
const showSchedule = ref(false)
const saving = ref(false)
const scheduleError = ref('')

async function load() {
  status.value = 'loading'
  try {
    item.value = await api.get<Match>(`/matches/${id.value}`)
    const local = beijingDateTime(item.value.scheduled_at || Date.now())
    form.value = { day: local.date, time: local.time, table: item.value.table_number || '' }
    status.value = item.value ? 'success' : 'error'
  } catch {
    item.value = null
    status.value = 'error'
  }
}

async function saveSchedule() {
  if (!item.value || saving.value || !store.canManage) return
  if (!form.value.table.trim()) { scheduleError.value = '请填入球台编号或名称。'; return }
  const at = toBeijingInstant(form.value.day, form.value.time)
  if (!at) { scheduleError.value = '请选择完整的日期和时间。'; return }
  saving.value = true
  scheduleError.value = ''
  try {
    await api.put(`/admin/matches/${id.value}/schedule`, { version: item.value.version, scheduledAt: at.toISOString(), tableNumber: form.value.table.trim() })
    showSchedule.value = false
    await load()
    uni.showToast({ title: '场次安排已保存', icon: 'success' })
  } catch (error) { scheduleError.value = (error as Error)?.message || adminError(error, '暂时无法保存安排') }
  finally { saving.value = false }
}

onLoad((query) => {
  id.value = String(query?.id || '')
})
onShow(() => {
  store.initApi()
  if (store.signedIn && store.accessStatus !== 'success') void store.loadAccess()
  void load()
})

const players = computed(() => item.value ? [matchSide(item.value, 'a'), matchSide(item.value, 'b')] : [])
const resultText = (value?: string) => ({ NORMAL: '正常完赛', WALKOVER: '未开赛弃权', RETIREMENT: '开赛后退赛', BYE: '轮空晋级' } as Record<string, string>)[value || ''] || '等待比赛'
</script>

<template>
  <view class="app-shell no-tabs">
    <AppHeader title="场次详情" backable />
    <LoadingState v-if="status === 'loading'" />
    <ErrorState v-else-if="status === 'error'" title="暂时无法加载场次" description="对阵可能已被重新编排" @retry="load" />
    <template v-else-if="item">
      <view class="match-title"><text>第 {{ item.round_number }} 轮 · 第 {{ item.match_number }} 场</text><StatusBadge :status="item.status" :label="matchLabel(item)" /></view>
      <view class="versus">
        <view :class="{ winner: players[0].winner }"><text class="name">{{ players[0].name }}</text><text class="score">{{ players[0].score }}</text></view>
        <text class="versus-mark">:</text>
        <view :class="{ winner: players[1].winner }"><text class="name">{{ players[1].name }}</text><text class="score">{{ players[1].score }}</text></view>
      </view>
      <view class="detail-list"><view class="list-row"><text>赛制</text><text>{{ item.best_of }} 局制</text></view><view class="list-row"><text>比赛结果</text><text>{{ resultText(item.result_type) }}</text></view></view>
      <view class="list-row"><text>开打时间</text><text>{{ formatDate(item.scheduled_at) }}</text></view>
      <view class="list-row"><text>球台</text><text>{{ item.table_number || '尚未安排' }}</text></view>
      <view v-if="store.canManage && item.status === 'READY' && ['READY','RUNNING'].includes(item.competition_status || '')" class="section">
        <button class="btn btn-secondary" @click="showSchedule=!showSchedule">{{ showSchedule ? '收起场次安排' : '安排球台与时间' }}</button>
        <view v-if="showSchedule" class="section-panel section-state">
          <BeijingDateTimeField label="开打时间" v-model:date="form.day" v-model:time="form.time" :disabled="saving" />
          <view class="field"><text class="field-label">球台</text><input v-model="form.table" class="input" maxlength="30" placeholder-class="form-placeholder" placeholder="例如：2 号台" /></view>
          <view v-if="scheduleError" class="notice notice-error" role="alert">{{ scheduleError }}</view>
          <button class="btn btn-primary" :disabled="saving" @click="saveSchedule">保存安排</button>
        </view>
      </view>
      <view v-if="item.games?.length" class="section">
        <text class="section-title">逐局比分</text>
        <view v-for="game in item.games" :key="game.game_number" class="list-row">
          <text>第 {{ game.game_number }} 局</text><text>{{ game.player_a_score }} : {{ game.player_b_score }}</text>
        </view>
      </view>
      <button v-if="store.hasPermission('COMPETITION_FINALIZE') && item.competition_status === 'RUNNING' && item.status === 'COMPLETED' && item.result_type === 'NORMAL'"
        class="btn btn-secondary" @click="go('/pages/match/scoring', { id, correction: 1 })">更正比分</button>
    </template>
  </view>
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
