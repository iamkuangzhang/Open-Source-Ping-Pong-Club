<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { currentOrganization, useOrganizationBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useOrganizationBoundary()
import { computed, ref } from 'vue'
import { onHide, onShow, onUnload } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import QrCode from '../../components/QrCode.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import EmptyState from '../../components/EmptyState.vue'
import { jobNames } from '../../services/memberAdmin'
import { organizationRoles } from '../../services/organizations'
import { useAppStore } from '../../stores/app'
import { signInFor } from '../../utils/ui'

const store = useAppStore()
const seconds = ref(60)
const checking = ref(true)
const refreshing = ref(false)
const role = computed(() => currentOrganization.value?.role ? organizationRoles[currentOrganization.value.role]
  : jobNames(store.access?.roles).join(' · ') || '正式成员')
let timer: number | undefined
let expiresAt = 0
let visible = false
const qrValue = computed(() => {
  const token = store.qr?.token || ''
  if (!token) return ''
  // #ifdef H5
  const url = new URL(window.location.href)
  url.search = ''
  url.hash = `/pages/membership/verify?token=${encodeURIComponent(token)}`
  return url.href
  // #endif
  // #ifndef H5
  const publicUrl = (import.meta.env.VITE_PUBLIC_WEB_URL as string | undefined)?.replace(/\/+$/, '')
  return publicUrl ? `${publicUrl}/#/pages/membership/verify?token=${encodeURIComponent(token)}` : token
  // #endif
})
async function refresh() {
  if (!store.isMember || refreshing.value) return
  refreshing.value = true
  store.qr = null
  const started = Date.now()
  try {
    await store.generateQr()
    expiresAt = started + (store.qr?.expiresIn || 60) * 1000
    seconds.value = Math.max(0, Math.ceil((expiresAt - Date.now()) / 1000))
  }
  catch { await store.loadPrivate().catch(() => undefined) }
  finally { refreshing.value = false }
}
async function check() {
  checking.value = true
  await store.loadPrivate().catch(() => undefined)
  checking.value = false
  if (visible) await refresh()
}
onShow(() => {
  visible = true
  store.error = ''
  void check()
  clearInterval(timer)
  timer = setInterval(() => {
    if (!store.qr) return
    seconds.value = Math.max(0, Math.ceil((expiresAt - Date.now()) / 1000))
    if (seconds.value === 0) void refresh()
  }, 500) as unknown as number
})
function stop() { visible = false; clearInterval(timer) }
onHide(stop)
onUnload(stop)
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs member-page">
    <AppHeader title="成员身份" subtitle="动态身份码每 60 秒刷新" backable />
    <view class="member-brand-lockup"><image class="member-brand" src="/static/brand/brand-logo-mark-256.png" mode="aspectFit" /><text>{{ currentOrganization?.name || '开源乓协' }} · 成员身份</text></view>
    <LoadingState v-if="checking || refreshing" />
    <template v-else-if="store.qr && store.isMember">
      <view class="member-copy">
        <text class="member-name">{{ store.membership?.verifiedName || store.me?.nickname || '成员' }}</text>
        <StatusBadge :label="role" status="ACTIVE" />
        <text v-if="store.membership?.memberNumber" class="member-number">成员编号：{{ store.membership.memberNumber }}</text>
      </view>
      <view class="qr-wrap"><QrCode :value="qrValue" /></view>
      <text class="countdown">{{ String(Math.floor(seconds / 60)).padStart(2, '0') }}:{{ String(seconds % 60).padStart(2, '0') }} 后刷新</text>
      <text class="hint">向现场管理人员出示此动态身份码。请勿截图转发，身份码仅在 60 秒内有效。</text>
    </template>
    <EmptyState v-else-if="!store.signedIn" title="登录后查看成员身份" action="去登录" @action="signInFor('/pages/membership/card')" />
    <ErrorState v-else-if="store.accessStatus === 'error'" title="暂时无法核实成员身份" @retry="check" />
    <view v-else-if="!store.isMember" class="notice">当前没有有效正式成员身份。</view>
    <button v-else class="btn btn-secondary" @click="refresh">重新生成身份码</button>
    <view v-if="store.error" class="notice notice-error">{{ store.error }}</view>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.member-page { text-align: center; }
.member-brand-lockup { display: flex; align-items: center; justify-content: center; gap: .55rem; margin-top: 1rem; color: #52635d; font-size: .8125rem; font-weight: 700; }
.member-copy { display: flex; flex-direction: column; align-items: center; padding: 1.25rem 0 .75rem; }
.member-brand { width: 2rem; height: 2rem; }
.member-name { margin-bottom: .55rem; font-size: 1.25rem; font-weight: 800; }
.member-number { margin-top: .7rem; color: #66706b; font-size: .75rem; overflow-wrap: anywhere; }
.qr-wrap { display: flex; justify-content: center; margin: .85rem auto; }
.countdown { display: block; color: #173f35; font-size: .875rem; font-weight: 700; }
.hint { display: block; max-width: 18rem; margin: .75rem auto; color: #66706b; font-size: .75rem; line-height: 1.6; }
</style>
