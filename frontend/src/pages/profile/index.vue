<script setup lang="ts">
import { computed } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { useAppStore } from '../../stores/app'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import AppTabBar from '../../components/AppTabBar.vue'
import UserAvatar from '../../components/UserAvatar.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import { jobNames } from '../../services/memberAdmin'
import { activateOnKey, go, signInFor } from '../../utils/ui'

type MenuItem = { label: string; icon: string; path?: string; auth?: boolean; action?: 'about'; section?: string }

const store = useAppStore()
onShow(() => {
  store.initApi()
  if(store.signedIn) void Promise.allSettled([store.loadPrivate(),store.loadLeaderboard()])
})

const rank = computed(() => store.rating ? store.leaderboard.findIndex(item => item.user_id === store.rating?.user_id) + 1 : 0)
const memberNumber = computed(() => store.membership?.memberNumber || '')
const jobs = computed(() => jobNames(store.access?.roles))
const identityLabel = computed(() => {
  if (store.accessStatus === 'error') return '身份暂未核实'
  if (store.accessStatus !== 'success') return '正在核实身份'
  if (jobs.value.length) return jobs.value.join(' · ')
  if (store.isMember) return '正式成员'
  if (store.membership) return '成员资格已结束'
  return '普通用户'
})
const pending = computed(() => store.applicationStatus === 'success' && store.application?.status === 'PENDING')
const rejected = computed(() => store.applicationStatus === 'success' && store.application?.status === 'REJECTED')

const activityMenus: MenuItem[] = [
  { label: '我的比赛', icon: 'competition', path: '/pages/profile/activity', section: 'competitions', auth: true },
  { label: '我的约球', icon: 'play', path: '/pages/profile/activity', section: 'play', auth: true },
  { label: '我的发布', icon: 'community', path: '/pages/profile/activity', section: 'posts', auth: true }
]
const serviceMenus: MenuItem[] = [
  { label: '通知中心', icon: 'notification', path: '/pages/community/notifications', auth: true },
  { label: '关于开源乓协', icon: 'info', action: 'about' },
  { label: '账号设置', icon: 'settings', path: '/pages/profile/settings', auth: true }
]

function openMenu(item: MenuItem) {
  if (item.auth && !store.signedIn) return signInFor(item.path && item.section ? `${item.path}?section=${encodeURIComponent(item.section)}` : item.path)
  if (item.path) return go(item.path, item.section ? { section: item.section } : undefined)
  if (item.action === 'about') {
    uni.showModal({
      title: '关于开源乓协',
      content: '开源乓协是个人学习与娱乐性质的独立开发项目，并非学校或相关学生组织官方产品。',
      showCancel: false,
      confirmText: '知道了'
    })
    return
  }
}
</script>

