<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useCompetitionBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useCompetitionBoundary()
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import BottomAction from '../../components/BottomAction.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import { api, type ApiError } from '../../services/api'
import { adminError } from '../../services/memberAdmin'
import { useAppStore, type Match } from '../../stores/app'
import { back, go, signInFor } from '../../utils/ui'
import { matchSide, playerCanReport, scoringAvailable } from '../../utils/matchDisplay'

type Side = 'a' | 'b'
const store = useAppStore()
const id = ref('')
const item = ref<Match | null>(null)
const loading = ref(true)
const busy = ref(false)
const errorText = ref('')
const stale = ref(false)
const manage = ref(false)
const correction = ref(false)
const special = ref<'' | 'walkover' | 'retirement'>('')
const loser = ref('')
const reason = ref('')
const exclude = ref(false)
const detailed = ref(false)
const aggregate = ref({ a: '', b: '' })
const games = ref(Array.from({ length: 7 }, () => ({ a: '', b: '' })))
const allowedManage = computed(() => manage.value && store.hasPermission(correction.value ? 'COMPETITION_FINALIZE' : 'MATCH_SCORE_EDIT'))
const mine = computed(() => !!item.value && playerCanReport(item.value, store.me?.id))
const editable = computed(() => {
  const match = item.value
  if (!store.signedIn || !match) return false
  if (correction.value) return allowedManage.value && ['RUNNING','RESULT_CONFIRMING'].includes(match.competition_status || '') &&
    match.status === 'COMPLETED' && match.result_type === 'NORMAL'
  return (mine.value || allowedManage.value) && scoringAvailable(match, match.competition_status)
})
const needed = computed(() => Math.floor((item.value?.best_of || 3) / 2) + 1)
const displayOrder = computed<Side[]>(() => !manage.value && store.me?.id === item.value?.player_b_user_id ? ['b','a'] : ['a','b'])
const sides = computed(() => displayOrder.value.map(key => ({ key, id: item.value?.[`player_${key}_user_id`],
  name: item.value ? matchSide(item.value, key).name : '选手' })))
const submitted = computed(() => item.value?.status === 'COMPLETED' && !correction.value)
const loginTarget = computed(() => `/pages/match/scoring?id=${encodeURIComponent(id.value)}${correction.value ? '&correction=1' : manage.value ? '&manage=1' : ''}`)
const playerLabel = (index: number) => !manage.value && mine.value ? index === 0 ? '我' : '对手' : sides.value[index].name

async function load() {
  loading.value = true
  errorText.value = ''
  try {
    const [match] = await Promise.all([
      api.get<Match>(`/matches/${id.value}`),
      store.signedIn && !store.me && !manage.value ? store.loadPrivate() :
        store.signedIn && manage.value && store.accessStatus !== 'success' ? store.loadAccess() : undefined
    ])
    item.value = match
    if (submitted.value || correction.value) aggregate.value = { a: String(match.player_a_games), b: String(match.player_b_games) }
    if (correction.value) {
      detailed.value = !!match.games?.length
      games.value = games.value.map((_, i) => {
        const game = match.games?.[i]
        return game ? { a: String(game.player_a_score), b: String(game.player_b_score) } : { a: '', b: '' }
      })
    }
    stale.value = false
    if (!editable.value) special.value = ''
  } catch (error) {
    item.value = null
    errorText.value = adminError(error, '暂时无法读取场次')
  } finally { loading.value = false }
}

onLoad(query => {
  store.initApi()
  id.value = String(query?.id || '')
  correction.value = query?.correction === '1'
  manage.value = correction.value || query?.manage === '1'
  void load()
})

function number(text: string) {
  return /^\d+$/.test(text) && Number.isSafeInteger(Number(text)) ? Number(text) : -1
}

