<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useOrganizationBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useOrganizationBoundary()
import { reactive, ref, watch } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import BottomAction from '../../components/BottomAction.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import BeijingDateTimeField from '../../components/BeijingDateTimeField.vue'
import { api } from '../../services/api'
import { useAppStore, type Post } from '../../stores/app'
import { back, go, signInFor } from '../../utils/ui'
import { beijingDateTime, toBeijingInstant } from '../../utils/beijingTime'

const store=useAppStore()
const id=ref('')
const error=ref('')
const timeError=ref('')
const loading=ref(false)
const failed=ref(false)
const busy=ref(false)
const form=reactive({title:'',date:beijingDateTime(Date.now()+86400000).date,time:'19:00',location:'',count:4,minRating:'',maxRating:'',content:'',contact:''})
watch(() => [form.date, form.time], () => { timeError.value = '' })
async function load() {
  if(!id.value) return
  loading.value=true; failed.value=false; error.value=''
  try {
    const post=await api.get<Post>(`/play-posts/${id.value}`)
    if (!store.me) await store.loadPrivate()
    if (post.author_user_id !== store.me?.id || post.status !== 'PUBLISHED') throw new Error('仅发起人可编辑尚未开始的约球')
    const time=beijingDateTime(post.event_time || Date.now())
    Object.assign(form,{title:post.title,...time,location:post.location || '',
      count:post.max_participants || 4,minRating:post.minimum_rating?.toString() || '',maxRating:post.maximum_rating?.toString() || '',
      content:post.content || '',contact:post.contact || ''})
  } catch (failure) { failed.value=true; error.value=(failure as Error).message || '暂时无法查看约球信息' }
  finally {loading.value=false}
}
onLoad(query=>{store.initApi();id.value=String(query?.id||'');if(store.signedIn) void load()})

async function submit(){
  if(busy.value) return
  if(!store.signedIn) return signInFor('/pages/play/create')
  error.value=''
  timeError.value=''
  const date=toBeijingInstant(form.date, form.time)
  if (!date) { timeError.value='请选择完整的开始日期和时间。'; return }
  if (date.getTime() <= Date.now()) { timeError.value='开始时间需晚于现在。'; return }
  const min=form.minRating ? Number(form.minRating) : undefined, max=form.maxRating ? Number(form.maxRating) : undefined
  if(!form.title.trim() || !form.location.trim() || !form.contact.trim() || !Number.isInteger(Number(form.count)) ||
    Number(form.count)<1) {
    error.value='请填写标题、地点、联系方式和有效的参与名额。';return
  }
  if([min,max].some(value=>value!==undefined&&(!Number.isInteger(value)||value<400)) || (min!==undefined&&max!==undefined&&min>max)) {
    error.value='建议积分应为不低于 400 的整数，最低值不能大于最高值。';return
  }
  busy.value=true; error.value=''
  const payload={title:form.title.trim(),content:form.content.trim()||'欢迎加入这场约球。',visibility:'PUBLIC',maxParticipants:Number(form.count),
    location:form.location.trim(),contact:form.contact.trim(),eventTime:date.toISOString(),minimumRating:min,maximumRating:max}
  try {
    if (id.value) {
      await api.put(`/play-posts/${id.value}`, payload)
      uni.showToast({ title: '约球已更新', icon: 'success' })
      back()
    } else {
      const created = await store.createPlayPost(payload)
      uni.showToast({ title: '约球已发布', icon: 'success' })
      if (!created?.id) return back()
      uni.redirectTo({ url: `/pages/play/detail?id=${encodeURIComponent(created.id)}`,
        fail: () => go('/pages/play/detail', { id: created.id }) })
    }
  } catch(failure) {error.value=(failure as Error).message || '未能保存，请稍后重试'}
  finally {busy.value=false}
}
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs form-page">
    <AppHeader :title="id ? '编辑约球' : '发起约球'" backable />
    <ErrorState v-if="!store.signedIn" title="登录后发起约球" retry="去登录" @retry="signInFor('/pages/play/create')" />
    <LoadingState v-else-if="loading" text="正在读取约球安排" />
    <ErrorState v-else-if="failed" title="无法打开约球" :description="error" @retry="load" />
    <view v-else>
      <view class="field"><text class="field-label">标题</text><input aria-label="标题" v-model="form.title" class="input" maxlength="120" placeholder-class="form-placeholder" placeholder="例如：周五晚体育馆单打练习" /></view>
      <BeijingDateTimeField class="field" label="开始时间" v-model:date="form.date" v-model:time="form.time" :disabled="busy" :error="timeError" />
      <view class="field"><text class="field-label">地点</text><input aria-label="地点" v-model="form.location" class="input" maxlength="200" placeholder-class="form-placeholder" placeholder="例如：体育馆三楼 2 号台" /></view>
      <view class="field"><text class="field-label">参与名额</text><input v-model.number="form.count" class="input" type="number" placeholder-class="form-placeholder" placeholder="例如：4" /><text class="row-meta">发起人加入后也占一个名额。</text></view>
      <view class="field">
        <text class="field-label">建议积分（选填）</text>
        <view class="grid-two"><input v-model="form.minRating" class="input" type="number" placeholder-class="form-placeholder" placeholder="最低分，例如 1200" /><input v-model="form.maxRating" class="input" type="number" placeholder-class="form-placeholder" placeholder="最高分，例如 1600" /></view>
        <text class="row-meta">用于参考，不限制球友加入。</text>
      </view>
      <view class="field"><text class="field-label">说明（选填）</text><textarea v-model="form.content" class="textarea" maxlength="3000" placeholder-class="form-placeholder" placeholder="补充器材、打法或其他安排" /></view>
      <view class="field"><text class="field-label">联系方式</text><input aria-label="联系方式" v-model="form.contact" class="input" maxlength="120" placeholder-class="form-placeholder" placeholder="输入手机号或其他联系方式" /><text class="row-meta">仅发起人和已加入的球友可见。</text></view>
      <view v-if="error" class="notice notice-error" role="alert">{{ error }}</view>
      <BottomAction><button class="btn btn-primary btn-block" :disabled="busy" @click="submit">{{ busy ? '正在保存…' : id ? '保存约球安排' : '发布约球' }}</button></BottomAction>
    </view>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>
<style scoped>
.form-page { padding-bottom: 6.5rem; }
.grid-two { margin-bottom: 1rem; }
.field { margin-top: .875rem; }
</style>
