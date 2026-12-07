<script setup lang="ts">
import { computed, onUnmounted, reactive, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import { watchRefresh } from '../../utils/live-refresh'
import AppHeader from '../../components/AppHeader.vue'
import EmptyState from '../../components/EmptyState.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import { useAppStore } from '../../stores/app'
import type { ForumReportStatus } from '../../stores/app'
import { formatDate, go } from '../../utils/ui'

const store = useAppStore()
const filters: Array<{ key: ForumReportStatus; label: string }> = [
  { key: 'PENDING', label: '待处理' },
  { key: 'HIDDEN', label: '已隐藏内容' },
  { key: 'DISMISSED', label: '已驳回' }
]
const notes = reactive<Record<string, string>>({})
const expandedId = ref('')
const submittingId = ref('')
const listRevision = ref(0)
const actionRevision = ref(0)
const canReview = (report: { id: string }) => Boolean((notes[report.id] || '').trim()) && submittingId.value !== report.id

const denied = computed(() => store.forumModerateChecked && !store.forumModerateAccess && store.forumModerateError === 'FORBIDDEN')
const loginRequired = computed(() => store.forumModerateChecked && !store.forumModerateAccess && store.forumModerateError === 'UNAUTHORIZED')
const loadFailed = computed(() => store.forumModerateChecked && !store.forumModerateAccess && store.forumModerateError === 'NETWORK')
const statusLabel = (status?: string) => ({ PENDING: '待处理', HIDDEN: '已隐藏', DISMISSED: '已驳回' } as Record<string, string>)[status || ''] || '未知'
const postStatusLabel = (status?: string) => ({ PUBLISHED: '公开中', HIDDEN: '已隐藏', DELETED: '已删除' } as Record<string, string>)[status || ''] || '未知'
const activeFilter = computed(() => store.forumReportsFilter)

let adminReady = false
onLoad(async () => {
  store.initApi()
  await refresh('PENDING', 1)
  adminReady = true
})

// 普通用户提交举报或管理端处理后即时同步队列，跨标签页通过 localStorage 信号到达。
const stopRefresh = watchRefresh('forum-reports', () => {
  if (adminReady) refresh().catch(() => undefined)
}, { onFocus: () => { if (adminReady) refresh().catch(() => undefined) } })
onUnmounted(() => stopRefresh())

onShow(() => {
  if (adminReady) refresh().catch(() => undefined)
})

async function refresh(status: ForumReportStatus = store.forumReportsFilter, page = store.forumReportsPage) {
  store.success = ''
  store.error = ''
  expandedId.value = ''
  listRevision.value++
  await Promise.all([
    store.loadForumReports(status, page).catch(() => undefined),
    store.loadForumReportSummary()
  ])
  listRevision.value++
}

async function switchFilter(status: ForumReportStatus) {
  await refresh(status, 1)
}

async function turnPage(page: number) {
  if (page < 1 || page > store.forumReportsPages) return
  await refresh(store.forumReportsFilter, page)
}

function toggle(reportId: string) {
  expandedId.value = expandedId.value === reportId ? '' : reportId
  if (!notes[reportId]) notes[reportId] = ''
  listRevision.value++
}

const appealLabel = (status?: string) => ({ PENDING: '待处理申诉', APPROVED: '申诉已通过', REJECTED: '申诉已驳回' } as Record<string, string>)[status || ''] || ''

async function reviewAppeal(reportId: string, action: 'APPROVE' | 'REJECT') {
  const noteKey = `${reportId}-appeal`
  const note = (notes[noteKey] || '').trim()
  if (!note) {
    uni.showToast({ title: '请填写申诉处理说明', icon: 'none' })
    return
  }
  submittingId.value = reportId
  try {
    await store.reviewForumAppeal(reportId, action, note)
    notes[noteKey] = ''
    expandedId.value = ''
    uni.showToast({ title: action === 'APPROVE' ? '申诉已通过' : '申诉已驳回', icon: 'none' })
    listRevision.value++
  } catch {
    // 错误由页面内的 store.error 展示
  } finally {
    submittingId.value = ''
  }
}

async function review(reportId: string, action: 'HIDE' | 'DISMISS') {
  const note = (notes[reportId] || '').trim()
  if (!note) {
    uni.showToast({ title: '请填写处理说明', icon: 'none' })
    return
  }
  const confirmed = await new Promise<boolean>((resolve) => uni.showModal({
    title: action === 'HIDE' ? '隐藏该内容？' : '驳回该举报？',
    content: action === 'HIDE'
      ? '隐藏后帖子将从论坛公开列表和详情中立即消失，作者与评论都无法继续访问。'
      : '驳回后帖子保持公开，举报记录将标记为已驳回并留痕。',
    confirmText: action === 'HIDE' ? '确认隐藏' : '确认驳回',
    confirmColor: action === 'HIDE' ? '#c64d47' : '#173f35',
    success: (result) => resolve(result.confirm)
  }))
  if (!confirmed) return
  submittingId.value = reportId
  try {
    await store.reviewForumReport(reportId, action, note)
    notes[reportId] = ''
    expandedId.value = ''
    uni.showToast({ title: action === 'HIDE' ? '内容已隐藏' : '举报已驳回', icon: 'none' })
    listRevision.value++
  } catch {
    // 失败反馈由 store.error 在页面内渲染
  } finally {
    submittingId.value = ''
  }
}
</script>

<template>
  <view class="app-shell no-tabs">
    <AppHeader title="内容治理" subtitle="举报处理与内容隐藏" backable />

    <LoadingState v-if="!store.forumModerateChecked && store.forumReportsStatus !== 'error'" text="正在校验管理权限" />
    <EmptyState
      v-else-if="denied"
      title="无权访问该页面"
      description="内容治理仅对具备论坛管理权限的账号开放，普通账号不会看到举报队列"
      icon="info"
      action="返回社区"
      @action="go('/pages/community/index')"
    />
    <EmptyState
      v-else-if="loginRequired"
      title="请先登录管理账号"
      description="登录状态已失效，重新登录后再处理举报"
      icon="info"
      action="去登录"
      @action="go('/pages/auth/login')"
    />
    <EmptyState
      v-else-if="loadFailed"
      title="暂时无法加载举报队列"
      description="网络或服务暂时不可用，重试后将继续校验权限并加载数据"
      icon="info"
      action="重新加载"
      @action="refresh()"
    />
    <template v-else>
      <view class="queue-summary">
        <text class="queue-summary-text">举报总数 {{ store.forumReportCounts.PENDING + store.forumReportCounts.HIDDEN + store.forumReportCounts.DISMISSED }} · 待处理 {{ store.forumReportCounts.PENDING }}</text>
        <view class="btn btn-text btn-small" role="button" @click="refresh()">刷新</view>
      </view>
      <view class="segment report-filters" role="tablist">
        <view
          v-for="item in filters"
          :key="`${item.key}-${activeFilter}`"
          role="button"
          :class="['segment-item', { active: activeFilter === item.key }]"
          @click="switchFilter(item.key)"
        >{{ item.label }} {{ store.forumReportCounts[item.key] }}</view>
      </view>

      <view v-if="store.success" class="notice notice-success">{{ store.success }}</view>
      <view v-if="store.error" class="notice notice-error">{{ store.error }}</view>

      <LoadingState v-if="store.forumReportsStatus === 'loading'" variant="list" :rows="2" text="正在加载举报队列" />
      <ErrorState
        v-else-if="store.forumReportsStatus === 'error'"
        title="暂时无法加载举报队列"
        description="请稍后重试，或确认账号权限是否已被回收"
        @retry="store.loadForumReports(store.forumReportsFilter, store.forumReportsPage)"
      />
      <EmptyState
        v-else-if="store.forumReportsStatus === 'empty'"
        :title="activeFilter === 'PENDING' ? '没有待处理的举报' : '该状态下暂无记录'"
        :description="activeFilter === 'PENDING' ? '球友提交的新举报会进入这里' : '切换到其他状态可查看历史处理记录'"
      />

      <view v-else :key="`report-list-${listRevision}`" class="report-list">
        <view
          v-for="report in store.forumReports"
          :key="`${report.id}-${activeFilter}-${expandedId === report.id}-${submittingId === report.id}`"
          class="report-card"
        >
          <view class="report-top">
            <StatusBadge :status="report.status" :label="statusLabel(report.status)" />
            <text class="report-time">{{ formatDate(report.created_at) }}</text>
          </view>
          <text class="card-title">{{ report.post_title || '内容已不存在' }}</text>
          <text class="report-content">{{ report.post_content || '原内容不可用' }}</text>
          <view class="report-reason"><text class="reason-label">举报原因</text><text class="reason-text">{{ report.reason }}</text></view>
          <view class="report-foot">
            <text class="caption">帖子状态：{{ postStatusLabel(report.post_status) }} · 举报人 {{ store.userLabel(report.reporter_user_id) }}</text>
            <view
              v-if="report.post_status === 'PUBLISHED'"
              class="btn btn-text btn-small"
              role="button"
              @click="go('/pages/community/post-detail', { id: report.post_id })"
            >查看</view>
          </view>

          <template v-if="report.status === 'PENDING'">
            <view
              v-if="expandedId !== report.id"
              :key="`handle-${report.id}-${activeFilter}`"
              class="btn btn-secondary btn-block handle"
              role="button"
              @click="toggle(report.id)"
            >处理这条举报</view>
            <view v-else class="handle-panel">
              <textarea
                v-model="notes[report.id]"
                class="textarea handle-note"
                @input="actionRevision++"
                placeholder="填写处理说明，例如：已核实为广告内容，予以隐藏"
                :maxlength="500"
                auto-height
              />
              <text class="form-hint">处理说明必填，会随处理动作写入审计日志。</text>
              <view :key="`actions-${report.id}-${actionRevision}`" class="handle-actions">
                <view class="btn btn-danger btn-small" role="button" @click="review(report.id, 'HIDE')">隐藏内容</view>
                <view class="btn btn-secondary btn-small" role="button" @click="review(report.id, 'DISMISS')">驳回举报</view>
                <view class="btn btn-text btn-small" role="button" @click="expandedId = ''">取消</view>
              </view>
            </view>
          </template>
          <view v-else class="reviewed">
            <text class="caption">处理时间：{{ formatDate(report.reviewed_at) }} · 处理人 {{ store.userLabel(report.reviewed_by) }}</text>
            <text v-if="report.review_note" class="reviewed-note">{{ report.review_note }}</text>
          </view>

          <view v-if="report.appeal_status && report.appeal_status !== 'NONE'" class="appeal-review">
            <view class="report-top"><StatusBadge :status="report.appeal_status === 'PENDING' ? 'PENDING' : report.appeal_status" :label="appealLabel(report.appeal_status)" /><text class="report-time">{{ formatDate(report.appealed_at) }}</text></view>
            <text v-if="report.appeal_reason" class="reviewed-note">申诉理由：{{ report.appeal_reason }}</text>
            <text v-if="report.appeal_review_note" class="reviewed-note">申诉处理说明：{{ report.appeal_review_note }}</text>
            <template v-if="report.appeal_status === 'PENDING'">
              <textarea
                v-model="notes[`${report.id}-appeal`]"
                class="textarea handle-note"
                @input="actionRevision++"
                placeholder="填写申诉处理说明"
                :maxlength="500"
                auto-height
              />
              <view :key="`actions-${report.id}-${actionRevision}`" class="handle-actions">
                <view class="btn btn-primary btn-small" role="button" @click="reviewAppeal(report.id, 'APPROVE')">通过申诉</view>
                <view class="btn btn-secondary btn-small" role="button" @click="reviewAppeal(report.id, 'REJECT')">驳回申诉</view>
              </view>
            </template>
          </view>
        </view>

        <view v-if="store.forumReportsPages > 1" class="pager">
          <view class="btn btn-secondary btn-small" :class="{ 'is-disabled': store.forumReportsPage <= 1 }" role="button" @click="turnPage(store.forumReportsPage - 1)">上一页</view>
          <text class="pager-info">{{ store.forumReportsPage }} / {{ store.forumReportsPages }}</text>
          <view class="btn btn-secondary btn-small" :class="{ 'is-disabled': store.forumReportsPage >= store.forumReportsPages }" role="button" @click="turnPage(store.forumReportsPage + 1)">下一页</view>
        </view>
      </view>
    </template>
  </view>
</template>

<style scoped>
.queue-summary { display: flex; align-items: center; justify-content: space-between; gap: .75rem; margin-top: .5rem; padding: 0 .25rem; }
.queue-summary-text { color: #66706b; font-size: .8125rem; }
.report-filters { margin-top: .5rem; }
.report-list { margin-top: .85rem; }
.report-card { margin-bottom: .85rem; padding: 1rem; background: #fff; border: 1px solid #e2e7e3; border-radius: .875rem; }
.report-top { display: flex; align-items: center; justify-content: space-between; gap: .75rem; margin-bottom: .6rem; }
.report-time { color: #87908b; font-size: .75rem; }
.report-content { display: -webkit-box; margin-top: .4rem; overflow: hidden; color: #66706b; font-size: .8125rem; line-height: 1.55; -webkit-box-orient: vertical; -webkit-line-clamp: 3; }
.report-reason { display: flex; gap: .5rem; margin-top: .75rem; padding: .6rem .7rem; background: #f7f5ef; border-radius: .55rem; }
.reason-label { flex: 0 0 auto; color: #856816; font-size: .75rem; font-weight: 700; }
.reason-text { color: #4c5853; font-size: .8125rem; line-height: 1.5; word-break: break-word; }
.report-foot { display: flex; align-items: center; justify-content: space-between; gap: .75rem; margin-top: .7rem; }
.handle { margin-top: .85rem; }
.handle-panel { margin-top: .85rem; padding-top: .85rem; border-top: 1px solid #eef1ef; }
.handle-note { min-height: 4.5rem; }
.handle-actions { display: flex; gap: .5rem; margin-top: .7rem; }
.reviewed { margin-top: .85rem; padding-top: .75rem; border-top: 1px solid #eef1ef; }
.appeal-review { margin-top: .75rem; padding: .7rem; background: #f5f7f5; border-radius: .6875rem; }
.reviewed-note { display: block; margin-top: .35rem; color: #4c5853; font-size: .8125rem; line-height: 1.55; }
.pager { display: flex; align-items: center; justify-content: space-between; gap: .75rem; margin-top: 1rem; }
.pager-info { color: #66706b; font-size: .8125rem; }
</style>
