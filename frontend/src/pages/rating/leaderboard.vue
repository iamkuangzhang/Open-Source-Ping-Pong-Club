<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useCompetitionBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useCompetitionBoundary()
import { ref, computed } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import RatingRow from '../../components/RatingRow.vue'
import LoadingState from '../../components/LoadingState.vue'
import EmptyState from '../../components/EmptyState.vue'
import ErrorState from '../../components/ErrorState.vue'
import { useAppStore, type RatingAccount } from '../../stores/app'
import { api } from '../../services/api'
import { go } from '../../utils/ui'

type Ranked = RatingAccount & { rank: number; nickname: string; avatar_url?: string }
const store=useAppStore()
const query=ref('')
const appliedQuery=ref('')
const rows=ref<Ranked[]>([])
const loading=ref(true)
const failedRequest=ref<{ page: number; query: string } | null>(null)
const page=ref(0)
const more=ref(false)
let revision=0
const ownRank=computed(()=>store.me ? rows.value.find(row=>row.user_id===store.me?.id)?.rank : undefined)
onLoad(()=>{
  store.initApi()
  if(store.signedIn && !store.me) void store.loadPrivate().catch(()=>undefined)
  void load(1)
})
async function load(next: number, search=appliedQuery.value){
  const request=++revision
  if (next === 1 && search !== appliedQuery.value) {
    rows.value = []
    page.value = 0
    more.value = false
  }
  loading.value=true
  failedRequest.value=null
  try {
    const data=await api.get<{items:Ranked[];page:number;hasMore:boolean}>(`/ratings/leaderboard/paged?page=${next}&query=${encodeURIComponent(search)}`)
    if(revision!==request) return
    rows.value=next===1?data.items:[...rows.value,...data.items]
    appliedQuery.value=search;page.value=data.page;more.value=data.hasMore
  } catch { if(revision===request)failedRequest.value={page:next,query:search} }
  finally { if(revision===request)loading.value=false }
}
function retry() {
  const request = failedRequest.value
  if (request) void load(request.page, request.query)
}
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs">
    <AppHeader title="积分榜" subtitle="正式成员积分排名" backable />
    <view class="find">
      <input v-model="query" class="input" maxlength="40" confirm-type="search" placeholder-class="form-placeholder" placeholder="按昵称查找球友" @confirm="load(1,query.trim())" />
      <button class="btn btn-secondary" @click="load(1,query.trim())">搜索</button>
    </view>
    <view class="rank-note">积分赛最终确认后更新。同分时按有效比赛场次排序。<text v-if="ownRank">当前榜单中的本人名次：第 {{ ownRank }} 名。</text></view>
    <LoadingState v-if="loading && !rows.length" variant="ranking" text="正在加载积分榜" />
    <ErrorState v-if="failedRequest" :title="failedRequest.page === 1 ? '暂时无法加载积分榜' : '暂时无法加载更多排名'" @retry="retry" />
    <EmptyState v-else-if="!rows.length && !loading" :title="appliedQuery ? '没有找到匹配的球友' : '暂无积分排名'" :description="appliedQuery ? '换一个昵称再试试' : ''" />
    <view v-if="rows.length" class="rating-list">
      <button v-for="item in rows" :key="item.user_id" class="rank-item" @click="go('/pages/rating/player', { id:item.user_id })">
        <RatingRow :item="item" :rank="item.rank" />
      </button>
    </view>
    <button v-if="more && !failedRequest" class="btn btn-secondary btn-block more" :disabled="loading" @click="load(page+1)">{{ loading ? '加载中…' : '加载更多' }}</button>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>
<style scoped>
.find { display:flex; gap:.625rem; align-items:center; }
.find .input { min-width:0; flex:1; }
.find button { flex:0 0 auto; }
.rank-note { display:block; padding:.75rem 0; color:#53605a; font-size:.8125rem; line-height:1.5; }
.rating-list { padding:0 1rem; background:#fff; border-top:1px solid #e2e7e3; border-bottom:1px solid #e2e7e3; }
.rank-item { background:none; padding:0; width:100%; text-align:left; border-radius:0; }
.rank-item + .rank-item { border-top:1px solid #e7e9e7; }
.rank-item::after { display:none; }
.more { margin-top:.75rem; }
</style>
