<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import BottomAction from '../../components/BottomAction.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import { api, type ApiError } from '../../services/api'
import { adminError } from '../../services/memberAdmin'
import { useAppStore, type Match } from '../../stores/app'
import { back, go, signInFor } from '../../utils/ui'
import { matchSide } from '../../utils/matchDisplay'

const store = useAppStore()
const id = ref('')
const item = ref<Match | null>(null)
const loading = ref(true)
const busy = ref(false)
const errorText = ref('')
const stale = ref(false)
const special = ref(false)
const loser = ref('')
const reason = ref('')
const exclude = ref(false)
const correction = ref(false)
const games = reactive(Array.from({ length: 7 }, () => ({ a: '', b: '' })))
const playing = computed(() => item.value?.status === 'PLAYING')
const ready = computed(() => item.value?.status === 'READY')
const allowed = computed(() => store.hasPermission('MATCH_SCORE_EDIT'))
const editable = computed(() => allowed.value && item.value?.competition_status === 'RUNNING' &&
  !!item.value.player_a_user_id && !!item.value.player_b_user_id &&
  (correction.value ? item.value.status === 'COMPLETED' && item.value.result_type === 'NORMAL' : ready.value || playing.value))
const needed = computed(() => item.value ? Math.floor(item.value.best_of / 2) + 1 : 2)
const entered = computed(() => games.filter(game => game.a !== '' && game.b !== '').map(game => ({ a:Number(game.a), b:Number(game.b) })))
const sides = computed(() => [
  { id:item.value?.player_a_user_id, name:item.value ? matchSide(item.value, 'a').name : '选手 A' },
  { id:item.value?.player_b_user_id, name:item.value ? matchSide(item.value, 'b').name : '选手 B' }
])
function winner(a: number, b: number) {
  return Number.isInteger(a) && Number.isInteger(b) && Math.min(a,b) >= 0 && Math.max(a,b) >= 11 && Math.abs(a-b) >= 2 ? (a > b ? 0 : 1) : -1
}
const matchScore = computed(() => entered.value.reduce((score, game) => {
  const side = winner(game.a, game.b)
  if (side >= 0) score[side]++
  return score
}, [0,0]))

async function load() {
  loading.value = true
  errorText.value = ''
  try {
    item.value = await api.get<Match>(`/matches/${id.value}`)
    if (correction.value) for (let i = 0; i < games.length; i++) {
      const original = item.value.games?.[i]
      games[i] = { a: original ? String(original.player_a_score) : '', b: original ? String(original.player_b_score) : '' }
    }
    stale.value = false
    if (!editable.value) special.value = false
  } catch (error) {
    item.value = null
    errorText.value = adminError(error, '暂时无法读取场次')
  } finally {
    loading.value = false
  }
}
onLoad(query => {
  store.initApi()
  id.value=String(query?.id || '')
  correction.value = query?.correction === '1'
  if (store.signedIn) void store.loadAccess()
  void load()
})

function gameError(requireWinner: boolean) {
  let blank = false
  const wins = [0,0]
  const rows = games.slice(0, item.value?.best_of || 0)
  for (let index = 0; index < rows.length; index++) {
    const game = rows[index]
    if (game.a === '' && game.b === '') { blank = true; continue }
    const side = winner(Number(game.a), Number(game.b))
    if (blank) return `第 ${index + 1} 局之前有空白，请按顺序填写。`
    if (wins.some(x => x >= needed.value)) return `第 ${index + 1} 局不应填写，之前已分出胜负。`
    if (game.a === '' || game.b === '') return `请填写第 ${index + 1} 局双方的比分。`
    if (side < 0) return `第 ${index + 1} 局比分无效：胜方至少 11 分，且领先至少 2 分。`
    wins[side]++
  }
  if (requireWinner && !wins.some(x => x >= needed.value)) return `至少有一方赢满 ${needed.value} 局才能提交赛果。`
  if (!requireWinner && wins.some(x => x >= needed.value)) return '比赛已分出胜负，请按正常赛果提交。'
  return ''
}

