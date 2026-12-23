<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useOrganizationBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useOrganizationBoundary()
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import EmptyState from '../../components/EmptyState.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import { api } from '../../services/api'
import { useAppStore, type ForumReport } from '../../stores/app'
import { type ForumPage } from '../../stores/forum'
import { formatDate, go, signInFor } from '../../utils/ui'

const store = useAppStore()
const rows = ref<ForumReport[]>([])
const page = ref(1)
const pages = ref(1)
const busy = ref(false)
const error = ref(false)
const label = { PENDING: '待处理', HIDDEN: '已处理 · 帖子已隐藏', DISMISSED: '已处理 · 未认定违规' }

async function load(next = 1) {
  if (busy.value || !store.signedIn) return
  busy.value = true
  error.value = false
  try {
    const data = await api.get<ForumPage<ForumReport>>(`/forum/reports/me?page=${next}`)
    rows.value = next === 1 ? data.items : [...rows.value, ...data.items]
    page.value = next
    pages.value = data.pages
  } catch {
    error.value = true
  } finally {
    busy.value = false
  }
}
onShow(() => { store.initApi(); void load() })
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs">
    <AppHeader title="我的举报" subtitle="查看提交记录和处理结果" backable />
    <EmptyState v-if="!store.signedIn" title="登录后查看举报记录" action="登录" @action="signInFor()" />
    <template v-else>
      <LoadingState v-if="busy && !rows.length" text="正在读取举报记录" />
      <EmptyState v-else-if="!error && !rows.length" title="暂无举报记录" description="提交举报后，可在这里查看处理进度。" />
      <view v-if="rows.length" class="surface">
        <view v-for="item in rows" :key="item.id" class="report-row">
          <text class="report-title">{{ item.post_title }}</text>
          <text class="report-status">{{ label[item.status] }} · {{ formatDate(item.created_at) }}</text>
          <text class="report-reason">举报原因：{{ item.reason }}</text>
          <text v-if="item.review_note" class="report-reason">处理说明：{{ item.review_note }}</text>
          <button v-if="item.post_status === 'PUBLISHED'" class="btn btn-text btn-small" @click="go('/pages/forum/detail', { id: item.post_id })">查看帖子</button>
        </view>
      </view>
      <ErrorState v-if="error" title="暂时无法读取举报记录" @retry="load()" />
      <button v-else-if="page < pages" class="btn btn-text btn-block" :disabled="busy" @click="load(page + 1)">查看更多</button>
    </template>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped lang="scss">
.report-row { display: grid; gap: .45rem; padding: 1rem; overflow-wrap: anywhere; }
.report-row + .report-row { border-top: 1px solid var(--line, #e2e7e3); }
.report-title { font-size: 1rem; font-weight: 700; }
.report-status, .report-reason { font-size: .8125rem; line-height: 1.5; color: #465e53; }
.report-row :deep(.btn) { justify-self: start; }
</style>
