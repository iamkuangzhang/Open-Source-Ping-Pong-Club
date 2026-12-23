const { chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright')
const assert = require('node:assert/strict')
const { randomBytes, randomInt } = require('node:crypto')
const { spawn } = require('node:child_process')
const fs = require('node:fs')
const { resolve } = require('node:path')

fs.mkdirSync('.localrun',{recursive:true})

const suffix = randomBytes(4).toString('hex')
const schema='auth_browser_qa_'+suffix
const qaJar = resolve('.localrun', `${schema}.jar`)
const fromFile = Object.fromEntries(fs.readFileSync('backend/.env.local','utf8').trim().split(/\r?\n/).filter(s=>s && !s.startsWith('#')).map(line => {
  const split=line.indexOf('='); return [line.slice(0,split),line.slice(split+1)]
}))
const datasource=new URL(fromFile.SPRING_DATASOURCE_URL.replace(/^jdbc:/,''))
assert(['127.0.0.1','localhost'].includes(datasource.hostname) && datasource.pathname==='/opensource_pingpong_dev' && !datasource.search,'expected the local development database')
const base='http://127.0.0.1:15176/#/pages/'
const password='Test-'+randomBytes(12).toString('hex')
const label=(p,s)=>p.getByText(s,{exact:true}).filter({visible:true}).first()
const field=(p,s)=>p.locator(`[aria-label="${s}"] input:visible`).first()
const go=(p,s)=>p.goto(base+s)
const wait=(p,s)=>label(p,s).waitFor()
const click=(p,s)=>label(p,s).click()
const tab=(p,s)=>p.locator('.tabbar:visible').getByRole('button',{name:s,exact:true}).click()
async function switchOrganization(p) {
  if (!await p.locator('.profile-home:visible').count()) await tab(p,'我的')
  await p.locator('.org-switch:visible').click()
}
async function expectRole(p, role) {
  await p.locator('.competition-home:visible').waitFor()
  await tab(p,'我的')
  const nickname=p.locator('.profile-card .profile-name:visible').filter({hasText:'验收'})
  await nickname.waitFor()
  if (role === '成员') {
    await wait(p,'成员身份卡')
    assert.equal(await label(p,'管理中心').count(),0)
  }
  const name=(await nickname.innerText()).trim()
  await p.locator('.organization-context:visible').click()
  const myRow=p.locator('.org-summary.org-item:visible').filter({has:p.getByText(name,{exact:true})})
  await myRow.getByText(role,{exact:true}).waitFor()
  await go(p,'competition/index')
  await p.locator('.competition-home:visible').waitFor()
}
const area=(p,s)=>p.locator(`[aria-label="${s}"] textarea:visible, textarea[aria-label="${s}"]:visible`).first()
const submit=(p,s)=>p.locator('uni-button:visible,button:visible').filter({hasText:s}).filter({visible:true}).last().click()
async function manage(p) {
  await tab(p,'我的');await click(p,'管理中心')
  await p.locator('.admin-row:visible').filter({hasText:'组织与成员'}).click()
  await p.getByText(/组织成员（/).filter({visible:true}).first().waitFor()
}
const delay=ms=>new Promise(resolve=>setTimeout(resolve,ms))
const phone=()=>String(13900000000+randomInt(100000000))
async function register(page,nickname,phoneNumber) {
  await go(page,'auth/register')
  await field(page,'手机号').fill(phoneNumber)
  assert.equal(await page.getByText('获取验证码',{exact:true}).count(),0)
  assert.equal(await field(page,'短信验证码').count(),0)
  await field(page,'昵称').fill(nickname)
  await field(page,'密码').fill(password)
  await field(page,'确认密码').fill(password)
  await click(page,'注册')
  await page.locator('.choice-create:visible').waitFor()
  assert.equal(await page.locator('.tabbar:visible').count(),0)
}
;(async()=>{
  let browser, server, page, stage='boot'
  const findings=[]
  try {
    assert(!(await fetch('http://127.0.0.1:18080/actuator/health').then(()=>true).catch(()=>false)),'QA backend port must be free')
    const log=fs.openSync('.localrun/org-journeys-server.log','w')
    fs.copyFileSync(resolve('backend/target/backend-1.0.0.jar'),qaJar)
    server=spawn('java',['-jar',qaJar], {cwd:resolve('backend'),windowsHide:true,stdio:['ignore',log,log],env:{
      ...process.env,...fromFile,
      SERVER_PORT:'18080',SERVER_ADDRESS:'127.0.0.1',SPRING_FLYWAY_SCHEMAS:schema,SPRING_FLYWAY_DEFAULT_SCHEMA:schema,
      SPRING_DATASOURCE_URL:fromFile.SPRING_DATASOURCE_URL+(fromFile.SPRING_DATASOURCE_URL.includes('?')?'&':'?')+'currentSchema='+schema,
      SPRING_DATA_REDIS_DATABASE:'13',APP_AUTH_CODE_RELAY_URL:'',APP_AUTH_CODE_RELAY_TOKEN:'',APP_AUTH_SMS_SECRET_ID:'',APP_AUTH_SMS_SECRET_KEY:''
    }})
    fs.closeSync(log)
    for(let i=0;i<125;i++) {
      if(await fetch('http://127.0.0.1:18080/actuator/health').then(r=>r.ok).catch(()=>false))break
      if(i===124 || server.exitCode!==null)throw Error('test backend did not start; see .localrun/org-journeys-server.log')
      await delay(400)
    }
    browser=await chromium.launch({channel:'chrome',headless:true})
    const owner=await browser.newPage({viewport:{width:375,height:844}}), guest=await browser.newPage({viewport:{width:375,height:844}}), third=await browser.newPage({viewport:{width:375,height:844}})
    const offsiteOrigins=new Set()
    for(const p of [owner,guest,third]) {
      p.setDefaultTimeout(10000)
      p.on('request', request => {
        const url=new URL(request.url())
        if (/^https?:$/.test(url.protocol) && url.origin !== 'http://127.0.0.1:15176') offsiteOrigins.add(url.origin)
      })
    }
    stage='unauthenticated route';page=third;await go(third,'play/index');await wait(third,'登录开源乓协');assert.equal(await third.locator('.tabbar:visible').count(),0)
    stage='register owner';page=owner
    const ownerPhone=phone(),guestPhone=phone()
    await register(owner,'验收会长 '+suffix,ownerPhone)
    stage='create organization'
    await owner.locator('.choice-create:visible').click()
    await field(owner,'组织名称').fill('真实操作测试球友会 '+suffix)
    await owner.getByLabel('选择省份',{exact:true}).selectOption({label:'四川省'})
    await owner.getByLabel('选择城市',{exact:true}).selectOption({label:'成都市'})
    await click(owner,'免费创建组织');await wait(owner,'创建赛事');await wait(owner,'暂无赛事安排')
    stage='competition list network failure does not take down the rest of the page'
    const listRoute='**/api/v1/competitions'
    const unavailable=route=>route.fulfill({ status:503, json:{success:false,code:'TEST_UNAVAILABLE',message:'QA network interruption'} })
    await owner.route(listRoute,unavailable)
    await owner.reload()
    await wait(owner,'暂时无法加载赛事');await wait(owner,'我的积分');await wait(owner,'积分榜');await wait(owner,'暂无公告')
    await owner.unroute(listRoute,unavailable)
    await owner.getByRole('button',{name:'重试',exact:true}).filter({visible:true}).press('Enter')
    await wait(owner,'暂无赛事安排')
    stage='organization identity belongs to profile only'
    await click(owner,'报名中');await owner.getByRole('button',{name:'报名中',exact:true,pressed:true}).waitFor()
    for (const [section,pageRoot] of [['比赛','.competition-home'],['约球','.play-home'],['社区','.community-home']]) {
      if (section !== '比赛') await tab(owner,section)
      await owner.locator(pageRoot+':visible').waitFor()
      assert.equal(await owner.locator('.organization-context:visible,.org-switch:visible').count(),0)
      if (section === '约球') {
        await click(owner,'可加入');await owner.getByRole('button',{name:'可加入',exact:true,pressed:true}).waitFor()
      } else if (section === '社区') {
        await click(owner,'二手');await owner.getByRole('button',{name:'二手',exact:true,pressed:true}).waitFor()
      }
    }
    await tab(owner,'我的')
    const menu=owner.locator('.organization-menu:visible')
    const currentRow=menu.locator('.organization-context')
    await currentRow.getByText('当前组织',{exact:true}).waitFor()
    assert.equal((await currentRow.innerText()).trim(),'当前组织')
    await menu.locator('.org-switch').filter({hasText:'切换组织'}).waitFor()
    assert.equal(await owner.locator('.profile-card .organization-context').count(),0)
    for (const width of [320,390,768,1440]) {
      await owner.setViewportSize({width,height:844})
      const row=owner.locator('.organization-context')
      assert(await row.evaluate(el=>el.scrollWidth <= el.clientWidth+1 && el.getBoundingClientRect().height >= 44))
      const [current, next] = await Promise.all([row.boundingBox(),menu.locator('.org-switch').boundingBox()])
      assert(Math.abs(current.height-next.height)<=1, 'current organization and switch rows must be the same height')
      if (width===320 || width===390 || width===1440) await owner.screenshot({path:'.localrun/profile-refined-'+width+'.png'})
    }
    await owner.setViewportSize({width:390,height:844})
    await menu.locator('.organization-context').click()
    await owner.getByText(/组织成员（/).filter({visible:true}).first().waitFor()
    await go(owner,'profile/index')
    stage='register and join';page=guest
    await register(guest,'验收球友 '+suffix,guestPhone)
    if(!(await label(guest,'手机与邮箱').count()))findings.push('无组织用户找不到账号设置')
    else { await click(guest,'手机与邮箱');await guest.getByText(/手机号：/).filter({visible:true}).first().waitFor();await guest.getByRole('button',{name:'返回',exact:true}).filter({visible:true}).click() }
    await guest.locator('.choice-join:visible').click()
    await Promise.all([guest.waitForResponse(r=>r.url().includes('/api/v1/organizations?q=')),click(guest,'搜索')]);await delay(100)
    if(!(await guest.locator('.org-results:visible').count()))findings.push('空关键词搜索虽请求成功却无反馈')
    await field(guest,'名称或地区').fill('四川 成都')
    const [citySearch]=await Promise.all([guest.waitForResponse(r=>r.url().includes('/api/v1/organizations?q=')),click(guest,'搜索')])
    if(!(await citySearch.json()).data.items.some(org=>org.name.includes(suffix)))findings.push('已知省份和城市组合不能找到组织')
    await field(guest,'名称或地区').fill('真实操作测试球友会 '+suffix)
    await click(guest,'搜索');await guest.locator('.org-row:visible').filter({hasText:suffix}).click()
    let guestRealName='张球友'
    await field(guest,'真实姓名').fill(guestRealName); await guest.screenshot({path:'.localrun/short-join-mobile.png'})
    await click(guest,'提交入会申请');await wait(guest,'等待审核')
    if(!(await label(guest,'撤回申请').count()))findings.push('普通申请人提交后不能撤回或修正内容')
    else {
      await wait(guest,'提交姓名：张球友')
      await click(guest,'撤回申请');await click(guest,'确定');await wait(guest,'已撤回申请，可以修改后重新提交。')
      assert.equal(await field(guest,'真实姓名').inputValue(),'张球友')
      guestRealName='张球友（已更正）'
      await field(guest,'真实姓名').fill(guestRealName)
      await click(guest,'提交入会申请');await wait(guest,'等待审核')
    }
    await guest.getByRole('button',{name:'返回',exact:true}).filter({visible:true}).click();await wait(guest,'搜索组织')
    await label(guest,'我的申请').waitFor({timeout:3500}).catch(()=>findings.push('从详情返回搜索后，看不见我的申请入口'))
    await guest.locator('.org-row:visible').filter({hasText:suffix}).first().click();await wait(guest,'等待审核')
    stage='review';page=owner
    await manage(owner)
    await wait(owner,'真实姓名：'+guestRealName);await click(owner,'通过');await click(owner,'确定');await wait(owner,'入会申请（0）')
    stage='follow approved request';page=guest
    await click(guest,'查看审核结果');await click(guest,'进入组织');await expectRole(guest,'成员')
    stage='login';await go(guest,'auth/login')
    await field(guest,'手机号或邮箱').fill(guestPhone);await field(guest,'密码').fill(password);await click(guest,'登录')
    await expectRole(guest,'成员')
    stage='second organization and switch';
    await switchOrganization(guest)
    await click(guest,'免费创建组织');await field(guest,'组织名称').fill('第二组织 '+suffix)
    await guest.getByLabel('选择省份',{exact:true}).selectOption({label:'重庆市'})
    const createRoute='**/api/v1/organizations'
    const loseCreateResponse=async route=>{
      if(route.request().method()!=='POST'){await route.continue();return}
      const saved=await route.fetch()
      assert(saved.ok(),'the first attempt must have reached the server')
      await route.abort('failed')
    }
    await guest.route(createRoute,loseCreateResponse)
    await click(guest,'免费创建组织');await guest.getByRole('alert').filter({visible:true}).first().waitFor()
    await guest.unroute(createRoute,loseCreateResponse)
    await click(guest,'免费创建组织');await expectRole(guest,'会长')
    await switchOrganization(guest)
    await guest.locator('.org-row:visible').filter({hasText:'第二组织 '+suffix}).first().waitFor()
    if(await guest.locator('.org-row:visible').filter({hasText:'第二组织 '+suffix}).count()!==1)findings.push('创建已成功但响应中断，重试会新增同名组织')
    await guest.locator('.org-row:visible').filter({hasText:'真实操作测试球友会 '+suffix}).click()
    await expectRole(guest,'成员')
    stage='new organization profile and member QR';page=owner
    await go(owner,'competition/index');await tab(owner,'我的')
    await click(owner,'编辑资料')
    await field(owner,'昵称').waitFor()
    for (const legacyField of ['真实姓名','学院','专业','年级','学号']) assert.equal(await label(owner,legacyField).count(),0)
    const profilePut=r=>r.url().endsWith('/api/v1/users/me') && r.request().method()==='PUT'
    const bio='隔离浏览器验收：单打练习'
    await field(owner,'昵称').fill('验收球友 '+suffix)
    const [duplicate]=await Promise.all([owner.waitForResponse(profilePut),click(owner,'保存资料')])
    assert.equal(duplicate.status(),409)
    assert.equal((await duplicate.json()).code,'AUTH_NICKNAME_EXISTS')
    await wait(owner,'这个昵称已被使用，请换一个')
    const updatedName='验收会长 '+suffix+' 改名'
    await field(owner,'昵称').fill(updatedName)
    await area(owner,'个人简介').fill(bio)
    const [profile]=await Promise.all([owner.waitForResponse(profilePut),click(owner,'保存资料')])
    assert.equal(profile.status(),200)
    assert.deepEqual(profile.request().postDataJSON(),{nickname:updatedName,bio})
    await wait(owner,updatedName)
    await wait(owner,'成员身份卡')
    await click(owner,'编辑资料')
    assert.equal(await field(owner,'昵称').inputValue(),updatedName)
    assert.equal(await area(owner,'个人简介').inputValue(),bio)
    owner.on('pageerror', error => console.error('H5 profile browser error:',error.message))
    const [chooser]=await Promise.all([owner.waitForEvent('filechooser'),owner.locator('.avatar-picker:visible').click()])
    await chooser.setFiles({name:'avatar.png',mimeType:'image/png',buffer:Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/O9UAAAAASUVORK5CYII=','base64')})
    await wait(owner,'已选新头像，保存资料后生效')
    const [upload]=await Promise.all([owner.waitForResponse(r=>r.url().endsWith('/api/v1/users/me/with-avatar') && r.request().method()==='POST'),click(owner,'保存资料')])
    assert.equal(upload.status(),200)
    const savedProfile=(await upload.json()).data
    assert.equal(savedProfile.nickname,updatedName);assert.equal(savedProfile.bio,bio);assert.match(savedProfile.avatarUrl,/^\/public\/avatars\//)
    await wait(owner,'成员身份卡')
    if (process.argv.includes('--profile-only')) {
      await click(owner,'编辑资料')
      await field(owner,'昵称').waitFor()
      assert.equal(await area(owner,'个人简介').inputValue(),bio)
      await owner.waitForFunction(()=>Array.from(document.querySelectorAll('.avatar-picker .avatar:not(.default) img')).some(img=>img.complete && img.naturalWidth>0))
      await owner.screenshot({path:'.localrun/profile-edit-390.png'})
      assert.deepEqual(findings,[])
      console.log('H5 PASS: edit from My Profile; no school fields; duplicate nickname rejected; text and album edits persist in PostgreSQL')
      return
    }
    assert.equal(await owner.locator('.profile-card:visible').getByText(/OSC-[A-Z0-9]+/).count(),0)
    const [qr]=await Promise.all([owner.waitForResponse(r=>r.url().endsWith('/membership/me/qr')),click(owner,'成员身份卡')])
    assert.equal(qr.status(),200)
    await owner.locator('.member-number:visible').filter({hasText:/^成员编号：OSC-[A-Z0-9]+$/}).waitFor()
    const qrInfo=(await qr.json()).data
    assert.equal(qrInfo.expiresIn,60)
    await go(owner,'membership/verify?token='+encodeURIComponent(qrInfo.token));await wait(owner,'成员身份有效')

    stage='new organization play publish, join, and leave'
    await go(owner,'competition/index');await tab(owner,'约球');await wait(owner,'暂无约球');await click(owner,'发起约球')
    const meetTitle='组织内约球 '+suffix
    await field(owner,'标题').fill(meetTitle);await field(owner,'地点').fill('球馆 2 号台')
    await field(owner,'联系方式').fill('测试：现场集合')
    const [meet]=await Promise.all([owner.waitForResponse(r=>r.url().endsWith('/api/v1/play-posts')&&r.request().method()==='POST'),click(owner,'发布约球')])
    assert.equal(meet.status(),200)
    const meetId=(await meet.json()).data.id
    page=guest;await tab(guest,'约球');await click(guest,meetTitle)
    await click(guest,'加入约球');await wait(guest,'已加入约球')
    await click(guest,'退出约球')
    await guest.locator('.uni-modal:visible').getByText('退出约球',{exact:true}).click()
    await wait(guest,'已退出约球')

    stage='publish a real announcement, market listing and forum thread';page=owner
    await go(owner,'profile/index');await click(owner,'管理中心');await click(owner,'公告管理');await click(owner,'新建公告')
    const annTitle='组内公告 '+suffix
    await field(owner,'公告标题').fill(annTitle);await area(owner,'公告正文').fill('明晚安排正常。')
    await submit(owner,'发布公告');await wait(owner,'公告已发布')
    await go(owner,'competition/index');await tab(owner,'社区');await wait(owner,annTitle)
    await click(owner,'二手');await click(owner,'发布二手')
    const marketTitle='组内闲置底板 '+suffix
    await field(owner,'物品名称').fill(marketTitle);await area(owner,'物品说明').fill('球馆面交，测试器材。')
    await field(owner,'联系方式').fill('测试：组内联系')
    const [market]=await Promise.all([owner.waitForResponse(r=>r.url().endsWith('/api/v1/market-posts')&&r.request().method()==='POST'),click(owner,'发布二手信息')])
    assert.equal(market.status(),200)
    await wait(owner,marketTitle)
    await click(owner,'论坛');await click(owner,'查看论坛')
    await owner.locator('.state-action:visible').filter({hasText:'去发帖'}).click()
    const threadTitle='组内训练交流 '+suffix
    await field(owner,'帖子标题').fill(threadTitle);await area(owner,'帖子正文').fill('一起来练习接发球。')
    const [thread]=await Promise.all([owner.waitForResponse(r=>r.url().endsWith('/api/v1/forum/posts')&&r.request().method()==='POST'),submit(owner,'发布帖子')])
    assert.equal(thread.status(),200)
    page=guest;await go(guest,'community/index');await wait(guest,annTitle)
    await click(guest,'二手');await wait(guest,marketTitle)
    await click(guest,'论坛');await click(guest,threadTitle)
    await field(guest,'评论内容').fill('测试评论：可以一起练。')
    await click(guest,'发送');await wait(guest,'测试评论：可以一起练。')

    stage='community and QR remain isolated after switching'
    await go(guest,'competition/index');await switchOrganization(guest)
    await guest.locator('.org-row:visible').filter({hasText:'第二组织 '+suffix}).first().click()
    await expectRole(guest,'会长');await tab(guest,'社区')
    await wait(guest,'暂无公告');assert.equal(await label(guest,annTitle).count(),0)
    await click(guest,'二手');assert.equal(await label(guest,marketTitle).count(),0)
    await tab(guest,'约球');await wait(guest,'暂无约球')
    const [crossPlay]=await Promise.all([guest.waitForResponse(r=>r.url().endsWith('/api/v1/play-posts/'+meetId)),go(guest,'play/detail?id='+meetId)])
    assert.equal(crossPlay.status(),404)
    await go(guest,'membership/verify?token='+encodeURIComponent(qrInfo.token))
    await wait(guest,'身份码已过期，或不属于当前组织。请核对组织后重试。')
    await go(guest,'competition/index');await switchOrganization(guest)
    await guest.locator('.org-row:visible').filter({hasText:'真实操作测试球友会 '+suffix}).click()
    await expectRole(guest,'成员')
    stage='new organization tournament create';page=owner
    await wait(guest,'暂无赛事安排')
    const viewerUrl=guest.url()
    await go(owner,'entry/index');await click(owner,'创建赛事')
    const title='组织验收积分赛 '+suffix
    await field(owner,'比赛名称').fill(title)
    await field(owner,'地点').fill('组织专用测试球台')
    const yesterday = new Date(Date.now() + 8*3600000 - 86400000).toISOString().slice(0,10)
    await owner.getByLabel('报名开始日期',{exact:true}).fill(yesterday)
    const [saved]=await Promise.all([owner.waitForResponse(r=>r.request().method()==='POST' && r.url().endsWith('/api/v1/admin/competitions')),click(owner,'保存草稿')])
    assert.equal(saved.status(),200)
    const competition=(await saved.json()).data.id
    const [published]=await Promise.all([owner.waitForResponse(r=>r.url().endsWith('/publish')),click(owner,'发布赛事')])
    assert.equal(published.status(),200)
    stage='two browser users register for the same event'
    await go(owner,'competition/detail?id='+competition)
    await click(owner,'立即报名');await wait(owner,'报名已通过')
    page=guest
    await label(guest,title).waitFor({timeout:20000})
    assert.equal(guest.url(),viewerUrl,'newly published competition must appear without reloading or navigating')
    await click(guest,'报名中')
    await guest.getByRole('button',{name:'报名中',exact:true,pressed:true}).waitFor()
    await click(guest,title)
    await click(guest,'立即报名');await wait(guest,'报名已通过')
    stage='organizer generates schedule and starts';page=owner
    await click(owner,'赛事管理')
    await click(owner,'关闭报名')
    await click(owner,'预览编排')
    await click(owner,'确认编排并生成赛程');await click(owner,'确认编排')
    await owner.getByText(/预览与确认结果一致/).filter({visible:true}).first().waitFor()
    await go(owner,'competition/manage?id='+competition)
    const [started]=await Promise.all([owner.waitForResponse(r=>r.url().endsWith('/start')),click(owner,'提前开赛')])
    assert.equal(started.status(),200)
    stage='participant reports the final score';page=guest
    await go(guest,'competition/detail?id='+competition)
    await click(guest,'填写比分')
    await field(guest,'我赢局数').fill('3');await field(guest,'对手赢局数').fill('0')
    await click(guest,'确认比赛结果')
    const [scored]=await Promise.all([guest.waitForResponse(r=>r.url().endsWith('/score')),click(guest,'保存比分')])
    assert.equal(scored.status(),200)
    stage='organizer confirms the rating settlement';page=owner
    // Keep the organizer on the same page while a different browser submits the score.
    await label(owner,'核对积分').waitFor({timeout:15000})
    await click(owner,'核对积分')
    await click(owner,'确认结算并完成赛事');await click(owner,'确认结算')
    await wait(owner,'赛事已完成，实际变动可在积分记录中核对。')
    stage='settlement notification can be read and belongs to the current organization';page=guest
    await go(guest,'competition/index')
    await guest.getByRole('button',{name:'通知中心',exact:true}).filter({visible:true}).click()
    await wait(guest,'赛事结果已确认')
    await guest.getByRole('button',{name:'全部标为已读',exact:true}).filter({visible:true}).click()
    await wait(guest,'没有未读通知')
    await guest.reload()
    await wait(guest,'没有未读通知')
    stage='switch organizations and verify separate histories';page=guest
    await go(guest,'competition/index')
    await wait(guest,'1408');await click(guest,'我的积分')
    await wait(guest,'+8')
    await go(guest,'competition/index')
    await switchOrganization(guest)
    await guest.locator('.org-row:visible').filter({hasText:'第二组织 '+suffix}).first().click()
    await expectRole(guest,'会长');await wait(guest,'暂无赛事安排');await wait(guest,'1400')
    assert.equal(await label(guest,title).count(),0)
    await guest.getByRole('button',{name:'通知中心',exact:true}).filter({visible:true}).click()
    await wait(guest,'暂无通知')
    assert.equal(await label(guest,'赛事结果已确认').count(),0)
    const [crossOrg]=await Promise.all([
      guest.waitForResponse(r=>r.url().endsWith('/api/v1/competitions/'+competition)),
      go(guest,'competition/detail?id='+competition)
    ])
    assert.equal(crossOrg.status(),404)
    await go(guest,'competition/index');await switchOrganization(guest)
    await guest.locator('.org-row:visible').filter({hasText:'真实操作测试球友会 '+suffix}).click()
    await wait(guest,'1408')
    stage='administration';page=owner
    await go(owner,'competition/index');await manage(owner)
    await owner.getByLabel('管理 验收球友 '+suffix,{exact:true}).filter({visible:true}).click();await click(owner,'设为管理员');await click(owner,'确定');await wait(owner,'职务已调整。')
    await go(guest,'entry/index');await expectRole(guest,'管理员');await manage(guest)
    await register(third,'验收新成员 '+suffix,phone());await third.locator('.choice-join:visible').click();await field(third,'名称或地区').fill('真实操作测试球友会 '+suffix)
    await click(third,'搜索');await third.locator('.org-row:visible').filter({hasText:suffix}).first().click();await field(third,'真实姓名').fill('候选球友');await click(third,'提交入会申请');await wait(third,'等待审核')
    await owner.reload();await wait(owner,'真实姓名：候选球友');await click(owner,'拒绝');await click(owner,'确定');await wait(owner,'入会申请（0）')
    await click(third,'查看审核结果');await wait(third,'上次申请未通过，你可以重新申请。');await field(third,'真实姓名').fill('候选球友');await click(third,'提交入会申请');await wait(third,'等待审核')
    await owner.reload();await wait(owner,'真实姓名：候选球友');await guest.reload();await wait(guest,'真实姓名：候选球友')
    await click(guest,'通过');await click(guest,'确定');await wait(guest,'入会申请（0）')
    await click(owner,'拒绝');await click(owner,'确定');await wait(owner,'这条申请已处理')
    if(await label(owner,'真实姓名：候选球友').count())findings.push('另一管理员已审核，当前页面仍留着过期审批按钮')
    stage='two-party transfer and departure';
    await owner.getByLabel('管理 验收球友 '+suffix,{exact:true}).filter({visible:true}).click();await click(owner,'移交会长');await click(owner,'确定');await wait(owner,'邀请已发出，等待对方确认。')
    page=guest;await guest.reload();await click(guest,'接受移交');await click(guest,'确定');await wait(guest,'已接任会长。')
    await go(guest,'entry/index');await expectRole(guest,'会长')
    page=owner;await go(owner,'entry/index');await expectRole(owner,'管理员');await manage(owner)
    await click(owner,'退出组织');await click(owner,'确定');await wait(owner,'已退出组织。')
    assert.equal(await owner.getByText(/组织成员（/).filter({visible:true}).count(),0)
    await go(owner,'entry/index');await wait(owner,'找到你的球友')
    for(const width of [320,375,414,768,1024,1440]) {
      await guest.setViewportSize({width,height:880}); await go(guest,'auth/login'); await field(guest,'手机号或邮箱').waitFor()
      assert(await guest.locator('.auth-form:visible').evaluate(node=>node.clientWidth+1>=node.scrollWidth))
    }
    console.log('Observed issues: '+JSON.stringify(findings))
    assert.deepEqual(findings,[])
    assert.deepEqual([...offsiteOrigins],[], 'these synthetic H5 flows should not send requests to an external service')
    console.log('H5 PASS: three accounts, two organizations, membership and transfer, profile and QR, play create/join/leave, announcements, market and forum, rated competition, and cross-organization isolation, 320–1440px')
  } catch(e) {
    console.error(stage,e.message)
    if(page) await page.screenshot({path:'.localrun/org-journeys-failed.png'})
    process.exitCode=1
  } finally {
    if(browser) await browser.close()
    if(server && server.exitCode===null) {
      const exited= new Promise(resolve=>server.once('exit',resolve))
      server.kill()
      await exited
    }
    fs.rmSync(qaJar,{force:true})
  }
})()
