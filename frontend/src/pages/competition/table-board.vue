<script setup lang="ts">
import { ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import StatusBadge from '../../components/StatusBadge.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import EmptyState from '../../components/EmptyState.vue'
import type { Match } from '../../stores/app'
import { api } from '../../services/api'
import { useAppStore } from '../../stores/app'
import { adminError } from '../../services/memberAdmin'
import { activateOnKey, formatDate, go } from '../../utils/ui'
import { matchLabel, matchSide, scoringAvailable } from '../../utils/matchDisplay'

type BoardMatch = Match & { group_name?: string }
type BoardTable = { table_number: string; playing: BoardMatch[]; ready: BoardMatch[] }
type Board = {
  competition_id: string
  title: string
  competition_status: string
  playing_count: number
  ready_count: number
  unscheduled_count: number
  tables: BoardTable[]
  unscheduled: BoardMatch[]
}

const store = useAppStore()
const id = ref('')
const board = ref<Board | null>(null)
const state = ref<'loading' | 'success' | 'empty' | 'error'>('loading')
const loadError = ref('')

async function load() {
  if (!board.value) state.value = 'loading'
  loadError.value = ''
  try {
    store.initApi()
    if (!id.value) throw new Error('缺少赛事标识')
    if (store.signedIn && store.accessStatus !== 'success') await store.loadAccess().catch(() => undefined)
    const data = await api.get<Board>(`/admin/competitions/${id.value}/table-board`)
    board.value = data
    state.value = data.tables.length || data.unscheduled.length ? 'success' : 'empty'
  } catch (error) {
    board.value = null
    loadError.value = adminError(error, '暂时无法加载球台看板，请稍后重试')
    state.value = 'error'
  }
}

onLoad((query) => { id.value = String(query?.id || '') })
onShow(() => { void load() })

const canScore = () => store.hasPermission('MATCH_SCORE_EDIT')
const pair = (item: BoardMatch) => ({ a: matchSide(item, 'a'), b: matchSide(item, 'b') })
const slot = (item: BoardMatch) => [item.group_name || (item.round_number ? `第 ${item.round_number} 轮` : ''),
  `第 ${item.match_number} 场`].filter(Boolean).join(' · ')
const timeText = (item: BoardMatch) => item.status === 'PLAYING' ? '已开打' : formatDate(item.scheduled_at)

function open(item: BoardMatch) {
  const editable = canScore() && scoringAvailable(item, board.value?.competition_status)
  go(editable ? '/pages/match/scoring' : '/pages/match/detail', { id: item.id, competitionId: id.value })
}
</script>

<template>
  <view class="app-shell no-tabs">
    <AppHeader title="球台看板" subtitle="只读 · 按球台查看待打与进行中" backable action="刷新" action-label="刷新看板" @action="load" />
    <LoadingState v-if="state === 'loading'" variant="list" text="正在加载球台看板" :rows="3" />
    <ErrorState v-else-if="state === 'error'" title="无法打开球台看板" :description="loadError" @retry="load" />
    <EmptyState v-else-if="state === 'empty'" title="当前没有待打或进行中的场次"
      description="赛事开始、场次进入待打状态后会出现在这里；已完成场次不再显示。" action="重新加载" @action="load" />
    <template v-else-if="board">
      <view class="stat-strip board-stats">
        <view class="stat-item"><text class="stat-value">{{ board.playing_count }}</text><text class="stat-label">进行中</text></view>
        <view class="stat-item"><text class="stat-value">{{ board.ready_count }}</text><text class="stat-label">待打</text></view>
        <view class="stat-item"><text class="stat-value">{{ board.tables.length }}</text><text class="stat-label">使用球台</text></view>
        <view class="stat-item"><text class="stat-value">{{ board.unscheduled_count }}</text><text class="stat-label">未安排</text></view>
      </view>
      <text class="board-tip">看板只读：点开场次可查看详情，具备录分权限时直接进入录分页。</text>
      <view v-if="!canScore()" class="notice notice-error">当前账号仅可查看球台看板，无法录入比分。</view>
      <view v-for="table in board.tables" :key="table.table_number" class="board-table">
        <view class="board-table-head">
          <text class="board-table-name">{{ table.table_number }}</text>
          <text class="board-table-count">进行中 {{ table.playing.length }} · 待打 {{ table.ready.length }}</text>
        </view>
        <view v-for="item in [...table.playing, ...table.ready]" :key="item.id" class="board-row"
          role="button" tabindex="0" @click="open(item)" @keydown="activateOnKey($event, () => open(item))">
          <view class="board-row-head">
            <text class="board-slot">{{ slot(item) }}</text>
            <StatusBadge :status="item.status" :label="matchLabel(item)" />
          </view>
          <view class="board-versus">
            <template v-if="item.status === 'PLAYING'">
              <text class="board-name">{{ pair(item).a.name }}</text>
              <text class="board-score">{{ pair(item).a.score }}</text>
              <text class="board-divider">:</text>
              <text class="board-score">{{ pair(item).b.score }}</text>
              <text class="board-name right">{{ pair(item).b.name }}</text>
            </template>
            <template v-else>
              <text class="board-name">{{ pair(item).a.name }}</text>
              <text class="board-versus-mark">对</text>
              <text class="board-name right">{{ pair(item).b.name }}</text>
            </template>
          </view>
          <text class="board-time">{{ timeText(item) }}</text>
        </view>
      </view>
      <view v-if="board.unscheduled.length" class="section">
        <text class="section-title">未安排球台（{{ board.unscheduled.length }} 场）</text>
        <view class="board-table unscheduled">
          <view v-for="item in board.unscheduled" :key="item.id" class="board-row"
            role="button" tabindex="0" @click="open(item)" @keydown="activateOnKey($event, () => open(item))">
            <view class="board-row-head">
              <text class="board-slot">{{ slot(item) }}</text>
              <StatusBadge :status="item.status" :label="matchLabel(item)" />
            </view>
            <view class="board-versus">
              <text class="board-name">{{ pair(item).a.name }}</text>
              <text class="board-versus-mark">对</text>
              <text class="board-name right">{{ pair(item).b.name }}</text>
            </view>
            <text class="board-time">{{ timeText(item) }}</text>
          </view>
        </view>
        <text class="board-tip">在场次详情里补齐球台与开打时间后，场次会自动归入对应球台。</text>
      </view>
    </template>
  </view>
</template>

<style scoped>
.board-stats { margin-top: .75rem; grid-template-columns: repeat(4, 1fr); }
.board-stats .stat-label { font-size: .6875rem; }
.board-tip { display: block; margin-top: .7rem; color: #66706b; font-size: .75rem; line-height: 1.5; }
.board-table { margin-top: .875rem; overflow: hidden; background: #fff; border: 1px solid #e2e7e3; border-radius: .875rem; }
.board-table-head { display: flex; align-items: center; justify-content: space-between; gap: .75rem; padding: .7rem 1rem; background: #f1f4f2; border-bottom: 1px solid #e4e9e6; }
.board-table-name { color: #173f35; font-size: .9375rem; font-weight: 800; }
.board-table-count { color: #58615d; font-size: .75rem; }
.board-row { display: flex; width: 100%; flex-direction: column; gap: .35rem; padding: .7rem 1rem; border-bottom: 1px solid #edf0ee; }
.board-row:last-child { border-bottom: 0; }
.board-row:focus-visible { outline: 2px solid #28604d; outline-offset: -2px; }
.board-row-head { display: flex; align-items: center; justify-content: space-between; gap: .5rem; }
.board-slot { min-width: 0; overflow: hidden; color: #66706b; font-size: .75rem; text-overflow: ellipsis; white-space: nowrap; }
.board-versus { display: flex; align-items: center; gap: .5rem; font-size: .875rem; }
.board-name { min-width: 0; flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.board-name.right { text-align: right; }
.board-versus-mark { flex: 0 0 auto; color: #98a09c; font-size: .75rem; }
.board-score { flex: 0 0 auto; color: #173f35; font-size: 1rem; font-weight: 800; }
.board-divider { flex: 0 0 auto; color: #98a09c; }
.board-time { color: #66706b; font-size: .75rem; }
</style>
