<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import BottomAction from '../../components/BottomAction.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import LoadingState from '../../components/LoadingState.vue'
import { api, type ApiError } from '../../services/api'
import { useAppStore, type Post } from '../../stores/app'
import { formatDate, go, playDescription, playLevel } from '../../utils/ui'
import { syncPlayDetailDom } from '../../utils/instant-dom'

const store = useAppStore()
const item = ref<Post | null>(null)
const joined = ref(false)
const submitting = ref(false)
const full = computed(() => Boolean(item.value?.max_participants && Number(item.value?.participant_count || 0) >= item.value.max_participants))
const closed = computed(() => ['CANCELLED', 'ENDED', 'CLOSED'].includes(item.value?.status || ''))

// H5 已渲染节点不总随响应式状态重绘，状态变更后直接对齐底部按钮与人数。
function paint() {
  syncPlayDetailDom({ joined: joined.value, full: full.value, submitting: submitting.value })
  if (typeof document !== 'undefined') {
    const count = document.querySelector('.info-list b[data-role="participant-count"]')
    if (count) (count as HTMLElement).innerText = `${item.value?.participant_count || 0} / ${item.value?.max_participants || '—'} 人`
  }
}

function applyPost(post: Post) {
  item.value = post
  // PostgreSQL count 可能返回数字或字符串，统一转换为布尔值。
  joined.value = Boolean(Number(post.joined) > 0)
  // 替换列表对象而不原地修改，确保返回列表时徽标和按钮一定重新渲染。
  store.playPosts = store.playPosts.map(entry => entry.id === post.id
    ? { ...entry, participant_count: post.participant_count, joined: post.joined, min_rating: post.min_rating, max_rating: post.max_rating }
    : entry)
  paint()
}

async function loadPost(id: string) {
  applyPost(await api.get<Post>(`/play-posts/${id}`))
}

onLoad(async (query) => {
  store.initApi()
  const id = query?.id
  if (!id) return
  try {
    await loadPost(id)
  } catch {
    uni.showToast({ title: '约球详情加载失败，请返回后重试', icon: 'none' })
  }
})

async function toggleJoin() {
  if (!store.signedIn) return go('/pages/auth/login')
  if (!item.value || submitting.value || (full.value && !joined.value)) return
  const post = item.value
  const wasJoined = joined.value
  const previousCount = Number(item.value.participant_count || 0)
  submitting.value = true
  store.error = ''
  // 先更新当前界面，请求失败时再回滚，避免必须刷新浏览器才能看到结果。
  joined.value = !wasJoined
  item.value.participant_count = Math.max(0, previousCount + (wasJoined ? -1 : 1))
  paint()
  try {
    if (wasJoined) {
      await store.leavePlayPost(post.id)
      uni.showToast({ title: '已退出约球', icon: 'none' })
    } else {
      await store.joinPlayPost(post.id)
      uni.showToast({ title: '已加入约球', icon: 'none' })
    }
    // 服务端最终状态在后台校准，不阻塞按钮切换。
    void loadPost(post.id).catch(() => undefined)
  } catch (error) {
    joined.value = wasJoined
    if (item.value) item.value.participant_count = previousCount
    paint()
    const apiError = error as ApiError
    const message = apiError.code === 'PLAY_ALREADY_JOINED' ? '你已经加入该约球'
      : apiError.code === 'PLAY_POST_FULL' ? '名额刚刚已满，请看看其他约球'
      : store.error || '操作失败，请重试'
    uni.showToast({ title: message, icon: 'none' })
    if (apiError.code === 'PLAY_ALREADY_JOINED' || apiError.code === 'PLAY_POST_FULL') {
      await loadPost(post.id).catch(() => undefined)
    }
  } finally {
    submitting.value = false
    paint()
  }
}
</script>

<template>
  <view class="app-shell no-tabs detail-page">
    <AppHeader title="约球详情" backable />
    <LoadingState v-if="!item" />
    <template v-else>
      <view class="title-line"><text class="page-title">{{ item.title }}</text><StatusBadge v-show="joined || full || closed" :status="joined ? 'ACTIVE' : full ? 'SOLD' : item.status" :label="joined ? '已加入' : full ? '已满' : undefined" /></view>
      <view class="info-list"><view><text>时间</text><b>{{ formatDate(item.event_time) }}</b></view><view><text>地点</text><b>{{ item.location || '地点待定' }}</b></view><view><text>人数</text><b data-role="participant-count">{{ item.participant_count || 0 }} / {{ item.max_participants || '—' }} 人</b></view><view><text>水平</text><b>{{ playLevel(item) }}</b></view><view><text>联系方式</text><b>{{ item.contact || '加入后联系发起人' }}</b></view></view>
      <view class="section"><text class="section-title">约球说明</text><text class="body-copy">{{ playDescription(item.content) || '发起人暂未补充说明' }}</text></view>
      <view v-if="store.error" class="notice notice-error">{{ store.error }}</view>
      <view v-if="full && !joined" class="notice">当前约球名额已满，可以返回看看其他约球。</view>
      <BottomAction v-if="!closed">
        <view v-show="joined" data-action="exit" class="btn btn-block btn-secondary" :class="{ 'is-disabled': submitting }" role="button" @click="toggleJoin">{{ submitting ? '处理中…' : '退出约球' }}</view>
        <view v-show="full && !joined" data-action="full" class="btn btn-block btn-secondary is-disabled">名额已满</view>
        <view v-show="!joined && !full" data-action="join" class="btn btn-block btn-primary" :class="{ 'is-disabled': submitting }" role="button" @click="toggleJoin">{{ submitting ? '处理中…' : '加入约球' }}</view>
      </BottomAction>
    </template>
  </view>
</template>

<style scoped>
.detail-page { padding-bottom: 6.5rem; }
.title-line { display: flex; align-items: flex-start; justify-content: space-between; gap: 1rem; padding: 1rem 0 1.5rem; }
.info-list { padding: 0 1rem; background: #fff; border-top: 1px solid #e2e7e3; border-bottom: 1px solid #e2e7e3; }
.info-list view { display: flex; min-height: 3.5rem; align-items: center; justify-content: space-between; gap: 1rem; border-bottom: 1px solid #e7eae8; font-size: .8125rem; }
.info-list view:last-child { border-bottom: 0; }
.info-list text { color: #66706b; }
.info-list b { max-width: 68%; text-align: right; font-weight: 600; }
.body-copy { display: block; margin-top: .75rem; }
</style>
