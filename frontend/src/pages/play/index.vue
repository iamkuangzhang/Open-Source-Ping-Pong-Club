<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { useAppStore, type Post } from '../../stores/app'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import AppTabBar from '../../components/AppTabBar.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import SectionHeader from '../../components/SectionHeader.vue'
import LoadingState from '../../components/LoadingState.vue'
import EmptyState from '../../components/EmptyState.vue'
import ErrorState from '../../components/ErrorState.vue'
import { formatDate, go, playLevel } from '../../utils/ui'
import { syncFilterTabsDom, syncPlayCardDom } from '../../utils/instant-dom'
import { watchRefresh } from '../../utils/live-refresh'

const store = useAppStore()
const filter = ref<'ALL' | 'OPEN' | 'FULL'>('ALL')
const filters = [['ALL', '全部'], ['OPEN', '可加入'], ['FULL', '已满']] as const
const listVersion = ref(0)
const isFull = (item: Post) => Boolean(item.max_participants && Number(item.participant_count || 0) >= item.max_participants)
const isClosed = (item: Post) => ['CANCELLED', 'ENDED', 'CLOSED'].includes(item.status || '')
const isJoined = (item: Post) => Boolean(Number(item.joined) > 0)
// H5 下直接遍历 computed 无法随 store 变化重建已渲染节点：改用独立数组整体替换驱动 v-for。
const rows = ref<Post[]>([])
function rebuildRows() {
  rows.value = store.playPosts.filter((item) => filter.value === 'ALL' || (filter.value === 'FULL' ? isFull(item) : !isFull(item) && !isClosed(item)))
    .map(item => ({ ...item }))
}
const filterHint = computed(() => filter.value === 'FULL'
  ? `${rows.value.length} 场已满`
  : filter.value === 'OPEN' ? `${rows.value.length} 场可加入` : `${rows.value.length} 场约球`)

let initialized = false
// H5 已渲染节点不会总随响应式状态重绘，这里在每次状态变更后直接对齐卡片视觉状态。
function syncAllCards() {
  for (const item of store.playPosts) {
    syncPlayCardDom(item.id, {
      joined: isJoined(item),
      full: isFull(item),
      closed: isClosed(item),
      countText: `${item.participant_count || 0} / ${item.max_participants || '—'} 人`
    })
  }
}
function syncPlayChange(payload: { id: string; joined: boolean }) {
  store.playPosts = store.playPosts.map(item => item.id === payload.id
    ? { ...item, joined: payload.joined ? 1 : 0 }
    : item)
  rebuildRows()
  syncAllCards()
}
// H5 已渲染节点不总随响应式变化重绘：刷新数据时递增版本号强制重建列表容器，
// 使新发布的约球、筛选切换后的结果即时反映到界面。
function refreshList() {
  if (!initialized) return
  // 必须等数据落地后再递增版本号重建容器，否则会用旧数据渲染。
  store.loadPlayPosts(true).then(() => {
    rebuildRows()
    syncAllCards()
    listVersion.value++
  }).catch(() => undefined)
}
onMounted(async () => {
  uni.$on('play-posts:changed', syncPlayChange)
  await store.bootstrap()
  initialized = true
  rebuildRows()
})
// 发布约球后广播信号，订阅后按版本号重建列表，使新卡片即时入列。
const stopPlayListRefresh = watchRefresh('play-list', () => {
  refreshList()
})
onUnmounted(() => {
  uni.$off('play-posts:changed', syncPlayChange)
  stopPlayListRefresh()
})
onShow(() => {
  // 从详情页/创建页返回时以服务端状态刷新并重建列表。
  refreshList()
})
// H5 浏览器后退可能由浏览器恢复页面而不触发框架 onShow，需要额外监听。
const refreshOnHistoryReturn = () => {
  refreshList()
}
if (typeof window !== 'undefined') {
  window.addEventListener('popstate', refreshOnHistoryReturn)
  window.addEventListener('pageshow', refreshOnHistoryReturn)
}
onUnmounted(() => {
  if (typeof window !== 'undefined') {
    window.removeEventListener('popstate', refreshOnHistoryReturn)
    window.removeEventListener('pageshow', refreshOnHistoryReturn)
  }
})
function selectFilter(value: 'ALL' | 'OPEN' | 'FULL') {
  filter.value = value
  // H5 下响应式 class 不重绘，直接切换 active 样式，保证选中即时加粗+下划线。
  syncFilterTabsDom(value, '[data-play-filter-key]')
  // 同时重建数组与容器，使筛选结果即时反映（否则 hint 变了但卡片不重绘）。
  rebuildRows()
  listVersion.value++
}
async function join(id: string) {
  if (!store.signedIn) return go('/pages/auth/login')
  try {
    await store.joinPlayPost(id)
    rebuildRows()
    syncAllCards()
  } catch { /* Store renders feedback. */ }
}
</script>

