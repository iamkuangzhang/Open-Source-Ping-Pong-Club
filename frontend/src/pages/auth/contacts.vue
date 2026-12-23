<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import { useAppStore } from '../../stores/app'
import { api } from '../../services/api'
import { emailPattern, mobilePattern, useContactCode, type MaskedContacts } from '../../services/contactCodes'
import { entryPath, entryReplace, loginPath } from '../../services/organizationEntry'

const store = useAppStore()
const mode = ref<'bind' | 'recover'>('bind')
const channel = ref<'phone' | 'email'>('phone')
const recover = computed(() => mode.value === 'recover')
const endpoint = computed(() => recover.value ? '/auth/recovery' : '/users/me/login-contacts')
const address = ref('')
const password = ref('')
const confirm = ref('')
const busy = ref(false)
const error = ref('')
const success = ref('')
const details = ref<MaskedContacts>()
const { code, challengeId, sending, seconds, codeError, sendCode } = useContactCode(
  () => address.value, () => endpoint.value + '/code', () => (channel.value === 'phone' ? mobilePattern : emailPattern).test(address.value.trim()),
)

onLoad(query => { if (query?.mode === 'recover') mode.value = query.mode })
onShow(async () => {
  store.initApi()
  if (recover.value) return
  if (!store.signedIn) { entryReplace(loginPath); return }
  try { details.value = await api.get<MaskedContacts>(endpoint.value) }
  catch (e) { error.value = (e as Error).message || '暂时无法读取绑定信息。' }
})
function back() {
  if (busy.value) return
  if (getCurrentPages().length > 1) uni.navigateBack()
  else entryReplace(recover.value ? loginPath : entryPath)
}
function selectChannel(value: 'phone' | 'email') {
  if (channel.value === value) return
  channel.value = value; address.value = ''; error.value = success.value = ''
}
async function submit() {
  if (busy.value) return
  error.value = success.value = ''
  if (!challengeId.value || !/^[0-9]{6}$/.test(code.value)) { error.value = '请获取并填写 6 位验证码。'; return }
  if (!password.value) { error.value = recover.value ? '请输入新密码。' : '请输入当前密码。'; return }
  if (recover.value && (password.value.length < 8 || password.value !== confirm.value)) { error.value = '请输入至少 8 位且两次一致的新密码。'; return }
  busy.value = true
  const data = { address: address.value.trim(), password: password.value, challengeId: challengeId.value, code: code.value }
  try {
    if (recover.value) {
      await api.post(endpoint.value, data)
      if (store.signedIn) void store.logout()
      uni.showToast({ title: '密码已重置，请重新登录', icon: 'none' })
      entryReplace(loginPath)
    } else {
      details.value = await api.put<MaskedContacts>(endpoint.value, data)
      success.value = '已验证绑定，下次可用它登录。'
      address.value = password.value = ''
    }
  } catch (e) { error.value = (e as Error).message || '暂时无法完成，请重试。' }
  finally { busy.value = false }
}
</script>

<template>
  <view v-if="recover || store.signedIn" class="app-shell no-tabs auth-page">
    <AppHeader :title="recover ? '找回密码' : '手机与邮箱'" backable :back-action="back" />
    <view class="auth-form">
      <text class="form-hint">{{ recover ? '只有已验证的手机号或邮箱可以找回密码。' : '联系方式只用于登录和找回密码，不会公开。' }}</text>
      <view v-if="details && mode === 'bind'" class="contact-summary">
        <text>手机号：{{ details.phone || '未绑定' }}{{ details.phone && !details.phoneVerified ? '（未验证）' : '' }}</text><text>邮箱：{{ details.email || '未绑定' }}</text>
      </view>
      <view class="contact-tabs" role="group" aria-label="验证方式">
        <button class="btn" :class="channel === 'phone' ? 'btn-primary' : 'btn-secondary'" aria-label="使用手机号" :aria-pressed="channel === 'phone'" :disabled="busy || sending" @click="selectChannel('phone')">手机号</button>
        <button class="btn" :class="channel === 'email' ? 'btn-primary' : 'btn-secondary'" aria-label="使用邮箱" :aria-pressed="channel === 'email'" :disabled="busy || sending" @click="selectChannel('email')">邮箱</button>
      </view>
      <view class="field"><text class="field-label">{{ channel === 'phone' ? '手机号' : '邮箱地址' }}</text>
        <input v-if="channel === 'phone'" v-model="address" class="input" type="number" maxlength="11" aria-label="手机号" placeholder="输入 11 位手机号" :disabled="busy || sending" />
        <input v-else v-model="address" class="input" maxlength="254" aria-label="邮箱地址" placeholder="例如：name@example.com" :disabled="busy || sending" />
      </view>
      <view class="field"><text class="field-label">验证码</text><view class="auth-input-row">
        <input v-model="code" class="input" type="number" maxlength="6" autocomplete="one-time-code" aria-label="验证码" placeholder="输入 6 位验证码" />
        <button class="btn btn-secondary" :disabled="busy || sending || seconds > 0" @click="sendCode">{{ sending ? '发送中…' : seconds ? seconds + ' 秒后重发' : '获取验证码' }}</button>
      </view>
      <text v-if="codeError" class="form-hint" role="alert">{{ codeError }}</text>
      <text v-else-if="recover && challengeId" class="form-hint">如果该联系方式已验证，验证码将发送给你。</text></view>
      <view class="field"><text class="field-label">{{ recover ? '新密码' : '当前密码' }}</text><input v-model="password" class="input" password :aria-label="recover ? '新密码' : '当前密码'" placeholder="请输入密码" /></view>
      <view v-if="recover" class="field"><text class="field-label">确认新密码</text><input v-model="confirm" class="input" password aria-label="确认新密码" placeholder="再次输入新密码" /></view>
      <text v-if="error" class="notice notice-error" role="alert">{{ error }}</text>
      <text v-if="success" class="notice notice-success" role="status">{{ success }}</text>
      <button class="btn btn-primary btn-block" :disabled="busy || sending" @click="submit">{{ busy ? '正在处理…' : recover ? '重置密码' : '确认绑定' }}</button>
    </view>
  </view>
</template>

<style scoped lang="scss">
@use '../../styles/auth';
.contact-summary { display: flex; flex-direction: column; gap: .3rem; margin: .8rem 0; padding: .75rem; background: #edf3ef; border-radius: .65rem; font-size: .875rem; overflow-wrap: anywhere; }
.contact-tabs { display: flex; gap: .55rem; margin: .75rem 0; }
.auth-form .notice { display: block; }
</style>
