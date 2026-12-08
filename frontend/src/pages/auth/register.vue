<script setup lang="ts">
import { reactive, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { useAppStore } from '../../stores/app'
import AppHeader from '../../components/AppHeader.vue'
import { afterSignIn, go, safeReturnPath } from '../../utils/ui'

const store = useAppStore()
store.initApi()
const form = reactive({ account: '', nickname: '', password: '', confirm: '' })
const returnTo = ref('')
const errorText = ref('')
onLoad(query => { returnTo.value = safeReturnPath(query?.returnTo) })

async function submit() {
  if (store.loading) return
  errorText.value = ''
  if (!/^[a-zA-Z0-9_]{3,32}$/.test(form.account.trim())) {
    errorText.value = '账号须为 3–32 位字母、数字或下划线。'
    return
  }
  if (!form.nickname.trim()) {
    errorText.value = '请输入昵称。'
    return
  }
  if (form.password.length < 8) {
    errorText.value = '密码至少需要 8 位。'
    return
  }
  if (form.password !== form.confirm) {
    errorText.value = '两次输入的密码不同，请重新确认。'
    return
  }
  try {
    await store.register(form.account.trim(), form.password, form.nickname.trim())
    afterSignIn(returnTo.value)
  } catch {
    errorText.value = store.error || '暂时无法注册，请稍后重试。'
  }
}
</script>

<template>
  <view class="app-shell no-tabs auth-page">
    <AppHeader title="注册账号" backable />
    <view class="auth-copy">
      <image class="auth-brand" src="/static/brand/brand-logo-mark-256.png" mode="aspectFit" />
      <view><text class="auth-name">开源乓协</text><text class="muted">使用账号登录，昵称将展示给球友</text></view>
    </view>
    <view class="auth-form">
      <view class="field"><text class="field-label">账号</text><input v-model="form.account" class="input" placeholder-class="form-placeholder" placeholder="3–32 位字母、数字或下划线" /></view>
      <view class="field"><text class="field-label">昵称</text><input v-model="form.nickname" class="input" placeholder-class="form-placeholder" placeholder="例如：乒乓小林" /></view>
      <view class="field"><text class="field-label">密码</text><input v-model="form.password" class="input" password placeholder-class="form-placeholder" placeholder="至少 8 位" /></view>
      <view class="field"><text class="field-label">确认密码</text><input v-model="form.confirm" class="input" password placeholder-class="form-placeholder" placeholder="再次输入密码" confirm-type="go" @confirm="submit" /></view>
      <view v-if="errorText" class="notice notice-error" role="alert">{{ errorText }}</view>
      <button class="btn btn-primary btn-block" :disabled="store.loading" @click="submit">{{ store.loading ? '注册中…' : '注册' }}</button>
      <view class="auth-link">
        <text>已有账号？</text>
        <button class="btn btn-text" @click="go('/pages/auth/login', { returnTo: returnTo || undefined })">去登录</button>
      </view>
    </view>
    <text class="legal">本软件为独立开发项目，并非学校或相关学生组织官方专用软件。</text>
  </view>
</template>

<style scoped lang="scss">
@use '../../styles/auth';
</style>
