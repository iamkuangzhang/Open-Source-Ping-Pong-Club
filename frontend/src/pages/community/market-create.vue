<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useOrganizationBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useOrganizationBoundary()
import { reactive, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import BottomAction from '../../components/BottomAction.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import { api } from '../../services/api'
import { useScopedMedia } from '../../services/scopedMedia'
import { adminError } from '../../services/memberAdmin'
import { useAppStore, type Post } from '../../stores/app'
import { back, go, signInFor } from '../../utils/ui'

const store = useAppStore()
const id = ref('')
const loading = ref(false)
const busy = ref(false)
const error = ref('')
const failed = ref(false)
const photoPath = ref('')
const existingPhotoPath = ref('')
const existingPhoto = useScopedMedia(() => existingPhotoPath.value)
const photoId = ref('')
const form = reactive({ title: '', price: '', condition: '九成新', content: '', contact: '' })
async function load() {
  if (!id.value) return
  loading.value = true
  failed.value = false
  error.value = ''
  try {
    const post = await api.get<Post>(`/market-posts/${id.value}`)
    if (!store.me) await store.loadPrivate()
    if (post.author_user_id !== store.me?.id || post.status === 'SOLD') {
      failed.value = true
      error.value = '仅发布者可编辑尚未售出的信息。'
      return
    }
    const content = post.content || ''
    const separator = content.indexOf(' · ')
    Object.assign(form,{ title: post.title, price: post.price === '面议' ? '' : post.price || '',
      condition: separator >= 0 ? content.slice(0,separator) : '', content: separator >= 0 ? content.slice(separator+3) : content,
      contact: post.contact || '' })
    existingPhotoPath.value = post.image_url || ''
  } catch (failure) { failed.value = true; error.value = adminError(failure, '暂时无法查看该二手信息') }
  finally { loading.value = false }
}
onLoad(query => { id.value = String(query?.id || ''); store.initApi(); if (store.signedIn) void load() })

function choose() {
  uni.chooseImage({
    count: 1, sizeType: ['compressed'], sourceType: ['album', 'camera'],
    success: (event) => {
      const file = event.tempFiles[0]
      if (file && file.size > 4 * 1024 * 1024) { error.value = '请选择小于 4 MB 的图片。'; return }
      photoPath.value = Array.isArray(event.tempFilePaths) ? event.tempFilePaths[0] : event.tempFilePaths
      photoId.value = ''
      error.value = ''
    }
  })
}
async function submit() {
  if (busy.value) return
  if (!store.signedIn) return signInFor('/pages/community/market-create')
  const title = form.title.trim(), content = form.content.trim(), contact = form.contact.trim(), price = form.price.trim()
  if (!title || !content || !contact) { error.value = '请填写标题、物品说明和联系方式。'; return }
  if (price && !/^\d{1,8}(?:\.\d{1,2})?$/.test(price)) { error.value = '价格请输入金额（最多两位小数）；留空表示面议。'; return }
  busy.value = true
  error.value = ''
  try {
    if (photoPath.value && !photoId.value) photoId.value = (await api.uploadImage(photoPath.value)).id
    const payload = { title, content: [form.condition.trim(), content].filter(Boolean).join(' · '), visibility: 'PUBLIC',
      price: price || '面议', contact, imageId: photoId.value || undefined }
    if (id.value) await api.put(`/market-posts/${id.value}`, payload)
    else id.value = (await api.post<{id: string}>('/market-posts', payload)).id
    uni.showToast({ title: '二手信息已保存', icon: 'success' })
    if (getCurrentPages().length > 1) back()
    else go('/pages/community/market-detail', { id: id.value })
  } catch (failure) {
    error.value = (failure as Error).message || '保存失败，填写内容已保留'
  } finally { busy.value = false }
}
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs form-page">
    <AppHeader :title="id ? '编辑二手信息' : '发布二手'" backable />
    <ErrorState v-if="!store.signedIn" title="登录后发布器材信息" retry="去登录" @retry="signInFor('/pages/community/market-create')" />
    <LoadingState v-else-if="loading" text="正在读取器材信息" />
    <ErrorState v-else-if="failed" title="无法编辑二手信息" :description="error" @retry="load" />
    <view v-else>
      <button class="photo-upload" :disabled="busy" @click="choose">
        <image v-if="photoPath || existingPhoto" :src="photoPath || existingPhoto" mode="aspectFit" />
        <AppIcon v-else name="market" size="lg" />
        <view><text class="row-title">{{ photoPath || existingPhoto ? '更换照片' : '添加器材照片' }}</text><text class="row-meta">可选 · 1 张 · 不超过 4 MB</text></view>
      </button>
      <view class="field"><text class="field-label">物品名称</text><input aria-label="物品名称" v-model="form.title" class="input" maxlength="160" placeholder-class="form-placeholder" placeholder="例如：VIS 底板 FL 手柄" /></view>
      <view class="grid-two">
        <view class="field"><text class="field-label">价格（元）</text><input v-model="form.price" class="input" type="digit" placeholder-class="form-placeholder" placeholder="留空为面议" /></view>
        <view class="field"><text class="field-label">成色</text><input v-model="form.condition" class="input" maxlength="40" placeholder-class="form-placeholder" placeholder="例如：九成新" /></view>
      </view>
      <view class="field"><text class="field-label">物品说明</text><textarea aria-label="物品说明" v-model="form.content" class="textarea" maxlength="3000" placeholder-class="form-placeholder" placeholder="说明使用情况、瑕疵和可面交地点" /></view>
      <view class="field"><text class="field-label">联系方式</text><input aria-label="联系方式" v-model="form.contact" class="input" maxlength="120" placeholder-class="form-placeholder" placeholder="输入手机号或其他联系方式" /><text class="row-meta">仅登录用户可查看。</text></view>
      <view v-if="error" class="notice notice-error" role="alert">{{ error }}</view>
      <BottomAction><button class="btn btn-primary btn-block" :disabled="busy" @click="submit">{{ busy ? '正在保存…' : id ? '保存修改' : '发布二手信息' }}</button></BottomAction>
    </view>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.form-page { padding-bottom: 6.5rem; }
.field { margin-top: 1rem; }
.photo-upload { display: flex; width: 100%; min-height: 5.5rem; align-items: center; gap: 1rem; padding: .75rem; border: 1px dashed #a9bdb3; border-radius: .875rem; text-align: left; background: #eef3f0; }
.photo-upload image { width: 4.5rem; height: 4.5rem; flex: 0 0 auto; border-radius: .5rem; }
</style>
