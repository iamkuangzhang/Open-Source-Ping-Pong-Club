<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useCompetitionBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useCompetitionBoundary()
import AppSegmentOption from '../../components/AppSegmentOption.vue'
import { computed, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import MatchCard from '../../components/MatchCard.vue'
import EmptyState from '../../components/EmptyState.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import { api } from '../../services/api'
import { adminError } from '../../services/memberAdmin'
import { useAppStore } from '../../stores/app'
import { go } from '../../utils/ui'
import { playerCanReport, scoringAvailable } from '../../utils/matchDisplay'
import type { Match } from '../../stores/app'

type Standing = { userId: string; nickname: string; rank: number; wins: number; losses: number; tieStatus: string }
type Group = { id: string; name: string; completed: boolean; rows: Standing[] }
const store = useAppStore()
const id = ref('')
const active = ref('')
const groups = ref<Group[]>([])
const manage = ref(false)
const status = ref<'loading' | 'success' | 'empty' | 'error'>('loading')
const selected = computed(() => groups.value.find(item => item.id === active.value))
const matches = computed(() => store.schedule.filter(match => match.group_id === active.value))
const ties = computed(() => [...new Set(selected.value?.rows.filter(r=>r.tieStatus==='TIE_UNRESOLVED').map(r=>r.rank) || [])])
const canDecide = computed(() => manage.value && store.canManage && selected.value?.completed &&
  ['RUNNING','RESULT_CONFIRMING'].includes(store.selectedCompetition?.status || ''))
const ordering = ref<Standing[]>([])
const reason = ref('')
const saving = ref(false)
const errorText = ref('')

async function load() {
  status.value = 'loading'
  ordering.value = []
  try {
    store.initApi()
    if (!id.value) throw new Error('缺少赛事标识')
    if (store.signedIn && !store.me) await store.loadPrivate()
    else if (manage.value && store.signedIn && store.accessStatus !== 'success') await store.loadAccess()
    const [, data] = await Promise.all([
      store.selectCompetition(id.value), api.get<Group[]>(`/competitions/${id.value}/group-standings`)
    ])
    groups.value = data
    if (!data.some(group=>group.id===active.value)) active.value = data[0]?.id || ''
    status.value = data.length ? 'success' : 'empty'
  } catch {
    groups.value = []
    status.value = 'error'
  }
}
onLoad(query => { id.value = String(query?.id || ''); manage.value = query?.manage === '1' })
onShow(() => { void load() })

const canReport = (item: Match) => playerCanReport(item, store.me?.id, store.selectedCompetition?.status)
function openMatch(item: Match) {
  const editable = manage.value && store.hasPermission('MATCH_SCORE_EDIT') && scoringAvailable(item, store.selectedCompetition?.status)
  go(editable || canReport(item) ? '/pages/match/scoring' : '/pages/match/detail', { id: item.id, ...(editable ? { manage: 1 } : {}) })
}

function decide(rank: number) {
  ordering.value = selected.value?.rows.filter(r => r.rank === rank && r.tieStatus === 'TIE_UNRESOLVED') || []
  reason.value = ''
  errorText.value = ''
}

function move(index: number, delta: number) {
  const to = index+delta
  if (to < 0 || to >= ordering.value.length) return
  const copy = [...ordering.value]
  ;[copy[index], copy[to]] = [copy[to], copy[index]]
  ordering.value = copy
}

async function saveTie() {
  if (saving.value || !canDecide.value || !reason.value.trim()) return
  saving.value = true
  errorText.value = ''
  try {
    const { confirm } = await uni.showModal({
      title:'确认裁定名次？',
      content:ordering.value.map((row,i)=>`第 ${ordering.value[0].rank+i} 名：${row.nickname}`).join('\n')
    })
    if (!confirm) return
    await api.put(`/admin/competitions/${id.value}/groups/${active.value}/tie-break`, {
      orderedUserIds:ordering.value.map(row=>row.userId),reason:reason.value.trim()
    })
    uni.showToast({title:'名次已更新',icon:'success'})
    await load()
  } catch (error) {
    errorText.value = adminError(error,'裁定未保存，请检查后重试')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs">
    <AppHeader title="小组赛" subtitle="排名与本组赛程" backable />
    <LoadingState v-if="status === 'loading'" variant="list" text="正在加载小组赛程" :rows="3" />
    <ErrorState v-else-if="status === 'error'" title="暂时无法加载小组赛程" @retry="load" />
    <EmptyState v-else-if="status === 'empty'" title="小组赛程尚未生成" description="完成分组后会显示名单和对阵" />
    <template v-else-if="selected">
      <scroll-view class="group-tabs" scroll-x><view class="segment group-tab-inner" role="group" aria-label="小组">
        <AppSegmentOption v-for="group in groups" :key="group.id" :label="group.name" :disabled="saving"
          :active="active === group.id" @select="active = group.id; ordering = []" />
      </view></scroll-view>
      <view class="ranking">
        <view class="ranking-head"><text>排名</text><text>球员</text><text>赛</text><text>胜</text><text>负</text></view>
        <view v-for="member in selected.rows" :key="member.userId" class="ranking-row">
          <text>{{ member.rank }}</text><view class="ranking-player"><text>{{ member.nickname }}</text><text v-if="member.tieStatus === 'TIE_UNRESOLVED'" class="tie-label">并列 · 待裁定</text></view>
          <text>{{ member.wins + member.losses }}</text><text>{{ member.wins }}</text><text>{{ member.losses }}</text>
        </view>
      </view>
      <text class="ranking-tip">{{ !selected.completed ? '比赛进行中，当前为临时排名' : ties.length ? '并列未分出先后。若缺逐局比分，可请管理人员补录或裁定。' : '按胜场及并列比较规则计算' }}</text>
      <template v-if="canDecide">
        <view v-if="!ordering.length && ties.length" class="tie-actions">
          <button v-for="rank in ties" :key="rank" class="btn btn-secondary" @click="decide(rank)">裁定并列第 {{ rank }} 名</button>
        </view>
        <view v-if="ordering.length" class="tie-panel">
          <text class="section-title">裁定名次</text>
          <view v-for="(row, i) in ordering" :key="row.userId" class="order-row">
            <text>{{ ordering[0].rank + i }}　{{ row.nickname }}</text>
            <button class="btn btn-secondary" :disabled="saving || i === 0" @click="move(i, -1)">上移</button>
            <button class="btn btn-secondary" :disabled="saving || i === ordering.length-1" @click="move(i, 1)">下移</button>
          </view>
          <view class="field"><text class="field-label">裁定原因</text><textarea v-model="reason" :maxlength="500" :disabled="saving" class="textarea" placeholder-class="form-placeholder" placeholder="说明并列名次的裁定依据" /></view>
          <view v-if="errorText" class="notice notice-error">{{ errorText }} <button class="btn btn-secondary" @click="load">刷新排名</button></view>
          <view class="tie-actions"><button class="btn btn-secondary" :disabled="saving" @click="ordering = []">取消</button>
            <button class="btn btn-primary" :disabled="saving || !reason.trim()" @click="saveTie">保存裁定</button></view>
        </view>
      </template>
      <view class="section">
        <text class="section-title">本组比赛</text>
        <ErrorState v-if="store.scheduleStatus === 'error'" title="暂时无法读取本组场次" @retry="load" />
        <view v-else-if="!matches.length" class="empty-hint">本组赛程尚未生成</view>
        <view v-else class="match-list">
          <MatchCard v-for="item in matches" :key="item.id" :item="item" :can-report="canReport(item)" @open="openMatch(item)" />
        </view>
      </view>
    </template>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.group-tabs { margin-top: .5rem; white-space: nowrap; }
.group-tab-inner { width: max-content; min-width: 100%; overflow: visible; }
.ranking { margin-top: 1rem; overflow: hidden; background: #fff; border-top: 1px solid #e2e7e3; border-bottom: 1px solid #e2e7e3; }
.ranking-head, .ranking-row { display: grid; min-height: 3rem; align-items: center; padding: .25rem .75rem; grid-template-columns: 2.5rem minmax(0,1fr) repeat(3,1.65rem); font-size: .875rem; }
.ranking-player { overflow-wrap: anywhere; }
.tie-label { display: block; color: #73601f; font-size: .8125rem; }
.tie-panel { margin-top: .875rem; padding: 1rem; border: 1px solid #e2e7e3; border-radius: .875rem; background: #fff; }
.order-row { display: grid; grid-template-columns: minmax(0,1fr) auto auto; align-items: center; gap: .4rem; padding-top: .5rem; overflow-wrap: anywhere; }
.order-row .btn { padding: 0 .5rem; }
.tie-actions { display: flex; flex-wrap: wrap; gap: .6rem; margin: .875rem 0 0; }
.ranking-head { color: #66706b; background: #f1f4f2; font-size: .75rem; }
.ranking-row { border-top: 1px solid #e7eae8; }
.ranking-tip { display: block; margin-top: .5rem; color: #66706b; font-size: .75rem; line-height: 1.5; }
.empty-hint { display: block; margin-top: .6rem; color: #66706b; font-size: .8125rem; }
.match-list { display: flex; flex-direction: column; gap: .7rem; margin-top: .75rem; }
</style>
