/**
 * 跨页面 / 跨标签页的数据变更通知。
 *
 * - 同一标签页的页面栈：uni.$emit 即时通知，等价于二手板块使用的机制。
 * - 浏览器多标签页：localStorage 信号 + storage 事件，解决普通用户页与管理页
 *   分处两个标签页时彼此看不到新增数据的问题。
 * - 标签页切回：focus 兜底刷新，覆盖 storage 事件未触发的场景。
 *
 * 仅传递时间戳信号，不写入令牌等敏感数据，因此不影响 H5 的会话隔离。
 */

type RefreshDetail = Record<string, unknown>

const SIGNAL_KEY = 'opp:refresh-signals'

function readSignals(): Record<string, number> {
  if (typeof window === 'undefined') return {}
  try {
    const raw = window.localStorage.getItem(SIGNAL_KEY)
    const parsed = raw ? JSON.parse(raw) : null
    return parsed && typeof parsed === 'object' ? parsed as Record<string, number> : {}
  } catch {
    return {}
  }
}

/** 广播数据变更；事件名与既有 xxx:changed 保持一致。 */
export function notifyRefresh(channel: string, detail: RefreshDetail = {}) {
  uni.$emit(`${channel}:changed`, detail)
  if (typeof window === 'undefined') return
  try {
    const signals = readSignals()
    signals[channel] = Date.now()
    window.localStorage.setItem(SIGNAL_KEY, JSON.stringify(signals))
  } catch {
    // 隐私模式或存储配额不足时退化为页内通知，不影响主流程。
  }
}

/**
 * 订阅数据变更。
 * @returns 取消订阅函数，应在 onUnmounted 中调用。
 */
export function watchRefresh(
  channel: string | string[],
  handler: (detail: RefreshDetail) => void,
  options: { onFocus?: () => void } = {}
) {
  const channels = Array.isArray(channel) ? channel : [channel]
  let lastSeen = readSignals()

  const localHandlers = channels.map((name) => {
    const eventName = `${name}:changed`
    const listener = (detail: RefreshDetail) => handler(detail || {})
    uni.$on(eventName, listener)
    return { eventName, listener }
  })

  let storageListener: ((event: StorageEvent) => void) | undefined
  let focusListener: (() => void) | undefined

  if (typeof window !== 'undefined') {
    storageListener = (event: StorageEvent) => {
      if (event.key !== SIGNAL_KEY || !event.newValue) return
      const signals = readSignals()
      const changed = channels.find((name) => (signals[name] || 0) > (lastSeen[name] || 0))
      if (!changed) return
      lastSeen = signals
      handler({ channel: changed })
    }
    window.addEventListener('storage', storageListener)

    if (options.onFocus) {
      focusListener = () => {
        lastSeen = readSignals()
        options.onFocus?.()
      }
      window.addEventListener('focus', focusListener)
    }
  }

  return () => {
    localHandlers.forEach(({ eventName, listener }) => uni.$off(eventName, listener))
    if (storageListener) window.removeEventListener('storage', storageListener)
    if (focusListener) window.removeEventListener('focus', focusListener)
  }
}
