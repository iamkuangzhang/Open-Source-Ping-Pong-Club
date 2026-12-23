<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useOrganizationBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useOrganizationBoundary()
import { ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import EmptyState from '../../components/EmptyState.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import { api, type ApiError } from '../../services/api'
import { useAppStore, type Post } from '../../stores/app'
import { formatDate, signInFor } from '../../utils/ui'

const store = useAppStore()
const item = ref<Post | null>(null)
const postId = ref('')
const loading = ref(true)
const problem = ref<'members' | 'missing' | 'network' | ''>('')

async function load(id: string) {
  loading.value = true
  problem.value = ''
  item.value = null
  try {
    item.value = await api.get<Post>(`/announcements/${id}`)
  } catch (error) {
    const status = (error as ApiError).statusCode
    problem.value = status === 403 || status === 401 ? 'members' : status === 404 ? 'missing' : 'network'
  } finally {
    loading.value = false
  }
}

onLoad((query) => {
  postId.value = String(query?.id || '')
})

onShow(() => {
  if (postId.value) {
    void load(postId.value)
  } else {
    loading.value = false
    problem.value = 'missing'
  }
})
</script>
<template>
  <view v-if="legacyReady" class="app-shell no-tabs article-page">
    <AppHeader title="公告" backable />
    <LoadingState v-if="loading" text="正在加载公告" />
    <EmptyState v-else-if="problem === 'members'" title="仅正式成员可查看"
      :description="store.signedIn ? '当前账号没有查看权限。' : '如果你是正式成员，请登录后查看。'"
      :action="store.signedIn ? undefined : '登录后查看'" @action="signInFor()" />
    <EmptyState v-else-if="problem === 'missing'" title="公告已不可用" description="可以返回公告列表查看其他内容。" />
    <ErrorState
      v-else-if="problem === 'network'"
      title="暂时无法加载公告"
      description="请检查网络后重试。"
      @retry="load(postId)"
    />
    <article v-else-if="item">
      <text class="page-title">{{ item.title }}</text>
      <text class="article-meta">开源乓协 · {{ formatDate(item.created_at) }}</text>
      <text class="article-content">{{ item.content }}</text>
    </article>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>
<style scoped>
article{padding:1.5rem 0}
.article-meta{display:block;margin-top:.75rem;color:#89908d;font-size:.75rem}
.article-content{display:block;margin-top:1.75rem;font-size:.9375rem;line-height:1.9;white-space:pre-wrap}
</style>
