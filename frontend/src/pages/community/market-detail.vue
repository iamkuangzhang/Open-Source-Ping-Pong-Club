<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useOrganizationBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useOrganizationBoundary()
import { computed, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import { api } from '../../services/api'
import MarketPhoto from '../../components/MarketPhoto.vue'
import { adminError } from '../../services/memberAdmin'
import { useAppStore, type Post } from '../../stores/app'
import { back, go, signInFor } from '../../utils/ui'

const store = useAppStore()
const item = ref<Post | null>(null)
const postId = ref('')
const loading = ref(true)
const failed = ref(false)
const busy = ref(false)
const errorText = ref('')
const owner = computed(() => !!store.me && store.me.id === item.value?.author_user_id)
const canEdit = computed(() => owner.value && !!item.value && !['SOLD', 'OFF_SHELF'].includes(item.value.status || ''))
const saleStatus = computed(() => ({ SOLD: '已售', OFF_SHELF: '已下架', RESERVED: '已预留' } as Record<string, string>)[item.value?.status || ''] || '在售')

async function load(id: string) {
  loading.value = true
  failed.value = false
  item.value = null
  try {
    item.value = await api.get<Post>(`/market-posts/${id}`)
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

onLoad((query) => {
  store.initApi()
  if (store.signedIn && !store.me) void store.loadPrivate().catch(() => undefined)
  postId.value = String(query?.id || '')
  if (!postId.value) {
    loading.value = false
    failed.value = true
  }
})
onShow(() => { if (postId.value) void load(postId.value) })
const price = (value?: string) => value && /^\d+(?:\.\d{1,2})?$/.test(value) ? `¥${value}` : value || '价格面议'

async function manage(action: 'sold' | 'remove' | 'relist') {
  if (!owner.value || busy.value || !item.value) return
  busy.value = true
  errorText.value = ''
  try {
    if (action === 'remove') {
      const { confirm } = await uni.showModal({title:'下架这件器材？',content:'下架后，其他球友不会再看到这条信息。',confirmText:'确认下架'})
      if (!confirm) return
      await api.delete(`/market-posts/${postId.value}`)
      void store.loadMarketPosts().catch(() => undefined)
      uni.showToast({title:'已下架',icon:'success'})
      back()
    } else if (action === 'relist') {
      await api.post(`/market-posts/${postId.value}/relist`)
      await load(postId.value)
      uni.showToast({ title:'器材已重新上架',icon:'success' })
    } else {
      const { confirm } = await uni.showModal({
        title: '确认标记为已售出？',
        content: '确认后这件器材不再显示在在售列表中，不能直接恢复为在售。',
        confirmText: '确认售出',
      })
      if (!confirm) return
      await store.markMarketSold(postId.value)
      item.value = {...item.value,status:'SOLD'}
      uni.showToast({title:'已标记售出',icon:'success'})
    }
  } catch (error) { errorText.value = adminError(error,'操作未完成，请稍后重试') }
  finally { busy.value = false }
}
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs market-detail">
    <AppHeader title="二手详情" backable :action="canEdit && !busy ? '编辑信息' : undefined"
      @action="go('/pages/community/market-create', { id: postId })" />
    <LoadingState v-if="loading" text="正在加载商品" />
    <ErrorState
      v-else-if="failed"
      title="暂时无法加载商品"
      description="商品可能已下架，或网络连接异常"
      @retry="load(postId)"
    />
    <template v-else-if="item">
      <view :class="['product-image', { 'no-image': !item.image_url }]">
        <MarketPhoto :source="item.image_url" fit="aspectFit" />
      </view>
      <view class="product-title"><view class="product-copy"><text class="page-title">{{ item.title }}</text><text class="price">{{ price(item.price) }}</text></view><StatusBadge :status="item.status" :label="saleStatus" /></view>
      <view class="section"><text class="section-title">物品说明</text><text class="body-copy">{{ item.content }}</text></view>
      <view v-if="item.status !== 'SOLD' || owner" class="section contact">
        <text class="section-title">联系方式</text>
        <button v-if="!store.signedIn" class="btn btn-secondary" @click="signInFor(`/pages/community/market-detail?id=${encodeURIComponent(postId)}`)">登录后查看</button>
        <text v-else class="contact-value">{{ item.contact || '卖家未提供' }}</text>
      </view>
      <view class="trade-tip">平台仅提供信息展示。实际交易由双方自行完成，请当面核实器材状况并注意交易安全。</view>
      <view v-if="errorText" class="notice notice-error" role="alert">{{ errorText }}</view>
      <view v-if="canEdit || (owner && item.status === 'OFF_SHELF')" class="owner-actions">
        <text class="section-title">发布管理</text>
        <view class="owner-buttons">
          <button v-if="item.status === 'OFF_SHELF'" class="btn btn-primary" :disabled="busy" @click="manage('relist')">重新上架</button>
          <template v-else>
            <button class="btn btn-secondary" :disabled="busy" @click="manage('sold')">标记已售出</button>
            <button class="btn btn-text danger-text" :disabled="busy" @click="manage('remove')">下架信息</button>
          </template>
        </view>
      </view>
    </template>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.product-image { display: flex; aspect-ratio: 4 / 3; align-items: center; justify-content: center; margin-top: .5rem; overflow: hidden; border-radius: .875rem; background: #e8ede9; }
.product-image > :first-child { width: 100%; height: 100%; }
.product-image.no-image { aspect-ratio: auto; min-height: 6rem; }
.image-placeholder { display: flex; flex-direction: column; align-items: center; justify-content: center; gap: .375rem; }
.product-title { display: flex; align-items: flex-start; justify-content: space-between; gap: 1rem; padding: 1.25rem 0; border-bottom: 1px solid #e7eae8; }
.product-copy { min-width: 0; overflow-wrap: anywhere; }
.price { display: block; margin-top: .5rem; color: #173f35; font-size: 1.25rem; font-weight: 800; }
.body-copy { display: block; margin-top: .65rem; white-space: pre-wrap; overflow-wrap: anywhere; }
.contact { display: flex; min-height: 2.75rem; align-items: center; justify-content: space-between; gap: 1rem; font-size: .875rem; }
.contact .section-title { flex: 0 0 auto; }
.contact-value { min-width: 0; color: #4c5853; text-align: right; overflow-wrap: anywhere; }
.trade-tip { margin-top: 1.5rem; padding: .85rem; color: #66706b; background: #eef3f0; border-radius: .6875rem; font-size: .75rem; line-height: 1.55; }
.owner-actions { margin-top: 1.25rem; padding-top: 1rem; border-top: 1px solid #e7eae8; }
.owner-buttons { display: flex; flex-wrap: wrap; align-items: center; gap: .5rem; margin-top: .65rem; }
</style>
