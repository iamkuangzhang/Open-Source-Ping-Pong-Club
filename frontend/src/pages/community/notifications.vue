<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useCompetitionBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useCompetitionBoundary()
import { computed, onMounted, ref } from 'vue'
import AppHeader from '../../components/AppHeader.vue'
import EmptyState from '../../components/EmptyState.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import { useAppStore } from '../../stores/app'
import type { AppNotification } from '../../stores/app'
import { activateOnKey, formatDate, go, signInFor } from '../../utils/ui'

const store = useAppStore()
const unread = computed(() => store.unreadNotificationCount)
const pending = ref(false)
const subtitle = computed(() => !store.notifications.length ? undefined
  : unread.value ? `${unread.value} 条未读` : '没有未读通知')

function relatedPath(item: AppNotification) {
  if (item.related_type === 'MEMBERSHIP') return '/pages/membership/apply'
  if (!item.related_id) return ''
  if (item.related_type === 'COMPETITION') return `/pages/competition/detail?id=${encodeURIComponent(item.related_id)}`
  if (item.related_type === 'PLAY') return `/pages/play/detail?id=${encodeURIComponent(item.related_id)}`
  return ''
}

onMounted(async () => {
  store.success = ''
  store.error = ''
  await store.loadPrivate()
})

async function markRead(item: AppNotification) {
  if (pending.value) return
  pending.value = true
  try {
    if (!item.read_at) {
      try { await store.readNotification(item.id) }
      catch { uni.showToast({ title: '标记已读失败，请稍后重试', icon: 'none' }) }
    }
    const target = relatedPath(item)
    if (target) go(target)
  } finally {
    pending.value = false
  }
}

async function markAll() {
  if (!unread.value || pending.value) return
  pending.value = true
  try {
    await store.readAllNotifications()
    uni.showToast({ title: '已全部标记为已读', icon: 'none' })
  } catch {
    uni.showToast({ title: '操作失败，请稍后重试', icon: 'none' })
  } finally { pending.value = false }
}

async function retry() {
  await store.loadPrivate().catch(() => undefined)
}
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs">
    <AppHeader
      title="通知中心"
      :subtitle="subtitle"
      backable
      :action="unread ? '全部已读' : undefined"
      action-label="全部标为已读"
      @action="markAll"
    />

    <EmptyState
      v-if="!store.signedIn"
      title="登录后查看通知"
      description="通知与账号绑定，仅本人可见"
      icon="notification"
      action="去登录"
      @action="signInFor('/pages/community/notifications')"
    />
    <template v-else>
      <LoadingState v-if="store.notificationsStatus === 'loading'" variant="list" :rows="3" text="正在加载通知" />
      <ErrorState
        v-else-if="store.notificationsStatus === 'error'"
        title="暂时无法加载通知"
        description="请稍后重试"
        @retry="retry"
      />
      <EmptyState
        v-else-if="!store.notifications.length"
        title="暂无通知"
        description="报名、审核和比赛通知会显示在这里"
      />
      <view v-else class="notification-list">
        <view
          v-for="item in store.notifications"
          :key="item.id"
          :class="['notification', { unread: !item.read_at }]"
          :role="!item.read_at || relatedPath(item) ? 'button' : undefined"
          :tabindex="!item.read_at || relatedPath(item) ? 0 : undefined"
          :aria-disabled="pending && (!item.read_at || !!relatedPath(item))"
          @click="markRead(item)"
          @keydown="activateOnKey($event, () => markRead(item))"
        >
          <view class="dot" />
          <view class="notification-main">
            <view class="notification-head">
              <text class="row-title">{{ item.title }}</text>
              <text v-if="!item.read_at" class="unread-badge">未读</text>
            </view>
            <text class="content">{{ item.content }}</text>
            <text class="time">{{ formatDate(item.created_at) }}</text>
            <text v-if="relatedPath(item)" class="row-meta link">查看详情</text>
            <text v-else-if="!item.read_at" class="row-meta link">标为已读</text>
          </view>
        </view>
      </view>

    </template>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.notification-list { margin-top: .5rem; border-top: 1px solid #e2e7e3; }
.notification { display: grid; padding: 1rem 0; border-bottom: 1px solid #e2e7e3; grid-template-columns: .75rem 1fr; }
.notification:focus-visible { outline: 2px solid #365148; outline-offset: 2px; }
.notification.unread .row-title { color: #173f35; }
.dot { width: .4rem; height: .4rem; margin-top: .45rem; border-radius: 50%; background: transparent; }
.notification.unread .dot { background: #c9a742; }
.notification-main { min-width: 0; }
.notification-head { display: flex; align-items: center; gap: .4rem; }
.unread-badge { flex: 0 0 auto; padding: 0 .4rem; color: #765a12; background: #faf3d7; border-radius: 999px; font-size: .75rem; font-weight: 700; line-height: 1.5; }
.content, .time { display: block; margin-top: .35rem; color: #66706b; font-size: .8125rem; line-height: 1.55; overflow-wrap: anywhere; }
.time { font-size: .75rem; }
</style>
