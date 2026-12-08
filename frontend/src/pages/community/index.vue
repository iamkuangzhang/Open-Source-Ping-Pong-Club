<script setup lang="ts">
import AppSegmentOption from '../../components/AppSegmentOption.vue'
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { useAppStore } from '../../stores/app'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import AppTabBar from '../../components/AppTabBar.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import SectionHeader from '../../components/SectionHeader.vue'
import LoadingState from '../../components/LoadingState.vue'
import EmptyState from '../../components/EmptyState.vue'
import ErrorState from '../../components/ErrorState.vue'
import { formatDate, go, signInFor } from '../../utils/ui'
import { mediaUrl } from '../../services/api'

const store = useAppStore()
type CommunityTab = 'ANNOUNCEMENT' | 'FORUM' | 'MARKET'
const tab = ref<CommunityTab>('ANNOUNCEMENT')
const brokenMarketImages = ref<Set<string>>(new Set())
const marketDescription = (content?: string) => (content || '器材详情以发布者说明为准').split(/[\n·]/)[0]
const marketPrice = (price?: string) => price && /^\d+(?:\.\d{1,2})?$/.test(price) ? `¥${price}` : price || '价格面议'
const sold = (status?: string) => status === 'SOLD'
const showSold = ref(false)
const marketItems = computed(() => store.marketPosts.filter(item => showSold.value || !sold(item.status)))
const hasMarketImage = (item: { id: string; image_url?: string }) => Boolean(item.image_url && !brokenMarketImages.value.has(item.id))
const markMarketImageBroken = (id: string) => { brokenMarketImages.value = new Set([...brokenMarketImages.value, id]) }
const currentStatus = computed(() => tab.value === 'ANNOUNCEMENT' ? store.announcementsStatus : tab.value === 'FORUM' ? store.forumPostsStatus : store.marketPostsStatus)
const sectionTitle = computed(() => tab.value === 'ANNOUNCEMENT' ? '最新公告' : tab.value === 'FORUM' ? '近期讨论' : '二手器材')
const sectionAction = computed(() => tab.value === 'FORUM' ? '查看论坛' : tab.value === 'MARKET' ? '发布二手' : undefined)
const loadingText = computed(() => tab.value === 'ANNOUNCEMENT' ? '正在加载公告' : tab.value === 'FORUM' ? '正在加载帖子' : '正在加载二手信息')
const errorTitle = computed(() => tab.value === 'ANNOUNCEMENT' ? '暂时无法加载公告' : tab.value === 'FORUM' ? '暂时无法加载帖子' : '暂时无法加载二手信息')
onShow(() => {
  store.initApi()
  void Promise.allSettled([store.loadAnnouncements(), store.loadMarketPosts(), ...(tab.value === 'FORUM' ? [store.loadForumPosts()] : [])])
})

async function loadMoreForum() {
  if (store.forumPostsLoadingMore) return
  try {
    await store.loadForumPosts(store.forumPostsPage + 1, true)
  } catch {
    uni.showToast({ title: '加载更多失败，请稍后重试', icon: 'none' })
  }
}

function publishMarket() {
  const path = '/pages/community/market-create'
  if (store.signedIn) go(path)
  else signInFor(path)
}

function selectTab(next: CommunityTab) {
  tab.value = next
  if (next === 'FORUM' && store.forumPostsStatus === 'idle') store.loadForumPosts().catch(() => undefined)
}

function retryCurrent() {
  if (tab.value === 'ANNOUNCEMENT') return store.loadAnnouncements()
  if (tab.value === 'FORUM') return store.loadForumPosts()
  return store.loadMarketPosts()
}
</script>

