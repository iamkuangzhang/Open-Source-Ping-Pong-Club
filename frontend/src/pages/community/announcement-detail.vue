<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import { api } from '../../services/api'
import type { Post } from '../../stores/app'
import { formatDate } from '../../utils/ui'

const item = ref<Post | null>(null)
const postId = ref('')
const loading = ref(true)
const failed = ref(false)

async function load(id: string) {
  loading.value = true
  failed.value = false
  item.value = null
  try {
    item.value = await api.get<Post>(`/announcements/${id}`)
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

onLoad((query) => {
  postId.value = String(query?.id || '')
  if (postId.value) {
    void load(postId.value)
  } else {
    loading.value = false
    failed.value = true
  }
})
</script>
<template>
  <view class="app-shell no-tabs article-page">
    <AppHeader title="公告" backable />
    <LoadingState v-if="loading" text="正在加载公告" />
    <ErrorState
      v-else-if="failed"
      title="暂时无法加载公告"
      description="公告可能已被删除，或网络连接异常"
      @retry="load(postId)"
    />
    <article v-else-if="item">
      <text class="page-title">{{ item.title }}</text>
      <text class="article-meta">开源乓协 · {{ formatDate(item.created_at) }}</text>
      <text class="article-content">{{ item.content }}</text>
    </article>
  </view>
</template>
<style scoped>
article{padding:1.5rem 0}
.article-meta{display:block;margin-top:.75rem;color:#89908d;font-size:.75rem}
.article-content{display:block;margin-top:1.75rem;font-size:.9375rem;line-height:1.9;white-space:pre-wrap}
</style>
