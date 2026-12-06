<script setup lang="ts">
import { reactive } from 'vue'
import AppHeader from '../../components/AppHeader.vue'
import BottomAction from '../../components/BottomAction.vue'
import { useAppStore } from '../../stores/app'
import { back } from '../../utils/ui'

const store = useAppStore()
const d = new Date(Date.now() + 86400000).toISOString().slice(0, 10)
const form = reactive({
  title: '',
  date: d,
  time: '19:00',
  location: '',
  count: 4,
  minRating: '',
  maxRating: '',
  content: '',
  contact: ''
})

function setField(key: 'title' | 'date' | 'time' | 'location' | 'count' | 'minRating' | 'maxRating' | 'content' | 'contact', event: any) {
  form[key] = event.detail?.value ?? event.target?.value ?? ''
}

async function submit() {
  if (!form.title.trim()) return uni.showToast({ title: '请填写标题', icon: 'none' })
  if (!form.location.trim()) return uni.showToast({ title: '请填写地点', icon: 'none' })
  if (!form.contact.trim()) return uni.showToast({ title: '请填写联系方式', icon: 'none' })
  const minRating = form.minRating === '' ? undefined : Number(form.minRating)
  const maxRating = form.maxRating === '' ? undefined : Number(form.maxRating)
  if (minRating !== undefined && maxRating !== undefined && minRating > maxRating) {
    return uni.showToast({ title: '最低积分不能高于最高积分', icon: 'none' })
  }
  try {
    await store.createPlayPost({
      title: form.title.trim(),
      content: form.content.trim() || '轻松练球，欢迎参加。',
      visibility: 'PUBLIC',
      maxParticipants: Number(form.count),
      location: form.location.trim(),
      contact: form.contact.trim(),
      eventTime: new Date(`${form.date}T${form.time}:00+08:00`).toISOString(),
      minRating,
      maxRating
    })
    back()
  } catch {
    // 错误由 store.error 在页面内展示
  }
}
</script>

<template>
  <view class="app-shell no-tabs form-page">
    <AppHeader title="发起约球" backable />

    <view class="field">
      <text class="field-label">标题</text>
      <input :value="form.title" @input="setField('title', $event)" class="input" placeholder="今晚体育馆约球" />
    </view>

    <view class="grid-two">
      <view class="field">
        <text class="field-label">日期</text>
        <!-- #ifdef H5 -->
        <input type="date" :value="form.date" @input="setField('date', $event)" class="input" />
        <!-- #endif -->
        <!-- #ifndef H5 -->
        <picker mode="date" :value="form.date" @change="form.date=$event.detail.value"><view class="select-field">{{ form.date }}</view></picker>
        <!-- #endif -->
      </view>
      <view class="field">
        <text class="field-label">时间</text>
        <!-- #ifdef H5 -->
        <input type="time" :value="form.time" @input="setField('time', $event)" class="input" />
        <!-- #endif -->
        <!-- #ifndef H5 -->
        <picker mode="time" :value="form.time" @change="form.time=$event.detail.value"><view class="select-field">{{ form.time }}</view></picker>
        <!-- #endif -->
      </view>
    </view>

    <view class="field">
      <text class="field-label">地点</text>
      <input :value="form.location" @input="setField('location', $event)" class="input" placeholder="体育馆三楼" />
    </view>

    <view class="field">
      <text class="field-label">人数</text>
      <input :value="form.count" @input="setField('count', $event)" class="input" type="number" />
    </view>

    <view class="grid-two">
      <view class="field">
        <text class="field-label">最低积分（可选）</text>
        <input :value="form.minRating" @input="setField('minRating', $event)" class="input" type="number" placeholder="不限" />
      </view>
      <view class="field">
        <text class="field-label">最高积分（可选）</text>
        <input :value="form.maxRating" @input="setField('maxRating', $event)" class="input" type="number" placeholder="不限" />
      </view>
    </view>

    <view class="field">
      <text class="field-label">说明</text>
      <textarea :value="form.content" @input="setField('content', $event)" class="textarea" placeholder="补充器材、水平或其他说明" />
    </view>

    <view class="field">
      <text class="field-label">联系方式</text>
      <input :value="form.contact" @input="setField('contact', $event)" class="input" placeholder="加入后可联系你的方式" />
    </view>

    <view v-if="store.error" class="notice notice-error">{{ store.error }}</view>

    <BottomAction>
      <button class="btn btn-primary btn-block" :disabled="store.loading" @click="submit">发布约球</button>
    </BottomAction>
  </view>
</template>

<style scoped>
.form-page { padding-bottom: 6.5rem; }
.field { margin-top: 1rem; }
</style>
