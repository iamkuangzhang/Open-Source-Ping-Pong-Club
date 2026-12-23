<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useLegacyBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useLegacyBoundary()
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import { adminError, memberAdmin, type ApplicationDetail } from '../../services/memberAdmin'
import type { ApiError } from '../../services/api'
import { useAppStore } from '../../stores/app'
import { go, reloadH5Route } from '../../utils/ui'

const store = useAppStore()
const id = ref('')
const detail = ref<ApplicationDetail | null>(null)
const loading = ref(true)
const loadError = ref('')
const requiresLogin = ref(false)
const busy = ref(false)
const comment = ref('')
const submitError = ref('')
const canDecide = computed(() => detail.value?.status === 'PENDING')
const fields = computed(() => detail.value ? [
  ['真实姓名', detail.value.realName],
  ['昵称', detail.value.nickname || '未设置'],
  ['申请说明', detail.value.reason || '未填写']
] : [])

async function load() {
  loadError.value = ''
  if (!id.value) {
    loadError.value = '请从待审核名单重新打开申请'
    loading.value = false
    return
  }
  loading.value = true
  requiresLogin.value = false
  store.initApi()
  try {
    detail.value = await memberAdmin.application(id.value)
  } catch (error) {
    requiresLogin.value = (error as ApiError).statusCode === 401
    loadError.value = adminError(error, '暂时无法加载申请详情，请稍后重试')
  } finally {
    loading.value = false
  }
}

async function review(approve: boolean) {
  if (!canDecide.value || busy.value) return
  busy.value = true
  submitError.value = ''
  try {
    const { confirm } = await uni.showModal({
      title: approve ? '通过入会申请？' : '拒绝入会申请？',
      content: approve ? '通过后，申请人将成为正式成员并获得 1400 初始积分。' : '拒绝后，申请人将收到审核结果通知。',
      confirmText: approve ? '确认通过' : '确认拒绝'
    })
    if (!confirm) return
    await memberAdmin.review(id.value, approve, comment.value.trim())
    returnToList(approve ? 'approved' : 'rejected')
  } catch (error) {
    if ((error as ApiError).statusCode === 409) returnToList('processed')
    else submitError.value = adminError(error, '提交失败，审核意见已保留，请重试')
  } finally {
    busy.value = false
  }
}

function returnToList(result?: 'approved' | 'rejected' | 'processed') {
  const path = '/pages/admin/membership-review'
  // #ifdef H5
  reloadH5Route(result ? `${path}?result=${result}` : path)
  // #endif
  // #ifndef H5
  const message = result === 'approved' ? '已通过入会申请' : result === 'rejected' ? '已拒绝入会申请' : '这份申请已被处理'
  uni.navigateBack({
    success: () => { if (result) uni.showToast({ title: message, icon: 'none' }) },
    fail: () => uni.redirectTo({ url: result ? `${path}?result=${result}` : path })
  })
  // #endif
}

function backToList() {
  if (!busy.value) returnToList()
}

onLoad((query) => {
  id.value = typeof query?.id === 'string' && /^[0-9a-f-]{36}$/i.test(query.id) ? query.id : ''
  void load()
})
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs" :class="{ 'has-dock': canDecide }">
    <AppHeader title="审核申请" subtitle="请核对申请资料后再提交决定" :back-action="backToList" backable />
    <LoadingState v-if="loading" text="正在加载申请详情" />
    <ErrorState v-else-if="!detail" title="无法打开申请详情" :description="loadError"
      :retry="requiresLogin ? '登录' : id ? true : '返回名单'"
      @retry="requiresLogin ? go('/pages/auth/login') : id ? load() : returnToList()" />
    <view v-else class="review-detail">
      <view class="surface details">
        <view class="panel-head"><text class="section-title">申请资料</text>
          <StatusBadge :status="detail.status" />
        </view>
        <view v-for="[label, value] in fields" :key="label" class="info-row">
          <text class="info-label">{{ label }}</text><text class="info-value">{{ value }}</text>
        </view>
      </view>
      <view v-if="canDecide" class="review-controls">
        <view class="surface opinion">
          <text class="section-title">审核意见</text>
          <text class="field-label">选填，将随审核结果发送给申请人</text>
          <textarea v-model="comment" class="textarea" :maxlength="500" :disabled="busy"
            aria-label="审核意见" placeholder-class="form-placeholder" placeholder="例如：需要补充的申请资料" />
        </view>
        <view class="review-dock">
          <view v-if="submitError" class="notice notice-error" role="alert">{{ submitError }}</view>
          <view class="review-actions">
            <button class="btn btn-secondary" :disabled="busy" @click="review(false)">拒绝申请</button>
            <button class="btn btn-primary" :disabled="busy" @click="review(true)">通过申请</button>
          </view>
        </view>
      </view>
      <view v-else class="notice">{{ detail.reviewComment || '这份申请已处理' }}</view>
    </view>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.details { padding: 0 1rem; }
.panel-head { display: flex; min-height: 3.5rem; align-items: center; justify-content: space-between; gap: .75rem; }
.info-row { display: grid; grid-template-columns: 4.25rem minmax(0, 1fr); gap: .875rem; padding: .7rem 0; border-top: 1px solid #e7eae8; font-size: .875rem; line-height: 1.55; }
.info-label { color: #52605a; }
.info-value { overflow-wrap: anywhere; white-space: pre-wrap; }
.opinion { margin-top: 1rem; padding: 1rem; }
.opinion .field-label { margin-top: .5rem; }
.opinion .textarea { min-height: 5rem; }
.app-shell.has-dock { padding-bottom: calc(9rem + env(safe-area-inset-bottom)); }
.review-dock { position: fixed; z-index: 25; right: 0; bottom: 0; left: 0; width: 100%; max-width: 30rem; margin: 0 auto; padding: .75rem 1rem calc(.75rem + env(safe-area-inset-bottom)); border-top: 1px solid #e2e7e3; background: #fff; }
.review-dock .notice { margin: 0 0 .625rem; }
.review-actions { display: flex; gap: .75rem; }
.review-actions .btn { flex: 1; min-height: 3rem; }
.review-actions .btn::after { pointer-events: none; }
</style>