function validate() {
  const aGames = number(aggregate.value.a), bGames = number(aggregate.value.b)
  const target = needed.value
  const scores: Array<{ a: number; b: number }> = []
  if (!special.value && (Math.max(aGames,bGames) !== target || Math.min(aGames,bGames) < 0 || aGames === bGames)) {
    throw new Error(`请填写有效的大比分：胜方 ${target} 局，负方 0 至 ${target - 1} 局。`)
  }
  const played = [0, 0]
  let blank = false
  if (special.value === 'retirement' || !special.value && detailed.value) for (const [index, game] of games.value.slice(0, item.value?.best_of || 0).entries()) {
    if (game.a === '' && game.b === '') { blank = true; continue }
    if (blank) throw new Error(`第 ${index + 1} 局之前有空白，请按顺序填写。`)
    const a = number(game.a), b = number(game.b)
    if (a < 0 || b < 0 || Math.max(a, b) > 2147483647) throw new Error(`第 ${index + 1} 局：请填写双方的有效整数比分。`)
    const leading = Math.max(a, b), trailing = Math.min(a, b)
    if (trailing < 10 ? leading !== 11 : leading - trailing !== 2) {
      throw new Error(`第 ${index + 1} 局 ${a}:${b} 不是终局比分：未到 10 平时先得 11 分结束；10 平后首次领先 2 分即结束。`)
    }
    if (played.includes(target)) throw new Error(`第 ${index + 1} 局不应填写，之前已分出胜负。`)
    played[a > b ? 0 : 1]++
    scores.push({ a, b })
  }
  if (special.value === 'retirement' && played.includes(target)) throw new Error('比赛已分出胜负，请提交正常赛果。')
  if (!special.value && detailed.value && (aGames !== played[0] || bGames !== played[1])) throw new Error('逐局比分与大比分不一致。请填齐已打的局，或选择只记录大比分。')
  return { aGames, bGames, games: scores }
}

function selectSpecial(value: typeof special.value) {
  errorText.value = ''
  loser.value = ''
  reason.value = ''
  exclude.value = false
  special.value = value
}

