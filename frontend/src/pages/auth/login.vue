<script setup lang="ts">
import { reactive, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { useAppStore } from '../../stores/app'
import AppHeader from '../../components/AppHeader.vue'
import { afterSignIn, go, safeReturnPath } from '../../utils/ui'

const store = useAppStore()
store.initApi()
const form = reactive({ account: '', password: '' })
const returnTo = ref('')
const errorText = ref('')
onLoad(query => { returnTo.value = safeReturnPath(query?.returnTo) })

async function submit() {
  if (store.loading) return
  errorText.value = ''
  if (!form.account.trim() || !form.password) {
    errorText.value = '请输入账号和密码。'
    return
  }
  try {
    await store.login(form.account.trim(), form.password)
    afterSignIn(returnTo.value)
  } catch {
    errorText.value = store.error || '暂时无法登录，请稍后重试。'
  }
}
</script>

<template>
  <view class="app-shell no-tabs auth-page">
    <AppHeader title="登录" backable />
    <view class="auth-copy">
      <image class="auth-brand" src="/static/brand/brand-logo-mark-256.png" mode="aspectFit" />
      <view><text class="auth-name">开源乓协</text><text class="muted">登录后可报名比赛、发起约球</text></view>
    </view>
    <view class="auth-form">
      <view class="field">
        <text class="field-label">账号</text>
        <input v-model="form.account" class="input" placeholder-class="form-placeholder" placeholder="请输入账号" autocomplete="username" />
      </view>
      <view class="field">
        <text class="field-label">密码</text>
        <input v-model="form.password" class="input" password placeholder-class="form-placeholder" placeholder="请输入密码" autocomplete="current-password" confirm-type="go" @confirm="submit" />
      </view>
      <view v-if="errorText" class="notice notice-error" role="alert">{{ errorText }}</view>
      <button class="btn btn-primary btn-block" :disabled="store.loading" @click="submit">
        {{ store.loading ? '登录中…' : '登录' }}
      </button>
      <view class="auth-link">
        <text>还没有账号？</text>
        <button class="btn btn-text" @click="go('/pages/auth/register', { returnTo: returnTo || undefined })">注册</button>
      </view>
      <text class="row-meta auth-help">忘记密码？请联系开源乓协管理人员核验账号。请勿发送密码。</text>
    </view>
    <text class="legal">本软件为独立开发项目，并非学校或相关学生组织官方专用软件。</text>
  </view>
</template>

<style scoped lang="scss">
@use '../../styles/auth';
</style>
