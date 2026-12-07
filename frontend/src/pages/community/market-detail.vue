<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import BottomAction from '../../components/BottomAction.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import { api, apiAsset } from '../../services/api'
import { useAppStore, type Post } from '../../stores/app'
import { back } from '../../utils/ui'

const store = useAppStore()
const item = ref<Post | null>(null)
const imageFailed = ref(false)
const postId = ref('')
const loading = ref(true)
const failed = ref(false)
const markingSold = ref(false)

async function load(id: string) {
  loading.value = true
  failed.value = false
  item.value = null
  imageFailed.value = false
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
  postId.value = String(query?.id || '')
  if (postId.value) {
    void load(postId.value)
  } else {
    loading.value = false
    failed.value = true
  }
})

async function markSold() {
  if (!item.value || markingSold.value) return
  markingSold.value = true
  try {
    await store.markMarketSold(item.value.id)
    item.value = { ...item.value, status: 'SOLD' }
    uni.showToast({ title: '已标记为已售', icon: 'none' })
  } catch {
    uni.showToast({ title: store.error || '操作失败，请重试', icon: 'none' })
  } finally {
    markingSold.value = false
  }
}

async function removePost() {
  if (!item.value || markingSold.value) return
  const confirmed = await new Promise<boolean>((resolve) => uni.showModal({
    title: '删除这条二手信息？',
    content: '删除后该信息将从社区列表中移除，操作不可撤销。',
    confirmText: '删除',
    confirmColor: '#c64d47',
    success: (result) => resolve(result.confirm)
  }))
  if (!confirmed) return
  markingSold.value = true
  try {
    await store.deleteMarketPost(item.value.id)
    uni.showToast({ title: '二手信息已删除', icon: 'none' })
    back()
  } catch {
    uni.showToast({ title: store.error || '删除失败，请重试', icon: 'none' })
  } finally {
    markingSold.value = false
  }
}

const price = (value?: string) => value ? (value.startsWith('¥') ? value : `¥${value}`) : '价格面议'
</script>

<template>
  <view class="app-shell no-tabs market-detail">
    <AppHeader title="二手详情" backable />
    <LoadingState v-if="loading" text="正在加载商品" />
    <ErrorState
      v-else-if="failed"
      title="暂时无法加载商品"
      description="商品可能已下架，或网络连接异常"
      @retry="load(postId)"
    />
    <template v-else-if="item">
      <view class="product-image"><image v-if="item.image_url && !imageFailed" :src="apiAsset(item.image_url)" mode="aspectFill" @error="imageFailed = true" /><AppIcon v-else name="market" size="lg" muted /><StatusBadge v-if="item.status === 'SOLD'" class="sold-status" status="SOLD" label="已售" /></view>
      <view class="product-title"><view><text class="page-title">{{ item.title }}</text><text class="price">{{ price(item.price) }}</text></view><StatusBadge :status="item.status" :label="item.status === 'SOLD' ? '已售出' : '在售'" /></view>
      <view class="section"><text class="section-title">物品说明</text><text class="body-copy">{{ item.content }}</text></view>
      <view class="section contact"><text>联系方式</text><text>{{ item.contact || '请通过发布者联系' }}</text></view>
      <view class="trade-tip">平台仅提供信息展示。实际交易由双方自行完成，请当面核实器材状况并注意交易安全。</view>
      <BottomAction v-if="store.me?.id === item.author_user_id">
        <button v-if="item.status === 'SOLD'" class="btn btn-secondary btn-block" :disabled="markingSold" @click="removePost">{{ markingSold ? '正在删除' : '删除已售信息' }}</button>
        <button v-else-if="!markingSold" class="btn btn-danger btn-block" @click="markSold">标记已售出</button>
        <button v-else class="btn btn-danger btn-block" disabled>正在标记</button>
      </BottomAction>
    </template>
  </view>
</template>

<style scoped>
.market-detail { padding-bottom: 6.5rem; }
.product-image { position: relative; display: flex; aspect-ratio: 4 / 3; align-items: center; justify-content: center; margin: 1rem -1rem 0; background: #e8ede9; }
.product-image > image:first-child { width: 100%; height: 100%; }
.sold-status { position: absolute; top: 1rem; right: 1rem; }
.product-title { display: flex; align-items: flex-start; justify-content: space-between; gap: 1rem; padding: 1.25rem 0; border-bottom: 1px solid #e7eae8; }
.body-copy { display: block; margin-top: .75rem; }
.contact { display: flex; justify-content: space-between; gap: 1rem; font-size: .875rem; }
.contact text:last-child { color: #4c5853; text-align: right; }
.trade-tip { margin-top: 1.5rem; padding: .85rem; color: #66706b; background: #eef3f0; border-radius: .6875rem; font-size: .75rem; line-height: 1.55; }
</style>
