<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import BottomAction from '../../components/BottomAction.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import { api } from '../../services/api'
import { adminError } from '../../services/memberAdmin'
import { useAppStore } from '../../stores/app'
import { competitionType, go } from '../../utils/ui'

type Preview = {
  title: string; type: string; status: 'RUNNING' | 'RESULT_CONFIRMING'; champion?: string
  total: number; completed: number; byes: number; ratedMatches: number; blockers: string[]
  groups: Array<{ id: string; name: string; completed: boolean; rows: Array<{ userId: string; nickname: string; rank: number; wins: number; losses: number; tieStatus: string }> }>
  ratings: Array<{ userId: string; name: string; before: number; after: number }>
}
const store = useAppStore()
const id = ref('')
const preview = ref<Preview | null>(null)
const error = ref('')
const submitError = ref('')
const loading = ref(true)
const busy = ref(false)
const finished = ref(false)
const ready = computed(() => preview.value?.total && preview.value.blockers.length === 0)
const delta = (before: number, after: number) => after - before > 0 ? `+${after - before}` : String(after - before)

onLoad(query => { id.value = String(query?.id || '') })
onShow(() => { if (!finished.value && !busy.value) void load() })

async function load() {
  loading.value = true
  error.value = ''
  store.initApi()
  try { preview.value = await api.get<Preview>(`/admin/competitions/${id.value}/result-preview`) }
  catch (failure) { preview.value = null; error.value = adminError(failure, '暂时无法读取赛事结果，请稍后重试') }
  finally { loading.value = false }
}

async function advance() {
  const current = preview.value
  if (!current || !ready.value || busy.value || finished.value) return
  busy.value = true
  submitError.value = ''
  try {
    if (current.status === 'RUNNING') {
      await api.post(`/admin/competitions/${id.value}/enter-result-confirming`)
      await load()
      return
    }
    const decision = await uni.showModal({
      title: '确认完成赛事？',
      content: current.type === 'RATED' ? '赛事结果将锁定，并按确认时的实际积分统一结算。' : '赛事结果将锁定，本赛事不影响积分。',
      confirmText: '确认完成'
    })
    if (!decision.confirm) return
    await api.post(`/admin/competitions/${id.value}/finalize`)
    finished.value = true
  } catch (failure) { submitError.value = adminError(failure, '操作未完成，请刷新预览后重试') }
  finally { busy.value = false }
}
</script>

<template>
  <view class="app-shell no-tabs results-page">
    <AppHeader title="核对赛事结果" backable />
    <LoadingState v-if="loading" text="正在读取赛果和积分预览" />
    <ErrorState v-else-if="error" title="无法查看核对清单" :description="error" @retry="load" />
    <view v-else-if="preview">
      <view class="summary">
        <view class="row-main"><text class="page-title">{{ preview.title }}</text><text class="row-meta">{{ competitionType(preview.type) }}</text></view>
        <StatusBadge :status="finished ? 'FINISHED' : preview.status" />
      </view>
      <view v-if="finished" class="notice notice-success" role="status">赛事已完成{{ preview.type === 'RATED' ? '，实际变动可在积分记录中核对' : '，结果已锁定' }}。</view>
      <view v-else class="stat-strip">
        <view class="stat-item"><text class="stat-value">{{ preview.completed }} / {{ preview.total }}</text><text class="stat-label">已处理 / 应打</text></view>
        <view class="stat-item"><text class="stat-value">{{ preview.byes }}</text><text class="stat-label">轮空</text></view>
        <view class="stat-item"><text class="stat-value">{{ preview.ratedMatches }}</text><text class="stat-label">预计计分场次</text></view>
      </view>
      <view v-if="preview.blockers.length" class="notice notice-error">
        <text class="row-title">完成前还需要处理</text>
        <text v-for="reason in preview.blockers" :key="reason" class="row-meta">{{ reason }}</text>
        <button class="btn btn-secondary" @click="go(preview.groups.length ? '/pages/competition/groups' : '/pages/competition/bracket', { id, manage: 1 })">前往赛程</button>
      </view>
      <view v-if="preview.champion || preview.groups.length" class="section">
        <text class="section-title">比赛名次</text>
        <view v-if="preview.champion" class="list-row"><text>冠军</text><text class="row-title">{{ preview.champion }}</text></view>
        <view v-for="group in preview.groups" :key="group.id" class="section-panel group">
          <text class="row-title">{{ group.name }}{{ group.completed ? '' : ' · 暂定' }}</text>
          <view v-for="row in group.rows" :key="row.userId" class="list-row">
            <text>{{ row.rank }}. {{ row.nickname }}</text><text class="row-meta">{{ row.tieStatus === 'TIE_UNRESOLVED' ? '待裁定' : `${row.wins} 胜 ${row.losses} 负` }}</text>
          </view>
        </view>
      </view>
      <view v-if="!finished" class="section">
        <text class="section-title">{{ preview.type === 'RATED' ? '预计积分变化' : '积分结算' }}</text>
        <text class="row-meta">{{ preview.type === 'RATED' ? '按当前账户和有效场次估算，正式结算可能随其他赛事或成员状态变化而更新。' : '这一场赛事不改变开源乓协积分。' }}</text>
        <view v-for="entry in preview.ratings" :key="entry.userId" class="list-row">
          <text class="row-title">{{ entry.name }}</text><text>{{ entry.before }} → {{ entry.after }}（{{ delta(entry.before, entry.after) }}）</text>
        </view>
        <text v-if="preview.type === 'RATED' && !preview.ratings.length" class="row-meta">当前没有符合计分条件的已完成场次。</text>
      </view>
      <view v-if="submitError" class="notice notice-error" role="alert">{{ submitError }} <button class="btn btn-text" @click="load">刷新预览</button></view>
      <BottomAction>
        <button v-if="finished" class="btn btn-primary btn-block" @click="go('/pages/competition/detail', { id })">查看正式结果</button>
        <button v-else class="btn btn-primary btn-block" :disabled="!ready || busy" @click="advance">
          {{ busy ? '处理中…' : preview.status === 'RUNNING' ? '进入最终确认' : preview.type === 'RATED' ? '确认完成并结算' : '确认完成赛事' }}
        </button>
      </BottomAction>
    </view>
  </view>
</template>

<style scoped>
.results-page { padding-bottom: calc(6.5rem + env(safe-area-inset-bottom)); }
.summary { display: flex; align-items: center; justify-content: space-between; gap: .75rem; margin: .75rem 0; }
.summary .page-title, .list-row { overflow-wrap: anywhere; }
.list-row { gap: .75rem; }
.group { margin-top: .75rem; padding-bottom: .35rem; }
.notice button { margin-top: .5rem; }
</style>
