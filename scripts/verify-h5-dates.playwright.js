// Playwright browser_run_code snippet. All form submissions are intercepted.
async page => {
  const root = 'http://127.0.0.1:5176'
  const id = '11111111-1111-4111-8111-111111111111'
  const fixedNow = new Date('2026-12-07T15:58:00Z')
  const browser = page.context().browser()
  const results = []
  const assert = (value, message) => { if (!value) throw Error(message) }
  const exact = (tab, value) => tab.getByText(value, { exact: true }).first()

  async function chooseDate(input, value) {
    await input.fill(value)
    await input.blur()
    assert(await input.inputValue() === value, 'Native date did not keep the selection')
  }

  async function scenario(name, width, route, run) {
    const ctx = await browser.newContext({ viewport: { width, height: 844 }, timezoneId: 'America/Los_Angeles' })
    const mutations = []
    try {
      await ctx.addInitScript(() => {
        Object.defineProperty(navigator, 'platform', { get: () => 'Win32' })
        localStorage.setItem('accessToken', JSON.stringify({ type: 'string', data: 'isolated-date-ui-test' }))
      })
      await ctx.route('**/api/v1/**', request => {
        const r = request.request()
        const path = new URL(r.url()).pathname
        let data = []
        if (r.method() !== 'GET') { mutations.push({ path, payload: r.postDataJSON() }); data = { id } }
        else if (path.endsWith('/membership/me/access')) data = { roles: ['PRESIDENT'], permissions: ['COMPETITION_MANAGE'], membership: null }
        else if (path.endsWith('/matches/' + id)) data = {
          id, version: 1, round_number: 1, match_number: 1, best_of: 3, status: 'READY', competition_status: 'READY',
          scheduled_at: '2026-12-08T13:10:00Z', table_number: '验收球台'
        }
        return request.fulfill({ json: { success: true, data } })
      })
      const tab = await ctx.newPage()
      await tab.clock.setFixedTime(fixedNow)
      await tab.goto(root + '/#' + route, { waitUntil: 'domcontentloaded', timeout: 10000 })
      await run(tab, mutations)
      results.push({ name, pass: true })
    } finally { await ctx.close() }
  }

  await scenario('Windows H5 play date, missing day, past time and correct payload', 1440, '/pages/play/create', async (tab, mutations) => {
    const date = tab.getByLabel('开始时间日期', { exact: true })
    assert(await date.inputValue() === '2026-12-08', 'Default date is missing')
    await chooseDate(date, '2026-12-19')
    await chooseDate(date, '2027-01-04')
    const inputs = tab.locator('.form-page .field .input input:visible')
    await inputs.nth(0).fill('验收约球', { timeout: 5500 })
    await inputs.nth(1).fill('验收球台', { timeout: 5500 })
    await inputs.last().fill('仅测试夹具', { timeout: 5500 })
    await chooseDate(date, '')
    await exact(tab, '请选择完整、有效的日期。').waitFor({ timeout: 5500 })
    await exact(tab, '发布约球').click()
    assert(mutations.length === 0, 'Incomplete date was submitted')
    await chooseDate(date, '2026-12-07')
    await exact(tab, '发布约球').click()
    await exact(tab, '开始时间需晚于现在。').waitFor({ timeout: 5500 })
    assert(mutations.length === 0, 'Past meetup was submitted')
    await chooseDate(date, '2026-12-09')
    const submitted = tab.waitForRequest(r => r.method() === 'POST' && r.url().endsWith('/play-posts'))
    await exact(tab, '发布约球').click()
    assert((await submitted).postDataJSON().eventTime === '2026-12-09T11:00:00.000Z', 'Wrong meetup UTC timestamp')
  })

  await scenario('mobile H5 competition dates across Beijing midnight', 390, '/pages/competition/create', async tab => {
    const fields = tab.locator('.date-time-field')
    const text = await fields.first().innerText()
    assert(await tab.getByLabel('报名开始日期', { exact: true }).inputValue() === '2026-12-08'
      && text.includes('00:03'), 'Default date/time disagree near midnight')
    const start = tab.getByLabel('比赛开始日期', { exact: true })
    await chooseDate(tab.getByLabel('报名截止日期', { exact: true }), '2026-12-09')
    const inputs = tab.locator('.form-page .field .input input:visible')
    await inputs.first().fill('验收赛事', { timeout: 5500 })
    await inputs.last().fill('验收场地', { timeout: 5500 })
    await chooseDate(start, '2026-12-07')
    await exact(tab, '保存草稿').click()
    await exact(tab, '比赛开始时间不能早于报名截止时间。').waitFor({ timeout: 5500 })
    await chooseDate(start, '2026-12-10')
    const submitted = tab.waitForRequest(r => r.method() === 'POST' && r.url().endsWith('/admin/competitions'))
    await exact(tab, '保存草稿').click()
    const payload = (await submitted).postDataJSON()
    assert(payload.registrationStart === '2026-12-07T16:03:00.000Z' && payload.registrationEnd === '2026-12-09T09:00:00.000Z'
      && payload.startTime === '2026-12-10T11:00:00.000Z', 'Wrong competition UTC timestamps')
  })

  await scenario('match scheduling preserves day and time when saving', 390, '/pages/match/detail?id=' + id, async tab => {
    await exact(tab, '安排球台与时间').click({ timeout: 7000 })
    await chooseDate(tab.getByLabel('开打时间日期', { exact: true }), '2026-12-12')
    const submitted = tab.waitForRequest(r => r.method() === 'PUT' && r.url().endsWith('/schedule'))
    await exact(tab, '保存安排').click()
    assert((await submitted).postDataJSON().scheduledAt === '2026-12-12T13:10:00.000Z', 'Match schedule changed on save')
  })
  return results
}
