<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useOrganizationBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useOrganizationBoundary()
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import { api, type ApiError } from '../../services/api'
import { roleName, type RoleCode } from '../../services/memberAdmin'
import { formatDate } from '../../utils/ui'

const token = ref('')
const result = ref<{ name: string | null; nickname?: string; organizationName?: string; memberNumber: string;
  role: RoleCode | 'ADMIN'; status: string; verifiedAt: string } | null>(null)
const error = ref('')
const loading = ref(false)
function clear() { result.value = null; token.value = ''; error.value = '' }

async function verify() {
  if (loading.value) return
  error.value = ''
  const input = token.value.trim()
  const code = input.match(/(?:^|#)\/pages\/membership\/verify\?token=([\w-]+)$/)?.[1] || input
  if (!/^[A-Za-z0-9_-]{43}$/.test(code)) {
    error.value = '请粘贴完整的身份码或验证链接。'
    return
  }
  loading.value = true
  try {
    result.value = await api.get(`/public/member-verifications/${encodeURIComponent(code)}`)
  } catch (failure) {
    const status = (failure as ApiError)?.statusCode
    result.value = null
    error.value = status === 404 ? '身份码已过期，或不属于当前组织。请核对组织后重试。'
      : status === 403 ? '当前成员资格无法通过核验。'
      : '暂时无法验证，请检查网络后再试。'
  } finally { loading.value = false }
}

// #ifndef H5
function scan() {
  uni.scanCode({ scanType: ['qrCode'], success: event => { token.value = event.result; void verify() } })
}
// #endif

onLoad(query => { token.value = String(query?.token || ''); if (token.value) void verify() })
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs verify-page">
    <AppHeader title="身份验证" backable />
    <view v-if="!result" class="verify-form">
      <text class="section-title">验证成员身份</text>
      <!-- #ifdef H5 -->
      <text class="muted">用手机相机扫描成员动态码，或在此粘贴对方提供的验证链接。</text>
      <!-- #endif -->
      <!-- #ifndef H5 -->
      <button class="btn btn-primary btn-block scan" :disabled="loading" @click="scan">扫描成员身份码</button>
      <!-- #endif -->
      <textarea v-model="token" class="textarea" aria-label="身份码或验证链接" placeholder-class="form-placeholder" placeholder="粘贴身份码或验证链接" :disabled="loading" />
      <view v-if="error" class="notice notice-error" role="alert">{{ error }}</view>
      <button class="btn btn-secondary btn-block" :disabled="loading" @click="verify">{{ loading ? '验证中…' : '验证' }}</button>
    </view>
    <view v-else class="success-result">
      <view class="verified-icon"><AppIcon name="member-qr" size="lg" /></view>
      <text class="page-title">成员身份有效</text>
      <text class="name">{{ result.name || result.nickname || '姓名未核验' }}</text>
      <StatusBadge :label="result.role === 'ADMIN' ? '管理员' : roleName[result.role] || '成员'" status="ACTIVE" />
      <text v-if="result.organizationName" class="member-no">{{ result.organizationName }}</text>
      <text class="member-no">{{ result.memberNumber }} · 验证于 {{ formatDate(result.verifiedAt) }}</text>
      <button class="btn btn-secondary next" @click="clear">验证下一位</button>
    </view>
    <text class="legal">本软件为独立开发项目，并非学校相关学生社团官方专用软件。</text>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.verify-page { display: flex; min-height: 100vh; flex-direction: column; }
.verify-form { padding-top: 1.25rem; }
.verify-form .textarea { margin: 1rem 0; }
.scan, .next { margin-top: 1rem; }
.success-result { display: flex; flex-direction: column; align-items: center; padding: 2rem 0; text-align: center; }
.verified-icon { display: flex; width: 3.5rem; height: 3.5rem; align-items: center; justify-content: center; margin-bottom: 1.25rem; border-radius: 50%; color: #173f35; background: #eef3f0; }
.name { margin: 1rem 0 .6rem; font-size: 1.125rem; font-weight: 700; overflow-wrap: anywhere; }
.member-no { margin-top: .8rem; color: #66706b; font-size: .8125rem; }
.legal { margin-top: auto; padding: 2rem 1rem 1rem; color: #66706b; font-size: .75rem; line-height: 1.6; text-align: center; }
</style>
