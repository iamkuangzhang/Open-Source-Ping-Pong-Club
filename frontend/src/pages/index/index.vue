<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import AppTabBar from '../../components/AppTabBar.vue'
import EmptyState from '../../components/EmptyState.vue'
import LoadingState from '../../components/LoadingState.vue'
import SectionHeader from '../../components/SectionHeader.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import UserAvatar from '../../components/UserAvatar.vue'
import { useAppStore } from '../../stores/app'
import { watchRefresh } from '../../utils/live-refresh'
import { formatDate, go } from '../../utils/ui'

const store = useAppStore()
let initialized = false
onMounted(async () => {
  await store.bootstrap()
  initialized = true
})
// 成员标识按版本号整体重建：H5 下 isMember 变化不自动重绘徽标。
const memberVersion = ref(0)
async function syncMembership() {
  if (!initialized) return
  const before = store.isMember
  await store.refreshMembership()
  if (before !== store.isMember) memberVersion.value++
}
onShow(() => {
  if (!initialized) return
  // 从约球、二手详情返回首页时同步最新状态，不依赖手动刷新浏览器。
  Promise.allSettled([store.loadPlayPosts(), store.loadMarketPosts(), syncMembership()])
})
// 管理员审核入会申请后即时刷新成员状态与首页标识。
const stopRefresh = watchRefresh('membership', () => { syncMembership().catch(() => undefined) },
  { onFocus: () => { syncMembership().catch(() => undefined) } })
onUnmounted(() => stopRefresh())

const rank = computed(() => store.rating
  ? store.leaderboard.findIndex((item) => item.user_id === store.rating?.user_id) + 1
  : 0)
const openCompetitions = computed(() => store.competitions.filter((item) => item.status === 'REGISTRATION').slice(0, 3))
const latestAnnouncements = computed(() => store.announcements.slice(0, 3))
const upcomingPlays = computed(() => store.playPosts.slice(0, 2))
const marketItems = computed(() => store.marketPosts.slice(0, 2))

const shortcuts = computed(() => {
  const items = [
    { label: '赛事', icon: 'competition', path: '/pages/competition/index' },
    { label: '约球', icon: 'play', path: '/pages/play/index' },
    { label: '社区', icon: 'community', path: '/pages/community/index' },
    { label: '论坛', icon: 'people', path: '/pages/forum/index' },
    { label: '排行榜', icon: 'badge', path: '/pages/rating/leaderboard' },
    { label: '成员卡', icon: 'member-qr', path: '/pages/membership/card' }
  ]
  return store.canManage
    ? [...items, { label: '管理后台', icon: 'admin', path: '/pages/admin/dashboard' }]
    : items
})
</script>

