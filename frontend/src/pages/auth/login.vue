<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useAppStore } from '../../stores/app'
import CourtBanner from '../../components/CourtBanner.vue'
import AppIcon from '../../components/AppIcon.vue'
import { activateOnKey } from '../../utils/ui'
import { entryPath, entryReplace } from '../../services/organizationEntry'
import { contactsPath } from '../../services/contactCodes'

const store = useAppStore()
store.initApi()
const form = reactive({ identifier: '', password: '' })
const errorText = ref('')
const showPassword = ref(false)
const recoveryPath = `${contactsPath}?mode=recover`
function togglePassword() { showPassword.value = !showPassword.value }

async function submit(values = form) {
  if (store.loading) return
  errorText.value = ''
  if (!values.identifier.trim() || !values.password) {
    errorText.value = '请输入手机号或邮箱，以及密码。'
    return
  }
  try {
    await store.login(values.identifier.trim(), values.password)
    entryReplace(entryPath)
  } catch {
    errorText.value = store.error || '暂时无法登录，请稍后重试。'
  }
}
function submitForm(event: { detail: { value: typeof form } }) { void submit(event.detail.value) }
function confirmPassword(event: { detail: { value: string } }) { void submit({ ...form, password: event.detail.value }) }
</script>

<template>
  <view class="app-shell no-tabs auth-page">
    <view class="auth-masthead">
      <image class="auth-brand" src="/static/brand/brand-logo-mark-256.png" mode="aspectFit" />
      <text class="auth-name">开源乓协</text>
    </view>
    <CourtBanner eyebrow="球友空间" title="登录开源乓协" description="登录后，进入你的组织。还没加入？可以搜索或创建。" />
    <form class="auth-form" @submit="submitForm">
      <view class="field">
        <text class="field-label">手机号或邮箱</text>
        <input v-model="form.identifier" name="identifier" class="input" aria-label="手机号或邮箱" maxlength="254"
          placeholder-class="form-placeholder" placeholder="请输入手机号或已绑定邮箱" autocomplete="username" />
      </view>
      <view class="field login-password-field">
        <text class="field-label">密码</text>
        <view class="login-password-control">
          <input v-model="form.password" name="password" class="input" aria-label="密码" :password="!showPassword" placeholder-class="form-placeholder" placeholder="请输入密码" autocomplete="current-password" confirm-type="go" @confirm="confirmPassword" />
          <button class="password-toggle" role="button" tabindex="0" :aria-label="showPassword ? '隐藏密码' : '显示密码'"
            @click="togglePassword" @keydown="activateOnKey($event, togglePassword)">
            <AppIcon :name="showPassword ? 'eye-off' : 'eye'" aria-hidden="true" />
          </button>
        </view>
        <view class="login-recovery"><navigator class="login-text-link" :url="recoveryPath" hover-class="login-link-pressed">忘记密码？</navigator></view>
      </view>
      <view v-if="errorText" class="notice notice-error" role="alert">{{ errorText }}</view>
      <button class="btn btn-primary btn-block" :disabled="store.loading" form-type="submit">
        {{ store.loading ? '登录中…' : '登录' }}
      </button>
      <view class="login-register">
        <text>还没有账号？</text>
        <navigator class="login-text-link" url="/pages/auth/register" hover-class="login-link-pressed">立即注册</navigator>
      </view>
    </form>
    <text class="legal">本软件为独立开发项目，并非学校或相关学生组织官方专用软件。</text>
  </view>
</template>

<style scoped lang="scss">
@use '../../styles/auth';

.login-password-field { margin-bottom: .25rem; }
.login-password-control { position: relative; }
.login-password-control .input { width: 100%; padding-right: 3.25rem; }
.password-toggle { position: absolute; top: 50%; right: .125rem; transform: translateY(-50%); display: flex; align-items: center;
  justify-content: center; width: 2.75rem; height: 2.75rem; margin: 0; padding: 0; border: 0; background: transparent; border-radius: .625rem; }
.password-toggle::after { border: 0; }
.password-toggle:active { background: #eef3f0; }
.password-toggle:focus-visible { outline: 2px solid #287963; outline-offset: -3px; }
.login-recovery { display: flex; justify-content: flex-end; }
.login-text-link { display: inline-flex; align-items: center; min-height: 2.75rem; min-width: 2.75rem; padding-inline: .125rem;
  color: #285b4e; font-size: .875rem; line-height: 1.4; }
.login-text-link:focus-visible { outline: 2px solid #287963; outline-offset: 2px; }
.login-link-pressed { text-decoration: underline; }
.login-register { display: flex; flex-wrap: wrap; align-items: center; justify-content: center; column-gap: .25rem;
  margin-top: .35rem; color: #52605a; font-size: .875rem; line-height: 1.4; }
.login-register .login-text-link { font-weight: 700; }
</style>
