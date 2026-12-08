// Playwright function. Pass the fixture from verify-hardening-local.ps1 -Build -BrowserQa.
async (page, qa) => {
  const base = 'http://127.0.0.1:18088/api/v1'
  const origin = 'http://127.0.0.1:5176'
  if (qa?.baseUrl !== base || !qa.manager?.startsWith('ui_demo_')) {
    throw Error('An isolated local Browser QA fixture is required')
  }
  const browser = page.context().browser()
  const ctx = await browser.newContext({ viewport: { width: 375, height: 844 } })
  let closing = false
  let failNextUpcomingRequest = false
  const assert = (condition, message) => { if (!condition) throw Error(message) }
  async function api(endpoint, { method = 'GET', token, data } = {}) {
    const response = await ctx.request.fetch(base + endpoint, {
      method, data, headers: token ? { Authorization: 'Bearer ' + token } : {},
    })
    const responseData = await response.json()
    assert(response.ok() && responseData.success, method + ' ' + endpoint + ' did not succeed')
    return responseData.data
  }
  const tokens = async (name) => api('/auth/login', { method: 'POST', data: { account: name, password: qa.password } })
  let user, manager
  try {
    user = await tokens(qa.member)
    manager = await tokens(qa.manager)
    const player = await api('/users/me', { token: user.accessToken })
    const competitions = await api('/competitions')
    const multiGroup = competitions.find(c => c.title === qa.manager.replace(/_p1$/, ' Multi-group'))
    assert(multiGroup, 'Expected multi-group event from the isolated QA fixture')
    const schedule = await api('/competitions/' + multiGroup.id + '/schedule')
    const isMine = m => m.player_a_user_id === player.id || m.player_b_user_id === player.id
    const myGames = schedule.filter(m => isMine(m) && m.status === 'READY' && m.player_a_user_id && m.player_b_user_id)
    assert(myGames.length >= 2, 'Expected at least two confirmed games for the same player')
    const first = myGames[0]
    const opponent = first.player_a_user_id === player.id ? first.player_b_name : first.player_a_name
    const scheduledAt = new Date(Date.now() + 3 * 3600_000).toISOString()
    const beijingTime = new Date(Date.parse(scheduledAt) + 8 * 3600_000).toISOString().slice(11, 16)
    const tableNumber = '验收 2 号台'
    await api('/admin/matches/' + first.id + '/schedule', {
      method: 'PUT', token: manager.accessToken, data: { version: first.version, scheduledAt, tableNumber },
    })
    const games = await api('/users/me/activity/upcoming-matches', { token: user.accessToken })
    assert(games.items[0].id === first.id && games.items[0].opponentName === opponent, 'Wrong ordering or opponent')
    assert(games.items.every(m => ![qa.knockout, qa.roundRobin].includes(m.competitionId)), 'Finished competition leaked into the list')
    assert(games.items.every(m => !schedule.some(other => other.id === m.id && !isMine(other))), 'Someone else’s match leaked into the list')

    await ctx.route('**/api/v1/**', async route => {
      try {
        const url = new URL(route.request().url())
        if (url.origin !== origin) return route.abort()
        if (failNextUpcomingRequest && url.pathname.endsWith('/activity/upcoming-matches')) {
          failNextUpcomingRequest = false
          return route.fulfill({ status: 503, json: { success: false, code: 'TEST_UNAVAILABLE' } })
        }
        const response = await route.fetch({ url: base + url.pathname.slice('/api/v1'.length) + url.search })
        const body = await response.body()
        await route.fulfill({ status: response.status(), contentType: 'application/json', body })
      } catch {
        if (!closing) await route.abort().catch(() => undefined)
      }
    })
    const tab = await ctx.newPage()
    await tab.goto(origin + '/#/pages/auth/login')
    const form = tab.locator('.auth-form')
    await form.locator('input').nth(0).fill(qa.member)
    await form.locator('input').nth(1).fill(qa.password)
    await form.locator('.btn-primary').click()
    await tab.getByRole('button', { name: '我的比赛', exact: true }).click()
    const section = tab.locator('.upcoming-section')
    const rows = section.locator('.upcoming-row')
    await rows.first().getByText('对阵 ' + opponent, { exact: true }).waitFor()
    await rows.first().getByText(tableNumber, { exact: false }).waitFor()
    assert((await rows.first().innerText()).includes(beijingTime), 'Incorrect displayed time')
    await section.getByText('时间待安排 · 球台待安排', { exact: true }).first().waitFor()
    assert(await tab.evaluate(() => document.documentElement.scrollWidth <= innerWidth), 'Upcoming games overflow a narrow viewport')
    await rows.first().press('Enter')
    await tab.waitForURL(url => url.hash.includes('/pages/match/detail') && url.hash.includes(first.id))
    await tab.getByText('场次详情', { exact: true }).waitFor()
    failNextUpcomingRequest = true
    await tab.goBack()
    await section.getByText('暂时无法加载待打场次', { exact: true }).waitFor()
    await tab.locator('.activity-row:not(.upcoming-row)').first().waitFor()
    await section.locator('button,uni-button').filter({ hasText: '重试' }).click()
    await rows.first().getByText(tableNumber, { exact: false }).waitFor()
    return 'Real HTTP + H5: current-user matches, order, unscheduled labels, keyboard details navigation, and scoped retry passed'
  } finally {
    for (const session of [user, manager]) {
      if (session) await api('/auth/logout', { method: 'POST', data: { refreshToken: session.refreshToken } }).catch(() => undefined)
    }
    closing = true
    await ctx.close()
  }
}
