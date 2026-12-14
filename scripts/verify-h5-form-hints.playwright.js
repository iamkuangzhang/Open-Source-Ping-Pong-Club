// Playwright browser_run_code snippet. Reads and writes are isolated from the real database.
async page => {
  const root = 'http://127.0.0.1:5176'
  const browser = page.context().browser()
  const user = { id: '11111111-1111-4111-8111-111111111111', account: 'qa_form', nickname: '验收球友' }
  const assert = (condition, message) => { if (!condition) throw Error(message) }
  const results = []

  async function scenario(route, expected, run, width = 390) {
    const ctx = await browser.newContext({ viewport: { width, height: 844 } })
    try {
      await ctx.addInitScript(() => localStorage.setItem('accessToken', JSON.stringify({ type: 'string', data: 'isolated-hints-qa' })))
      await ctx.route('**/api/v1/**', request => {
        const path = new URL(request.request().url()).pathname
        const data = path.endsWith('/users/me') ? user
          : path.endsWith('/membership/me/access') ? { roles: [], permissions: [], membership: null }
            : path.endsWith('/membership/applications/me') ? null : []
        return request.fulfill({ json: { success: true, data } })
      })
      const tab = await ctx.newPage()
      await tab.goto(root + '/#' + route, { waitUntil: 'domcontentloaded', timeout: 10000 })
      if (run?.before) await run.before(tab)
      for (const hint of expected) {
        const element = tab.locator('.form-placeholder:visible').filter({ hasText: hint })
        await element.first().waitFor({ timeout: 6500 })
        assert(await element.first().evaluate(el => getComputedStyle(el).color) === 'rgb(104, 115, 110)', 'Unexpected hint color: ' + hint)
      }
      assert(await tab.evaluate(() => document.documentElement.scrollWidth <= innerWidth), 'Form spills horizontally: ' + route)
      if (run?.after) await run.after(tab)
      results.push(route)
    } finally { await ctx.close() }
  }

  await scenario('/pages/profile/edit', ['输入你的真实姓名', '例如：计算机学院', '例如：软件工程', '例如：2026 级', '例如：周末常练球'], {
    after: async tab => {
      await tab.getByText('从相册选择头像', { exact: true }).waitFor()
      assert(!(await tab.getByText('头像链接（选填）', { exact: true }).count()), 'The URL field should not be shown')
      const textboxes = tab.locator('.edit-page input:visible')
      const nickname = textboxes.first()
      assert(await nickname.inputValue() === user.nickname, 'Existing profile data was replaced by a hint')
      assert(await textboxes.nth(1).inputValue() === '', 'Hint is a real form value')
      assert(await nickname.evaluate(el => getComputedStyle(el).color) !== 'rgb(104, 115, 110)', 'Saved nickname uses hint color')
      await textboxes.nth(1).fill('验收姓名')
      assert(!(await tab.getByText('输入你的真实姓名', { exact: true }).isVisible()), 'Hint remained on a filled field')
      await textboxes.nth(1).press('ControlOrMeta+a')
      await textboxes.nth(1).press('Backspace')
      await tab.locator('.form-placeholder:visible').filter({ hasText: '输入你的真实姓名' }).waitFor({ timeout: 5000 })
      const save = tab.waitForRequest(r => r.method() === 'PUT' && r.url().endsWith('/users/me'))
      await tab.getByText('保存资料', { exact: true }).click()
      const values = (await save).postDataJSON()
      assert(values.nickname === user.nickname && values.realName === '' && values.college === ''
        && values.bio === '' && !('avatarUrl' in values), 'Text-only save should preserve the avatar and existing nickname')
    }
  }, 320)
  await scenario('/pages/membership/apply', ['输入完整学号', '例如：计算机学院', '输入常用手机号'])
  await scenario('/pages/play/create', ['例如：周五晚体育馆单打练习', '输入手机号或其他联系方式'])
  await scenario('/pages/competition/create', ['例如：2026 秋季积分赛', '例如：体育馆三楼'])
  await scenario('/pages/community/market-create', ['例如：VIS 底板', '说明使用情况、瑕疵和可面交地点'])
  await scenario('/pages/admin/announcements', ['例如：周末场地调整通知', '写明时间、地点和需要球友注意的事项'], {
    before: async tab => tab.getByText('新建公告', { exact: true }).click({ timeout: 6500 })
  })
  await scenario('/pages/profile/settings', ['输入当前密码', '至少 8 位', '再次输入新密码'], {
    before: async tab => tab.locator('.settings-row').filter({ hasText: '修改密码' }).click({ timeout: 6500 })
  })
  return results
}
