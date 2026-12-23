<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useOrganizationBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useOrganizationBoundary()
import { reactive, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import EmptyState from '../../components/EmptyState.vue'
import { useAppStore } from '../../stores/app'
import { api } from '../../services/api'
import { entryReplace, loginPath } from '../../services/organizationEntry'
import { go } from '../../utils/ui'
import { contactsPath } from '../../services/contactCodes'

const store = useAppStore()
const busy = ref(false)
const changing = ref(false)
const password = reactive({ currentPassword: '', newPassword: '', confirm: '' })
const error = ref('')
onShow(() => { if (store.signedIn && !store.me) void store.loadPrivate().catch(() => undefined) })
async function logout() {
  if (busy.value) return
  busy.value = true
  try {
    const { confirm } = await uni.showModal({ title: '退出当前账号？', content: '你可以随时重新登录。', confirmText: '退出登录' })
    if (!confirm) return
    // Revoke the session without waiting on an unavailable server to update the UI.
    void store.logout()
    entryReplace(loginPath)
  } finally { busy.value = false }
}

async function changePassword() {
  if (busy.value) return
  error.value = ''
  if (!password.currentPassword || password.newPassword.length < 8 || password.confirm !== password.newPassword) {
    error.value = '请填写当前密码，并输入至少 8 位且两次一致的新密码。'
    return
  }
  busy.value = true
  try {
    await api.put('/auth/password', { currentPassword: password.currentPassword, newPassword: password.newPassword })
    password.currentPassword = password.newPassword = password.confirm = ''
    await store.logout()
    uni.showToast({ title: '密码已修改，请重新登录', icon: 'none' })
    uni.redirectTo({ url: '/pages/auth/login' })
  } catch (failure) { error.value = (failure as Error).message || '暂时无法修改密码' }
  finally { busy.value = false }
}
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs">
    <AppHeader title="账号设置" backable />
    <EmptyState v-if="!store.signedIn" title="请先登录" action="去登录" @action="go('/pages/auth/login')" />
    <view v-else class="menu-list">
      <button class="settings-row" @click="go('/pages/profile/edit')">
        <view><text class="row-title">个人资料</text></view>
        <AppIcon name="chevron-right" />
      </button>
      <button class="settings-row" @click="go(contactsPath)"><view><text class="row-title">手机与邮箱</text><text class="row-meta">管理登录和找回密码方式</text></view><AppIcon name="chevron-right" /></button>
      <button class="settings-row" :disabled="busy" @click="changing=!changing"><view><text class="row-title">修改密码</text><text class="row-meta">修改后，已登录的设备需要重新登录</text></view><AppIcon name="chevron-right" /></button>
      <view v-if="changing" class="password-form">
        <view class="field"><text class="field-label">当前密码</text><input v-model="password.currentPassword" class="input" password :disabled="busy" placeholder-class="form-placeholder" placeholder="输入当前密码" /></view>
        <view class="field"><text class="field-label">新密码</text><input v-model="password.newPassword" class="input" password :disabled="busy" placeholder-class="form-placeholder" placeholder="至少 8 位" /></view>
        <view class="field"><text class="field-label">再次输入新密码</text><input v-model="password.confirm" class="input" password :disabled="busy" placeholder-class="form-placeholder" placeholder="再次输入新密码" /></view>
        <view v-if="error" class="notice notice-error" role="alert">{{ error }}</view>
        <button class="btn btn-primary btn-block" :disabled="busy" @click="changePassword">保存并重新登录</button>
      </view>
      <button class="settings-row sign-out" :disabled="busy" @click="logout">退出登录</button>
    </view>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.settings-row { display: flex; min-height: 3.65rem; width: 100%; align-items: center; justify-content: space-between; padding: .6rem 0; margin: 0; text-align: left; line-height: 1.4; color: inherit; border-radius: 0; background: transparent; }
.settings-row::after { border: 0; }
.sign-out { border-top: 1px solid #e7eae8; color: #a53c36; font-size: .9375rem; font-weight: 600; }
.password-form { padding: .75rem 0 1rem; }
</style>
