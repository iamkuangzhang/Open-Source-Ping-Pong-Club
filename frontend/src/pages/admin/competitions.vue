<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useCompetitionBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useCompetitionBoundary()
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import CompetitionCard from '../../components/CompetitionCard.vue'
import EmptyState from '../../components/EmptyState.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import { useAppStore, type Competition } from '../../stores/app'
import { api } from '../../services/api'
import { adminError } from '../../services/memberAdmin'
import { go } from '../../utils/ui'
import { usePageClock } from '../../utils/pageClock'

const store = useAppStore()
const now = usePageClock()
const managed = ref<Competition[]>([])
const loading = ref(false)
const errorText = ref('')
async function load() {
  loading.value = true
  errorText.value = ''
  managed.value = []
  try {
    if (!store.signedIn) return
    await store.loadAccess()
    if (store.canManage) managed.value = await api.get<Competition[]>('/admin/competitions')
  } catch (error) {
    errorText.value = adminError(error, '暂时无法加载赛事，请稍后重试')
  } finally { loading.value = false }
}
onShow(() => { void load() })
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs">
    <AppHeader title="赛事管理" backable />
    <EmptyState v-if="!store.signedIn" title="请先登录" action="去登录" @action="go('/pages/auth/login')" />
    <LoadingState v-else-if="loading" variant="list" text="正在加载管理赛事" />
    <ErrorState v-else-if="store.accessStatus === 'error' || errorText" title="暂时无法加载管理赛事" :description="errorText || '请重新核实管理权限'" @retry="load" />
    <EmptyState v-else-if="!store.canManage" title="当前账号没有赛事管理权限" />
    <template v-else>
      <button class="btn btn-primary create" @click="go('/pages/competition/create')">创建赛事</button>
      <EmptyState v-if="!managed.length" title="暂无赛事" description="创建后的草稿会显示在这里" />
      <view v-else class="managed-list">
        <CompetitionCard v-for="item in managed" :key="item.id" :item="item" :now="now" management @open="go('/pages/competition/manage', { id: item.id })" />
      </view>
    </template>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.create { margin: 0 0 .875rem; }
.managed-list { display: grid; gap: .65rem; }
</style>