async function submit() {
  if (!item.value || !editable.value || busy.value || stale.value) return
  errorText.value = ''
  if ((correction.value || special.value) && !reason.value.trim()) { errorText.value = '请填写原因。'; return }
  if (special.value && !loser.value) { errorText.value = '请选择弃权或退赛的选手。'; return }
  let score: ReturnType<typeof validate>
  try { score = validate() } catch (error) { errorText.value = (error as Error).message; return }
  busy.value = true
  const match = item.value
  try {
    if (special.value) {
      const label = special.value === 'retirement' ? '退赛' : '弃权'
      const { confirm } = await uni.showModal({ title: `确认登记${label}？`,
        content: `${sides.value.find(side => side.id === loser.value)?.name} 将判负。` })
      if (!confirm) return
      await api.post(`/admin/matches/${id.value}/${special.value}`, { version: match.version, loserUserId: loser.value,
        reason: reason.value.trim(), startedOnCourt: special.value === 'retirement', ratingEligible: !exclude.value, games: score.games })
    } else {
      const [first, second] = sides.value
      const winner = score.aGames > score.bGames ? first : second
      const changesWinner = correction.value && !!match.next_match_id && winner.id !== match.winner_user_id
      const notice = changesWinner ? '请确认下一场实际上还没开打，更正会更换晋级选手。'
        : correction.value ? (match.games?.length && !detailed.value ? '原逐局比分会被移除。' : '更正会留下记录。')
          : '双方只需提交一次。保存后如需修改，请联系管理人员。'
      const { confirm } = await uni.showModal({ title: correction.value ? '确认更正比分？' : '确认这场比分？',
        content: `${first.name} ${score.aGames} : ${score.bGames} ${second.name}。胜者：${winner.name}。${notice}`, confirmText: '保存比分' })
      if (!confirm) return
      const data = { version: match.version, ...(first.key === 'a' ? score : {
        aGames: score.bGames, bGames: score.aGames, games: score.games.map(game => ({ a: game.b, b: game.a }))
      }) }
      if (correction.value) await api.put(`/admin/matches/${id.value}/correct-score`, { ...data, reason: reason.value.trim() })
      else await api.put(`${allowedManage.value ? '/admin' : ''}/matches/${id.value}/score`, data)
    }
    uni.showToast({ title: '比分已保存', icon: 'success' })
    back()
  } catch (error) {
    const code = (error as ApiError).code
    stale.value = ['MATCH_VERSION_CONFLICT', 'MATCH_INVALID_STATE', 'CONCURRENT_UPDATE'].includes(code)
    errorText.value = stale.value ? '比分可能已由对手提交，或赛程已更新。请重新读取。' : adminError(error, '操作未完成，填写内容已保留')
  } finally { busy.value = false }
}
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs scoring">
    <AppHeader :title="correction ? '更正比分' : '填写比分'" backable />
    <LoadingState v-if="loading" text="正在加载场次" />
    <ErrorState v-else-if="!item" title="无法打开场次" :description="errorText" @retry="load" />
    <template v-else>
      <text class="round-label">第 {{ item.round_number }} 轮 · 第 {{ item.match_number }} 场 · {{ item.best_of }} 局 {{ needed }} 胜</text>
      <view class="scoreboard">
        <text class="player-name">{{ sides[0].name }}</text><text class="versus">对阵</text><text class="player-name">{{ sides[1].name }}</text>
      </view>
      <view v-if="submitted" class="notice">本场比分已锁定：{{ aggregate[displayOrder[0]] }} : {{ aggregate[displayOrder[1]] }}。如有误，请联系管理人员。<button class="btn btn-text" @click="go('/pages/match/detail', { id })">查看赛果</button></view>
      <view v-else-if="!store.signedIn" class="notice">登录后，双方选手均可为本场填写比分。<button class="btn btn-text" @click="signInFor(loginTarget)">去登录</button></view>
      <ErrorState v-else-if="manage ? store.accessStatus === 'error' : store.profileStatus === 'error' && !store.me" title="暂时无法核实身份" @retry="load" />
      <view v-else-if="!editable" class="notice">本场当前不能填写比分。请确认赛事已开始、双方已确定，且你是本场选手或管理人员。</view>
      <template v-else>
        <view v-if="!special" class="games aggregate">
          <text class="field-label">大比分（必填）</text>
          <view class="score-pair">
            <view><text>{{ playerLabel(0) }}</text><input v-model="aggregate.a" type="number" :disabled="busy || stale" class="score-input" :aria-label="`${playerLabel(0)}赢局数`" :placeholder="`0–${needed}`" /></view>
            <text class="colon">:</text>
            <view><text>{{ playerLabel(1) }}</text><input v-model="aggregate.b" type="number" :disabled="busy || stale" class="score-input" :aria-label="`${playerLabel(1)}赢局数`" :placeholder="`0–${needed}`" /></view>
          </view>
        </view>
        <button v-if="!special" class="btn btn-secondary details-button" :disabled="busy || stale" @click="detailed = !detailed">{{ detailed ? '只记录大比分' : '添加逐局比分（选填）' }}</button>
        <view v-if="!special && detailed || special === 'retirement'" class="games games-detail">
          <text class="round-label">{{ special ? '可记录已打完的局' : '填写每局结束时的比分' }}。先得 11 分即胜；10 平后先领先 2 分即胜。</text>
          <view v-for="(_, index) in games.slice(0, item.best_of)" :key="index" class="game-row">
            <text class="game-no">第 {{ index + 1 }} 局</text>
            <input v-model="games[index].a" :disabled="busy || stale" class="score-input" type="number" :aria-label="`第 ${index + 1} 局 ${playerLabel(0)}的比分`" placeholder="—" />
            <text class="colon">:</text>
            <input v-model="games[index].b" :disabled="busy || stale" class="score-input" type="number" :aria-label="`第 ${index + 1} 局 ${playerLabel(1)}的比分`" placeholder="—" />
          </view>
        </view>
        <view v-if="allowedManage && !correction" class="special-actions">
          <button v-if="special" class="btn btn-text" :disabled="busy || stale" @click="selectSpecial('')">返回正常报分</button>
          <template v-else>
            <button v-if="item.status === 'READY'" class="btn btn-text" :disabled="busy || stale" @click="selectSpecial('walkover')">登记未开赛弃权</button>
            <button class="btn btn-text" :disabled="busy || stale" @click="selectSpecial('retirement')">登记开赛后退赛</button>
          </template>
        </view>
        <view v-if="special" class="games special-form">
          <text class="field-label">{{ special === 'walkover' ? '弃权选手' : '退赛选手' }}</text>
          <radio-group @change="loser = $event.detail.value">
            <label v-for="side in sides" :key="side.key" class="special-option"><radio :value="side.id || ''" :checked="loser === side.id" :disabled="busy || stale" color="#173f35" />{{ side.name }}</label>
          </radio-group>
          <label v-if="special === 'retirement'" class="special-option"><switch :checked="exclude" :disabled="busy || stale" color="#173f35" @change="exclude = $event.detail.value" />本场不计积分</label>
          <text v-else class="row-meta">未开赛弃权不计积分。</text>
        </view>
        <view v-if="correction || special" class="field special-form">
          <text class="field-label">{{ correction ? '更正原因' : '原因' }}（必填）</text>
          <textarea v-model="reason" :maxlength="500" :disabled="busy || stale" class="textarea" placeholder-class="form-placeholder" placeholder="说明实际情况" />
        </view>
        <text v-else class="report-note">双方只需一人提交。保存后不能自行修改。</text>
        <BottomAction><button class="btn btn-primary btn-block" :disabled="busy || stale" @click="submit">{{ busy ? '正在保存…' : correction ? '确认更正' : special ? '确认特殊结果' : '确认比赛结果' }}</button></BottomAction>
      </template>
      <ErrorState v-if="stale" title="场次已更新" :description="errorText" retry="重新读取" @retry="load" />
      <view v-else-if="errorText" class="notice notice-error" role="alert">{{ errorText }}</view>
    </template>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.scoring { padding-bottom: 6.5rem; }