<template>
  <view class="app-shell profile-home" data-root-view="/pages/profile/index">
    <AppHeader title="我的" />

    <view class="profile-card">
      <template v-if="!store.signedIn">
        <view class="profile-main">
          <UserAvatar placeholder size="lg" />
          <view class="profile-copy"><text class="profile-name">未登录</text><text class="profile-description">登录后查看成员身份和个人活动记录。</text></view>
        </view>
        <view class="auth-actions">
          <button class="btn btn-primary btn-block" @click="go('/pages/auth/login')">登录</button>
          <button class="register-link" role="button" tabindex="0" @click="go('/pages/auth/register')"
            @keydown="activateOnKey($event, () => go('/pages/auth/register'))">注册账号</button>
        </view>
      </template>

      <LoadingState v-else-if="store.profileStatus === 'loading'" text="正在加载个人资料" />
      <ErrorState v-else-if="store.profileStatus === 'error'" title="暂时无法加载个人资料" description="其他个人入口仍可使用" @retry="store.loadPrivate().catch(() => undefined)" />

      <template v-else>
        <view class="profile-main">
          <UserAvatar :name="store.me?.nickname" :src="store.me?.avatarUrl" size="lg" />
          <view class="profile-copy">
            <text class="profile-name">{{ store.me?.nickname || '开源乓协用户' }}</text>
            <view class="identity">
              <StatusBadge :label="identityLabel" :status="store.isMember || jobs.length ? 'ACTIVE' : 'UNKNOWN'" />
              <text v-if="store.isMember && memberNumber" class="member-no">{{ memberNumber }}</text>
            </view>
          </view>
          <button class="btn btn-text edit-button" role="button" tabindex="0" @click="go('/pages/profile/edit')"
            @keydown="activateOnKey($event, () => go('/pages/profile/edit'))">编辑资料</button>
        </view>

        <ErrorState v-if="store.accessStatus === 'error'" class="identity-error" title="暂时无法核实成员身份"
          description="重试后可查看职务和成员入口。" @retry="store.loadAccess()" />
        <view v-else-if="store.isMember" class="stat-strip">
          <view class="stat-item"><text class="stat-value">{{ store.ratingText }}</text><text class="stat-label">积分</text></view>
          <view class="stat-item"><text class="stat-value">{{ rank || '—' }}</text><text class="stat-label">排名</text></view>
          <view class="stat-item"><text class="stat-value">{{ store.winRate }}</text><text class="stat-label">胜率</text></view>
        </view>
        <button v-if="store.isMember" class="membership-entry entry-button" role="button" tabindex="0" aria-label="成员身份卡"
          @click="go('/pages/membership/card')" @keydown="activateOnKey($event, () => go('/pages/membership/card'))">
          <view class="membership-icon"><AppIcon name="member-qr" /></view>
          <view><text>成员身份卡</text><text>查看动态身份码</text></view>
          <AppIcon name="chevron-right" />
        </button>
        <button v-else-if="store.accessStatus === 'success' && store.membership" class="membership-entry entry-button" role="button" tabindex="0" aria-label="历史积分"
          @click="go('/pages/rating/mine')" @keydown="activateOnKey($event, () => go('/pages/rating/mine'))">
          <view class="membership-icon"><AppIcon name="competition" /></view>
          <view><text>历史积分</text><text>成员资格已结束，历史积分和战绩仍可查看</text></view>
          <AppIcon name="chevron-right" />
        </button>
        <button v-else-if="store.canApply" class="membership-entry entry-button" role="button" tabindex="0"
          :aria-label="pending || rejected ? '查看入会申请' : '加入开源乓协'"
          @click="go('/pages/membership/apply')" @keydown="activateOnKey($event, () => go('/pages/membership/apply'))">
          <view class="membership-icon"><AppIcon name="member-qr" /></view>
          <view><text>{{ pending || rejected ? '查看入会申请' : '加入开源乓协' }}</text><text>{{ pending ? '申请已提交，等待审核' : rejected ? '查看审核结果或重新申请' : '申请成为正式成员' }}</text></view>
          <AppIcon name="chevron-right" />
        </button>
      </template>
    </view>

    <view v-if="store.canOpenAdmin" class="menu-list profile-menu admin-section">
      <button class="profile-row entry-button" role="button" tabindex="0" aria-label="管理中心"
        @click="go('/pages/admin/index')" @keydown="activateOnKey($event, () => go('/pages/admin/index'))">
        <AppIcon name="admin" />
        <view class="row-label"><text>管理中心</text><text class="row-meta">成员、赛事与内容管理</text></view>
        <AppIcon name="chevron-right" />
      </button>
    </view>

    <text class="profile-group-title">我的活动</text>
    <view class="menu-list profile-menu grouped-menu">
      <button v-if="store.isMember" class="profile-row entry-button" role="button" tabindex="0" aria-label="我的积分"
        @click="go('/pages/rating/mine')" @keydown="activateOnKey($event, () => go('/pages/rating/mine'))">
        <AppIcon name="competition" muted /><text class="row-label">我的积分</text><AppIcon name="chevron-right" />
      </button>
      <button v-for="item in activityMenus" :key="item.label" class="profile-row entry-button" role="button" tabindex="0"
        :aria-label="item.label" @click="openMenu(item)" @keydown="activateOnKey($event, () => openMenu(item))">
        <AppIcon :name="item.icon" muted />
        <text class="row-label">{{ item.label }}</text>
        <AppIcon name="chevron-right" />
      </button>
    </view>

    <text class="profile-group-title">账户与帮助</text>
    <view class="menu-list profile-menu grouped-menu">
      <button v-for="item in serviceMenus" :key="item.label" class="profile-row entry-button" role="button" tabindex="0"
        :aria-label="item.label" @click="openMenu(item)" @keydown="activateOnKey($event, () => openMenu(item))">
        <AppIcon :name="item.icon" muted />
        <text class="row-label">{{ item.label }}</text>
        <AppIcon name="chevron-right" />
      </button>
    </view>

    <AppTabBar active="profile" />
  </view>
