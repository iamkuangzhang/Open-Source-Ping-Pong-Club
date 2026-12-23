<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import ProfileMenuRow from '../../components/ProfileMenuRow.vue'
import { currentOrganization, directoryPath, useOrganizationBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useOrganizationBoundary()
import { computed } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { useAppStore } from '../../stores/app'
import AppHeader from '../../components/AppHeader.vue'
import AppTabBar from '../../components/AppTabBar.vue'
import UserAvatar from '../../components/UserAvatar.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import { activateOnKey, go, signInFor } from '../../utils/ui'

type MenuItem = { label: string; icon: string; path?: string; auth?: boolean; action?: 'about'; section?: string }

const store = useAppStore()
onShow(() => {
  store.initApi()
  if(store.signedIn) void Promise.allSettled([store.loadPrivate(),store.loadLeaderboard()])
})

const rank = computed(() => store.rating ? store.leaderboard.findIndex(item => item.user_id === store.rating?.user_id) + 1 : 0)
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
function openCurrentOrganization() {
  const org = currentOrganization.value
  if (org) go('/pages/organization/detail', { id: org.id, from: 'workspace' })
}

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
  <view v-if="legacyReady" class="app-shell profile-home" data-root-view="/pages/profile/index">
    <AppHeader title="我的" />
    <view class="profile-card profile-surface">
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
          </view>
          <button class="edit-button" role="button" tabindex="0" @click="go('/pages/profile/edit')"
            @keydown="activateOnKey($event, () => go('/pages/profile/edit'))">编辑资料</button>
        </view>
      </template>

      <template v-if="store.signedIn">
        <ErrorState v-if="store.accessStatus === 'error'" class="identity-error" title="暂时无法核实成员身份"
          description="重试后可查看职务和成员入口。" @retry="store.loadAccess()" />
        <view v-else-if="store.isMember" class="stat-strip">
          <view class="stat-item"><text class="stat-value">{{ store.ratingText }}</text><text class="stat-label">积分</text></view>
          <view class="stat-item"><text class="stat-value">{{ rank || '—' }}</text><text class="stat-label">排名</text></view>
          <view class="stat-item"><text class="stat-value">{{ store.winRate }}</text><text class="stat-label">胜率</text></view>
        </view>
      </template>
    </view>

    <view v-if="store.signedIn" class="profile-group">
      <text class="profile-group-title">组织与成员</text>
      <view class="profile-surface profile-menu organization-menu">
        <ProfileMenuRow v-if="currentOrganization" class="organization-context" title="当前组织" icon="people"
          @select="openCurrentOrganization" />
        <ProfileMenuRow v-if="currentOrganization" class="org-switch" separated title="切换组织" icon="switch" @select="go(directoryPath)" />
        <ProfileMenuRow v-if="store.isMember" separated title="成员身份卡" icon="member-qr" @select="go('/pages/membership/card')" />
        <ProfileMenuRow v-else-if="store.accessStatus === 'success' && store.membership"
          separated title="历史积分" icon="ranking" detail="成员资格已结束，仍可查看历史战绩" @select="go('/pages/rating/mine')" />
        <ProfileMenuRow v-else-if="store.canApply" separated icon="member-qr"
          :title="pending || rejected ? '查看入会申请' : '加入开源乓协'"
          :detail="pending ? '等待审核' : rejected ? '可重新申请' : undefined" @select="go('/pages/membership/apply')" />
        <ProfileMenuRow v-if="store.canOpenAdmin" separated title="管理中心" icon="admin" @select="go('/pages/admin/index')" />
      </view>
    </view>

    <view class="profile-group">
      <text class="profile-group-title">我的活动</text>
      <view class="profile-surface profile-menu">
        <ProfileMenuRow v-if="store.isMember" title="我的积分" icon="ranking" @select="go('/pages/rating/mine')" />
        <ProfileMenuRow v-for="(item, index) in activityMenus" :key="item.label"
          :separated="store.isMember || index > 0" :title="item.label" :icon="item.icon" @select="openMenu(item)" />
      </view>
    </view>

    <view class="profile-group">
      <text class="profile-group-title">账户与帮助</text>
      <view class="profile-surface profile-menu">
        <ProfileMenuRow v-for="(item, index) in serviceMenus" :key="item.label"
          :separated="index > 0" :title="item.label" :icon="item.icon" @select="openMenu(item)" />
      </view>
    </view>

    <AppTabBar active="profile" />
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped lang="scss">
.profile-surface { background: #fff; border: 1px solid #e2e7e3; border-radius: .875rem; }
.profile-card { padding: 1rem; }
.profile-main { display: flex; align-items: center; gap: .875rem; }
.profile-copy { min-width: 0; flex: 1; }
.profile-name { display: block; color: #18201d; font-size: 1.125rem; font-weight: 800; line-height: 1.3; overflow-wrap: anywhere; }
.profile-description { display: block; margin-top: .25rem; color: #66706b; font-size: .8125rem; line-height: 1.45; }
.identity-error { margin-top: .85rem; }
.edit-button { flex: 0 0 auto; min-width: 2.75rem; min-height: 2.75rem; display: flex; align-items: center;
  margin: 0; padding: 0 .55rem; color: #173f35; background: #eef3f0; border: 0; border-radius: .5rem;
  font-size: .875rem; font-weight: 600; line-height: 1.25; }
.edit-button::after { border: 0; }
.edit-button:focus-visible { outline: 2px solid #28604d; outline-offset: 1px; }
.auth-actions { margin-top: 1rem; }
.register-link { display: flex; min-height: 2.75rem; align-items: center; justify-content: center; margin: .35rem auto 0; padding: 0 .75rem; color: #173f35; background: transparent; font-size: .875rem; font-weight: 700; line-height: 1.4; }
.register-link::after { border: 0; }
.register-link:focus-visible { outline: 2px solid #28604d; }
.stat-strip { margin-top: .875rem; padding: .75rem 0 0; border-top: 1px solid #e7eae8; border-bottom: 0; }
.stat-value { color: #173f35; font-variant-numeric: tabular-nums; }
.profile-group { margin-top: 1.125rem; }
.profile-group-title { display: block; margin: 0 .125rem .45rem; color: #52605a; font-size: .875rem; font-weight: 700; }
.profile-menu { padding: 0 1rem; }
</style>
