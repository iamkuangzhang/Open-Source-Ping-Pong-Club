// Use as Playwright browser_run_code snippet. Run against the local H5 dev server.
async (page) => {
  const origin = 'http://127.0.0.1:5176'
  const browser = page.context().browser()
  const route = name => `/pages/${name}/index`
  const view = name => `[data-root-view="${route(name)}"]`
  const results = []

  async function scenario(name, entry, run, width = 390, initialView = view('competition')) {
    const context = await browser.newContext({ viewport: { width, height: 844 } })
    try {
      const tab = await context.newPage()
      const renderErrors = []
      tab.on('console', message => {
        if (message.type() === 'error' && /updateSlots|unmountComponent|getNextHostNode/.test(message.text())) renderErrors.push(message.text())
      })
      await tab.goto(origin + entry, { waitUntil: 'domcontentloaded' })
      await tab.locator(initialView).waitFor()
      const start = await tab.evaluate(() => performance.timeOrigin)
      await run(tab)
      if (renderErrors.length) throw new Error(`${name}: Vue renderer crashed`)
      if (await tab.evaluate(() => document.documentElement.scrollWidth > innerWidth)) {
        throw new Error(`${name}: page overflows the viewport`)
      }
      const reloaded = start !== await tab.evaluate(() => performance.timeOrigin)
      results.push({ name, reloaded })
      return reloaded
    } finally {
      await context.close()
    }
  }

  async function open(tab, name, keyboard = false) {
    const button = tab.locator(`.tabbar button[data-root-path="${route(name)}"]`)
    if (keyboard) await button.press('Enter')
    else await button.click()
    // Assert visible content, not just the hash, API response or selected icon.
    await tab.locator(view(name)).waitFor({ state: 'visible', timeout: 6000 })
    await tab.locator(`[data-root-view]:not(${view(name)})`).waitFor({ state: 'hidden', timeout: 6000 })
    await tab.waitForFunction(path => {
      const hash = location.hash.slice(1) || '/'
      return hash === path || (hash === '/' && path === '/pages/competition/index')
    }, route(name), { timeout: 3000 })
  }

  const normal = await scenario('four-tab cycle from default entry', '/', async tab => {
    for (let n = 0; n < 3; n++) {
      for (const name of ['play', 'community', 'profile', 'competition']) await open(tab, name, n === 2)
    }
  })
  if (normal) throw new Error('Normal navigation reloaded the document')

  const explicit = await scenario('first click from direct competition URL', '/#/pages/competition/index', tab => open(tab, 'play'))
  if (explicit) throw new Error('Normal direct-entry navigation reloaded the document')

  async function selectFilter(tab, groupName, label, expected, keyboard = false) {
    const group = tab.getByRole('group', { name: groupName, exact: true })
    const option = group.getByRole('button', { name: label, exact: true })
    if (keyboard) await option.press('Space')
    else await option.click()
    await group.locator('button[aria-pressed="true"]').filter({ hasText: label }).waitFor({ timeout: 3000 })
    if (await group.locator('button[aria-pressed="true"]').count() !== 1) throw new Error('More than one filter selected')
    const selected = await option.evaluate(button => {
      const style = getComputedStyle(button)
      const line = getComputedStyle(button, '::before')
      const box = button.getBoundingClientRect()
      return button.classList.contains('active') && Number(style.fontWeight) >= 700
        && line.height === '3px' && box.height >= 44 && box.width >= 44
    })
    if (!selected) throw new Error(`Selected styling did not update for ${label}`)
    await tab.getByText(expected, { exact: true }).first().waitFor({ timeout: 3000 })
  }

  // Reproduce the user journey: select a filter, then change tabs without refreshing.
  const filterRoutes = [
    ['competition', '赛事状态', '报名中', '报名中的赛事', 'play'],
    ['competition', '赛事状态', '进行中', '进行中的赛事', 'community'],
    ['competition', '赛事状态', '已结束', '已结束赛事', 'profile'],
    ['play', '约球状态', '可加入', '可加入的约球', 'community'],
    ['play', '约球状态', '已满', '已满的约球', 'profile'],
    ['play', '约球状态', '历史', '历史约球', 'competition'],
    ['community', '社区板块', '论坛', '近期讨论', 'profile'],
    ['community', '社区板块', '二手', '二手器材', 'competition'],
  ]
  for (const width of [375, 430, 1440]) {
    const filtered = await scenario(`filter then switch tabs at ${width}px`, '/', async tab => {
      for (const [source, group, label, expected, destination] of filterRoutes) {
        await open(tab, source)
        await selectFilter(tab, group, label, expected, width === 1440)
        await open(tab, destination)
      }
    }, width)
    if (filtered) throw new Error(`Filtering then navigating reloaded the document at ${width}px`)
  }

  await scenario('competition form selection keeps H5 renderer healthy', '/#/pages/competition/create', async tab => {
    for (const [groupName, label] of [['比赛性质', '日常赛'], ['赛制', '小组循环'], ['报名范围', '仅正式成员']]) {
      const group = tab.getByRole('group', { name: groupName, exact: true })
      await group.getByRole('button', { name: label, exact: true }).click()
      await group.locator('button[aria-pressed="true"]').filter({ hasText: label }).waitFor({ timeout: 3000 })
    }
  }, 375, '.form-page')
  await scenario('forum category selection keeps H5 renderer healthy', '/#/pages/forum/index', async tab => {
    await selectFilter(tab, '论坛分类', '技术讨论', '球友论坛')
    await selectFilter(tab, '论坛分类', '器材交换', '球友论坛')
  }, 375, '.forum-page')

  // Simulate route success that changes the address but does not mount the page.
  async function simulateStale(tab, freezeRelaunch) {
    await tab.evaluate(freeze => {
      const hashOnly = options => {
        history.replaceState(history.state, '', '#' + options.url)
        window.__h5TabRegressionHit = location.hash === '#/pages/play/index'
          && !!document.querySelector('.competition-home')?.getClientRects().length
        options.success?.()
      }
      window.uni.redirectTo = hashOnly
      if (freeze) window.uni.reLaunch = hashOnly
    }, freezeRelaunch)
    await tab.locator('.tabbar button[aria-label="约球"]').click()
    if (!await tab.evaluate(() => window.__h5TabRegressionHit)) throw new Error('Did not reproduce address/view mismatch')
    await tab.locator(view('play')).waitFor({ state: 'visible', timeout: 6000 })
    await tab.locator(view('competition')).waitFor({ state: 'hidden', timeout: 6000 })
  }

  const stale = await scenario('hash changed, original view still visible', '/#/', tab => simulateStale(tab, false))
  if (stale) throw new Error('The in-app recovery should fix one failed router transition')

  const frozen = await scenario('both router methods report completion without rendering', '/#/', tab => simulateStale(tab, true))
  if (!frozen) throw new Error('The browser fallback did not run for a completely stuck router')

  return results
}
