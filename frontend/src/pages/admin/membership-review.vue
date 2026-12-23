<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useLegacyBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useLegacyBoundary()
import AppSegmentOption from '../../components/AppSegmentOption.vue'
import { ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import EmptyState from '../../components/EmptyState.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import { adminError, memberAdmin } from '../../services/memberAdmin'
import type { ApiError } from '../../services/api'
import { useAppStore } from '../../stores/app'
import { back, formatDate, go, reloadH5Route } from '../../utils/ui'

const store = useAppStore()
const loading = ref(false)
const listError = ref('')
const unauthorized = ref(false)
const result = ref('')
const filter = ref<'PENDING' | 'APPROVED' | 'REJECTED'>('PENDING')
const tabs = [{ value: 'PENDING', label: '待审核' }, { value: 'APPROVED', label: '已通过' }, { value: 'REJECTED', label: '已拒绝' }] as const

async function load() {
  if (loading.value) return
  store.initApi()
  loading.value = true
  listError.value = ''
  unauthorized.value = false
  try {
    store.adminApplications = filter.value === 'PENDING' ? await memberAdmin.applications() : await memberAdmin.applicationHistory(filter.value)
  } catch (error) {
    store.adminApplications = []
    unauthorized.value = (error as ApiError).statusCode === 401
    listError.value = adminError(error, '暂时无法加载申请，请稍后重试')
  } finally {
    loading.value = false
  }
}
function select(value: typeof filter.value) {
  if (loading.value || value === filter.value) return
  filter.value = value
  void load()
}

function open(id: string) {
  if (!id) return
  const url = `/pages/admin/membership-review-detail?id=${encodeURIComponent(id)}`
  // #ifdef H5
  reloadH5Route(url)
  // #endif
  // #ifndef H5
  uni.navigateTo({ url })
  // #endif
}

function backToAdmin() {
  // #ifdef H5
  if (getCurrentPages().length < 2) { reloadH5Route('/pages/admin/index'); return }
  // #endif
  back()
}

function openOnKey(id: string, event: KeyboardEvent) {
  if (event.key !== 'Enter' && event.key !== ' ') return
  event.preventDefault()
  if (!event.repeat) open(id)
}

onLoad(query => {
  const messages: Record<string, string> = { approved: '已通过入会申请', rejected: '已拒绝入会申请', processed: '这份申请已被处理' }
  if (typeof query?.result === 'string' && Object.prototype.hasOwnProperty.call(messages, query.result)) result.value = messages[query.result]
  if (query?.filter === 'APPROVED' || query?.filter === 'REJECTED') filter.value = query.filter
})
onShow(() => { void load() })
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs">
    <AppHeader title="成员审核" subtitle="处理待审核的入会申请" :back-action="backToAdmin" backable />
    <view v-if="result" class="notice notice-success" role="status">{{ result }}</view>
    <view class="segment" role="group" aria-label="入会申请状态">
      <AppSegmentOption v-for="tab in tabs" :key="tab.value" :label="tab.label" :active="filter === tab.value"
        :disabled="loading" @select="select(tab.value)" />
    </view>
    <view class="review-list">
      <LoadingState v-if="loading" variant="list" text="正在加载待审核申请" />
      <ErrorState v-else-if="listError" title="无法加载待审核申请" :description="listError"
        :retry="unauthorized ? '登录' : true" @retry="unauthorized ? go('/pages/auth/login') : load()" />
      <EmptyState v-else-if="!store.adminApplications.length" :title="filter === 'PENDING' ? '暂无待审核申请' : '暂无审核记录'"
        :description="filter === 'PENDING' ? '新的申请会显示在这里' : '处理完的申请会显示在这里'" />
      <view v-else class="surface">
        <button v-for="item in store.adminApplications" :key="item.id" class="application"
          role="button" tabindex="0" @click="open(item.id)" @keydown="openOnKey(item.id, $event)">
          <view class="row-main"><text class="row-title">{{ item.realName || '申请人' }}</text><text class="row-meta">{{ formatDate(item.reviewedAt || item.createdAt) }}</text></view>
          <view class="application-action"><text>{{ filter === 'PENDING' ? '去审核' : '查看记录' }}</text><AppIcon name="chevron-right" /></view>
        </button>
      </view>
    </view>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.application { display: flex; width: 100%; min-height: 3.5rem; align-items: center; justify-content: space-between; gap: .75rem; margin: 0; padding: .6rem 1rem; color: inherit; background: none; border-radius: 0; text-align: left; }
.application:not(:first-child) { border-top: 1px solid #e7eae8; }
.application:first-child { border-top-left-radius: .875rem; border-top-right-radius: .875rem; }
.application:last-child { border-bottom-left-radius: .875rem; border-bottom-right-radius: .875rem; }
.application::after { border: 0; pointer-events: none; }
.application:active { background: #eef3f0; }
.application:focus-visible { outline: 2px solid #1a5d48; outline-offset: -3px; }
.row-title { overflow-wrap: anywhere; }
.application-action { display: flex; flex: 0 0 auto; align-items: center; gap: .125rem; color: #173f35; font-size: .875rem; font-weight: 700; }
</style>
