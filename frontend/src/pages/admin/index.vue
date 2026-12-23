<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { currentOrganization, useOrganizationBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useOrganizationBoundary()
import { computed } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import EmptyState from '../../components/EmptyState.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import { useAppStore } from '../../stores/app'
import { activateOnKey, go, signInFor } from '../../utils/ui'

const store = useAppStore()
onShow(() => { store.initApi(); if (store.signedIn) void store.loadAccess() })

const sections = computed(() => [
  { label: '组织与成员', items: [
    { label: '成员审核', description: '处理入会申请', icon: 'member-qr', path: '/pages/admin/membership-review', allowed: store.hasPermission('MEMBERSHIP_REVIEW') && !currentOrganization.value?.role },
    { label: '组织与成员', description: '审核申请、查看名单与处理职务', icon: 'people', path: '/pages/organization/detail',
      allowed: store.hasPermission('MEMBERSHIP_REVIEW') && Boolean(currentOrganization.value?.role) },
    { label: '验证成员身份', description: '核验现场出示的动态身份码', icon: 'member-qr', path: '/pages/membership/verify', allowed: store.hasPermission('MEMBERSHIP_REVIEW') },
    { label: store.hasPermission('ROLE_MANAGE') ? '成员与职务' : '成员名单',
      description: store.hasPermission('ROLE_MANAGE') ? '查看名单、调整职务或成员资格' : '查看名单和成员资格',
      icon: 'people', path: '/pages/admin/members', allowed: store.hasPermission('MEMBERSHIP_REVIEW') && !currentOrganization.value?.role }
  ]},
  { label: '赛事与内容', items: [
    { label: '赛事管理', description: '创建赛事、管理赛程与结果', icon: 'competition', path: '/pages/admin/competitions', allowed: store.canManage },
    { label: '公告管理', description: '发布、编辑和置顶公告', icon: 'announcement', path: '/pages/admin/announcements', allowed: store.hasPermission('ANNOUNCEMENT_MANAGE') },
    { label: '论坛举报', description: '处理球友提交的举报', icon: 'community', path: '/pages/admin/forum-reports', allowed: store.hasPermission('FORUM_MODERATE') }
  ]}
].map(group => ({ ...group, items: group.items.filter(item => item.allowed) })).filter(group => group.items.length))
function open(path: string) {
  if (path === '/pages/organization/detail' && currentOrganization.value) {
    go(path, { id: currentOrganization.value.id, from: 'workspace' })
  } else go(path)
}
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs">
    <AppHeader title="管理中心" backable />
    <EmptyState v-if="!store.signedIn" title="登录后进入管理中心" action="去登录" @action="signInFor('/pages/admin/index')" />
    <LoadingState v-else-if="store.accessStatus === 'loading' || store.accessStatus === 'idle'" text="正在核实管理权限" />
    <ErrorState v-else-if="store.accessStatus === 'error'" title="暂时无法核实管理权限" @retry="store.loadAccess()" />
    <EmptyState v-else-if="!sections.length" title="当前账号没有管理权限" description="请使用有管理职务的账号" />
    <template v-else>
    <view v-for="group in sections" :key="group.label" class="admin-group">
      <text class="section-title">{{ group.label }}</text>
      <view class="menu-list admin-menu">
        <button v-for="item in group.items" :key="item.path" class="admin-row" role="button" tabindex="0" :aria-label="item.label"
          @click="open(item.path)" @keydown="activateOnKey($event, () => open(item.path))">
          <AppIcon :name="item.icon" muted />
          <view class="admin-copy"><text class="row-title">{{ item.label }}</text><text class="row-meta">{{ item.description }}</text></view>
          <AppIcon name="chevron-right" />
        </button>
      </view>
    </view>
    </template>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.admin-group + .admin-group { margin-top: 1.35rem; }
.admin-menu { margin-top: .6rem; }
.admin-row { display: flex; width: 100%; min-height: 4rem; align-items: center; gap: .75rem; margin: 0; padding: .55rem 0; background: transparent; border-radius: 0; border-bottom: 1px solid #e7eae8; text-align: left; line-height: 1.4; }
.admin-row:last-child { border-bottom: 0; }
.admin-row::after { border: 0; }
.admin-copy { flex: 1; min-width: 0; overflow-wrap: anywhere; }
</style>
