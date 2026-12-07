<script setup lang="ts">
import { computed, ref } from 'vue'
import StatusBadge from './StatusBadge.vue'
import { useAppStore, type ForumReport } from '../stores/app'
import { formatDate } from '../utils/ui'

const props = defineProps<{ report: ForumReport | null; label: string; postId: string }>()
const store = useAppStore()
const reason = ref('')
const canAppeal = computed(() => {
  const report = props.report
  return Boolean(report && ['HIDDEN', 'DISMISSED'].includes(report.status) && (!report.appeal_status || report.appeal_status === 'NONE'))
})
const appealLabel = computed(() => {
  const status = props.report?.appeal_status
  if (status === 'PENDING') return '申诉处理中'
  if (status === 'APPROVED') return '申诉通过，内容已恢复'
  if (status === 'REJECTED') return '申诉已驳回'
  return ''
})

async function submitAppeal() {
  if (reason.value.trim().length < 2) {
    uni.showToast({ title: '请写明申诉理由', icon: 'none' })
    return
  }
  try {
    await store.appealForumReport(props.postId, reason.value)
    reason.value = ''
    uni.showToast({ title: '申诉已提交', icon: 'none' })
  } catch {
    // 错误由页面内的 store.error 展示
  }
}
</script>

<template>
  <view v-if="report" class="report-panel">
    <view class="report-head">
      <text class="report-label">举报处理状态</text>
      <StatusBadge :key="`${report.status}-${report.appeal_status}`" :status="report.status" :label="label" />
    </view>
    <text v-if="report.reason" class="report-note">举报理由：{{ report.reason }}</text>
    <text v-if="report.review_note" class="report-note">处理说明：{{ report.review_note }}</text>
    <text v-if="report.reviewed_at" class="report-note">处理时间：{{ formatDate(report.reviewed_at) }}</text>
    <text v-if="appealLabel" class="appeal-state">{{ appealLabel }}</text>
    <text v-if="report.appeal_reason" class="report-note">申诉理由：{{ report.appeal_reason }}</text>
    <text v-if="report.appeal_review_note" class="report-note">申诉处理说明：{{ report.appeal_review_note }}</text>

    <view v-if="canAppeal" class="appeal-form">
      <text class="appeal-hint">对处理结果有异议？可以提交一次申诉。</text>
      <textarea v-model="reason" class="textarea appeal-input" maxlength="500" placeholder="请说明申诉理由与依据" />
      <button class="btn btn-secondary btn-small" :disabled="store.loading" @click="submitAppeal">提交申诉</button>
    </view>
  </view>
</template>

<style scoped>
.report-panel { display: flex; flex-direction: column; align-items: flex-start; gap: .45rem; margin-top: 1rem; padding: .7rem .875rem; background: #f5f7f5; border-radius: .6875rem; }
.report-head { display: flex; width: 100%; align-items: center; justify-content: space-between; gap: .75rem; }
.report-label { color: #4c5853; font-size: .8125rem; font-weight: 700; }
.report-note { color: #66706b; font-size: .75rem; line-height: 1.5; }
.appeal-state { color: #173f35; font-size: .75rem; font-weight: 700; }
.appeal-form { width: 100%; margin-top: .5rem; padding-top: .6rem; border-top: 1px solid #e0e5e1; }
.appeal-hint { display: block; margin-bottom: .5rem; color: #66706b; font-size: .75rem; }
.appeal-input { min-height: 5rem; margin-bottom: .6rem; }
</style>
