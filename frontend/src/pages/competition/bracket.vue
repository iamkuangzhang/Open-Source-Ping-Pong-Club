<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useCompetitionBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useCompetitionBoundary()
import AppSegmentOption from '../../components/AppSegmentOption.vue'
import { computed, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import MatchCard from '../../components/MatchCard.vue'
import EmptyState from '../../components/EmptyState.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import { useAppStore } from '../../stores/app'
import { activateOnKey, go } from '../../utils/ui'
import { matchLabel, matchSide, playerCanReport, scoringAvailable } from '../../utils/matchDisplay'
import { buildBracketLayout } from '../../utils/bracketLayout'
import type { Match } from '../../stores/app'

const store = useAppStore()
const id = ref('')
const tab = ref<'bracket' | 'list'>('bracket')
const manage = ref(false)
const status = ref<'loading' | 'success' | 'empty' | 'error'>('loading')

async function load() {
  status.value = 'loading'
  try {
    store.initApi()
    if (!id.value) throw new Error('缺少赛事标识')
    if (store.signedIn && !store.me) await store.loadPrivate()
    else if (manage.value && store.signedIn && store.accessStatus !== 'success') await store.loadAccess()
    await store.selectCompetition(id.value)
    status.value = store.scheduleStatus === 'error' ? 'error' : rounds.value.length ? 'success' : 'empty'
  } catch {
    status.value = 'error'
  }
}

onLoad((query) => {
  id.value = String(query?.id || '')
  manage.value = query?.manage === '1'
})
onShow(() => { void load() })

const rounds = computed(() => {
  const grouped = new Map<number, typeof store.schedule>()
  store.schedule.filter((match) => !match.group_id).forEach((match) => {
    const matches = grouped.get(match.round_number) || []
    matches.push(match)
    grouped.set(match.round_number, matches)
  })
  return [...grouped.entries()].sort(([a], [b]) => a - b).map(([round, matches]) => ({ round, matches: matches.sort((a, b) => a.match_number - b.match_number) }))
})
const layout = computed(() => buildBracketLayout(rounds.value))
const rowHeight = 7.5
const trackHeight = computed(() => `${layout.value.rowCount * rowHeight}rem`)
const offset = (slots: number) => `${slots * rowHeight}rem`
const totalMatches = computed(() => rounds.value.reduce((sum, item) => sum + item.matches.length, 0))

function playerRows(match: Match, feeders: Array<{ match: Match }>) {
  return (['a', 'b'] as const).map(key => {
    const side = matchSide(match, key)
    const source = feeders.find(({ match: previous }) => previous.winner_to_slot === key.toUpperCase())
    return side.vacant && source && match.result_type !== 'BYE'
      ? { ...side, name: `等第 ${source.match.match_number} 场胜者` } : side
  })
}

function label(round: number) {
  const max = Math.max(...rounds.value.map((item) => item.round), 1)
  const distance = max - round
  return distance === 0 ? '决赛' : distance === 1 ? '半决赛' : distance === 2 ? '四分之一决赛' : `第 ${round} 轮`
}
const canReport = (item: Match) => playerCanReport(item, store.me?.id, store.selectedCompetition?.status)
function open(matchId: string) {
  const item = store.schedule.find(match => match.id === matchId)
  if (!item) return
  const editable = manage.value && store.hasPermission('MATCH_SCORE_EDIT') && scoringAvailable(item, store.selectedCompetition?.status)
  go(editable || canReport(item) ? '/pages/match/scoring' : '/pages/match/detail',
    { id: matchId, ...(editable ? { manage: 1 } : {}) })
}
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs bracket-page">
    <AppHeader title="淘汰赛对阵" subtitle="上下查看本轮场次，左右查看各轮晋级" backable />
    <LoadingState v-if="status === 'loading'" variant="list" text="正在加载赛程" :rows="3" />
    <ErrorState v-else-if="status === 'error'" title="暂时无法加载赛程" description="请稍后重试，赛事信息仍可查看" @retry="load" />
    <EmptyState v-else-if="status === 'empty'" title="赛程尚未生成" :description="manage ? '报名关闭后可生成对阵，生成后本页自动展示' : '赛事组织方完成编排后会在这里展示对阵'" />
    <template v-else>
    <view class="segment" role="group" aria-label="赛程视图">
      <AppSegmentOption label="对阵图" :active="tab === 'bracket'" @select="tab = 'bracket'" />
      <AppSegmentOption label="场次列表" :active="tab === 'list'" @select="tab = 'list'" />
    </view>
    <text class="schedule-tip">首轮 {{ rounds[0].matches.length }} 场 · 共 {{ totalMatches }} 场</text>
    <view v-if="store.selectedCompetition?.status === 'RESULT_CONFIRMING' && store.hasPermission('COMPETITION_FINALIZE')" class="notice">
      <text>比赛已打完，等待最终确认。</text>
      <button class="btn btn-text" @click="go('/pages/competition/results-review', { id })">{{ store.selectedCompetition.competition_type === 'RATED' ? '核对积分' : '核对赛果' }}</button>
    </view>
    <view v-if="manage && !store.hasPermission('MATCH_SCORE_EDIT')" class="notice notice-error">当前账号仅可查看对阵，无法录入比分。</view>
    <scroll-view v-if="tab === 'bracket'" class="bracket-scroll" scroll-x enhanced show-scrollbar="false">
      <view class="bracket">
        <view v-for="roundItem in layout.columns" :key="roundItem.round" class="round" :data-round="roundItem.round">
          <text class="round-title">{{ label(roundItem.round) }}</text>
          <view class="round-matches" :style="{ height: trackHeight }">
            <template v-for="node in roundItem.nodes" :key="node.match.id">
              <view v-if="node.feeders.length" class="bracket-link" aria-hidden="true">
                <view v-for="source in node.feeders" :key="source.match.id" class="link-in" :style="{ top: offset(source.center) }" />
                <view v-if="node.span" class="link-junction" :style="{ top: offset(node.feeders[0].center), height: offset(node.span) }" />
                <view class="link-out" :style="{ top: offset(node.center) }" />
              </view>
              <view :class="['bracket-match', { playable: canReport(node.match) }]" :style="{ top: offset(node.center) }"
                :data-match-id="node.match.id" role="button" tabindex="0" @click="open(node.match.id)"
                @keydown="activateOnKey($event, () => open(node.match.id))">
                <view class="match-head"><text>第 {{ node.match.match_number }} 场</text><StatusBadge :status="canReport(node.match) ? 'RUNNING' : node.match.status" :label="canReport(node.match) ? '填写比分' : matchLabel(node.match)" /></view>
                <view v-for="(side, index) in playerRows(node.match, node.feeders)" :key="index" class="player" :class="{ winner: side.winner, vacant: side.vacant }">
                  <text>{{ side.name }}</text><text class="player-score">{{ side.score }}</text>
                </view>
              </view>
            </template>
          </view>
        </view>
      </view>
    </scroll-view>
    <view v-else class="section match-list"><MatchCard v-for="item in rounds.flatMap(round => round.matches)" :key="item.id" :item="item" :can-report="canReport(item)" :label="label(item.round_number)" @open="open(item.id)" /></view>
    </template>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped lang="scss">
.bracket-page { overflow-x: visible; }
.schedule-tip { display: block; margin: .7rem 0 .1rem; color: #66706b; font-size: .75rem; line-height: 1.5; }
.bracket-scroll { width: calc(100% + 2rem); margin: 1rem -1rem 0; }
.bracket { --round-gap: 2.5rem; --link-color: #819b90; display: flex; width: max-content; gap: var(--round-gap); padding: .25rem 1.25rem 1rem; }
.round { flex: 0 0 13.5rem; width: 13.5rem; }
.round-title { display: block; height: 2.25rem; color: #52605a; font-size: .875rem; font-weight: 700; }
.round-matches { position: relative; }
.bracket-match { box-sizing: border-box; position: absolute; z-index: 1; left: 0; right: 0; transform: translateY(-50%); padding: .55rem .7rem; background: #fff; border: 1px solid #dfe5e1; border-radius: .75rem; }
.bracket-match:focus-visible { outline: 2px solid #28604d; outline-offset: 2px; }
.bracket-match.playable { border-color: #9bb6ac; box-shadow: 0 0 0 2px #eef3f0; }
.match-head { display: flex; min-height: 1.5rem; align-items: center; justify-content: space-between; white-space: nowrap; color: #52605a; font-size: .875rem; }
.player { display: flex; min-height: 2rem; align-items: center; justify-content: space-between; gap: .5rem; border-top: 1px solid #edf0ee; color: #48514d; font-size: .875rem; }
.player text { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.player .player-score { flex: 0 0 auto; color: #29332f; font-size: .875rem; font-weight: 700; }
.player.winner { color: #173f35; font-weight: 800; }
.player.vacant { color: #66706b; }
.bracket-link { position: absolute; top: 0; bottom: 0; right: 100%; width: var(--round-gap); pointer-events: none; }
.link-in, .link-out, .link-junction { position: absolute; background: var(--link-color); }
.link-in, .link-out { height: 1px; transform: translateY(-50%); }
.link-in { left: 0; width: calc(50% + 1px); }
.link-out { left: 50%; right: 0; }
.link-junction { left: 50%; width: 1px; }
.match-list { display: flex; flex-direction: column; gap: .7rem; }
</style>
