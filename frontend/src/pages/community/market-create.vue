<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import AppHeader from '../../components/AppHeader.vue'
import BottomAction from '../../components/BottomAction.vue'
import AppIcon from '../../components/AppIcon.vue'
import { apiAsset } from '../../services/api'
import { useAppStore } from '../../stores/app'
import { back } from '../../utils/ui'

const store = useAppStore()
const uploading = ref(false)
const form = reactive({ title: '', price: '', condition: '九成新', content: '', contact: '', imageUrl: '' })
const preview = computed(() => apiAsset(form.imageUrl))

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

async function choosePhoto() {
  if (uploading.value) return
  let filePath = ''
  try {
    filePath = await chooseImage()
  } catch {
    return
  }
  const previous = form.imageUrl
  form.imageUrl = filePath
  uploading.value = true
  store.error = ''
  try {
    form.imageUrl = await store.uploadPostImage(filePath)
    uni.showToast({ title: '图片已上传', icon: 'none' })
  } catch {
    form.imageUrl = previous
    uni.showToast({ title: store.error || '图片上传失败，请重试', icon: 'none' })
  } finally {
    uploading.value = false
  }
}

async function submit() {
  if (!form.title.trim() || !form.content.trim() || !form.contact.trim()) {
    return uni.showToast({ title: '请完整填写物品信息', icon: 'none' })
  }
  try {
    await store.createMarketPost({
      title: form.title.trim(),
      content: `${form.condition} · ${form.content.trim()}`,
      visibility: 'PUBLIC',
      price: form.price.trim() || '面议',
      contact: form.contact.trim(),
      imageUrl: form.imageUrl || undefined
    })
    back()
  } catch {
    // 错误由 store.error 在页面内展示
  }
}
</script>

<template>
  <view class="app-shell no-tabs form-page">
    <AppHeader title="发布二手" backable />

    <view class="image-upload" @click="choosePhoto">
      <image v-if="preview" class="preview" :src="preview" mode="aspectFill" />
      <view v-else class="image-empty">
        <AppIcon name="market" size="lg" muted />
        <text>{{ uploading ? '正在上传图片…' : '点击上传物品照片' }}</text>
        <text class="image-hint">支持 JPG、PNG、WebP，2MB 以内</text>
      </view>
      <view v-if="preview && !uploading" class="image-change">点击更换图片</view>
      <view v-if="uploading" class="image-uploading">正在上传图片…</view>
    </view>

    <view class="field">
      <text class="field-label">标题</text>
      <input v-model="form.title" class="input" placeholder="品牌、型号或物品名称" />
    </view>

    <view class="grid-two">
      <view class="field">
        <text class="field-label">价格</text>
        <input v-model="form.price" class="input" placeholder="面议" />
      </view>
      <view class="field">
        <text class="field-label">成色</text>
        <input v-model="form.condition" class="input" />
      </view>
    </view>

    <view class="field">
      <text class="field-label">物品说明</text>
      <textarea v-model="form.content" class="textarea" placeholder="说明使用情况、瑕疵与交易方式" />
    </view>

    <view class="field">
      <text class="field-label">联系方式</text>
      <input v-model="form.contact" class="input" />
    </view>

    <view v-if="store.error" class="notice notice-error">{{ store.error }}</view>

    <BottomAction>
      <button v-if="!store.loading && !uploading" class="btn btn-primary btn-block" @click="submit">发布信息</button>
      <button v-else class="btn btn-primary btn-block" disabled>{{ uploading ? '图片上传中' : '发布中' }}</button>
    </BottomAction>
  </view>
</template>

<style scoped>
.form-page { padding-bottom: 6.5rem; }
.field { margin-top: 1rem; }
.image-upload { position: relative; display: flex; min-height: 10rem; align-items: center; justify-content: center; margin-top: 1rem; overflow: hidden; background: #e9ece9; border: 1px dashed #bfcac4; border-radius: .875rem; cursor: pointer; }
.preview { width: 100%; height: 12rem; }
.image-empty { display: flex; flex-direction: column; align-items: center; gap: .4rem; color: #5f6864; font-size: .875rem; font-weight: 700; }
.image-hint { color: #87908b; font-size: .75rem; font-weight: 400; }
.image-change, .image-uploading { position: absolute; right: .75rem; bottom: .75rem; padding: .35rem .65rem; color: #fff; background: rgba(20, 35, 30, .72); border-radius: 999px; font-size: .75rem; }
</style>
