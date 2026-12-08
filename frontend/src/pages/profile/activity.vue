<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import EmptyState from '../../components/EmptyState.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import { api } from '../../services/api'
import { adminError } from '../../services/memberAdmin'
import { useAppStore } from '../../stores/app'
import { competitionStatus, formatDate, go } from '../../utils/ui'

type Section = 'competitions' | 'play' | 'posts'
type Item = { id: string; kind: 'COMPETITION' | 'MEETUP' | 'MARKETPLACE' | 'FORUM'; title: string;
  status: string; relation: string; eventAt?: string; recordedAt: string }
type Page = { items: Item[]; page: number; hasMore: boolean }
const store = useAppStore()
const section = ref<Section>('competitions')
const rows = ref<Item[]>([])
const page = ref(1)
const more = ref(false)
const loading = ref(false)
const errorText = ref('')
const titles = { competitions: '我的比赛', play: '我的约球', posts: '我的发布' }
const descriptions = { competitions: '你报名的赛事会显示在这里', play: '你发起或加入的约球会显示在这里', posts: '你发布的论坛帖子、约球与二手信息会显示在这里' }
const kinds = { COMPETITION: '赛事', MEETUP: '约球', MARKETPLACE: '二手', FORUM: '论坛' }
const title = computed(() => titles[section.value])

onLoad(query => {
  const value = String(query?.section || '')
  if (value === 'play' || value === 'posts') section.value = value
})
onShow(() => { void load() })
async function load(next = 1) {
  if (loading.value || !store.signedIn) return
  loading.value = true
  errorText.value = ''
  store.initApi()
  try {
    const data = await api.get<Page>(`/users/me/activity/${section.value}?page=${next}`)
    rows.value = next === 1 ? data.items : [...rows.value, ...data.items]
    page.value = data.page
    more.value = data.hasMore
  } catch (error) {
    errorText.value = adminError(error, '暂时无法读取个人记录')
  } finally { loading.value = false }
}
function status(item: Item) {
  if (item.kind === 'COMPETITION') {
    const entry = ({ APPROVED: '已报名', PENDING: '待审核', REJECTED: '报名未通过', CANCELLED: '已退出' } as Record<string, string>)[item.relation]
    return [entry, competitionStatus(item.status)].filter(Boolean).join(' · ')
  }
  const state = ({ ENDED: '已结束', CANCELLED: '已取消', SOLD: '已售出', ON_SALE: '在售', OFF_SHELF: '已下架', HIDDEN: '已隐藏' } as Record<string, string>)[item.status]
  return [item.kind === 'MEETUP' && (item.relation === 'OWNER' ? '我发起的' : '已加入'), state].filter(Boolean).join(' · ')
}
function open(item: Item) {
  if (item.status === 'HIDDEN') return
  const routes = { COMPETITION: '/pages/competition/detail', MEETUP: '/pages/play/detail',
    MARKETPLACE: '/pages/community/market-detail', FORUM: '/pages/forum/detail' }
  go(routes[item.kind], { id: item.id })
}
</script>

<template>
  <view class="app-shell no-tabs">
    <AppHeader :title="title" backable />
    <EmptyState v-if="!store.signedIn" title="请先登录" action="去登录" @action="go('/pages/auth/login')" />
    <template v-else>
      <LoadingState v-if="loading && !rows.length" variant="list" text="正在加载个人记录" />
      <ErrorState v-else-if="errorText && !rows.length" title="暂时无法加载" :description="errorText" @retry="load()" />
      <EmptyState v-else-if="!rows.length" title="暂无记录" :description="descriptions[section]" />
      <view v-else class="menu-list">
        <button v-for="item in rows" :key="item.kind + item.id" class="activity-row" @click="open(item)">
          <view class="activity-copy">
            <text class="row-title">{{ item.title }}</text>
            <text class="row-meta">{{ kinds[item.kind] }} · {{ formatDate(item.eventAt || item.recordedAt) }}{{ status(item) ? ' · ' + status(item) : '' }}</text>
          </view>
          <AppIcon v-if="item.status !== 'HIDDEN'" name="chevron-right" />
        </button>
      </view>
      <ErrorState v-if="errorText && rows.length" class="more" title="无法加载更多" :description="errorText" @retry="load(page + 1)" />
      <button v-else-if="more" class="btn btn-secondary btn-block more" :disabled="loading" @click="load(page + 1)">加载更多</button>
    </template>
  </view>
</template>

<style scoped>
.activity-row { display: flex; width: 100%; min-height: 4rem; align-items: center; gap: .75rem; padding: .7rem 0; margin: 0; color: inherit; background: transparent; border-radius: 0; text-align: left; line-height: 1.4; border-bottom: 1px solid #e7eae8; }
.activity-row:last-child { border-bottom: 0; }
.activity-row::after { border: 0; }
.activity-copy { min-width: 0; flex: 1; overflow-wrap: anywhere; }
.more { margin-top: .8rem; }
</style>
