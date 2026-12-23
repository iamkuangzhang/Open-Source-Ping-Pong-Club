<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useAppStore } from '../../stores/app'
import AppHeader from '../../components/AppHeader.vue'
import CourtBanner from '../../components/CourtBanner.vue'
import { entryReplace, directoryPath, loginPath } from '../../services/organizationEntry'
import { mobilePattern } from '../../services/contactCodes'

const store = useAppStore()
store.initApi()
const form = reactive({ phone: '', nickname: '', password: '', confirm: '' })
const errorText = ref('')

async function submit(values = form) {
  if (store.loading) return
  errorText.value = ''
  if (!mobilePattern.test(values.phone.trim())) {
    errorText.value = '请输入有效的中国大陆手机号。'
    return
  }
  if (!values.nickname.trim()) {
    errorText.value = '请输入昵称。'
    return
  }
  if (values.password.length < 8) {
    errorText.value = '密码至少需要 8 位。'
    return
  }
  if (values.password !== values.confirm) {
    errorText.value = '两次输入的密码不同，请重新确认。'
    return
  }
  try {
    await store.register(values.phone.trim(), values.password, values.nickname.trim())
    entryReplace(directoryPath)
  } catch {
    errorText.value = store.error || '暂时无法注册，请稍后重试。'
  }
}
function submitForm(event: { detail: { value: typeof form } }) { void submit(event.detail.value) }
function confirmPassword(event: { detail: { value: string } }) { void submit({ ...form, confirm: event.detail.value }) }
</script>

<template>
  <view class="app-shell no-tabs auth-page">
    <AppHeader title="注册账号" backable :back-action="() => entryReplace(loginPath)" />
    <CourtBanner compact eyebrow="开源乓协" title="创建你的账号" description="用手机号登录，只向球友展示昵称。" />
    <form class="auth-form" @submit="submitForm">
      <view class="field"><text class="field-label">手机号</text><input v-model="form.phone" name="phone" class="input" aria-label="手机号" type="number" maxlength="11" autocomplete="tel" placeholder-class="form-placeholder" placeholder="输入 11 位手机号" /></view>
      <view class="field"><text class="field-label">昵称</text><input v-model="form.nickname" name="nickname" class="input" aria-label="昵称" maxlength="40" placeholder-class="form-placeholder" placeholder="例如：乒乓小林" /><text class="form-hint">昵称不能与其他球友重复。</text></view>
      <view class="field"><text class="field-label">密码</text><input v-model="form.password" name="password" class="input" aria-label="密码" password autocomplete="new-password" placeholder-class="form-placeholder" placeholder="至少 8 位" /></view>
      <view class="field"><text class="field-label">确认密码</text><input v-model="form.confirm" name="confirm" class="input" aria-label="确认密码" password autocomplete="new-password" placeholder-class="form-placeholder" placeholder="再次输入密码" confirm-type="go" @confirm="confirmPassword" /></view>
      <view v-if="errorText" class="notice notice-error" role="alert">{{ errorText }}</view>
      <button class="btn btn-primary btn-block" :disabled="store.loading" form-type="submit">{{ store.loading ? '注册中…' : '注册' }}</button>
      <view class="auth-link">
        <text>已有账号？</text>
        <button class="btn btn-text" @click="entryReplace(loginPath)">去登录</button>
      </view>
    </form>
    <text class="legal">本软件为独立开发项目，并非学校或相关学生组织官方专用软件。</text>
  </view>
</template>

<style scoped lang="scss">
@use '../../styles/auth';
</style>