<template>
  <view class="app-shell play-home">
    <AppHeader title="约球" subtitle="找人打一场球" />
    <view class="segment" role="tablist">
      <view v-for="item in filters" :key="item[0]" role="button" :aria-selected="filter === item[0]" :data-play-filter-key="item[0]" :class="['segment-item', { active: filter === item[0] }]" @click="selectFilter(item[0])">{{ item[1] }}</view>
    </view>

    <view class="section play-section">
      <SectionHeader title="近期约球" :subtitle="filterHint" />
      <view :key="listVersion" class="section-content play-list">
        <LoadingState v-if="store.playPostsStatus === 'loading'" variant="list" text="正在加载约球" :rows="3" />
        <ErrorState v-else-if="store.playPostsStatus === 'error'" title="暂时无法加载约球" description="请稍后重试，创建入口仍可使用" @retry="store.loadPlayPosts()" />
        <EmptyState v-else-if="!rows.length" :title="filter === 'FULL' ? '暂无已满约球' : filter === 'OPEN' ? '暂无可加入约球' : '暂无约球'" :description="filter === 'ALL' ? '点击右下角发起一场练球' : '切换上方筛选查看其他约球'" />
        <template v-else>
          <view v-for="item in rows" :key="item.id" :data-play-id="item.id" class="play-card">
            <view class="play-head card-link" @click="go('/pages/play/detail', { id: item.id })"><text class="play-title">{{ item.title }}</text><StatusBadge v-show="isJoined(item) || isFull(item) || isClosed(item)" :status="isJoined(item) ? 'ACTIVE' : isFull(item) ? 'SOLD' : item.status" :label="isJoined(item) ? '已加入' : isFull(item) ? '已满' : undefined" /></view>
            <view class="play-meta card-link" @click="go('/pages/play/detail', { id: item.id })"><AppIcon name="calendar" size="sm" muted /><text>{{ formatDate(item.event_time) }}</text></view>
            <view class="play-meta card-link" @click="go('/pages/play/detail', { id: item.id })"><AppIcon name="location" size="sm" muted /><text>{{ item.location || '地点待定' }}</text></view>
            <view class="play-bottom">
              <view class="play-info card-link" @click="go('/pages/play/detail', { id: item.id })"><text class="level">{{ playLevel(item) }}</text><view class="count"><AppIcon name="people" size="sm" muted /><text class="count-value">{{ item.participant_count || 0 }} / {{ item.max_participants || '—' }} 人</text></view></view>
              <view v-show="!isJoined(item) && !isFull(item) && !isClosed(item)" class="btn btn-primary btn-small" role="button" @click.stop="join(item.id)">加入</view>
              <view v-show="isJoined(item) || isFull(item) || isClosed(item)" class="detail-link"><text>查看详情</text><AppIcon name="chevron-right" size="sm" /></view>
            </view>
          </view>
        </template>
      </view>
    </view>

    <button class="fab" aria-label="发起约球" @click="go(store.signedIn ? '/pages/play/create' : '/pages/auth/login')"><AppIcon name="add" /></button>
    <AppTabBar active="play" />
  </view>
</template>

<style scoped lang="scss">
.play-section { margin-top: 1.25rem; }
.section-content { margin-top: .625rem; }
.play-list { display: flex; flex-direction: column; gap: .7rem; }
.play-card { padding: .9375rem; background: #fff; border: 1px solid #e2e7e3; border-radius: .875rem; }
.play-head, .play-bottom { display: flex; align-items: center; justify-content: space-between; gap: .75rem; }
.play-title { min-width: 0; flex: 1; color: #18201d; font-size: 1rem; font-weight: 700; line-height: 1.4; overflow-wrap: anywhere; }
.play-meta { display: flex; align-items: center; gap: .4rem; margin-top: .5rem; color: #66706b; font-size: .8125rem; }
.play-bottom { margin-top: .8rem; padding-top: .72rem; border-top: 1px solid #edf0ee; }
.play-info { display: flex; align-items: center; gap: .75rem; }
.level { color: #456059; font-size: .75rem; font-weight: 700; }
.count, .detail-link { display: flex; align-items: center; gap: .25rem; color: #66706b; font-size: .8125rem; }
.detail-link { color: #173f35; font-weight: 700; }
</style>
