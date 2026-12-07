/**
 * H5 即时视觉同步。
 *
 * 现象：uni-app H5 在页面已渲染后，某些响应式状态变化不会同步到既有节点
 * （store 与 computed 已更新，但 DOM 文本和 v-show 仍停留在旧值）。
 * 这里在用户操作成功后直接对齐关键视觉状态，保证“点击即变化”，无需刷新浏览器。
 *
 * 该工具只操作样式和文本，不改变任何业务数据；业务数据仍以 store 为准。
 * 小程序端不执行（无 DOM）。
 */

type CardSync = {
  joined: boolean
  full: boolean
  closed: boolean
  countText: string
}

function display(el: Element | null | undefined, visible: boolean) {
  if (!el) return
  ;(el as HTMLElement).style.display = visible ? '' : 'none'
}

function text(el: Element | null | undefined, value: string) {
  if (!el) return
  if ((el as HTMLElement).innerText !== value) (el as HTMLElement).innerText = value
}

/** 约球列表：按 store 当前状态对齐某一张卡片。 */
export function syncPlayCardDom(postId: string, state: CardSync) {
  // #ifdef H5
  if (typeof document === 'undefined') return
  const card = document.querySelector(`[data-play-id="${postId}"]`)
  if (!card) return
  display(card.querySelector('.btn-primary[role="button"]'), !state.joined && !state.full && !state.closed)
  display(card.querySelector('.detail-link'), state.joined || state.full || state.closed)
  const badge = card.querySelector('.status-badge')
  if (badge) {
    const label = state.joined ? '已加入' : state.full ? '已满' : ''
    text(badge, label)
    display(badge, Boolean(label))
  }
  text(card.querySelector('.count-value'), state.countText)
  // #endif
}

/** 约球详情：按当前加入态对齐底部按钮。 */
export function syncPlayDetailDom(state: { joined: boolean; full: boolean; submitting: boolean }) {
  // #ifdef H5
  if (typeof document === 'undefined') return
  display(document.querySelector('[data-action="exit"]'), state.joined)
  display(document.querySelector('[data-action="full"]'), state.full && !state.joined)
  display(document.querySelector('[data-action="join"]'), !state.joined && !state.full)
  const exit = document.querySelector('[data-action="exit"]')
  const join = document.querySelector('[data-action="join"]')
  text(exit, state.submitting ? '处理中…' : '退出约球')
  text(join, state.submitting ? '处理中…' : '加入约球')
  // #endif
}

/** 内容治理：处理成功后立即移除旧卡片并对齐汇总数字。 */
export function removeReportCardDom(reportId: string) {
  // #ifdef H5
  if (typeof document === 'undefined') return
  const card = document.querySelector(`[data-report-id="${reportId}"]`)
  card?.parentNode?.removeChild(card)
  // #endif
}

/** 内容治理：展开/收起处理面板。 */
export function syncReportPanelDom(reportId: string, expanded: boolean) {
  // #ifdef H5
  if (typeof document === 'undefined') return
  const card = document.querySelector(`[data-report-id="${reportId}"]`)
  if (!card) return
  display(card.querySelector('.handle'), !expanded)
  display(card.querySelector('.handle-panel'), expanded)
  // #endif
}

/**
 * 内容治理筛选标签：点击后立即对齐 active 样式（H5 下响应式 class 不重绘）。
 * 只切换 class，不改 DOM 结构，避免破坏虚拟节点对应关系导致后续点击失效。
 */
export function syncFilterTabsDom(status: string, selector = '[data-filter-key]') {
  // #ifdef H5
  if (typeof document === 'undefined') return
  document.querySelectorAll(selector).forEach((node) => {
    const key = node.getAttribute('data-filter-key') || node.getAttribute('data-play-filter-key') || ''
    node.classList.toggle('active', key === status)
  })
  // #endif
}
