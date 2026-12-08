// Playwright browser_run_code snippet. Faults and writes are intercepted in isolated H5 browser contexts.
async (page) => {
  const root = 'http://127.0.0.1:5176'
  const event = '11111111-1111-4111-8111-111111111111'
  const user = '22222222-2222-4222-8222-222222222222'
  const match = '33333333-3333-4333-8333-333333333333'
  const tokens = { accessToken: 'qa-browser-session', refreshToken: 'qa-browser-refresh' }
  const results = []
  const ok = data => ({ status: 200, json: { success: true, data } })
  const unavailable = { status: 503, json: { success: false, code: 'QA_TEMPORARY' } }
  const expired = { status: 401, json: { success: false, code: 'AUTH_TOKEN_EXPIRED' } }
  const access = { roles: ['PRESIDENT'], permissions: ['COMPETITION_MANAGE'], membership: { status: 'ACTIVE', memberNumber: 'QA' } }
  const player = { user_id: user, nickname: '榜单旧结果', current_rating: 1400, rated_matches: 0, wins: 0, rank: 1 }
  const nowEvent = status => ({ id: event, title: '验收赛事', competition_type: 'DAILY', format: 'SINGLE_ELIMINATION',
    status, location: '验收球台', max_participants: 8, participant_count: 2, best_of: 3, registration_scope: 'PUBLIC', version: 2 })
  const defaults = new Map([
    ['/auth/login', ok(tokens)],
    ['/users/me', ok({ id: user, account: 'qa_browser', nickname: '验收球友' })],
    ['/membership/me/access', ok(access)],
    ['/ratings/me', ok(null)],
    ['/ratings/leaderboard/paged', ok({ items: [player], page: 1, hasMore: false })],
    ['/users/me/activity/play', ok({ items: [], page: 1, hasMore: false })],
    [`/competitions/${event}/entries/me`, ok(null)],
  ])
  function assert(condition, message) { if (!condition) throw new Error(message) }
  async function visit(tab, route) {
    await tab.goto(root + '/#' + route, { waitUntil: 'domcontentloaded', timeout: 10000 })
  }
  async function login(tab) {
    const fields = tab.locator('.auth-form input')
    await fields.nth(0).fill('qa_browser', { timeout: 5000 })
    await fields.nth(1).fill('isolated-browser-fixture')
    await tab.locator('.auth-form .btn-primary').click()
  }
  async function show(tab, text) {
    await tab.getByText(text, { exact: true }).first().waitFor({ timeout: 7000 })
  }
  async function scenario(name, run, handler = () => undefined, signedIn = false) {
    const ctx = await page.context().browser().newContext({ viewport: { width: 390, height: 844 } })
    try {
      if (signedIn) await ctx.addInitScript(value => {
        for (const [key, data] of Object.entries(value)) localStorage.setItem(key, JSON.stringify({ type: 'string', data }))
      }, tokens)
      await ctx.route('**/api/v1/**', async route => {
        const url = new URL(route.request().url())
        const path = url.pathname.replace('/api/v1', '')
        const result = (await handler(path, url, route.request())) || defaults.get(path) || ok([])
        // Never allow fixture submissions to reach the real application.
        return route.fulfill({ status: result.status, contentType: 'application/json', body: JSON.stringify(result.json) })
      })
      const tab = await ctx.newPage()
      const crashes = []
      tab.on('pageerror', error => crashes.push(error.message))
      tab.on('console', message => {
        if (message.type() === 'error' && /updateSlots|unmountComponent|getNextHostNode/.test(message.text())) crashes.push(message.text())
      })
      await run(tab)
      assert(!crashes.length, name + ' caused a renderer error')
      results.push({ name, pass: true })
    } finally {
      await ctx.close()
    }
  }

  await scenario('notification login returns to destination', async tab => {
    await visit(tab, '/pages/community/index')
    await tab.getByRole('button', { name: '通知中心' }).click()
    await login(tab)
    await show(tab, '暂无通知')
    assert(new URL(tab.url()).hash.startsWith('#/pages/community/notifications'), 'Returned to the wrong page')
  })
  await scenario('profile outage leaves session and other data available', async tab => {
    await visit(tab, '/pages/auth/login')
    await login(tab)
    await tab.locator('.profile-home').waitFor({ timeout: 8000 })
    await show(tab, '暂时无法加载个人资料')
    assert(await tab.evaluate(() => !!uni.getStorageSync('accessToken')), 'Login lost the session')
  }, path => path === '/users/me' ? unavailable : undefined)

  let refreshes = 0
  await scenario('temporary refresh outage does not log out', async tab => {
    await visit(tab, '/pages/profile/index')
    await show(tab, '暂时无法加载个人资料')
    assert(refreshes > 0, 'Did not exercise token renewal')
    assert(await tab.evaluate(() => !!uni.getStorageSync('refreshToken')), 'Temporary failure cleared the session')
  }, path => {
    if (path === '/users/me') return expired
    if (path === '/auth/refresh') { refreshes++; return unavailable }
  }, true)

  await scenario('rejected renewal clears expired session', async tab => {
    await visit(tab, '/pages/profile/index')
    await show(tab, '未登录')
    assert(!await tab.evaluate(() => uni.getStorageSync('refreshToken')), 'Definitively expired token was retained')
  }, path => path === '/users/me' || path === '/auth/refresh' ? expired : undefined, true)

  let closesAt
  await scenario('registration CTA disappears at the deadline', async tab => {
    await visit(tab, `/pages/competition/detail?id=${event}`)
    await show(tab, '登录后报名')
    await show(tab, '报名时间已结束')
    assert(Date.now() >= closesAt && !(await tab.getByText('登录后报名', { exact: true }).count()), 'Expired CTA remains visible')
  }, path => {
    if (path !== `/competitions/${event}`) return
    closesAt = Date.now() + 5000
    return ok({ ...nowEvent('REGISTRATION'), registration_start: new Date(closesAt - 60000).toISOString(),
      registration_end: new Date(closesAt).toISOString() })
  })

  await scenario('cancelled event hides next match and roster error is not empty', async tab => {
    await visit(tab, `/pages/competition/detail?id=${event}`)
    await show(tab, '暂时无法读取参赛名单')
    assert(!(await tab.getByText('我的下一场', { exact: true }).count()), 'Cancelled event advertises a next match')
    assert(!(await tab.getByText('暂无参赛选手', { exact: true }).count()), 'Unavailable roster displayed as empty')
  }, path => {
    if (path === `/competitions/${event}`) return ok({ ...nowEvent('CANCELLED'), cancel_reason: '验收取消' })
    if (path === `/competitions/${event}/schedule`) return ok([{ id: match, round_number: 1,
      match_number: 1, status: 'READY', player_a_user_id: user }])
    if (path === `/admin/competitions/${event}/entries`) return unavailable
  }, true)

  await scenario('deadline block gives organizers the next action', async tab => {
    await visit(tab, `/pages/competition/manage?id=${event}`)
    await show(tab, '已截止 · 人数不足')
    await show(tab, '调整报名时间')
  }, path => {
    if (path === `/admin/competitions/${event}`) {
      return ok({ ...nowEvent('REGISTRATION'), registration_end: new Date(Date.now() - 60000).toISOString() })
    }
  }, true)

  let sentVersion
  await scenario('editing conflict preserves the unsaved text', async tab => {
    await visit(tab, `/pages/competition/create?id=${event}`)
    const title = tab.locator('.form-page .field .input input').first()
    await title.fill('未保存的赛事名称', { timeout: 5000 })
    await tab.locator('uni-button, button').filter({ hasText: /^保存修改$/ }).first().click()
    await show(tab, '赛事已被更新')
    assert(sentVersion === 2 && await title.inputValue() === '未保存的赛事名称', 'Wrong version or edits lost')
  }, (path, url, request) => {
    if (path !== `/admin/competitions/${event}`) return
    if (request.method() === 'PUT') {
      sentVersion = request.postDataJSON().version
      return { status: 409, json: { success: false, code: 'COMPETITION_VERSION_CONFLICT' } }
    }
    const tomorrow = Date.now() + 86400000
    return ok({ ...nowEvent('DRAFT'), registration_start: new Date(tomorrow).toISOString(),
      registration_end: new Date(tomorrow + 3600000).toISOString(), start_time: new Date(tomorrow + 7200000).toISOString() })
  }, true)

  const requests = []
  await scenario('leaderboard retries the failed search page', async tab => {
    await visit(tab, '/pages/rating/leaderboard')
    await show(tab, player.nickname)
    await tab.locator('.find input').fill('未匹配球友')
    await tab.locator('.find uni-button, .find button').first().click()
    await tab.locator('.state-action').first().click({ timeout: 4500 })
    await show(tab, '没有找到匹配的球友')
    assert(requests.join(',') === '1,1' && !await tab.locator('.rating-list .rank-item').count(), 'Wrong retry page or stale ranking')
  }, (path, url) => {
    if (path !== '/ratings/leaderboard/paged' || !url.searchParams.get('query')) return
    requests.push(url.searchParams.get('page'))
    return requests.length === 1 ? unavailable : ok({ items: [], page: 1, hasMore: false })
  })

  let sold = 0
  await scenario('mark sold requires confirmation', async tab => {
    await visit(tab, `/pages/community/market-detail?id=${event}`)
    const action = tab.locator('uni-button, button').filter({ hasText: /^标记已售出$/ }).first()
    await action.click({ timeout: 5500 })
    await show(tab, '确认标记为已售出？')
    await tab.locator('.uni-modal__btn').filter({ hasText: '取消' }).click()
    assert(sold === 0, 'Cancel triggered a write')
    await action.click()
    await tab.locator('.uni-modal__btn').filter({ hasText: '确认售出' }).click()
    await show(tab, '已售')
    assert(sold === 1, 'Confirmation did not issue exactly one request')
  }, path => {
    if (path === `/market-posts/${event}`) return ok({ id: event, title: '验收球拍', content: '验收专用', author_user_id: user, status: 'ON_SALE' })
    if (path === `/market-posts/${event}/mark-sold`) { sold++; return ok(null) }
  }, true)

  await scenario('profile action supports keyboard', async tab => {
    await visit(tab, '/pages/profile/index')
    const item = tab.getByRole('button', { name: '我的约球', exact: true })
    await item.focus()
    assert(await item.evaluate(element => element === document.activeElement), 'Profile action is not focusable')
    await item.press('Enter')
    await tab.locator('.auth-form').waitFor({ timeout: 5500 })
    await login(tab)
    await show(tab, '你发起或加入的约球会显示在这里')
    assert(new URL(tab.url()).hash.startsWith('#/pages/profile/activity'), 'Keyboard opened the wrong destination')
  })
  let releaseProfile
  const profileGate = new Promise(resolve => { releaseProfile = resolve })
  let profileReads = 0
  let profileSaves = 0
  await scenario('slow profile read and failed save preserve the user’s draft', async tab => {
    await visit(tab, '/pages/profile/edit')
    try {
      await show(tab, '正在读取个人资料')
      assert(!await tab.locator('.edit-page input').count(), 'Editable fields were shown before profile arrived')
    } finally { releaseProfile() }
    await show(tab, '暂时无法读取个人资料')
    await tab.locator('.state-action:visible').click()
    const nickname = tab.locator('.edit-page input:visible').first()
    await nickname.fill('验收修改的昵称')
    await tab.getByText('保存资料', { exact: true }).click()
    await show(tab, '服务暂时不可用，请稍后重试')
    assert(await nickname.inputValue() === '验收修改的昵称' && profileSaves === 1, 'A failed save cleared unsaved text')
  }, async (path, url, request) => {
    if (path !== '/users/me') return
    if (request.method() === 'PUT') { profileSaves++; return unavailable }
    if (++profileReads === 1) { await profileGate; return unavailable }
    return ok({ id: user, nickname: '原昵称' })
  }, true)

  const opponent = '44444444-4444-4444-8444-444444444444'
  const finalMatch = '55555555-5555-4555-8555-555555555555'
  const bye = { id: match, round_number: 1, match_number: 1, status: 'COMPLETED', result_type: 'BYE',
    player_a_user_id: user, player_a_name: '验收球友', winner_user_id: user, player_a_games: 0, player_b_games: 0 }
  const pending = { id: finalMatch, round_number: 2, match_number: 1, status: 'READY', best_of: 3,
    player_b_user_id: opponent, player_b_name: '等待中的球友', player_a_games: 0, player_b_games: 0 }
  let scheduleReads = 0
  await scenario('bracket retries failure and opens details for an undecided finalist', async tab => {
    await visit(tab, `/pages/competition/bracket?id=${event}&manage=1`)
    await show(tab, '暂时无法加载赛程')
    assert(!await tab.getByText('赛程尚未公布', { exact: true }).count(), 'Schedule error appeared as empty')
    await tab.locator('.state-action:visible').click()
    await show(tab, '轮空晋级')
    await show(tab, '待晋级')
    await show(tab, '验收球友')
    const card = tab.locator('.bracket-match').filter({ hasText: '待确定对手' })
    assert((await card.locator('.player-score').allTextContents()).join(',') === '—,—', 'Unplayed match displayed game totals')
    await card.click()
    await show(tab, '场次详情')
    await show(tab, '等待中的球友')
    assert(!tab.url().includes('/match/scoring'), 'Pending match opened scoring')
  }, (path) => {
    if (path === '/membership/me/access') return ok({ ...access, permissions: ['MATCH_SCORE_EDIT', 'COMPETITION_MANAGE'] })
    if (path === `/competitions/${event}`) return ok(nowEvent('RUNNING'))
    if (path === `/competitions/${event}/schedule`) return ++scheduleReads === 1 ? unavailable : ok([bye, pending])
    if (path === `/matches/${finalMatch}`) return ok({ ...pending, competition_status: 'RUNNING' })
  }, true)
  const noticeRoute = `/announcements/${event}`
  await scenario('a cold-start member link carries the persisted session', async tab => {
    await visit(tab, `/pages/community/announcement-detail?id=${event}`)
    await show(tab, '验收成员公告')
  }, (path, url, request) => {
    if (path !== noticeRoute) return
    return request.headers().authorization === `Bearer ${tokens.accessToken}`
      ? ok({ title: '验收成员公告', content: '正式成员可见' })
      : { status: 403, json: { success: false, code: 'PERMISSION_DENIED' } }
  }, true)

  await scenario('signing in reloads an already-mounted members-only announcement', async tab => {
    await visit(tab, `/pages/community/announcement-detail?id=${event}`)
    await show(tab, '仅正式成员可查看')
    await tab.locator('uni-button, button').filter({ hasText: /^登录后查看$/ }).first().click()
    await login(tab)
    await show(tab, '验收成员公告')
  }, (path, url, request) => {
    if (path !== noticeRoute) return
    return request.headers().authorization === `Bearer ${tokens.accessToken}`
      ? ok({ title: '验收成员公告', content: '正式成员可见' })
      : { status: 403, json: { success: false, code: 'PERMISSION_DENIED' } }
  })

  let loads = 0
  let joined = false
  await scenario('confirmed play join survives a failed detail refresh', async tab => {
    await visit(tab, `/pages/play/detail?id=${event}`)
    await tab.getByText('加入约球', { exact: true }).click()
    await show(tab, '已加入约球')
    await show(tab, '暂时无法刷新约球详情')
    await show(tab, '退出约球')
    await tab.locator('.state-action:visible').click()
    await show(tab, '验收约球联系方式')
  }, (path) => {
    if (path === `/play-posts/${event}/participants`) { joined = true; return ok(null) }
    if (path === `/play-posts/${event}`) {
      if (++loads === 2) return unavailable
      return ok({ id: event, title: '验收约球', status: 'PUBLISHED', max_participants: 4,
        participant_count: joined ? 1 : 0, joined, contact: joined ? '验收约球联系方式' : undefined })
    }
  }, true)

  let releaseCategory
  let resolveCategoryRequest
  const heldCategory = new Promise(resolve => { releaseCategory = resolve })
  const categoryRequested = new Promise(resolve => { resolveCategoryRequest = resolve })
  await scenario('a late response never replaces the latest forum category', async tab => {
    await visit(tab, '/pages/forum/index')
    try {
      await tab.getByText('赛事交流', { exact: true }).click()
      await categoryRequested
      await tab.getByText('技术讨论', { exact: true }).click()
      await show(tab, '技术帖子')
      const late = tab.waitForResponse(res => new URL(res.url()).searchParams.get('category') === '赛事交流')
      releaseCategory()
      await (await late).finished()
      // Wait for the renderer to process network callbacks before inspecting the displayed list.
      await tab.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))))
      await show(tab, '技术帖子')
      assert(!await tab.getByText('旧赛事帖子', { exact: true }).count(), 'The stale category response replaced the latest selection')
    } finally { releaseCategory() }
  }, async (path, url) => {
    if (path !== '/forum/posts') return
    const category = url.searchParams.get('category')
    if (category === '赛事交流') { resolveCategoryRequest(); await heldCategory }
    const title = category === '赛事交流' ? '旧赛事帖子' : '技术帖子'
    return ok({ items: [{ id: event, title, category, content: '验收' }], total: 1, page: 1, pages: 1 })
  })
  return results
}
