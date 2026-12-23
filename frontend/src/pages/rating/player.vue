<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useCompetitionBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useCompetitionBoundary()
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import UserAvatar from '../../components/UserAvatar.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import EmptyState from '../../components/EmptyState.vue'
import { api } from '../../services/api'
import { useAppStore, type RatingLedger, type RatingAccount } from '../../stores/app'
import { formatDate, go } from '../../utils/ui'

const id=ref('')
const store=useAppStore()
const profile=ref<{nickname:string;avatarUrl?:string} | null>(null)
const rating=ref<RatingAccount | null>(null)
const history=ref<RatingLedger[]>([])
const loading=ref(true), error=ref(false), historyError=ref(false)
onLoad(query=>{id.value=String(query?.id||'');store.initApi();void load()})
async function load(){
  loading.value=true;error.value=false;historyError.value=false
  profile.value=null;rating.value=null;history.value=[]
  const [points,records]=await Promise.allSettled([
    api.get<(RatingAccount & {nickname:string;avatar_url?:string})|null>(`/ratings/users/${id.value}`),
    api.get<RatingLedger[]>(`/ratings/users/${id.value}/history`)
  ])
  if(points.status==='fulfilled') {
    rating.value=points.value
    if(points.value)profile.value={ nickname:points.value.nickname, avatarUrl:points.value.avatar_url }
  } else error.value=true
  if(records.status==='fulfilled')history.value=records.value;else historyError.value=true
  loading.value=false
}
</script>
<template>
  <view v-if="legacyReady" class="app-shell no-tabs">
    <AppHeader title="球友积分" backable />
    <LoadingState v-if="loading" text="正在加载公开积分" />
    <ErrorState v-else-if="error" title="暂时无法查看球友积分" @retry="load" />
    <EmptyState v-else-if="!profile" title="当前组织没有这位球友的积分记录" />
    <view v-else-if="profile">
      <view class="section-panel player">
        <UserAvatar :src="profile.avatarUrl" :name="profile.nickname" />
        <view class="row-main"><text class="section-title">{{ profile.nickname }}</text><text v-if="rating" class="row-meta">{{ rating.rated_matches }} 场计分比赛</text></view>
        <text v-if="rating" class="stat-value">{{ rating.current_rating }}</text>
      </view>
      <view class="section">
        <text class="section-title">公开积分记录</text>
        <ErrorState v-if="historyError" title="暂时无法加载积分记录" @retry="load" />
        <EmptyState v-else-if="!history.length" title="暂无公开积分记录" />
        <view v-for="(row,index) in history" :key="row.match_id || index" class="list-row">
          <view><text>{{ row.source_type==='INITIAL' ? '初始积分' : '比赛积分' }}</text><text class="row-meta">{{ formatDate(row.created_at) }}</text>
            <button v-if="row.match_id" class="btn btn-text" @click="go('/pages/match/detail', {id:row.match_id})">查看场次</button></view>
          <text>{{ row.rating_before ?? '—' }} → {{ row.rating_after }}</text>
        </view>
      </view>
    </view>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>
<style scoped>
.player { display:flex; align-items:center; gap:.75rem; }
.list-row { gap:.75rem; }
</style>
