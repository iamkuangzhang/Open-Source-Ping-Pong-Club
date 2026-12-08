// Playwright function: pass the temporary fixture from verify-hardening-local.ps1 -Build -BrowserQa.
async (page, qa) => {
  if (!qa || qa.baseUrl !== 'http://127.0.0.1:18088/api/v1' || !qa.manager.startsWith('ui_demo_')) {
    throw Error('Only the isolated browser QA backend on port 18088 is allowed')
  }
  const h5 = 'http://127.0.0.1:5176'
  const browser = page.context().browser()
  const results = []
  const tag = Date.now().toString(36)
  const account = 'browser_qa_' + tag
  const displayName = '浏览器验收球友' + tag
  const playTitle = '周末双人练球 ' + tag
  const marketTitle = '闲置训练底板 ' + tag
  const assert = (ok, message) => { if (!ok) throw Error(message) }
  const href = route => h5 + '/#' + route
  const exact = (tab, label) => tab.getByText(label, { exact: true }).first()
  const button = (tab, label) => tab.locator('button:visible, uni-button:visible, .uni-modal__btn:visible')
    .filter({ hasText: new RegExp('^' + label + '$') }).or(tab.getByRole('button', { name: label, exact: true })).first()
  const visible = (tab, label) => exact(tab, label).waitFor({ timeout: 5500 })
  const click = (tab, label) => button(tab, label).click({ timeout: 5500 })
  const open = (tab, route) => tab.goto(href(route), { waitUntil: 'domcontentloaded', timeout: 10000 })
  const apiPath = response => new URL(response.url()).pathname
  const captured = new WeakMap()
  async function req(tab, method, endpoint, action) {
    const response = tab.waitForResponse(r => r.request().method() === method && apiPath(r) === '/api/v1' + endpoint, { timeout: 7500 })
      .catch(() => { throw Error('No response for ' + method + ' ' + endpoint) })
    const [r] = await Promise.all([response, action()])
    const payload = captured.get(tab).get(method + ' ' + apiPath(r))
    assert(r.ok() && payload.success, method + ' ' + endpoint + ' failed: ' + (payload.code || r.status()))
    return payload.data
  }
  async function fields(tab, entries) {
    const inputs = tab.locator('.field input:visible, .field textarea:visible')
    for (const [index, value] of entries) await inputs.nth(index).fill(value)
    // Shift focus as a real user would before checking the mutation.
    await inputs.nth(entries[entries.length - 1][0]).press('Tab')
  }
  const confirmModal = tab => tab.locator('.uni-modal__btn_primary:visible').click({ timeout: 5500 })
  async function login(tab, name, returnTo = '') {
    await open(tab, '/pages/auth/login' + (returnTo ? '?returnTo=' + encodeURIComponent(returnTo) : ''))
    await fields(tab, [[0, name], [1, qa.password]])
    await req(tab, 'POST', '/auth/login', () => click(tab, '登录'))
    await tab.waitForFunction(() => !location.hash.includes('/auth/login'))
  }
  async function asUser(role, width, run) {
    const ctx = await browser.newContext({ viewport: { width, height: 850 } })
    let closing = false
    try {
      const replies = new Map()
      // Forward unchanged browser requests to the real, isolated backend without using the dev database.
      await ctx.route('**/api/v1/**', async route => {
        const url = new URL(route.request().url())
        if (url.origin !== h5) return route.abort()
        try {
          const response = await route.fetch({ url: qa.baseUrl + url.pathname.slice('/api/v1'.length) + url.search, timeout: 8000 })
          const body = await response.body()
          const headers = response.headers()
          delete headers['content-length']
          delete headers['content-encoding']
          if (route.request().method() !== 'GET' && headers['content-type']?.includes('json')) {
            replies.set(route.request().method() + ' ' + url.pathname, JSON.parse(body.toString()))
          }
          await route.fulfill({ status: response.status(), headers, body })
        } catch (error) {
          if (!closing) await route.abort().catch(() => undefined)
        }
      })
      const tab = await ctx.newPage()
      captured.set(tab, replies)
      const errors = []
      tab.on('pageerror', error => errors.push(error.message))
      if (role) await login(tab, role)
      await run(tab)
      assert(!errors.length, 'Browser error: ' + errors[0])
      assert(await tab.evaluate(() => document.documentElement.scrollWidth <= innerWidth), 'Horizontal overflow at ' + width + 'px')
    } finally { closing = true; await ctx.close() }
  }
  async function check(name, run) {
    try { await run(); results.push({ name, pass: true }) }
    catch (error) { results.push({ name, pass: false, error: String(error.message).split('\n').slice(0, 3).join(' ') }) }
  }
  let openEvent, playId, marketId, applicationId, applicantId
  await check('访客：有效赛事列表、报名登录回跳、社区和个人中心', () => asUser(null, 375, async tab => {
    await open(tab, '/pages/competition/index')
    await tab.getByRole('button', { name: '报名中', exact: true }).click()
    await visible(tab, '报名中的赛事')
    await tab.locator('.competition-card').first().click({ timeout: 5500 })
    await visible(tab, '比赛详情')
    openEvent = new URLSearchParams(new URL(tab.url()).hash.split('?')[1]).get('id')
    assert(openEvent, 'Missing competition id')
    await click(tab, '登录后报名')
    await tab.waitForURL(/pages\/auth\/login/)
    assert(decodeURIComponent(tab.url()).includes(openEvent), 'Missing event return navigation')
    await open(tab, '/pages/community/index')
    await tab.getByRole('group', { name: '社区板块' }).waitFor({ timeout: 5500 })
    const announcement = tab.locator('.announcement-feed .feed-row').first()
    await announcement.click({ timeout: 5500 })
    await tab.waitForURL(/announcement-detail/)
    await open(tab, '/pages/community/index')
    await tab.getByRole('button', { name: '二手', exact: true }).click()
    await visible(tab, '二手器材')
    await open(tab, '/pages/profile/index')
    await visible(tab, '未登录')
    await click(tab, '通知中心')
    await tab.waitForURL(/pages\/auth\/login/)
  }))
  await check('普通用户：注册、填写资料、报名和退出、提交入会', () => asUser(null, 390, async tab => {
    await open(tab, '/pages/auth/register')
    await fields(tab, [[0, account], [1, displayName], [2, qa.password], [3, qa.password]])
    await req(tab, 'POST', '/auth/register', () => click(tab, '注册'))
    await tab.waitForFunction(() => !location.hash.includes('/auth/register'))
    await open(tab, '/pages/profile/index')
    await visible(tab, displayName)
    assert(!(await exact(tab, '管理中心').isVisible()), 'Ordinary user sees management')
    await click(tab, '编辑资料')
    await visible(tab, '编辑资料')
    await fields(tab, [[3, '计算机学院']])
    await req(tab, 'PUT', '/users/me', () => click(tab, '保存资料'))
    assert(openEvent, 'Missing open-competition fixture')
    await open(tab, '/pages/competition/detail?id=' + openEvent)
    await req(tab, 'POST', '/competitions/' + openEvent + '/entries', () => click(tab, '立即报名'))
    await visible(tab, '报名已通过')
    await click(tab, '退出报名')
    await req(tab, 'DELETE', '/competitions/' + openEvent + '/entries/me', () => confirmModal(tab))
    await open(tab, '/pages/membership/apply')
    await fields(tab, [[0, displayName], [1, 'QA' + tag], [2, '计算机学院'], [3, '软件工程'], [4, '2026'], [5, '13000000091']])
    const application = await req(tab, 'POST', '/membership/applications', () => click(tab, '提交申请'))
    applicationId = application.id
    applicantId = application.userId
    await visible(tab, '待审核')
  }))
  await check('会长：待审核列表可点击、通过申请、成员名单显示单职务', () => asUser(qa.manager, 430, async tab => {
    await open(tab, '/pages/profile/index')
    await visible(tab, '会长')
    await click(tab, '管理中心')
    await click(tab, '成员审核')
    await exact(tab, displayName).click({ timeout: 5500 })
    await visible(tab, '申请资料')
    await click(tab, '通过申请')
    await req(tab, 'POST', '/admin/membership/applications/' + applicationId + '/approve', () => confirmModal(tab))
    await open(tab, '/pages/admin/members')
    await visible(tab, '成员与职务')
    await tab.locator('input:visible').first().fill(displayName)
    await click(tab, '搜索')
    await visible(tab, displayName)
    await tab.locator('.edit-button').filter({ hasText: '调整职务' }).last().click()
    await tab.getByText('当前职务：普通成员', { exact: true }).waitFor({ timeout: 5500 })
  }))
  await check('新成员：身份卡、初始积分、通知已读、退出登录', () => asUser(account, 390, async tab => {
    await open(tab, '/pages/profile/index')
    await visible(tab, '成员身份卡')
    await click(tab, '成员身份卡')
    await visible(tab, '成员身份')
    await tab.locator('.qr-wrap').waitFor({ timeout: 5500 })
    await open(tab, '/pages/rating/mine')
    await visible(tab, '1400')
    await open(tab, '/pages/community/notifications')
    await visible(tab, '未读')
    await req(tab, 'POST', '/notifications/read-all', () => click(tab, '全部已读'))
    await open(tab, '/pages/profile/settings')
    await click(tab, '退出登录')
    await confirmModal(tab)
    await open(tab, '/pages/profile/index')
    await visible(tab, '未登录')
  }))
  await check('社区：约球发布、详情、加入和退出', async () => {
    await asUser(account, 390, async tab => {
      await open(tab, '/pages/play/create')
      for (const [hint, value] of [['例如：周五晚体育馆单打练习', playTitle], ['例如：体育馆三楼 2 号台', '体育馆三楼'],
        ['补充器材、打法或其他安排', '周末自由练习'], ['输入手机号或其他联系方式', '仅测试联系资料']]) {
        await tab.locator('.field').filter({ has: tab.getByText(hint, { exact: true }) }).locator('input, textarea').fill(value)
      }
      const play = await req(tab, 'POST', '/play-posts', () => click(tab, '发布约球'))
      playId = play.id
      await tab.waitForURL(url => url.hash.includes('/pages/play/detail') && url.hash.includes(playId))
      await visible(tab, playTitle)
      await visible(tab, '编辑安排')
    })
    await asUser(qa.member, 390, async tab => {
      await open(tab, '/pages/play/detail?id=' + playId)
      assert(!(await exact(tab, '编辑安排').isVisible()), 'Non-owner sees edit')
      await req(tab, 'POST', '/play-posts/' + playId + '/participants', () => click(tab, '加入约球'))
      await visible(tab, '仅测试联系资料')
      await click(tab, '退出约球')
      await req(tab, 'DELETE', '/play-posts/' + playId + '/participants/me', () => confirmModal(tab))
      await visible(tab, '已退出约球')
    })
  })
  await check('社区：发布二手、标记已售、其他用户没有管理按钮', async () => {
    await asUser(account, 390, async tab => {
      await open(tab, '/pages/community/market-create')
      await fields(tab, [[0, marketTitle], [1, '299'], [3, '仅供浏览器验收'], [4, '测试联系资料']])
      const post = await req(tab, 'POST', '/market-posts', () => click(tab, '发布二手信息'))
      marketId = post.id
      await open(tab, '/pages/community/market-detail?id=' + marketId)
      await visible(tab, marketTitle)
    })
    await asUser(qa.member, 375, async tab => {
      await open(tab, '/pages/community/market-detail?id=' + marketId)
      await visible(tab, marketTitle)
      assert(!(await exact(tab, '标记已售出').isVisible()), 'Non-seller sees sold action')
    })
    await asUser(account, 390, async tab => {
      await open(tab, '/pages/community/market-detail?id=' + marketId)
      await click(tab, '标记已售出')
      await confirmModal(tab)
      await visible(tab, '已售')
    })
  })
  await check('赛事结果：淘汰树、小组排名、完整榜单、管理详情', () => asUser(qa.manager, 1440, async tab => {
    for (const [route, label] of [
      ['/pages/competition/bracket?id=' + qa.knockout, '淘汰赛对阵'],
      ['/pages/competition/groups?id=' + qa.roundRobin, '小组赛'],
      ['/pages/rating/leaderboard', '积分榜'],
      ['/pages/competition/manage?id=' + qa.knockout, '赛事管理'],
    ]) {
      await open(tab, route)
      await visible(tab, label)
    }
  }))
  await check('赛事详情：小屏展示赛程，键盘能进入对阵', () => asUser(null, 320, async tab => {
    await open(tab, '/pages/competition/detail?id=' + qa.knockout)
    await tab.locator('.match').first().waitFor({ timeout: 5500 })
    assert((await tab.locator('.match').first().innerText()).includes('决赛'), 'Completed knockout should show its final first')
    assert(!(await exact(tab, '参赛名单由赛事组织方管理').isVisible()), 'Guest sees an unnecessary roster placeholder')
    const entry = tab.getByRole('button', { name: '完整赛程', exact: true })
    await entry.press('Enter')
    await visible(tab, '淘汰赛对阵')
  }))
  await check('论坛：真实发布、回帖、举报与进度', async () => {
    let postId
    await asUser(account, 390, async tab => {
      await open(tab, '/pages/forum/create')
      await fields(tab, [[0, '球馆训练交流 ' + tag], [1, '分享一次训练，供浏览器验收。']])
      const post = await req(tab, 'POST', '/forum/posts', () => click(tab, '发布帖子'))
      postId = post.id
      await tab.waitForFunction(() => !location.hash.includes('/forum/create'))
    })
    await asUser(qa.member, 390, async tab => {
      await open(tab, '/pages/forum/detail?id=' + postId)
      const composer = tab.locator('.comment-composer input')
      await composer.fill('这是一条验收评论。')
      await req(tab, 'POST', '/forum/posts/' + postId + '/comments', () => click(tab, '发送'))
      await visible(tab, '这是一条验收评论。')
      await click(tab, '举报')
      await tab.locator('.report-panel textarea').fill('仅用于验收举报流程。')
      await req(tab, 'POST', '/forum/posts/' + postId + '/reports', () => click(tab, '提交举报'))
      await visible(tab, '举报进度')
    })
  })
  await check('职务：会长调整正式成员为副部长，重新登录只显示新职务', async () => {
    await asUser(qa.manager, 430, async tab => {
      await open(tab, '/pages/admin/members')
      await tab.locator('input:visible').first().fill(displayName)
      await click(tab, '搜索')
      const member = tab.locator('.member-row').filter({ hasText: displayName })
      await member.locator('.edit-button').filter({ hasText: '调整职务' }).click()
      await tab.locator('.role-option').filter({ has: tab.getByText('副部长', { exact: true }) }).click()
      await tab.locator('.edit-panel textarea').fill('本次浏览器验收，验证职务保存。')
      await click(tab, '保存职务')
      const roles = await req(tab, 'PUT', '/admin/members/' + applicantId + '/roles', () => confirmModal(tab))
      assert(Array.isArray(roles) && roles.length === 1 && roles[0] === 'VICE_MINISTER', 'Incorrect saved organization role')
    })
    await asUser(account, 390, async tab => {
      await open(tab, '/pages/profile/index')
      await visible(tab, '副部长')
      await visible(tab, '管理中心')
      assert(!(await exact(tab, '普通成员').isVisible()), 'Old role is still shown')
    })
  })
  return results
}