async function operate(action: 'start' | 'score' | 'special') {
  if (!item.value || !editable.value || busy.value || stale.value) return
  const invalid = action === 'score' ? gameError(true) : action === 'special' && playing.value ? gameError(false) : ''
  if (invalid) {
    errorText.value = invalid
    return
  }
  if (correction.value && !reason.value.trim()) { errorText.value = '请填写更正原因。'; return }
  if (action === 'special' && (!loser.value || !reason.value.trim())) {
    errorText.value = '请选择弃权或退赛的选手，并填写原因。'
    return
  }
  busy.value = true
  errorText.value = ''
  try {
    if (action === 'start') {
      await api.post(`/admin/matches/${id.value}/start`)
      await load()
      return
    }
    if (action === 'special') {
      const label = playing.value ? '退赛' : '弃权'
      const side = sides.value.find(s=>s.id===loser.value)
      const { confirm } = await uni.showModal({title:`确认登记${label}？`,content:`${side?.name} 将判负，结果保存后不能通过普通操作改动。`})
      if (!confirm) return
      await api.post(`/admin/matches/${id.value}/${playing.value ? 'retirement' : 'walkover'}`, {
        version:item.value.version, loserUserId:loser.value, reason:reason.value.trim(),
        ratingEligible:playing.value && !exclude.value, games:playing.value ? entered.value : []
      })
    } else {
      const winningSide = matchScore.value[0] > matchScore.value[1] ? 0 : 1
      const { confirm } = await uni.showModal({
        title: correction.value ? '确认更正并记录原因？' : '确认这场比分？',
        content: `${sides.value[0].name} ${matchScore.value[0]} : ${matchScore.value[1]} ${sides.value[1].name}。胜者为 ${sides.value[winningSide].name}。`,
        confirmText: '保存比分'
      })
      if (!confirm) return
      if (correction.value) await api.put(`/admin/matches/${id.value}/correct-score`, {
        version: item.value.version, reason: reason.value.trim(), games: entered.value
      })
      else await store.scoreMatch(item.value, entered.value)
    }
    uni.showToast({title:'比赛结果已保存',icon:'success'})
    back()
  } catch (error) {
    const code = (error as ApiError).code
    stale.value = code === 'MATCH_VERSION_CONFLICT' || code === 'MATCH_INVALID_STATE' || code === 'CONCURRENT_UPDATE'
    errorText.value = adminError(error, '操作未完成，填写内容已保留')
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <view class="app-shell no-tabs scoring">
    <AppHeader :title="correction ? '更正比分' : '比分录入'" subtitle="每局至少 11 分并领先 2 分" backable />
    <LoadingState v-if="loading" text="正在加载场次" />
    <ErrorState v-else-if="!item" title="无法打开场次" :description="errorText" @retry="load" />
    <template v-else>
      <text class="round-label">第 {{ item.round_number }} 轮 · {{ item.best_of }} 局制</text>
      <view class="scoreboard">
        <view class="player-side"><text class="player-name">{{ sides[0].name }}</text></view>
        <view class="live-score"><b>{{ editable && (playing || correction) ? matchScore[0] : matchSide(item, 'a').score }}</b><span>:</span><b>{{ editable && (playing || correction) ? matchScore[1] : matchSide(item, 'b').score }}</b><text>当前大比分</text></view>
        <view class="player-side right"><text class="player-name">{{ sides[1].name }}</text></view>
      </view>
      <view v-if="!store.signedIn" class="notice">
        <text>请使用有录分权限的账号登录。</text>
        <button class="btn btn-text" @click="signInFor(`/pages/match/scoring?id=${encodeURIComponent(id)}`)">去登录</button>
      </view>
      <LoadingState v-else-if="store.accessStatus === 'loading'" text="正在核实录分权限" />
      <ErrorState v-else-if="store.accessStatus === 'error'" title="暂时无法核实录分权限" @retry="store.loadAccess()" />
      <view v-else-if="!allowed" class="notice">当前账号没有录分权限。<button class="btn btn-text" @click="go('/pages/match/detail', { id })">查看场次</button></view>
      <view v-else-if="!editable" class="notice">本场当前不能录分：请确认赛事已开始、双方已确定且本场尚未结束。</view>
      <view v-if="editable && (playing || correction)" class="games">
        <view v-for="(_, index) in games.slice(0, item.best_of)" :key="index" class="game-row">
          <text class="game-no">第 {{ index + 1 }} 局</text>
          <input v-model="games[index].a" :disabled="busy || stale" class="score-input" type="number" placeholder-class="form-placeholder" placeholder="—" />
          <text class="colon">:</text>
          <input v-model="games[index].b" :disabled="busy || stale" class="score-input" type="number" placeholder-class="form-placeholder" placeholder="—" />
        </view>
      </view>
      <template v-if="editable">
        <button v-if="!correction && ready" class="btn btn-text" @click="go('/pages/match/detail', { id })">安排球台与时间</button>
        <view v-if="correction" class="field special-form">
          <text class="field-label">更正原因（必填）</text>
          <textarea v-model="reason" class="textarea" maxlength="500" placeholder-class="form-placeholder" placeholder="例如：核对原始记分后发现录反双方比分" />
          <text class="row-meta">更正会留下记录。若改变晋级选手，下一场必须尚未开始。</text>
        </view>
        <button v-else class="btn btn-secondary special-toggle" :disabled="busy || stale" @click="special = !special">
          {{ special ? '返回正常记录' : ready ? '登记未开赛弃权' : '登记开赛后退赛' }}
        </button>
        <view v-if="special" class="games special-form">
          <text class="field-label">{{ ready ? '弃权选手' : '退赛选手' }}</text>
          <radio-group @change="loser = $event.detail.value">
            <label v-for="side in sides" :key="side.id" class="special-option">
              <radio :value="side.id" :checked="loser === side.id" :disabled="busy || stale" color="#173f35" /><text>{{ side.name }}</text>
            </label>
          </radio-group>
          <view class="field"><text class="field-label">原因（必填）</text><textarea v-model="reason" :maxlength="500" :disabled="busy || stale" class="textarea" placeholder-class="form-placeholder" placeholder="说明弃权或退赛的原因" /></view>
          <label v-if="playing" class="special-option"><switch :checked="exclude" :disabled="busy || stale" color="#173f35" @change="exclude = $event.detail.value" /><text>本场不计积分</text></label>
          <text v-else class="row-meta">未开赛弃权不计积分。</text>
        </view>
        <BottomAction>
          <button class="btn btn-primary btn-block" :disabled="busy || stale" @click="operate(special ? 'special' : ready ? 'start' : 'score')">
            {{ correction ? '确认更正' : special ? '确认特殊结果' : ready ? '开始本场比赛' : '确认比赛结果' }}
          </button>
        </BottomAction>
      </template>
      <ErrorState v-if="stale" title="场次已更新" :description="errorText" retry="重新读取" @retry="load" />
      <view v-else-if="errorText" class="notice notice-error">{{ errorText }}</view>
    </template>
  </view>
</template>

<style scoped>
.scoring { padding-bottom: 6.5rem; }
.round-label { display: block; margin: .8rem 0; color: #66706b; text-align: center; font-size: .8125rem; }
.scoreboard { display: grid; align-items: center; padding: 1.2rem 0 1.4rem; grid-template-columns: 1fr 5.5rem 1fr; }
.player-side { min-width: 0; text-align: left; }
.player-side.right { text-align: right; }
.player-name { display: block; overflow: hidden; font-size: 1rem; font-weight: 800; text-overflow: ellipsis; white-space: nowrap; }
.player-code { display: block; margin-top: .3rem; color: #7b837f; font-size: .75rem; }
.live-score { display: grid; align-items: baseline; justify-content: center; grid-template-columns: 1fr 1rem 1fr; text-align: center; }
.live-score b { font-size: 1.75rem; }
.live-score span { color: #929995; }
.live-score text { grid-column: 1 / -1; margin-top: .2rem; color: #7b837f; font-size: .6875rem; }
.games { padding: 0 1rem; background: #fff; border: 1px solid #e2e7e3; border-radius: .875rem; }
.game-row { display: grid; min-height: 4rem; align-items: center; border-bottom: 1px solid #e7eae8; grid-template-columns: 1fr 3.5rem 1.5rem 3.5rem; text-align: center; }
.game-row:last-child { border-bottom: 0; }
.game-no { color: #66706b; text-align: left; font-size: .8125rem; }
.score-input { height: 2.75rem; background: #f2f4f2; border: 1px solid transparent; border-radius: .5rem; text-align: center; font-size: 1.125rem; font-weight: 700; }
.score-input:focus { background: #fff; border-color: #173f35; }
.colon { color: #8a928e; }
.special-toggle { margin: .875rem 0; }
.special-form { padding: .875rem 1rem; }
.special-option { display: flex; min-height: 2.75rem; align-items: center; gap: .6rem; overflow-wrap: anywhere; }
.special-form .textarea { min-height: 4.5rem; }
</style>
