<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import EmptyState from '../../components/EmptyState.vue'
import LoadingState from '../../components/LoadingState.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import { useAppStore } from '../../stores/app'
import { go } from '../../utils/ui'

const store = useAppStore()
const id = ref('')
const confirming = ref(false)

onLoad(async (query) => {
  store.success = ''
  store.error = ''
  id.value = String(query?.id || '')
  await store.bootstrap()
  await store.selectCompetition(id.value)
})

const detail = computed(() => store.selectedCompetition)
const total = computed(() => store.schedule.length)
const completed = computed(() => store.schedule.filter((item) => item.status === 'COMPLETED').length)
const pending = computed(() => total.value - completed.value)
const readyToFinalize = computed(() => detail.value?.status === 'RESULT_CONFIRMING')
const canEnterConfirming = computed(() => detail.value?.status === 'RUNNING')

const standings = computed(() => {
  const wins = new Map<string, number>()
  for (const match of store.schedule) {
    if (match.status !== 'COMPLETED' || !match.winner_user_id) continue
    wins.set(match.winner_user_id, (wins.get(match.winner_user_id) || 0) + 1)
  }
  return [...wins.entries()]
    .sort((a, b) => b[1] - a[1])
    .slice(0, 6)
    .map(([userId, winsCount], index) => ({
      rank: index + 1,
      userId,
      wins: winsCount,
      name: store.entries.find((entry) => entry.user_id === userId)?.nickname || store.userLabel(userId)
    }))
})

const nameOf = (userId?: string) => {
  if (!userId) return '待定'
  return store.entries.find((entry) => entry.user_id === userId)?.nickname || store.userLabel(userId)
}

async function enterConfirming() {
  try {
    await store.competitionCommand('enter-result-confirming')
  } finally {
    confirming.value = false
  }
}

async function finalize() {
  const confirmed = await new Promise<boolean>((resolve) => uni.showModal({
    title: '确认完成赛事并结算',
    content: '完成后比赛结果将被锁定，普通业务接口不能再修改结果；积分赛将按规则统一结算。',
    confirmText: '确认结算',
    success: (result) => resolve(result.confirm)
  }))
  if (!confirmed) return
  confirming.value = true
  try {
    await store.competitionCommand('finalize')
  } finally {
    confirming.value = false
  }
}
</script>

<template>
  <view class="app-shell no-tabs result-page">
    <AppHeader title="赛事结果" backable />

    <LoadingState v-if="!detail" text="正在加载赛事结果" />
    <template v-else>
      <view class="result-head">
        <view>
          <text class="card-title">{{ detail.title }}</text>
          <text class="muted">{{ detail.competition_type === 'RATING' ? '积分赛' : detail.competition_type === 'EXAM' ? '考试赛' : '日常赛' }} · {{ detail.format === 'ROUND_ROBIN' ? '循环赛' : '单淘汰' }}</text>
        </view>
        <StatusBadge :status="detail.status" />
      </view>

      <view v-if="store.success" class="notice notice-success">{{ store.success }}</view>
      <view v-if="store.error" class="notice notice-error">{{ store.error }}</view>

      <view class="stat-strip">
        <view class="stat-item"><text class="stat-value">{{ total }}</text><text class="stat-label">总场次</text></view>
        <view class="stat-item"><text class="stat-value">{{ completed }}</text><text class="stat-label">已完成</text></view>
        <view class="stat-item"><text class="stat-value">{{ pending }}</text><text class="stat-label">未完成</text></view>
      </view>

      <view class="section">
        <text class="section-title">最终名次</text>
        <EmptyState v-if="!standings.length" title="暂无已完成场次" description="比赛结果产生后会显示在此" />
        <view v-else class="standing-list">
          <view v-for="item in standings" :key="item.userId" class="standing-row">
            <text class="rank">#{{ item.rank }}</text>
            <text class="standing-name">{{ item.name }}</text>
            <text class="standing-wins">{{ item.wins }} 胜</text>
          </view>
        </view>
      </view>

      <view class="section">
        <text class="section-title">积分结算说明</text>
        <text class="body-copy">积分赛在最终确认时按后端规则统一结算；只有双方均为有效正式成员的场次计入积分。结果确认后将锁定，普通业务接口不能再修改比分。</text>
      </view>

      <view class="result-actions">
        <button
          v-if="readyToFinalize"
          class="btn btn-primary btn-block"
          :disabled="confirming || pending > 0"
          @click="finalize"
        >{{ pending > 0 ? '仍有未完成场次' : '确认完成赛事并结算' }}</button>
        <button v-else-if="canEnterConfirming" class="btn btn-primary btn-block" :disabled="confirming" @click="enterConfirming">进入结果确认</button>
        <button v-else class="btn btn-secondary btn-block" @click="go('/pages/competition/manage', { id })">返回赛事管理</button>
      </view>
    </template>
  </view>
</template>

<style scoped>
.result-page { padding-bottom: 5rem; }
.result-head { display: flex; align-items: center; justify-content: space-between; gap: 1rem; margin-top: 1rem; }
.stat-strip { display: flex; gap: .5rem; margin-top: 1.25rem; }
.stat-item { flex: 1; padding: .85rem .5rem; background: #eef3f0; border-radius: .6875rem; text-align: center; }
.stat-value { display: block; font-size: 1.5rem; font-weight: 800; }
.stat-label { display: block; margin-top: .2rem; color: #66706b; font-size: .75rem; }
.section { margin-top: 1.5rem; }
.standing-list { margin-top: .5rem; }
.standing-row { display: flex; align-items: center; gap: .75rem; padding: .7rem 0; border-bottom: 1px solid #eef1ef; }
.rank { min-width: 2rem; color: #66706b; font-size: .8125rem; font-weight: 700; }
.standing-name { flex: 1; font-size: .875rem; }
.standing-wins { color: #3e7c63; font-size: .8125rem; }
.result-actions { margin-top: 1.75rem; }
</style>