</template>

<style scoped lang="scss">
.profile-card { padding: 1rem; background: #fff; border: 1px solid #e2e7e3; border-radius: .875rem; }
.profile-main { display: flex; align-items: center; gap: .875rem; }
.profile-copy { min-width: 0; flex: 1; }
.profile-name { display: block; color: #18201d; font-size: 1.125rem; font-weight: 800; line-height: 1.3; overflow-wrap: anywhere; }
.profile-description { display: block; margin-top: .25rem; color: #66706b; font-size: .8125rem; line-height: 1.45; }
.identity { display: flex; flex-wrap: wrap; align-items: center; gap: .4rem; margin-top: .35rem; }
.identity-error { margin-top: .85rem; }
.member-no { color: #66706b; font-size: .75rem; }
.edit-button { min-width: 2.75rem; min-height: 2.75rem; padding: 0 .25rem; color: #173f35; background: transparent !important; font-size: .8125rem; font-weight: 700; }
.auth-actions { margin-top: 1rem; }
.register-link { display: flex; min-height: 2.75rem; align-items: center; justify-content: center; margin: .35rem auto 0; padding: 0 .75rem; color: #173f35; background: transparent; font-size: .875rem; font-weight: 700; line-height: 1.4; }
.register-link::after { border: 0; }
.register-link:focus-visible { outline: 2px solid #28604d; }
.stat-strip { margin-top: 1rem; padding: .875rem 0 0; border-top: 1px solid #e7eae8; }
.membership-entry { display: flex; min-height: 4.5rem; align-items: center; gap: .7rem; margin-top: 1rem; padding-top: .875rem; border-top: 1px solid #e7eae8; }
.membership-icon { display: flex; width: 2.25rem; height: 2.25rem; align-items: center; justify-content: center; border-radius: .65rem; background: #eef3f0; }
.membership-entry > view:nth-child(2) { min-width: 0; flex: 1; }
.membership-entry > view:nth-child(2) text:first-child { display: block; font-size: .875rem; font-weight: 700; }
.membership-entry > view:nth-child(2) text:last-child { display: block; margin-top: .2rem; color: #66706b; font-size: .75rem; line-height: 1.4; }
.profile-menu { margin-top: 1rem; }
.profile-group-title { display: block; margin: 1.125rem 0 .45rem; color: #52605a; font-size: .875rem; font-weight: 700; }
.grouped-menu { margin-top: 0; }
.profile-row { display: flex; min-height: 3.75rem; align-items: center; gap: .75rem; border-bottom: 1px solid #e7eae8; }
.profile-row:last-child { border-bottom: 0; }
.row-label { min-width: 0; flex: 1; color: #252d29; font-size: .9375rem; font-weight: 600; }
.entry-button { width: 100%; box-sizing: border-box; padding-right: 0; padding-left: 0; color: inherit; background: transparent; border-radius: 0; text-align: left; line-height: 1.4; }
.entry-button::after { border: 0; }
.entry-button:focus-visible { outline: 2px solid #28604d; outline-offset: -2px; }
.admin-section .profile-row { min-height: 4rem; }
.legal { display: block; padding: 1.25rem .75rem 0; color: #7b837f; text-align: center; font-size: .75rem; line-height: 1.55; }
</style>
