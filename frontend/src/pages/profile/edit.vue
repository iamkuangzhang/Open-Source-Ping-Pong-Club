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
const choosingPhoto = ref(false)
const currentAvatar = ref('')
const photoPath = ref('')
const photoError = ref('')
const form = reactive({ nickname: '', realName: '', college: '', major: '', grade: '', bio: '' })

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
    currentAvatar.value = me.avatarUrl || ''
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

function choosePhoto() {
  if (saving.value || choosingPhoto.value) return
  choosingPhoto.value = true
  uni.chooseImage({
    count: 1,
    sizeType: ['compressed'],
    sourceType: ['album'],
    success: (result) => {
      const path = Array.isArray(result.tempFilePaths) ? result.tempFilePaths[0] : result.tempFilePaths
      if (!path) return
      if ((result.tempFiles?.[0]?.size ?? 0) > 3 * 1024 * 1024) {
        photoError.value = '图片超过 3 MB，请换一张。'
        return
      }
      photoPath.value = path
      photoError.value = ''
      saveError.value = ''
    },
    fail: ({ errMsg }) => {
      if (!errMsg?.includes('cancel')) photoError.value = '暂时无法打开相册。请检查照片访问权限后重试。'
    },
    complete: () => { choosingPhoto.value = false }
  })
}

function undoPhoto() {
  photoPath.value = ''
  photoError.value = ''
  saveError.value = ''
}

async function submit() {
  if (status.value !== 'ready' || saving.value || choosingPhoto.value || !store.signedIn) return
  saveError.value = ''
  const nickname = form.nickname.trim()
  if (!nickname) {
    saveError.value = '请填写昵称。'
    return
  }
  saving.value = true
  try {
    await store.updateProfile({ ...form, nickname }, photoPath.value)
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
      <view class="avatar-edit">
        <button class="avatar-picker" :disabled="saving || choosingPhoto" @click="choosePhoto">
          <UserAvatar :name="form.nickname" :src="photoPath || currentAvatar" size="lg" />
          <view class="avatar-copy">
            <text class="avatar-title">{{ photoPath ? '重新选择头像' : '从相册选择头像' }}</text>
            <text class="row-meta">{{ photoPath ? '已选新头像，保存资料后生效' : '头像会显示在公开个人资料中' }}</text>
          </view>
        </button>
        <button v-if="photoPath" class="btn btn-text" :disabled="saving || choosingPhoto" @click="undoPhoto">取消更换</button>
        <text v-if="photoError" class="notice notice-error" role="alert">{{ photoError }}</text>
      </view>
      <view class="field"><text class="field-label">昵称</text><input v-model="form.nickname" @blur="syncFieldOnBlur('nickname', $event)" class="input" :disabled="saving" maxlength="40" placeholder-class="form-placeholder" placeholder="例如：乒乓小林" /></view>
      <view class="field"><text class="field-label">真实姓名</text><input v-model="form.realName" @blur="syncFieldOnBlur('realName', $event)" class="input" :disabled="saving" maxlength="40" placeholder-class="form-placeholder" placeholder="输入你的真实姓名" /></view>
      <view class="field"><text class="field-label">学院</text><input v-model="form.college" @blur="syncFieldOnBlur('college', $event)" class="input" :disabled="saving" maxlength="100" placeholder-class="form-placeholder" placeholder="例如：计算机学院" /></view>
      <view class="grid-two">
        <view class="field"><text class="field-label">专业</text><input v-model="form.major" @blur="syncFieldOnBlur('major', $event)" class="input" :disabled="saving" maxlength="100" placeholder-class="form-placeholder" placeholder="例如：软件工程" /></view>
        <view class="field"><text class="field-label">年级</text><input v-model="form.grade" @blur="syncFieldOnBlur('grade', $event)" class="input" :disabled="saving" maxlength="40" placeholder-class="form-placeholder" placeholder="例如：2026 级" /></view>
      </view>
      <view class="field"><text class="field-label">个人简介</text><textarea v-model="form.bio" @blur="syncFieldOnBlur('bio', $event)" class="textarea" :disabled="saving" maxlength="500" placeholder-class="form-placeholder" placeholder="例如：周末常练球，喜欢直板快攻" /></view>
      <view v-if="saveError" class="notice notice-error" role="alert">{{ saveError }}</view>
      <BottomAction><button class="btn btn-primary btn-block" :disabled="saving || choosingPhoto" @click="submit">{{ saving ? '保存中…' : '保存资料' }}</button></BottomAction>
    </template>
  </view>
</template>

<style scoped>
.edit-page { padding-bottom: 6.5rem; }
.avatar-edit { margin-top: .75rem; }
.avatar-picker { display: flex; width: 100%; min-height: 4.5rem; align-items: center; gap: 1rem; padding: .75rem; background: #fff; color: inherit; border: 1px solid #dfe5e1; border-radius: .875rem; text-align: left; }
.avatar-picker::after { border: 0; }
.avatar-picker:focus-visible { outline: 2px solid #28604d; outline-offset: 2px; }
.avatar-copy { min-width: 0; line-height: 1.5; white-space: normal; }
.avatar-title { display: block; color: #173f35; font-size: 1rem; font-weight: 700; }
.avatar-copy .row-meta { font-size: .875rem; }
.field { margin-top: 1rem; }
</style>