<template>
  <view class="app-shell home-page">
    <AppHeader title="开源乓协" subtitle="校园乒乓球活动平台" />

    <view class="hero">
      <template v-if="!store.signedIn">
        <view class="hero-copy">
          <text class="hero-title">加入球友圈，从这里开始</text>
          <text class="hero-desc">查看赛事、报名约球、浏览社区与二手信息</text>
        </view>
        <view class="hero-actions">
          <button class="btn btn-primary btn-small" @click="go('/pages/auth/login')">登录</button>
          <button class="btn btn-secondary btn-small" @click="go('/pages/auth/register')">注册</button>
        </view>
      </template>
      <template v-else>
        <view class="hero-user">
          <UserAvatar :name="store.me?.nickname" :src="store.me?.avatarUrl" size="lg" />
          <view class="hero-user-copy">
            <text class="hero-title">{{ store.me?.nickname || '球友' }}</text>
            <view :key="memberVersion" class="hero-badges">
              <StatusBadge :status="store.isMember ? 'MEMBER' : 'USER'" :label="store.isMember ? '正式成员' : '注册用户'" />
              <text v-if="store.isMember" class="hero-metric">积分 {{ store.rating?.current_rating }} · 排名 #{{ rank || '—' }}</text>
            </view>
          </view>
        </view>
        <button v-if="!store.isMember" :key="'apply-' + memberVersion" class="btn btn-primary btn-small" @click="go('/pages/membership/apply')">申请加入</button>
      </template>
    </view>

    <text class="notice-legal">独立开发项目，不代表学校或相关学生组织官方授权。</text>

    <view class="section">
      <SectionHeader title="快捷入口" subtitle="常用功能一键到达" />
      <view class="shortcut-grid">
        <button v-for="item in shortcuts" :key="item.label" class="shortcut" @click="go(item.path)">
          <AppIcon :name="item.icon" size="lg" />
          <text>{{ item.label }}</text>
        </button>
      </view>
    </view>

    <view class="section">
      <SectionHeader title="正在报名" subtitle="近期可参与的赛事" action="全部" @action="go('/pages/competition/index')" />
      <LoadingState v-if="store.competitionsStatus === 'loading'" text="正在加载赛事" />
      <EmptyState v-else-if="!openCompetitions.length" title="暂无报名中赛事" description="可以看看其他板块" />
      <view v-else class="list">
        <view v-for="item in openCompetitions" :key="item.id" class="list-row" @click="go('/pages/competition/detail', { id: item.id })">
          <view class="row-main">
            <text class="row-title">{{ item.title }}</text>
            <text class="row-meta">{{ item.location || '地点待定' }} · {{ formatDate(item.registration_end, false) }} 截止</text>
          </view>
          <StatusBadge :status="item.status" label="报名中" />
        </view>
      </view>
    </view>

    <view class="section">
      <SectionHeader title="最新公告" action="更多" @action="go('/pages/community/index')" />
      <view v-if="latestAnnouncements.length" class="list">
        <view v-for="item in latestAnnouncements" :key="item.id" class="list-row" @click="go('/pages/community/announcement-detail', { id: item.id })">
          <view class="row-main">
            <text class="row-title">{{ item.title }}</text>
            <text class="row-meta">{{ formatDate(item.created_at) }}</text>
          </view>
          <AppIcon name="chevron-right" size="sm" muted />
        </view>
      </view>
      <EmptyState v-else title="暂无公告" description="社区有新动态时会显示在这里" />
    </view>

    <view class="section">
      <SectionHeader title="近期约球" action="更多" @action="go('/pages/play/index')" />
      <view v-if="upcomingPlays.length" class="list">
        <view v-for="item in upcomingPlays" :key="item.id" class="list-row" @click="go('/pages/play/detail', { id: item.id })">
          <view class="row-main">
            <text class="row-title">{{ item.title }}</text>
            <text class="row-meta">{{ item.location || '地点待定' }} · {{ formatDate(item.event_time) }}</text>
          </view>
          <AppIcon name="chevron-right" size="sm" muted />
        </view>
      </view>
      <EmptyState v-else title="暂无约球" description="发起一场球局吧" />
    </view>

    <view class="section">
      <SectionHeader title="二手推荐" action="更多" @action="go('/pages/community/index')" />
      <view v-if="marketItems.length" class="list">
        <view v-for="item in marketItems" :key="item.id" class="list-row" @click="go('/pages/community/market-detail', { id: item.id })">
          <view class="row-main">
            <text class="row-title">{{ item.title }}</text>
            <text class="row-meta">{{ item.status === 'SOLD' ? '已售' : '在售' }} · {{ formatDate(item.created_at) }}</text>
          </view>
          <AppIcon name="chevron-right" size="sm" muted />
        </view>
      </view>
      <EmptyState v-else title="暂无二手信息" description="首页会展示最新发布的物品" />
    </view>

    <AppTabBar active="home" />
  </view>
</template>

<style scoped>
.home-page { padding-bottom: 6.5rem; }
.hero { display: flex; align-items: center; justify-content: space-between; gap: 1rem; margin-top: 1rem; padding: 1.25rem; background: #eef3f0; border-radius: .875rem; }
.hero-copy, .hero-user-copy { display: flex; min-width: 0; flex: 1; flex-direction: column; gap: .4rem; }
.hero-title { font-size: 1.0625rem; font-weight: 700; }
.hero-desc, .hero-metric { color: #66706b; font-size: .75rem; }
.hero-user { display: flex; min-width: 0; flex: 1; align-items: center; gap: .75rem; }
.hero-badges { display: flex; flex-wrap: wrap; align-items: center; gap: .5rem; }
.hero-actions { display: flex; gap: .5rem; }
.notice-legal { display: block; margin-top: .75rem; color: #89908d; font-size: .6875rem; }
.section { margin-top: 1.5rem; }
.shortcut-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: .6rem; margin-top: .6rem; }
.shortcut { display: flex; flex-direction: column; align-items: center; gap: .35rem; padding: .7rem .2rem; background: #fff; border: 1px solid #e7eae8; border-radius: .6875rem; font-size: .75rem; }
.shortcut::after { display: none; }
.list { margin-top: .5rem; }
.list-row { display: flex; align-items: center; justify-content: space-between; gap: .75rem; padding: .8rem 0; border-bottom: 1px solid #eef1ef; }
.row-main { display: flex; min-width: 0; flex-direction: column; gap: .25rem; }
.row-title { overflow: hidden; font-size: .875rem; font-weight: 600; text-overflow: ellipsis; white-space: nowrap; }
.row-meta { color: #89908d; font-size: .75rem; }
</style>
