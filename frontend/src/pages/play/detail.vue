<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useOrganizationBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useOrganizationBoundary()
import { computed, ref, watch } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import BottomAction from '../../components/BottomAction.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import { api } from '../../services/api'
import { adminError } from '../../services/memberAdmin'
import { useAppStore, type Post } from '../../stores/app'
import { formatDate, go, playLevel, signInFor } from '../../utils/ui'

const store = useAppStore()
const item = ref<Post | null>(null)
const id = ref('')
const loading = ref(true)
const busy = ref(false)
const errorText = ref('')
const updateMessage = ref('')
const needsRefresh = ref(false)
const roster = ref<Array<{nickname:string;joined_at:string}>>([])
const rosterError = ref(false)
const rosterLoading = ref(false)
const full = computed(() => Boolean(item.value?.max_participants && Number(item.value?.participant_count || 0) >= item.value.max_participants))
const closed = computed(() => ['CANCELLED', 'ENDED', 'CLOSED'].includes(item.value?.status || ''))
const owner = computed(() => !!store.me && store.me.id === item.value?.author_user_id)
async function loadRoster() {
  if (!owner.value) return
  rosterError.value=false
  rosterLoading.value=true
  try { roster.value=await api.get(`/play-posts/${id.value}/participants`) }
  catch { rosterError.value=true }
  finally { rosterLoading.value=false }
}
watch(owner, current => { if(current)void loadRoster();else roster.value=[] })
const stateText = computed(() => item.value?.status === 'CANCELLED' ? '已取消' : closed.value ? '已结束'
  : item.value?.joined ? '已加入' : full.value ? '已满' : '')
const contactText = computed(() => item.value?.contact || (item.value?.joined || owner.value
  ? (busy.value || needsRefresh.value ? '正在更新联系方式' : '发起人未提供')
  : closed.value ? '仅发起人和参与者可查看' : '加入后可查看'))
async function load() {
  if (needsRefresh.value && item.value) {
    if (busy.value) return
    busy.value = true
    try { await refreshDetail() }
    finally { busy.value = false }
    return
  }
  loading.value = true
  errorText.value = ''
  try { item.value = await api.get<Post>(`/play-posts/${id.value}`) }
  catch (error) { item.value = null; errorText.value = adminError(error,'暂时无法读取约球') }
  finally { loading.value = false }
}
async function refreshDetail() {
  try {
    item.value = await api.get<Post>(`/play-posts/${id.value}`)
    needsRefresh.value = false
  } catch {
    needsRefresh.value = true
  }
}
onLoad(query => {
  id.value = String(query?.id || '')
  store.initApi()
  if (store.signedIn && !store.me) void store.loadPrivate().catch(() => undefined)
})
onShow(() => { void load() })

async function toggleJoin() {
  if (!store.signedIn) return signInFor(`/pages/play/detail?id=${encodeURIComponent(id.value)}`)
  if (!item.value || busy.value) return
  busy.value = true
  errorText.value = ''
  updateMessage.value = ''
  try {
    const joining = !item.value.joined
    if (!joining) {
      const { confirm } = await uni.showModal({ title: '退出约球？', content: '退出后将释放你的参与名额。', confirmText: '退出约球' })
      if (!confirm) return
      await store.leavePlayPost(item.value.id)
    }
    else await store.joinPlayPost(item.value.id)
    // The write succeeded even if the next read fails; never offer a duplicate action from the old snapshot.
    item.value = {
      ...item.value,
      joined: joining,
      participant_count: Math.max(0, Number(item.value.participant_count || 0) + (joining ? 1 : -1)),
      contact: joining || owner.value ? item.value.contact : undefined
    }
    updateMessage.value = joining ? '已加入约球' : '已退出约球'
    await refreshDetail()
    if (owner.value) void loadRoster()
  } catch { errorText.value = store.error || '操作未完成，请稍后重试。' }
  finally { busy.value = false }
}

async function cancel() {
  if (!owner.value || !item.value || busy.value) return
  busy.value = true
  errorText.value = ''
  try {
    const { confirm } = await uni.showModal({ title:'取消这场约球？',content:'取消后其他球友将无法再加入。',confirmText:'确认取消' })
    if (!confirm) return
    await api.delete(`/play-posts/${id.value}`)
    item.value = {...item.value, status:'CANCELLED'}
    needsRefresh.value = false
    updateMessage.value = ''
    void store.loadPlayPosts().catch(() => undefined)
    uni.showToast({title:'约球已取消',icon:'success'})
  } catch (error) { errorText.value = adminError(error,'取消失败，请稍后重试') }
  finally { busy.value = false }
}
</script>

