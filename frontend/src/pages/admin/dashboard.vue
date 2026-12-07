<script setup lang="ts">
import { onMounted } from 'vue'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import UserAvatar from '../../components/UserAvatar.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import { useAppStore } from '../../stores/app'
import { go } from '../../utils/ui'

const store = useAppStore()
onMounted(async () => {
  await store.bootstrap()
  if (store.canModerateForum) await store.loadForumReportSummary().catch(() => undefined)
})
</script>

<template>
  <view class="app-shell no-tabs admin-dashboard">
    <AppHeader title="管理员工作台" subtitle="开源乓协 · 管理视角" />

    <view class="identity-card">
      <UserAvatar :name="store.me?.nickname" :src="store.me?.avatarUrl" size="lg" />
      <view class="identity-copy">
        <text class="identity-name">{{ store.me?.nickname || '管理员' }}</text>
        <view class="identity-badges">
          <StatusBadge status="ACTIVE" label="管理账号" />
          <StatusBadge :status="store.isMember ? 'MEMBER' : 'USER'" :label="store.isMember ? '正式成员' : '注册用户'" />
        </view>
      </view>
    </view>

    <view class="metrics">
      <view class="metric">
        <text class="metric-value">{{ store.adminApplications.length }}</text>
        <text class="metric-label">待审核入会</text>
      </view>
      <view class="metric">
        <text class="metric-value">{{ store.forumReportCounts.PENDING }}</text>
        <text class="metric-label">待处理举报</text>
      </view>
    </view>

    <view class="section">
      <text class="section-title">审核与治理</text>
      <view class="menu">
        <view class="menu-row" @click="go('/pages/admin/membership-review')">
          <view class="menu-icon"><AppIcon name="member-qr" /></view>
          <view class="menu-copy"><text class="row-title">成员审核</text><text class="row-meta">核对入会资料并通过或拒绝申请</text></view>
          <AppIcon name="chevron-right" />
        </view>
        <view v-if="store.canModerateForum" class="menu-row" @click="go('/pages/admin/forum-reports')">
          <view class="menu-icon"><AppIcon name="people" /></view>
          <view class="menu-copy"><text class="row-title">举报处理</text><text class="row-meta">查看举报、处理说明与内容状态</text></view>
          <AppIcon name="chevron-right" />
        </view>
      </view>
    </view>

    <view class="section">
      <text class="section-title">其他管理</text>
      <view class="menu">
        <view class="menu-row" @click="go('/pages/admin/index')">
          <view class="menu-icon"><AppIcon name="admin" /></view>
          <view class="menu-copy"><text class="row-title">赛事与公告管理</text><text class="row-meta">创建赛事、发布公告与组织管理</text></view>
          <AppIcon name="chevron-right" />
        </view>
      </view>
    </view>

    <button class="btn btn-secondary btn-block exit-admin" @click="go('/pages/index/index')">返回普通首页</button>
  </view>
</template>

<style scoped>
.admin-dashboard { padding-bottom: 2rem; }
.identity-card { display: flex; gap: 1rem; align-items: center; margin-top: 1rem; padding: 1.1rem; background: #fff; border: 1px solid #e2e7e3; border-radius: .875rem; }
.identity-copy { display: flex; min-width: 0; flex-direction: column; gap: .45rem; }
.identity-name { font-size: 1.125rem; font-weight: 800; }
.identity-badges { display: flex; flex-wrap: wrap; gap: .4rem; }
.metrics { display: grid; grid-template-columns: repeat(2, 1fr); gap: .75rem; margin-top: 1rem; }
.metric { padding: 1rem; background: #eef3f0; border-radius: .875rem; text-align: center; }
.metric-value { display: block; color: #173f35; font-size: 1.75rem; font-weight: 800; }
.metric-label { display: block; margin-top: .2rem; color: #66706b; font-size: .75rem; }
.section { margin-top: 1.5rem; }
.menu { overflow: hidden; margin-top: .75rem; background: #fff; border: 1px solid #e2e7e3; border-radius: .875rem; }
.menu-row { display: flex; min-height: 4.5rem; align-items: center; gap: .8rem; padding: .7rem 1rem; border-bottom: 1px solid #e7eae8; }
.menu-row:last-child { border-bottom: 0; }
.menu-icon { display: flex; width: 2.4rem; height: 2.4rem; align-items: center; justify-content: center; color: #173f35; background: #eef3f0; border-radius: .7rem; }
.menu-copy { display: flex; flex: 1; flex-direction: column; gap: .2rem; }
.row-meta { color: #7d8681; font-size: .75rem; }
.exit-admin { margin-top: 1.5rem; }
</style>
