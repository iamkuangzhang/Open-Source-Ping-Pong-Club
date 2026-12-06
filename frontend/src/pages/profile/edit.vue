<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import AppHeader from '../../components/AppHeader.vue'
import BottomAction from '../../components/BottomAction.vue'
import UserAvatar from '../../components/UserAvatar.vue'
import { useAppStore } from '../../stores/app'
import { back } from '../../utils/ui'

const store = useAppStore()
const uploading = ref(false)
const form = reactive({ nickname: '', realName: '', avatarUrl: '', college: '', major: '', grade: '', bio: '' })

onMounted(async () => {
  await store.bootstrap()
  const me = store.me
  if (me) Object.assign(form, {
    nickname: me.nickname || '',
    realName: me.realName || '',
    avatarUrl: me.avatarUrl || '',
    college: me.college || '',
    major: me.major || '',
    grade: me.grade || '',
    bio: me.bio || ''
  })
})

function chooseImage(): Promise<string> {
  return new Promise((resolve, reject) => {
    uni.chooseImage({
      count: 1,
      sizeType: ['compressed'],
      sourceType: ['album', 'camera'],
      success: result => resolve(result.tempFilePaths[0]),
      fail: reject
    })
  })
}

async function changeAvatar() {
  if (uploading.value) return
  let filePath = ''
  try {
    filePath = await chooseImage()
  } catch {
    return
  }
  const previous = form.avatarUrl
  form.avatarUrl = filePath
  uploading.value = true
  store.error = ''
  try {
    form.avatarUrl = await store.uploadAvatar(filePath)
    uni.showToast({ title: '头像已上传，保存后生效', icon: 'none' })
  } catch {
    form.avatarUrl = previous
    uni.showToast({ title: store.error || '头像上传失败，请重试', icon: 'none' })
  } finally {
    uploading.value = false
  }
}

async function submit() {
  if (!form.nickname.trim()) return uni.showToast({ title: '昵称不能为空', icon: 'none' })
  try {
    await store.updateProfile(form)
    back()
  } catch {
    // 错误由 store.error 在页面内展示
  }
}
</script>

<template>
  <view class="app-shell no-tabs edit-page">
    <AppHeader title="编辑资料" backable />

    <view class="avatar-edit" @click="changeAvatar">
      <UserAvatar :name="form.nickname" :src="form.avatarUrl" size="lg" />
      <text class="avatar-action">{{ uploading ? '正在上传头像…' : '点击头像更换' }}</text>
      <text class="avatar-hint">支持 JPG、PNG、WebP，2MB 以内</text>
    </view>

    <view class="field">
      <text class="field-label">昵称</text>
      <input v-model="form.nickname" class="input" />
    </view>

    <view class="field">
      <text class="field-label">真实姓名</text>
      <input v-model="form.realName" class="input" />
    </view>

    <view class="field">
      <text class="field-label">学院</text>
      <input v-model="form.college" class="input" />
    </view>

    <view class="grid-two">
      <view class="field">
        <text class="field-label">专业</text>
        <input v-model="form.major" class="input" />
      </view>
      <view class="field">
        <text class="field-label">年级</text>
        <input v-model="form.grade" class="input" />
      </view>
    </view>

    <view class="field">
      <text class="field-label">个人简介</text>
      <textarea v-model="form.bio" class="textarea" />
    </view>

    <view v-if="store.error" class="notice notice-error">{{ store.error }}</view>

    <BottomAction>
      <button class="btn btn-primary btn-block" :disabled="store.loading || uploading" @click="submit">保存资料</button>
    </BottomAction>
  </view>
</template>

<style scoped>
.edit-page { padding-bottom: 6.5rem; }
.avatar-edit { display: flex; flex-direction: column; align-items: center; gap: .35rem; padding: 1.25rem 1rem; cursor: pointer; }
.avatar-edit :deep(.avatar.lg) { width: 5rem; height: 5rem; border-radius: 50%; box-shadow: 0 .35rem .9rem rgba(23, 63, 53, .12); }
.avatar-action { margin-top: .35rem; color: #173f35; font-size: .875rem; font-weight: 700; }
.avatar-hint { color: #7d8782; font-size: .75rem; }
.field { margin-top: 1rem; }
</style>