<template>
  <view v-if="legacyReady" :class="['app-shell', 'no-tabs', 'detail-page', { 'with-action': item && !closed && (!full || item.joined) }]">
    <AppHeader title="约球详情" backable :action="owner && !closed && !busy ? '编辑安排' : undefined"
      @action="go('/pages/play/create', { id })" />
    <LoadingState v-if="loading" />
    <ErrorState v-else-if="!item" title="无法打开约球" :description="errorText" @retry="load" />
    <template v-else>
      <view class="title-line"><text class="page-title">{{ item.title }}</text><StatusBadge v-if="stateText" :status="closed ? 'CANCELLED' : item.joined ? 'ACTIVE' : 'SOLD'" :label="stateText" /></view>
      <view class="info-list">
        <view><text>开始时间</text><text class="info-value">{{ formatDate(item.event_time) }}</text></view>
        <view><text>地点</text><text class="info-value">{{ item.location || '地点待定' }}</text></view>
        <view><text>参与人数</text><text class="info-value">{{ item.participant_count || 0 }} / {{ item.max_participants || '—' }} 人</text></view>
        <view><text>建议水平</text><text class="info-value">{{ playLevel(item) }}</text></view>
        <view><text>联系方式</text><text class="info-value">{{ contactText }}</text></view>
      </view>
      <view v-if="item.content" class="section"><text class="section-title">约球说明</text><text class="body-copy">{{ item.content }}</text></view>
      <view v-if="owner" class="section">
        <text class="section-title">已加入的球友</text>
        <text v-if="rosterLoading" class="row-meta">正在读取参与名单…</text>
        <ErrorState v-else-if="rosterError" title="无法加载参与名单" @retry="loadRoster" />
        <text v-else-if="!roster.length" class="row-meta">暂时没有人加入</text>
        <view v-for="(person,index) in roster" :key="index" class="list-row"><text>{{ person.nickname }}</text><text class="row-meta">{{ formatDate(person.joined_at) }}</text></view>
      </view>
      <view v-if="updateMessage" class="notice notice-success" role="status">{{ updateMessage }}</view>
      <ErrorState v-if="needsRefresh" title="暂时无法刷新约球详情" description="参与状态已保存，可以重试更新详情。" :retry="!busy" @retry="load" />
      <view v-if="errorText" class="notice notice-error" role="alert">{{ errorText }}</view>
      <view v-if="owner && !closed" class="management-line">
        <button class="btn btn-text danger-text" :disabled="busy" @click="cancel">取消这场约球</button>
      </view>
      <BottomAction v-if="!closed && (!full || item.joined)"><button :disabled="busy" :class="['btn btn-block', item.joined ? 'btn-secondary' : 'btn-primary']" @click="toggleJoin">{{ item.joined ? '退出约球' : store.signedIn ? '加入约球' : '登录后加入' }}</button></BottomAction>
    </template>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.detail-page.with-action { padding-bottom: calc(6rem + env(safe-area-inset-bottom)); }
.title-line { display: flex; align-items: flex-start; justify-content: space-between; gap: 1rem; padding: .65rem 0 1.15rem; }
.title-line .page-title { min-width: 0; overflow-wrap: anywhere; }
.info-list { padding: 0 1rem; background: #fff; border: 1px solid #e2e7e3; border-radius: .875rem; }
.info-list view { display: flex; min-height: 3.5rem; align-items: center; justify-content: space-between; gap: 1rem; border-bottom: 1px solid #e7eae8; font-size: .8125rem; }
.info-list view:last-child { border-bottom: 0; }
.info-list view > text:first-child { flex: 0 0 auto; color: #52605a; }
.info-value { min-width: 0; padding-block: .5rem; text-align: right; font-weight: 600; overflow-wrap: anywhere; }
.body-copy { display: block; margin-top: .65rem; white-space: pre-wrap; overflow-wrap: anywhere; }
.management-line { display: flex; justify-content: flex-end; margin-top: 1rem; border-top: 1px solid #e7eae8; }
</style>
