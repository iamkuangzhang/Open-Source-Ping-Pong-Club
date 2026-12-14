import type { Match } from '../stores/app'

type Side = 'a' | 'b'

export const hasPlayers = (match: Match) => Boolean(match.player_a_user_id && match.player_b_user_id)

export function matchSide(match: Match, side: Side) {
  const a = side === 'a'
  const id = a ? match.player_a_user_id : match.player_b_user_id
  const nickname = a ? match.player_a_name : match.player_b_name
  const games = a ? match.player_a_games : match.player_b_games
  const showScore = hasPlayers(match) && (match.status === 'PLAYING' ||
    (match.status === 'COMPLETED' && match.result_type !== 'WALKOVER' && match.result_type !== 'BYE'))
  return {
    name: id ? nickname?.trim() || (a ? '选手 A' : '选手 B') : match.result_type === 'BYE' ? '轮空' : '待晋级',
    winner: Boolean(id && match.winner_user_id === id),
    vacant: !id,
    score: showScore ? games ?? '—' : '—'
  }
}

export function matchLabel(match: Match) {
  if (match.result_type === 'BYE') return '轮空晋级'
  if (match.result_type === 'WALKOVER') return '弃权'
  if (match.result_type === 'RETIREMENT') return '退赛'
  if (match.status === 'COMPLETED') return '已结束'
  if (!hasPlayers(match)) return '等待对手'
  return match.status === 'PLAYING' ? '进行中' : '待比赛'
}

export function scoringAvailable(match: Match, competitionStatus?: string) {
  return competitionStatus === 'RUNNING' && hasPlayers(match) && ['READY', 'PLAYING'].includes(match.status)
}

export function playerCanReport(match: Match, userId?: string, competitionStatus?: string) {
  return !!userId && (match.player_a_user_id === userId || match.player_b_user_id === userId) &&
    scoringAvailable(match, competitionStatus || match.competition_status)
}
