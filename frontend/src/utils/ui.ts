export function go(path: string, params?: Record<string, string | number | undefined>) {
  const query = params
    ? Object.entries(params).filter(([, value]) => value !== undefined).map(([key, value]) => `${key}=${encodeURIComponent(String(value))}`).join('&')
    : ''
  uni.navigateTo({ url: query ? `${path}?${query}` : path })
}

export function switchRoot(path: string) {
  // 与页面内入口统一使用 navigateTo，避免 H5 下 reLaunch 只改地址栏不切换页面组件
  uni.navigateTo({
    url: path,
    fail: () => uni.reLaunch({ url: path })
  })
}

export function back() {
  const pages = getCurrentPages()
  if (pages.length > 1) uni.navigateBack()
  else switchRoot('/pages/index/index')
}

export function formatDate(value?: string, includeTime = true) {
  if (!value) return '时间待定'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return '时间待定'
  const month = date.getMonth() + 1
  const day = date.getDate()
  const time = `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
  return includeTime ? `${month}月${day}日 ${time}` : `${month}月${day}日`
}

export function competitionType(value?: string) {
  return ({ RATED: '积分赛', DAILY: '日常赛', EXAM: '考核赛' } as Record<string, string>)[value || ''] || '赛事'
}

export function competitionStatus(value?: string) {
  return ({ DRAFT: '草稿', REGISTRATION: '报名中', ARRANGING: '编排中', READY: '待开赛', RUNNING: '进行中', PLAYING: '比赛中', RESULT_CONFIRMING: '结果确认', FINISHED: '已结束', COMPLETED: '已完成', CANCELLED: '已取消', ACTIVE: '有效', APPROVED: '已通过', REJECTED: '已拒绝', PENDING: '待处理', PUBLISHED: '已发布', ON_SALE: '在售', SOLD: '已售' } as Record<string, string>)[value || ''] || value || '未知'
}

export function playLevel(item: { min_rating?: number | null; max_rating?: number | null; content?: string }) {
  let min = item.min_rating === null || item.min_rating === undefined ? undefined : Number(item.min_rating)
  let max = item.max_rating === null || item.max_rating === undefined ? undefined : Number(item.max_rating)
  if (min === undefined && max === undefined && item.content) {
    // 兼容历史约球：水平范围曾写入说明文本。
    const matched = item.content.match(/水平[：:]\s*(\d+|不限)\s*[–—~-]\s*(\d+|不限)/)
    if (matched) {
      min = matched[1] === '不限' ? undefined : Number(matched[1])
      max = matched[2] === '不限' ? undefined : Number(matched[2])
    }
  }
  const hasMin = Number.isFinite(min)
  const hasMax = Number.isFinite(max)
  if (hasMin && hasMax) return Number(min) === Number(max) ? `水平 ${min}` : `水平 ${min}–${max}`
  if (hasMin) return `水平 ≥ ${min}`
  if (hasMax) return `水平 ≤ ${max}`
  return '不限水平'
}

export function playDescription(content?: string) {
  // 历史约球将水平范围写在说明末尾，单独展示后从正文中移除，避免重复。
  return (content || '').replace(/\n?水平[：:]\s*(?:\d+|不限)\s*[–—~-]\s*(?:\d+|不限)\s*$/g, '').trim()
}

export function userName(item?: Record<string, unknown> | null) {
  return String(item?.nickname || item?.real_name || item?.realName || '球友')
}
