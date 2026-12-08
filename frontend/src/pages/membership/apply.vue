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

const store = useAppStore()
const withdrawing = ref(false)
const withdrawError = ref('')
const form = reactive({ realName: store.me?.realName || '', studentNumber: '', college: store.me?.college || '', major: store.me?.major || '', grade: store.me?.grade || '', phone: '', reason: '' })
const maySubmit = computed(() => store.canApply && (
  store.applicationStatus === 'empty' || (store.applicationStatus === 'success' && ['REJECTED', 'CANCELLED'].includes(store.application?.status || ''))
))
async function check() {
  store.error = ''
  if (!store.signedIn) return
  await store.loadAccess()
  if (store.canApply) await store.loadApplication()
}
onShow(() => { void check() })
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
  if (Object.entries(form).some(([key, value]) => key !== 'reason' && !value.trim())) { uni.showToast({ title: '请完整填写申请信息', icon: 'none' }); return }
  try {
    await store.applyMembership(form)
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
  <view class="app-shell no-tabs apply-page">
    <AppHeader title="申请加入开源乓协" subtitle="审核通过后成为正式成员" backable />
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
      <view class="notice">姓名、学号和手机号仅用于申请审核；仅有审核权限的管理人员可查看申请资料。通过后，身份验证页只显示已审核姓名、成员编号和职务，不显示学号或手机号。</view>
      <view class="form-section"><text class="section-title">基本信息</text><view class="field"><text class="field-label">真实姓名</text><input v-model="form.realName" class="input" placeholder-class="form-placeholder" placeholder="输入学籍登记的姓名" /></view><view class="field"><text class="field-label">学号</text><input v-model="form.studentNumber" class="input" placeholder-class="form-placeholder" placeholder="输入完整学号" /></view><view class="field"><text class="field-label">学院</text><input v-model="form.college" class="input" placeholder-class="form-placeholder" placeholder="例如：计算机学院" /></view><view class="grid-two"><view class="field"><text class="field-label">专业</text><input v-model="form.major" class="input" placeholder-class="form-placeholder" placeholder="例如：软件工程" /></view><view class="field"><text class="field-label">年级</text><input v-model="form.grade" class="input" placeholder-class="form-placeholder" placeholder="例如：2026 级" /></view></view><view class="field"><text class="field-label">手机号</text><input v-model="form.phone" class="input" type="number" placeholder-class="form-placeholder" placeholder="输入常用手机号" /></view></view>
      <view class="form-section"><text class="section-title">申请说明</text><view class="field"><textarea v-model="form.reason" class="textarea" placeholder-class="form-placeholder" placeholder="简单介绍乒乓球经历或加入原因（可选）" /></view></view>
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
