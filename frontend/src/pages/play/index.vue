<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useOrganizationBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useOrganizationBoundary()
import AppSegmentOption from '../../components/AppSegmentOption.vue'
import { computed, ref } from 'vue'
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
import { activateOnKey, formatDate, go, playLevel, signInFor } from '../../utils/ui'

const store = useAppStore()
const filter = ref<'UPCOMING' | 'OPEN' | 'FULL' | 'HISTORY'>('UPCOMING')
const filters = [['UPCOMING', '近期'], ['OPEN', '可加入'], ['FULL', '已满'], ['HISTORY', '历史']] as const
const isFull = (item: Post) => Boolean(item.max_participants && Number(item.participant_count || 0) >= item.max_participants)
const isClosed = (item: Post) => ['CANCELLED', 'ENDED', 'CLOSED'].includes(item.status || '')
const visible = computed(() => store.playPosts.filter((item) => filter.value === 'HISTORY' ? isClosed(item)
  : !isClosed(item) && (filter.value === 'UPCOMING' || (filter.value === 'FULL' ? isFull(item) : !isFull(item) && !item.joined))))
const statusLabel = (item:Post) => item.status === 'CANCELLED' ? '已取消' : isClosed(item) ? '已结束' : item.joined ? '已加入' : '已满'
const sectionTitle = computed(() => ({ UPCOMING: '近期约球', OPEN: '可加入的约球', FULL: '已满的约球', HISTORY: '历史约球' })[filter.value])
const emptyDescription = computed(() => ({
  UPCOMING: '近期还没有约球安排。你可以发起一场。',
  OPEN: '目前没有空余名额。可查看近期约球，或发起一场。',
  FULL: '可切换到「可加入」寻找仍有名额的约球。',
  HISTORY: '已结束和已取消的约球会在这里显示。',
})[filter.value])

onShow(() => { store.initApi(); store.error = ''; store.success = ''; void store.loadPlayPosts().catch(() => undefined) })
async function join(id: string) {
  if (!store.signedIn) return signInFor(`/pages/play/detail?id=${encodeURIComponent(id)}`)
  if (store.loading) return
  try { await store.joinPlayPost(id) } catch { /* Store renders feedback. */ }
}
function createPlay() {
  const path = '/pages/play/create'
  if (store.signedIn) go(path)
  else signInFor(path)
}
</script>

<template>
  <view v-if="legacyReady" class="app-shell play-home" data-root-view="/pages/play/index">
    <AppHeader title="约球" subtitle="找球友，约一场练习" />
    <view class="segment" role="group" aria-label="约球状态">
      <AppSegmentOption v-for="item in filters" :key="item[0]" :label="item[1]" :active="filter === item[0]" @select="filter = item[0]" />
    </view>

    <view class="section play-section">
      <SectionHeader :title="sectionTitle" action="发起约球" primary @action="createPlay" />
      <view v-if="store.error" class="notice notice-error" role="alert">{{ store.error }}</view>
      <view v-if="store.success" class="notice notice-success" role="status">{{ store.success }}</view>
      <view class="section-content play-list">
        <LoadingState v-if="store.playPostsStatus === 'loading'" variant="list" text="正在加载约球" :rows="3" />
        <ErrorState v-else-if="store.playPostsStatus === 'error'" title="暂时无法加载约球" description="请检查网络后重试。" @retry="store.loadPlayPosts()" />
        <EmptyState v-else-if="!visible.length" title="暂无约球" :description="emptyDescription" />
        <template v-else>
          <view v-for="item in visible" :key="item.id" class="play-card" @click="go('/pages/play/detail', { id: item.id })">
            <view class="play-head"><text class="play-title">{{ item.title }}</text><StatusBadge v-if="item.joined || isFull(item) || isClosed(item)" :status="isClosed(item) ? 'CANCELLED' : item.joined ? 'ACTIVE' : 'SOLD'" :label="statusLabel(item)" /></view>
            <view class="play-meta"><AppIcon name="calendar" size="sm" muted /><text>{{ formatDate(item.event_time) }}</text></view>
            <view class="play-meta"><AppIcon name="location" size="sm" muted /><text>{{ item.location || '地点待定' }}</text></view>
            <view class="play-bottom">
              <view class="play-info"><text class="level">{{ playLevel(item) }}</text><view class="count"><AppIcon name="people" size="sm" muted /><text>{{ item.participant_count || 0 }} / {{ item.max_participants || '—' }} 人</text></view></view>
              <button v-if="store.signedIn && !item.joined && !isFull(item) && !isClosed(item)" class="btn btn-secondary play-join"
                role="button" tabindex="0" :disabled="store.loading" @click.stop="join(item.id)" @keydown="activateOnKey($event, () => join(item.id))">加入约球</button>
              <button v-else class="btn btn-text detail-link" role="button" tabindex="0"
                @click.stop="go('/pages/play/detail', { id: item.id })" @keydown="activateOnKey($event, () => go('/pages/play/detail', { id: item.id }))"
              >查看详情<AppIcon name="chevron-right" size="sm" /></button>
            </view>
          </view>
        </template>
      </view>
    </view>

    <AppTabBar active="play" />
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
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
.play-info { display: flex; min-width: 0; flex-wrap: wrap; align-items: center; gap: .25rem .75rem; }
.play-join { min-height: 2.75rem; flex: 0 0 auto; padding: 0 .65rem; font-size: .875rem; }
.play-meta > text { min-width: 0; overflow-wrap: anywhere; }
.level { color: #456059; font-size: .75rem; font-weight: 700; }
.count, .detail-link { display: flex; align-items: center; gap: .25rem; color: #66706b; font-size: .8125rem; }
.detail-link { flex: 0 0 auto; padding-right: 0; color: #173f35; font-weight: 700; }
</style>
