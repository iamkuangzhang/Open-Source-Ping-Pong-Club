<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import BottomAction from '../../components/BottomAction.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import EmptyState from '../../components/EmptyState.vue'
import { useAppStore } from '../../stores/app'
import { formatDate, go, signInFor } from '../../utils/ui'
import { adminError, memberAdmin } from '../../services/memberAdmin'
import { directoryPath, entryReplace, loginPath } from '../../services/organizationEntry'

const store = useAppStore()
const withdrawing = ref(false)
const withdrawError = ref('')
const form = reactive({ realName: store.me?.realName || '', reason: '' })
const maySubmit = computed(() => store.canApply && (
  store.applicationStatus === 'empty' || (store.applicationStatus === 'success' && ['REJECTED', 'CANCELLED'].includes(store.application?.status || ''))
))
async function check() {
  store.error = ''
  if (!store.signedIn) return
  await store.loadAccess()
  if (store.canApply) await store.loadApplication()
}
onShow(() => {
  store.initApi()
  if (!store.signedIn) entryReplace(loginPath)
  else void check()
})
async function withdraw() {
  const application = store.application
  if (!application || application.status !== 'PENDING' || withdrawing.value) return
  withdrawing.value = true
  withdrawError.value = ''
  try {
    const decision = await uni.showModal({ title: '撤回入会申请？', content: '撤回后可修改资料并重新提交。', confirmText: '撤回申请' })
    if (!decision.confirm) return
    store.application = await memberAdmin.withdrawApplication(application.id)
    await store.loadApplication()
  } catch (error) {
    withdrawError.value = adminError(error, '暂时无法撤回，请稍后重试')
    await check()
  } finally { withdrawing.value = false }
}
async function submit() {
  if (!maySubmit.value || store.loading) return
  if (!form.realName.trim()) { store.error = '请输入真实姓名。'; return }
  try {
    await store.applyMembership({ realName: form.realName.trim(), reason: form.reason.trim() })
    uni.showToast({ title: '申请已提交', icon: 'success' })
  } catch (error) {
    if ((error as { statusCode?: number }).statusCode === 409) {
      await store.loadAccess()
      if (store.canApply) await store.loadApplication()
    }
  }
}
</script>

<template>
  <view v-if="store.signedIn" class="app-shell no-tabs apply-page">
    <AppHeader title="申请加入开源乓协" subtitle="审核通过后成为正式成员" backable :back-action="() => entryReplace(directoryPath)" />
    <EmptyState v-if="!store.signedIn" title="请先登录" action="去登录" @action="signInFor('/pages/membership/apply')" />
    <LoadingState v-else-if="store.accessStatus === 'loading' || store.accessStatus === 'idle'" text="正在核实成员身份" />
    <ErrorState v-else-if="store.accessStatus === 'error'" title="暂时无法核实成员身份" @retry="check" />
    <EmptyState v-else-if="store.isMember" title="你已是正式成员" action="查看身份卡" @action="go('/pages/membership/card')" />
    <EmptyState v-else-if="!store.canApply" title="当前账号无需或暂不可申请" description="如需核实成员资格，请联系开源乓协管理人员" />
    <LoadingState v-else-if="store.applicationStatus === 'idle' || store.applicationStatus === 'loading'" text="正在查询申请状态" />
    <ErrorState v-else-if="store.applicationStatus === 'error'" title="暂时无法读取申请状态" @retry="store.loadApplication()" />
    <view v-else-if="store.application" class="application-status"><view><text class="section-title">申请状态</text><text class="muted">审核结果会通过通知告知</text></view><StatusBadge :status="store.application.status" :label="store.application.status === 'PENDING' ? '待审核' : undefined" /></view>
    <view v-if="store.application && store.canApply" class="section-panel">
      <text v-if="store.application.createdAt" class="row-meta">提交于 {{ formatDate(store.application.createdAt) }}</text>
      <text v-if="store.application.reviewedAt" class="row-meta">审核于 {{ formatDate(store.application.reviewedAt) }}</text>
      <text v-if="store.application.reviewComment" class="body-copy">审核意见：{{ store.application.reviewComment }}</text>
      <button v-if="store.application.status === 'PENDING'" class="btn btn-secondary" :disabled="withdrawing" @click="withdraw">撤回申请</button>
      <view v-if="withdrawError" class="notice notice-error">{{ withdrawError }}</view>
    </view>
    <template v-if="maySubmit">
      <view class="form-section">
        <view class="field"><text class="field-label">真实姓名</text><input v-model="form.realName" class="input" maxlength="40" aria-label="真实姓名" placeholder-class="form-placeholder" placeholder="请输入真实姓名" />
          <text class="form-hint">用于入会审核；通过后，原有组织的成员身份验证页会显示已审核姓名。</text></view>
        <view class="field"><text class="field-label">申请说明（选填）</text><textarea v-model="form.reason" class="textarea" maxlength="500" aria-label="申请说明" placeholder-class="form-placeholder" placeholder="简单说说你为什么想加入" /></view>
      </view>
      <view v-if="store.error" class="notice notice-error">{{ store.error }}</view>
      <BottomAction><button class="btn btn-primary btn-block" :disabled="store.loading" @click="submit">提交申请</button></BottomAction>
    </template>
  </view>
</template>

<style scoped>
.apply-page { padding-bottom: 6.5rem; }
.application-status { display: flex; align-items: center; justify-content: space-between; margin: 1rem 0 1.5rem; padding: 1rem; background: #fff; border: 1px solid #e2e7e3; border-radius: .875rem; }
.form-section { margin-top: 1.5rem; }
.form-section > .section-title { margin-bottom: 1rem; }
.field { margin-top: 1rem; }
</style>
