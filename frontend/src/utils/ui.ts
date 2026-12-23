export function go(path: string, params?: Record<string, string | number | undefined>) {
  const query = params
    ? Object.entries(params).filter(([, value]) => value !== undefined).map(([key, value]) => `${key}=${encodeURIComponent(String(value))}`).join('&')
    : ''
  uni.navigateTo({ url: query ? `${path}?${query}` : path })
}

export function signInFor(path?: string) {
  go('/pages/auth/login', { returnTo: path || currentPath() || undefined })
}

export function activateOnKey(event: KeyboardEvent, action: () => void) {
  if (event.key !== 'Enter' && event.key !== ' ') return
  event.preventDefault()
  if (!event.repeat) action()
}

function currentPath() {
  const stack = getCurrentPages()
  const page = stack[stack.length - 1] as (ReturnType<typeof getCurrentPages>[number] & { $page?: { fullPath?: string }; options?: Record<string, string> }) | undefined
  if (!page?.route) return ''
  const query = Object.entries(page.options || {}).map(([key, value]) => `${encodeURIComponent(key)}=${encodeURIComponent(String(value))}`).join('&')
  return safeReturnPath(page.$page?.fullPath || `/${page.route}${query ? `?${query}` : ''}`)
}

export function safeReturnPath(raw: unknown) {
  if (typeof raw !== 'string' || raw.length > 512) return ''
  return /^\/pages\/(?:competition|play|community|profile|membership|rating|forum|match|admin|organization)\/[a-z-]+(?:\?[^#\r\n]*)?$/.test(raw) ? raw : ''
}

export function afterSignIn(raw: unknown) {
  const path = safeReturnPath(raw) || '/pages/profile/index'
  const pages = getCurrentPages()
  const previous = pages[pages.length - 2]
  // #ifdef H5
  if (!previous) {
    // A cold-loaded auth page can stay mounted even when uni-app updates the hash.
    reloadH5Route(path)
    return
  }
  const authView = document.querySelector('.auth-page')
  const recoverStaleView = () => {
    setTimeout(() => {
      if (authView?.isConnected && authView.getClientRects().length && window.location.hash === `#${path}`) reloadH5Route(path)
    }, 350)
  }
  // #endif
  const complete = () => {
    // #ifdef H5
    recoverStaleView()
    // #endif
  }
  const replace = () => uni.redirectTo({ url: path, success: complete, fail: () => switchRoot('/pages/profile/index') })
  if (previous && `/${previous.route}` === path.split('?')[0]) uni.navigateBack({ success: complete, fail: replace })
  else replace()
}

export function reloadH5Route(path: string) {
  // #ifdef H5
  // A hash change alone can leave a cached uni-app view mounted.
  const url = new URL(window.location.href)
  url.hash = path
  window.history.replaceState(window.history.state, '', url)
  window.location.reload()
  // #endif
}

let rootNavigationBusy = false
let queuedRoot: string | undefined

// #ifdef H5
function isH5RootVisible(path: string) {
  const route = window.location.hash.slice(1).split('?')[0] || '/'
  if (route !== path && !(route === '/' && path === '/pages/competition/index')) return false
  const visibleRoots = Array.from(document.querySelectorAll('[data-root-view]')).filter(view =>
    view.getClientRects().length > 0 && getComputedStyle(view).visibility === 'visible',
  )
  return visibleRoots.length === 1 && visibleRoots[0].getAttribute('data-root-view') === path
}

function waitForH5Root(path: string, timeout: number): Promise<boolean> {
  if (isH5RootVisible(path)) return Promise.resolve(true)
  return new Promise(resolve => {
    const check = () => {
      if (isH5RootVisible(path)) finish(true)
    }
    const observer = new MutationObserver(check)
    const timer = window.setTimeout(() => finish(isH5RootVisible(path)), timeout)
    function finish(visible: boolean) {
      window.clearTimeout(timer)
      observer.disconnect()
      window.removeEventListener('hashchange', check)
      resolve(visible)
    }
    observer.observe(document.body, {
      subtree: true, childList: true, attributes: true, attributeFilter: ['style', 'class', 'hidden', 'data-root-view'],
    })
    window.addEventListener('hashchange', check)
  })
}

async function switchH5Root(path: string) {
  if (isH5RootVisible(path)) return

  uni.redirectTo({ url: path, fail: () => { /* fall through to the same render recovery */ } })
  // The router can report success before rendering, or leave the old view mounted.
  if (await waitForH5Root(path, 600) || (queuedRoot && queuedRoot !== path)) return

  uni.reLaunch({ url: path, fail: () => { /* the browser fallback also handles API failures */ } })
  if (await waitForH5Root(path, 800) || (queuedRoot && queuedRoot !== path)) return

  // Last resort for a stuck H5 runtime. A normal tab change never reloads.
  reloadH5Route(path)
}
// #endif

export function switchRoot(path: string) {
  if (rootNavigationBusy) {
    queuedRoot = path
    return
  }

  rootNavigationBusy = true
  let settled = false
  const settle = () => {
    if (settled) return
    settled = true
    rootNavigationBusy = false
    const next = queuedRoot
    queuedRoot = undefined
    if (next) switchRoot(next)
  }
  // #ifdef H5
  void switchH5Root(path).finally(settle)
  // #endif
  // #ifndef H5
  const pages = getCurrentPages()
  if (pages[pages.length - 1]?.route === path.replace(/^\//, '')) return settle()
  // Keep the native navigation independent of H5 DOM checks.
  const timer = setTimeout(settle, 1000)
  uni.reLaunch({ url: path, complete: () => {
    clearTimeout(timer)
    settle()
  } })
  // #endif
}

export function back() {
  const pages = getCurrentPages()
  if (pages.length > 1) uni.navigateBack()
  else {
    const area = pages[0]?.route?.split('/')[1]
    const target = area === 'play' ? 'play' : area === 'community' || area === 'forum' ? 'community'
      : area === 'profile' || area === 'membership' || area === 'admin' || area === 'auth' ? 'profile' : 'competition'
    switchRoot(`/pages/${target}/index`)
  }
}

export function formatDate(value?: string, includeTime = true) {
  if (!value) return '时间待定'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return '时间待定'
  const beijing = new Date(date.getTime()+8*3600000)
  const year = beijing.getUTCFullYear() === new Date(Date.now()+8*3600000).getUTCFullYear() ? '' : `${beijing.getUTCFullYear()}年`
  const day = `${year}${beijing.getUTCMonth()+1}月${beijing.getUTCDate()}日`
  const time = `${String(beijing.getUTCHours()).padStart(2,'0')}:${String(beijing.getUTCMinutes()).padStart(2,'0')}`
  return includeTime ? `${day} ${time}` : day
}

export function competitionType(value?: string) {
  return ({ RATED: '积分赛', DAILY: '日常赛', EXAM: '考核赛' } as Record<string, string>)[value || ''] || '赛事'
}

export function registrationStage(item?: { status: string; registration_start?: string; registration_end?: string }, now = Date.now()) {
  if (!item || item.status !== 'REGISTRATION') return 'closed'
  if (item.registration_start && Date.parse(item.registration_start) > now) return 'upcoming'
  if (item.registration_end && Date.parse(item.registration_end) <= now) return 'closed'
  return 'open'
}

export function playLevel(item: { minimum_rating?: number | null; maximum_rating?: number | null; content?: string }) {
  const min = item.minimum_rating, max = item.maximum_rating
  if (min != null && max != null) return `建议 ${min}–${max} 分`
  if (min != null) return `建议 ${min} 分以上`
  if (max != null) return `建议 ${max} 分以下`
  const previous = item.content?.match(/(?:^|\n)水平[:：]\s*([^\n]+)/)?.[1]
  return previous ? `建议水平：${previous}` : '不限水平'
}

export function competitionStatus(value?: string) {
  return ({ DRAFT: '草稿', REGISTRATION: '报名中', ARRANGING: '编排中', READY: '待开赛', RUNNING: '进行中', PLAYING: '比赛中', RESULT_CONFIRMING: '结果确认', FINISHED: '已结束', COMPLETED: '已完成', CANCELLED: '已取消', ACTIVE: '有效', APPROVED: '已通过', REJECTED: '已拒绝', PENDING: '待处理', PUBLISHED: '已发布', ON_SALE: '在售', SOLD: '已售' } as Record<string, string>)[value || ''] || value || '未知'
}

export function userName(item?: Record<string, unknown> | null) {
  return String(item?.nickname || item?.real_name || item?.realName || '球友')
}
