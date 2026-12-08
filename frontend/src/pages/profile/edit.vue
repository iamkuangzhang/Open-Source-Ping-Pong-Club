<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import AppHeader from '../../components/AppHeader.vue'
import BottomAction from '../../components/BottomAction.vue'
import EmptyState from '../../components/EmptyState.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import UserAvatar from '../../components/UserAvatar.vue'
import { api } from '../../services/api'
import { useAppStore, type User } from '../../stores/app'
import { back, signInFor } from '../../utils/ui'

const store = useAppStore()
const status = ref<'loading' | 'ready' | 'error'>('loading')
const saving = ref(false)
const saveError = ref('')
const form = reactive({ nickname: '', realName: '', avatarUrl: '', college: '', major: '', grade: '', bio: '' })

function syncFieldOnBlur(field: keyof typeof form, event: { detail?: { value?: string } }) {
  // uni-app H5 throttles input updates; blur carries the latest value before save.
  if (typeof event.detail?.value === 'string') form[field] = event.detail.value
}

async function load() {
  if (!store.signedIn) return
  status.value = 'loading'
  try {
    const me = await api.get<User>('/users/me')
    if (!me) throw new Error('No profile')
    for (const key of Object.keys(form) as (keyof typeof form)[]) form[key] = me[key] || ''
    status.value = 'ready'
  } catch {
    status.value = 'error'
  }
}

onMounted(() => {
  store.initApi()
  void load()
})

async function submit() {
  if (status.value !== 'ready' || saving.value || !store.signedIn) return
  saveError.value = ''
  const nickname = form.nickname.trim()
  if (!nickname) {
    saveError.value = '请填写昵称。'
    return
  }
  saving.value = true
  try {
    await store.updateProfile({ ...form, nickname })
    uni.showToast({ title: '资料已保存', icon: 'success' })
    back()
  } catch {
    saveError.value = store.error || '暂时无法保存，请稍后重试。'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <view class="app-shell no-tabs edit-page">
    <AppHeader title="编辑资料" backable />
    <EmptyState v-if="!store.signedIn" title="请先登录" action="去登录" @action="signInFor('/pages/profile/edit')" />
    <LoadingState v-else-if="status === 'loading'" text="正在读取个人资料" />
    <ErrorState v-else-if="status === 'error'" title="暂时无法读取个人资料" description="读取成功后才能编辑，请重试。" @retry="load" />
    <template v-else>
      <view class="avatar-edit"><UserAvatar :name="form.nickname" :src="form.avatarUrl" size="lg" /><text class="muted">头像预览</text></view>
      <view class="field"><text class="field-label">昵称</text><input v-model="form.nickname" @blur="syncFieldOnBlur('nickname', $event)" class="input" :disabled="saving" maxlength="40" placeholder-class="form-placeholder" placeholder="例如：乒乓小林" /></view>
      <view class="field"><text class="field-label">真实姓名</text><input v-model="form.realName" @blur="syncFieldOnBlur('realName', $event)" class="input" :disabled="saving" maxlength="40" placeholder-class="form-placeholder" placeholder="输入你的真实姓名" /></view>
      <view class="field"><text class="field-label">头像链接（选填）</text><input v-model="form.avatarUrl" @blur="syncFieldOnBlur('avatarUrl', $event)" class="input" :disabled="saving" maxlength="500" placeholder-class="form-placeholder" placeholder="粘贴图片链接，如 https://…" /></view>
      <view class="field"><text class="field-label">学院</text><input v-model="form.college" @blur="syncFieldOnBlur('college', $event)" class="input" :disabled="saving" maxlength="100" placeholder-class="form-placeholder" placeholder="例如：计算机学院" /></view>
      <view class="grid-two">
        <view class="field"><text class="field-label">专业</text><input v-model="form.major" @blur="syncFieldOnBlur('major', $event)" class="input" :disabled="saving" maxlength="100" placeholder-class="form-placeholder" placeholder="例如：软件工程" /></view>
        <view class="field"><text class="field-label">年级</text><input v-model="form.grade" @blur="syncFieldOnBlur('grade', $event)" class="input" :disabled="saving" maxlength="40" placeholder-class="form-placeholder" placeholder="例如：2026 级" /></view>
      </view>
      <view class="field"><text class="field-label">个人简介</text><textarea v-model="form.bio" @blur="syncFieldOnBlur('bio', $event)" class="textarea" :disabled="saving" maxlength="500" placeholder-class="form-placeholder" placeholder="例如：周末常练球，喜欢直板快攻" /></view>
      <view v-if="saveError" class="notice notice-error" role="alert">{{ saveError }}</view>
      <BottomAction><button class="btn btn-primary btn-block" :disabled="saving" @click="submit">{{ saving ? '保存中…' : '保存资料' }}</button></BottomAction>
    </template>
  </view>
</template>

<style scoped>
.edit-page { padding-bottom: 6.5rem; }
.avatar-edit { display: flex; flex-direction: column; align-items: center; gap: .5rem; padding: 1rem; }
.field { margin-top: 1rem; }
</style>