<template>
  <view class="app-shell community-home" data-root-view="/pages/community/index">
    <AppHeader title="社区" subtitle="公告、论坛与校园二手" action-icon="notification" action-label="通知中心" @action="store.signedIn ? go('/pages/community/notifications') : signInFor('/pages/community/notifications')" />
    <view class="segment community-tabs" role="group" aria-label="社区板块">
      <AppSegmentOption label="公告" :active="tab === 'ANNOUNCEMENT'" @select="selectTab('ANNOUNCEMENT')" />
      <AppSegmentOption label="论坛" :active="tab === 'FORUM'" @select="selectTab('FORUM')" />
      <AppSegmentOption label="二手" :active="tab === 'MARKET'" @select="selectTab('MARKET')" />
    </view>

    <view class="section community-section">
      <SectionHeader :title="sectionTitle" :action="sectionAction" :primary="tab === 'MARKET'"
        @action="tab === 'MARKET' ? publishMarket() : go('/pages/forum/index')" />
      <view v-if="tab === 'MARKET'" class="market-filters">
        <AppSegmentOption label="包含已售" :active="showSold" @select="showSold = !showSold" />
      </view>
      <LoadingState v-if="currentStatus === 'loading'" :variant="tab === 'MARKET' ? 'list' : 'inline'" :text="loadingText" />
      <ErrorState v-else-if="currentStatus === 'error'" :title="errorTitle" description="请稍后重试" @retry="retryCurrent" />

      <template v-else-if="tab === 'ANNOUNCEMENT'">
        <EmptyState v-if="!store.announcements.length" title="暂无公告" description="赛事与活动公告会在这里发布。" icon="announcement" />
        <view v-else class="announcement-feed">
          <view v-for="item in store.announcements" :key="item.id" class="feed-row" @click="go('/pages/community/announcement-detail', { id: item.id })">
            <view class="feed-copy"><text class="feed-title">{{ item.title }}</text><text class="feed-summary">{{ item.content }}</text><text class="feed-date">{{ item.pinned_at ? '置顶 · ' : '' }}{{ formatDate(item.created_at, false) }}</text></view><AppIcon name="chevron-right" size="sm" />
          </view>
        </view>
      </template>

      <template v-else-if="tab === 'FORUM'">
        <EmptyState v-if="!store.forumPosts.length" title="暂无讨论" description="进入论坛，可以按分类浏览或发帖。" icon="community" />
        <view v-else class="announcement-feed">
          <view v-for="item in store.forumPosts" :key="item.id" class="feed-row" @click="go('/pages/forum/detail', { id: item.id })">
            <view class="feed-copy">
              <text class="feed-title">{{ item.title }}</text>
              <text class="feed-summary">{{ item.content }}</text>
              <text class="feed-date">{{ item.category ? `${item.category} · ` : '' }}{{ formatDate(item.created_at, false) }}</text>
            </view>
            <AppIcon name="chevron-right" size="sm" />
          </view>
          <button v-if="store.forumPostsPage < store.forumPostsPages" class="btn btn-secondary btn-block load-more" :disabled="store.forumPostsLoadingMore" @click="loadMoreForum">{{ store.forumPostsLoadingMore ? '正在加载…' : '加载更多帖子' }}</button>
        </view>
      </template>

      <template v-else>
        <EmptyState v-if="!marketItems.length" :title="showSold ? '暂无二手信息' : '暂无在售器材'"
          :description="showSold ? '发布后的器材信息会在这里显示。' : '可查看已售信息，或发布你的闲置器材。'" icon="market" />
        <view v-else class="market-grid">
          <view v-for="item in marketItems" :key="item.id" :class="['market-card', { sold: sold(item.status) }]" @click="go('/pages/community/market-detail', { id: item.id })">
            <view class="market-image"><image v-if="hasMarketImage(item)" class="market-photo" :src="mediaUrl(item.image_url)" mode="aspectFill" @error="markMarketImageBroken(item.id)" /><AppIcon v-else name="market" size="lg" muted /><StatusBadge v-if="sold(item.status)" class="sold-badge" status="SOLD" label="已售" /></view>
            <view class="market-body"><text class="market-title">{{ item.title }}</text><text class="price">{{ marketPrice(item.price) }}</text><text class="condition">{{ marketDescription(item.content) }}</text></view>
          </view>
        </view>
      </template>
    </view>
    <AppTabBar active="community" />
  </view>
</template>

<style scoped lang="scss">
.community-section { margin-top: 1.25rem; }
.community-section > .section-head { margin-bottom: .45rem; }
.announcement-feed { margin-top: .55rem; border-top: 1px solid #e2e7e3; }
.feed-row { display: flex; min-height: 5.6rem; align-items: center; gap: .75rem; padding: .85rem 0; border-bottom: 1px solid #e2e7e3; }
.feed-copy { min-width: 0; flex: 1; }
.feed-title { display: block; color: #18201d; font-size: .9375rem; font-weight: 700; line-height: 1.4; overflow-wrap: anywhere; }
.feed-summary { display: -webkit-box; margin-top: .3rem; overflow: hidden; color: #66706b; font-size: .8125rem; line-height: 1.45; -webkit-box-orient: vertical; -webkit-line-clamp: 2; }
.feed-date { display: block; margin-top: .38rem; color: #87908b; font-size: .75rem; }
.market-grid { margin-top: .7rem; }
.market-filters { display: flex; justify-content: flex-start; margin: .25rem 0 .6rem; }
.load-more { margin-top: .85rem; }
.market-card { position: relative; }
.market-image { position: relative; background: #e8ede9; }
.market-photo { width: 100%; height: 100%; }
.sold-badge { position: absolute; top: .5rem; right: .5rem; }
.market-card.sold .market-image > image { opacity: .42; }
.market-title { display: -webkit-box; overflow: hidden; color: #18201d; font-size: .9375rem; font-weight: 700; line-height: 1.4; overflow-wrap: anywhere; -webkit-box-orient: vertical; -webkit-line-clamp: 2; }
.condition { display: block; margin-top: .3rem; overflow: hidden; color: #66706b; font-size: .75rem; text-overflow: ellipsis; white-space: nowrap; }
</style>