.round-label, .report-note { display:block; margin:.8rem 0; color:#55635d; text-align:center; font-size:.8125rem; }
.scoreboard { display:grid; align-items:center; grid-template-columns:minmax(0,1fr) auto minmax(0,1fr); gap:.5rem; padding:.75rem 0 1rem; text-align:center; }
.player-name { font-size:1rem; font-weight:800; overflow-wrap:anywhere; }
.versus, .colon { color:#586762; }
.games { padding:0 1rem; background:#fff; border:1px solid #e2e7e3; border-radius:.875rem; }
.aggregate, .special-form { padding:.875rem 1rem; }
.score-pair { display:grid; grid-template-columns:minmax(0,1fr) 1.5rem minmax(0,1fr); gap:.5rem; align-items:end; margin-top:.5rem; text-align:center; }
.score-pair text { color:#55635d; font-size:.8125rem; overflow-wrap:anywhere; }
.score-pair .colon { margin-bottom:1rem; }
.score-pair .score-input { height:3rem; margin-top:.35rem; font-size:1.375rem; }
.game-row { display:grid; min-height:4rem; align-items:center; grid-template-columns:1fr 3.5rem 1.5rem 3.5rem; border-bottom:1px solid #e7eae8; text-align:center; }
.game-row:last-child { border-bottom:0; }
.game-no { color:#55635d; text-align:left; font-size:.8125rem; }
.score-input { height:2.75rem; background:#f2f4f2; border:1px solid transparent; border-radius:.5rem; text-align:center; font-size:1.125rem; font-weight:700; }
.score-input:focus-within { background:#fff; border-color:#173f35; }
.details-button, .special-actions { margin:.875rem 0; }
.special-actions { display:flex; flex-wrap:wrap; gap:.5rem; }
.special-option { display:flex; min-height:2.75rem; align-items:center; gap:.6rem; overflow-wrap:anywhere; }
.special-form .textarea { min-height:4.5rem; }
</style>
