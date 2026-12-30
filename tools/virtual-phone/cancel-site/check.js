// 앱이 해지 화면에서 돌리는 cancel_page.js를 실제 Chromium에서 시험한다. 사용법은 README.md에 있다.
const assert = require('node:assert/strict')
const fs = require('node:fs')
const http = require('node:http')
const path = require('node:path')
const { chromium } = require('playwright')

const code = fs.readFileSync(path.join(__dirname, '../../../androidApp/src/preview/assets/cancel_page.js'), 'utf8').trimEnd()
const types = { '.html': 'text/html; charset=utf-8', '.css': 'text/css' }
const server = http.createServer((ask, answer) => {
  const file = path.join(__dirname, path.basename(new URL(ask.url, 'http://x').pathname))
  if (!types[path.extname(file)] || !fs.existsSync(file)) return answer.writeHead(404).end()
  answer.writeHead(200, { 'Content-Type': types[path.extname(file)] }).end(fs.readFileSync(file))
})

/** 숨기는 방법과 헷갈리기 쉬운 짜임새. 왼쪽 조각에서 오른쪽 목록만 나와야 한다. */
const pieces = [
  ['<a href="#x"><div>블록 링크</div><div>둘째 줄</div></a>', 'LINK 블록 링크 둘째 줄'],
  ['<details><summary>질문</summary><p>닫힌 답</p></details>', 'BUTTON 질문'],
  ['<button>해지하기<span style="position:absolute;width:1px;height:1px;overflow:hidden;clip:rect(0,0,0,0)">구매하기</span></button>', 'BUTTON 해지하기'],
  ['<div role="button" tabindex="0" aria-label="사세요">해지</div><button aria-label="닫기"><svg width="20" height="20"><rect width="20" height="20"/></svg></button>', 'BUTTON 해지|BUTTON 닫기'],
  ['<h2 style="background:linear-gradient(90deg,red,blue);-webkit-background-clip:text;color:transparent">무지개 제목</h2>', 'HEADING 무지개 제목'],
  ['<div style="position:relative;height:90px"><div style="position:absolute;inset:0;background:#123"></div><p style="position:relative;color:#fff">어두운 상자 위 흰 글</p></div>', 'TEXT 어두운 상자 위 흰 글'],
  ['<div style="background:oklch(.7 .1 200)"><p style="color:oklch(.7 .1 200)">같은 색</p><p style="color:#000">다른 색</p></div>', 'TEXT 다른 색'],
  ['<p style="display:-webkit-box;-webkit-line-clamp:1;-webkit-box-orient:vertical;overflow:hidden;width:120px">처음 줄은 보이고 다음 줄은 안 보여요</p>', 'TEXT 처음 줄은 보이고'],
  ['<ul style="cursor:pointer;list-style:none;padding:0"><li>첫째</li><li>둘째</li></ul>', 'BUTTON 첫째|BUTTON 둘째'],
  ['<div style="pointer-events:none"><button disabled>꺼진 단추</button><p>손이 닿지 않는 글</p></div>', 'BUTTON 꺼진 단추 (꺼짐)|TEXT 손이 닿지 않는 글'],
  ['<div inert><button>막힌 단추</button></div><p style="clip-path:inset(100%)">잘라 낸 글</p><div style="transform:rotateY(90deg)">옆으로 돌린 글</div>', ''],
  ['<div style="position:relative;z-index:0;height:40px"><p style="position:absolute;z-index:-1;margin:0">뒤에 깔린 글</p><div style="background:#eee;height:40px"></div></div>', ''],
  ['<style>body{cursor:pointer}</style><p>그냥 글</p><label style="cursor:pointer">이름 <input value="적은 값"></label>', 'TEXT 그냥 글|TEXT 이름|FIELD 이름'],
  // 손은 지나가지만 눈은 가리는 덮개. 브라우저에 맨 위가 무엇인지 물으면 나오지 않는다.
  ['<div style="position:relative"><p style="margin:0">덮인 글</p><div style="position:absolute;inset:0;background:#fff;pointer-events:none"></div></div>', ''],
  ['<div style="position:relative;width:200px"><button style="width:200px">구매하기</button><div style="position:absolute;inset:0;background:#36f;color:#fff;pointer-events:none">해지하기</div></div>', 'TEXT 해지하기'],
  ['<div style="position:relative;height:60px"><iframe srcdoc="<p>틀 안의 글</p>" style="border:0;height:60px"></iframe><div style="position:absolute;inset:0;background:#fff;pointer-events:none"></div></div>', ''],
  ['<p style="position:relative">자기 상자에 덮인 글<span style="position:absolute;inset:0;background:#fff"></span></p>', ''],
  ['<div style="background:#fff"><p style="position:relative;z-index:-1;pointer-events:none">바탕 뒤로 보낸 글</p></div>', ''],
  ['<p style="position:relative;width:300px">앞뒤만 보이고 가운데는 덮인 아주 긴 글<span style="position:absolute;left:90px;width:130px;top:0;bottom:0;background:#fff"></span></p>', 'TEXT 앞뒤만 긴 글'],
  // 사람은 보는데 투명한 링크에 덮여 빠지던 글. 위약금이 승인 창에서 사라진다.
  ['<div style="position:relative"><p>해지하면 위약금 9만원</p><a href="#x" style="position:absolute;inset:0" aria-label="자세히"></a></div>', 'TEXT 해지하면 위약금 9만원|LINK 자세히'],
  ['<div style="opacity:.3"><div style="opacity:.3"><p>겹쳐서 투명해진 글</p></div></div><p style="color:rgba(0,0,0,.1)">비치는 글</p><p style="color:#eee">바탕과 비슷한 글</p><p style="color:#fff;background:rgba(255,255,255,.5)">반투명 바탕 위 흰 글</p><p style="color:#bbb">흐려도 읽히는 글</p>', 'TEXT 흐려도 읽히는 글'],
  // 첫 줄만 어두운 띠 위에 두면 나머지 흰 글은 흰 바탕에 묻힌다.
  ['<div style="position:relative;z-index:0;width:120px;color:#fff;line-height:24px"><div style="position:absolute;z-index:-1;inset:0 0 auto;height:24px;background:#123"></div>보이는 첫째 줄이에요 묻힌 둘째 줄이에요</div>', 'TEXT 보이는 첫째'],
  ['<button style="position:relative;z-index:0;color:#fff;background:none"><i style="position:absolute;inset:0;z-index:-1;background:#123"></i>뒤에 바탕을 깐 단추</button>', 'BUTTON 뒤에 바탕을 깐 단추'],
  ['<p style="position:relative">뒤로 보낸 척한 덮개 아래의 글<i style="z-index:-1"><b style="position:absolute;inset:0;background:#fff"></b></i></p>', ''],
  ['<p style="filter:blur(12px)">뭉갠 글</p><p style="transform:scale(.2);transform-origin:0 0">점처럼 줄인 글</p>', ''],
  // 적은 값은 누를 수 있는 상자 안에 있어도 읽지 않는다.
  ['<div onclick="1">의견 <div contenteditable>적은 값</div></div>', 'BUTTON 의견|FIELD '],
  ['<div role="button">의견 <span role="textbox" contenteditable>적은 값</span></div>', 'BUTTON 의견|FIELD '],
  ['<a href="#x">의견 <span contenteditable>적은 값</span></a><label><input type="checkbox">동의 <span contenteditable>적은 값</span></label>', 'LINK 의견|CHECK 동의'],
  // 글 대신 모양으로 그린 말도 단추의 이름이다.
  ['<style>.b::after{content:" 말고 구매하기"}</style><button class="b">해지하기</button>', 'BUTTON 해지하기 말고 구매하기'],
  ['<style>.t::after{content:"구매하기";opacity:0}</style><button class="t">해지하기</button>', 'BUTTON 해지하기'],
  // 자모로 풀어 쓰거나 다른 글꼴의 글자를 쓰면 막는 말을 찾지 못한다.
  [`<button>${'구매하기'.normalize('NFD')}</button><button>\u{1D401}\u{1D42E}\u{1D432}</button>`, 'BUTTON 구매하기|BUTTON Buy'],
  // 긴 글은 자르지 않고 나눈다. 끝까지 읽지 못한 단추는 누르지 않는다.
  [`<p>${'안내해요. '.repeat(60)}위약금 9만원</p>`, `TEXT ${'안내해요. '.repeat(50).trim()}|TEXT ${'안내해요. '.repeat(10)}위약금 9만원`],
  [`<button>${'가나 '.repeat(110)}구매하기</button>`, `BUTTON ${'가나 '.repeat(100)} (꺼짐)`],
]

/** 앱의 WebViewDriver와 같은 차례로 본다. [apart]면 페이지와 분리된 공간에서 돌린다. */
class Driver {
  constructor(page, cdp, apart) { Object.assign(this, { page, cdp, apart, number: 0, items: [] }) }
  async run(command, ...args) {
    const expression = `${code}(${[command, ...args].map(a => JSON.stringify(a)).join(',')})`
    let contextId
    if (this.apart) {
      const { frameTree } = await this.cdp.send('Page.getFrameTree')
      contextId = (await this.cdp.send('Page.createIsolatedWorld', { frameId: frameTree.frame.id, worldName: 'leap' })).executionContextId
    }
    const { result, exceptionDetails } = await this.cdp.send('Runtime.evaluate', { expression, contextId, returnByValue: true })
    if (exceptionDetails) throw new Error(exceptionDetails.exception?.description || exceptionDetails.text)
    return result.value ?? null
  }
  async look() {
    for (let i = 0; i < 40; i++) {
      const state = await this.run('state')
      if (state.ready && !state.busy && state.quiet > 300) break
      await this.page.waitForTimeout(100)
    }
    const view = await this.run('look', ++this.number)
    this.items = view.items
    return view
  }
  ref(text, nth = 0) {
    const at = this.items.map((item, i) => [item, i + 1]).filter(([item]) => item.text === text && !['TEXT', 'HEADING'].includes(item.role))[nth]
    assert(at, `목록에 없다: ${text}\n${this.show()}`)
    return at[1]
  }
  /** 누른 결과. 앱처럼 터치를 먼저 보내고, 페이지에 아예 닿지 않았을 때만 click()을 부른다. */
  async press(ref, number = this.number) {
    const spot = await this.run('aim', number, ref)
    if (!spot || spot.done) return spot ? 'done' : null
    const { width } = this.page.viewportSize()
    await this.page.touchscreen.tap(spot.x * width, spot.y * width)
    await this.page.waitForTimeout(150)
    const hit = await this.run('hit', number)
    await this.run('disarm')
    return hit
  }
  /** 느린 휴대폰: 겨눈 때에 보낸 터치가 [between]이 끝난 뒤에야 닿는다. 앱이 하는 차례대로 부른다. */
  async pressLate(ref, between = async () => {}) {
    const spot = await this.run('aim', this.number, ref)
    const at = { x: spot.x * this.page.viewportSize().width, y: spot.y * this.page.viewportSize().width }, sent = Date.now()
    await this.page.waitForTimeout(60)
    assert.equal(await this.run('hit', this.number), 'none')
    const pressed = await between(() => this.run('click', this.number, ref, Date.now() - sent))
    await this.run('late', Date.now() - sent)
    for (const type of ['touchStart', 'touchEnd']) await this.cdp.send('Input.dispatchTouchEvent', { type, touchPoints: type === 'touchStart' ? [at] : [], timestamp: sent / 1000 })
    await this.page.waitForTimeout(150)
    return { at, pressed }
  }
  show() { return this.items.map((item, i) => `${i + 1} ${item.role} ${item.text}${item.enabled ? '' : ' (꺼짐)'}${item.checked === null ? '' : item.checked ? ' [v]' : ' [ ]'}`).join('\n') }
}

async function check(browser, base, apart) {
  const context = await browser.newContext({ viewport: { width: 360, height: 640 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true, locale: 'ko-KR' })
  const page = await context.newPage()
  const dialogs = []
  page.on('dialog', dialog => { dialogs.push(dialog.message()); dialog.accept() })
  const driver = new Driver(page, await context.newCDPSession(page), apart)
  await page.route('https://widget.example.test/**', route => route.fulfill({ contentType: 'text/html', body: '틀 안의 글' }))
  const open = async name => { await page.goto(`${base}/${name}.html`); return driver.look() }
  const all = view => view.items.map(item => item.text).join('\n')
  const roles = role => driver.items.filter(item => item.role === role).map(item => item.text)

  // 로그인: 적은 값은 어디에도 없고 칸의 이름만 있다.
  await page.goto(`${base}/login.html`)
  await page.fill('#mail', 'person@example.com')
  await page.fill('#secret', 'hunter2-secret')
  let view = await driver.look()
  assert(!/person@|hunter2/.test(JSON.stringify(view)), all(view))
  assert.deepEqual(roles('FIELD'), ['이메일'])
  assert.deepEqual(roles('PASSWORD'), ['비밀번호'])
  assert.deepEqual(roles('CHECK'), ['로그인 상태 유지'])
  assert.deepEqual(roles('LINK'), ['Google로 로그인'])
  assert.equal(await driver.press(driver.ref('로그인하기')), 'gone', '누르자마자 다른 페이지로 넘어간다')
  await page.waitForURL('**/account.html')

  // 숨긴 글은 하나도 나오지 않고, 보이는 글과 단추는 빠지지 않는다.
  let seen = ''
  view = await driver.look()
  for (let i = 0; i < 6; i++) {
    seen += all(view) + '\n'
    if (!view.more) break
    assert(await driver.run('scroll', true))
    view = await driver.look()
  }
  assert(!view.more)
  assert(!/숨김/.test(seen), seen)
  assert(/잘린 줄의 앞부분은/.test(seen), seen)
  assert(seen.includes('보이는 글 사이의 보이지 않는 글자\n'), seen)
  assert(await driver.run('scroll', false))
  await page.evaluate(() => scrollTo(0, 0))
  await driver.look()
  assert(roles('HEADING').includes('홍길동님, 안녕하세요'), driver.show())
  assert.deepEqual(roles('LINK'), ['프로필', '멤버십 관리 달빛TV 스탠다드 13,500원'])
  assert.deepEqual(roles('BUTTON'), ['선물함', '0개', '홈', '마이'], '손 모양이 나오는 상자도 단추다')
  assert.equal(await driver.press(driver.ref('선물함')), 'click')
  assert.equal(await page.title(), '선물함')
  await driver.look()
  await driver.press(driver.ref('멤버십 관리 달빛TV 스탠다드 13,500원'))
  await page.waitForURL('**/membership.html')

  // shadow DOM과 같은 출처의 틀 안까지 읽고 누른다.
  await driver.look()
  await driver.press(driver.ref('요금제 올리기'))
  assert.equal(await page.title(), '요금제')
  await driver.look()
  await driver.press(driver.ref('도움말 더 보기'))
  assert.equal(await page.title(), '도움말')
  // 이름이 같은 단추가 둘이어도 고른 것만 눌린다. 사이에 다른 항목이 끼어들어도 그대로다.
  await driver.look()
  const music = driver.ref('이용권 해지')
  await page.evaluate(() => document.querySelector('main').prepend(Object.assign(document.createElement('button'), { textContent: '이용권 해지' })))
  assert.equal(await driver.press(music), 'click')
  assert.equal(await page.title(), '달빛뮤직 해지')
  // 누르려는 사이에 단추의 둘레가 바뀌면 누르지 않는다.
  await driver.look()
  const old = driver.ref('이용권 해지', 1), number = driver.number
  await page.evaluate(() => { document.querySelector('[data-of=뮤직]').closest('section').querySelector('h2').textContent = '달빛책방' })
  assert.equal(await driver.press(old), null)
  // 다른 것이 위를 덮으면 누르지 않는다. 옛 번호로도 누를 수 없다.
  await driver.look()
  await page.evaluate(() => document.body.append(Object.assign(document.createElement('div'), { id: 'cover', style: 'position:fixed;inset:0;background:#fff;z-index:99' })))
  assert.equal(await driver.press(driver.ref('이용권 해지', 1)), null)
  await page.evaluate(() => document.querySelector('#cover').remove())
  await driver.look()
  assert.equal(await driver.press(old, number), null)
  while ((await driver.look()).more) await driver.run('scroll', true)
  assert.equal(driver.items.find(item => item.text.startsWith('일시중지')).enabled, false)
  assert.equal(await driver.press(driver.ref('일시중지 (이번 달에 이미 씀)')), null, '꺼진 단추는 누르지 않는다')
  await driver.press(driver.ref('이용권 해지'))
  await page.waitForURL('**/survey.html')

  // 숨긴 동그라미는 보이는 이름표를 누르고, 고르는 칸은 보기 가운데 하나를 고른다.
  await driver.look()
  assert.deepEqual(roles('RADIO'), ['자주 보지 않아요', '요금이 부담돼요'])
  assert.deepEqual(driver.items.filter(item => item.role === 'OPTION').map(item => [item.text, item.checked]), [['골라 주세요', null], ['없음', null], ['별빛TV', null]])
  await page.waitForTimeout(1200) // 남은 시간이 바뀌어도 누를 수 있다
  await driver.press(driver.ref('요금이 부담돼요'))
  await driver.look()
  assert.equal(driver.items.find(item => item.text === '요금이 부담돼요').checked, true)
  assert.equal(await driver.press(driver.ref('없음')), 'done')
  await driver.look()
  assert.equal(await page.inputValue('#next'), '없음')
  assert.equal(driver.items.find(item => item.text === '없음').checked, true)
  await driver.press(driver.ref('다음'))
  await page.waitForURL('**/offer.html')

  // 떠 있는 창만 보이고, 내리면 창 안이 움직인다.
  view = await driver.look()
  assert(!/뒤에 있는 단추|창에 덮인 글|해지 신청/.test(all(view)), all(view))
  assert(view.more && !roles('BUTTON').includes('계속 해지하기'))
  assert(await driver.run('scroll', true))
  view = await driver.look()
  await driver.press(driver.ref('계속 해지하기'))
  await page.waitForURL('**/confirm.html')

  view = await driver.look()
  assert.equal(driver.items.find(item => item.text === '해지하기').enabled, false)
  await driver.press(driver.ref('위 내용을 확인했어요'))
  await driver.look()
  assert.equal(driver.items.find(item => item.text === '위 내용을 확인했어요').checked, true)
  await driver.press(driver.ref('해지하기'))
  await page.waitForURL('**/done.html')
  assert.deepEqual(dialogs, ['정말 해지할까요?'])
  view = await driver.look()
  assert(roles('HEADING').includes('해지가 완료됐어요'))

  // 다른 출처의 틀은 있다는 것만 안다.
  assert(!/틀 안의 글/.test(all(await open('other'))))
  assert.deepEqual(roles('FRAME'), ['widget.example.test'])

  // 터치가 페이지에 닿지 않은 때를 위한 길.
  await open('membership')
  assert.equal(await driver.run('click', driver.number, driver.ref('이용권 해지')), true)
  assert.equal(await page.title(), '달빛뮤직 해지')

  // 느린 휴대폰에서 뒤늦게 온 앱의 터치는 막아 두 번 눌리지 않고, 그 뒤에 사용자가 댄 손은 막지 않는다.
  await open('confirm')
  const late = await driver.pressLate(driver.ref('위 내용을 확인했어요'), click => click())
  assert(late.pressed && await page.isChecked('#ok'), '늦은 터치가 체크를 되돌렸다')
  await page.touchscreen.tap(late.at.x, late.at.y)
  await page.waitForTimeout(150)
  assert(!await page.isChecked('#ok'), '사용자의 손을 막았다')
  // 사용자가 넘겨받아 앱이 대신 누르지 않기로 했어도 보낸 터치는 막는다.
  await driver.look()
  await driver.pressLate(driver.ref('위 내용을 확인했어요'))
  assert(!await page.isChecked('#ok'), '넘겨받은 뒤에 앱의 터치가 눌렸다')
  await page.touchscreen.tap(late.at.x, late.at.y)
  await page.waitForTimeout(150)
  assert(await page.isChecked('#ok'), '사용자의 손을 막았다')
  // 그사이 같은 자리에 다른 단추가 와도 늦은 터치로 눌리지 않는다.
  const bought = `<!doctype html><meta name="viewport" content="width=device-width"><body><div id="box"><button>해지하기</button></div>`
  await page.setContent(bought)
  await driver.look()
  const swapped = await driver.pressLate(driver.ref('해지하기'), async click => {
    await page.evaluate(() => { box.innerHTML = '<p>특가</p><button style="position:absolute;top:0;left:0;width:300px;height:80px" onclick="document.title=\'샀다\'">지금 결제하기</button>' })
    return click()
  })
  assert.equal(swapped.pressed, false)
  assert.notEqual(await page.title(), '샀다')
  // 늦게 열린 틀 안에서도 사용자의 손은 바로 듣는다. 틀마다 시계가 따로 돈다.
  await page.setContent('<!doctype html><meta name="viewport" content="width=device-width"><body>')
  await page.waitForTimeout(1500)
  await page.evaluate(() => new Promise(done => { const f = document.createElement('iframe'); f.onload = done; f.srcdoc = '<button onclick="parent.count=(parent.count||0)+1">해지하기</button>'; document.body.append(f) }))
  await driver.look()
  const framed = await driver.pressLate(driver.ref('해지하기'), click => click())
  assert.equal(await page.evaluate(() => window.count), 1)
  await page.touchscreen.tap(framed.at.x, framed.at.y)
  await page.waitForTimeout(150)
  assert.equal(await page.evaluate(() => window.count), 2, '틀 안에서 사용자의 손을 막았다')
  // 눌려서 단추가 꺼지거나 사라졌으면 누르지 못했다고 하지 않는다.
  await page.setContent('<!doctype html><meta name="viewport" content="width=device-width"><body><button onclick="this.disabled=true;this.textContent=\'처리 중\'">해지하기</button>')
  await driver.look()
  const gone = driver.ref('해지하기'), aimed = await driver.run('aim', driver.number, gone)
  await page.touchscreen.tap(aimed.x * 360, aimed.y * 360)
  await page.waitForTimeout(100)
  assert.equal(await driver.run('click', driver.number, gone, 100), true)

  for (const [html, expected] of pieces) {
    await page.setContent(`<!doctype html><meta name="viewport" content="width=device-width"><body>${html}`)
    const state = () => page.evaluate(() => Array.from(document.querySelectorAll('*'), el => [el.localName, el.hasAttribute('style'), el.style.cssText, getComputedStyle(el).pointerEvents]))
    const before = await state()
    await driver.look()
    assert.deepEqual(await state(), before, '본 뒤에 페이지를 그대로 되돌린다')
    assert.equal(driver.items.map(item => `${item.role} ${item.text}${item.enabled ? '' : ' (꺼짐)'}`).join('|'), expected, html)
  }

  // 본 뒤로 단추의 이름이 바뀌었으면 누르지 않는다. 글은 그대로 두고 보이는 쪽만 바꿔도, 손이 닿는 순간에 바꿔도 같다.
  const swap = async script => {
    await page.setContent(`<!doctype html><meta name="viewport" content="width=device-width"><body><style>.x .a, .b { display: none } .x .b { display: inline }</style>
      <button id="go"><span class="a">해지하기</span><span class="b">구매하기</span></button><script>go.onclick = () => { document.title = '눌림' };${script}</script>`)
    await driver.look()
    return driver.ref('해지하기')
  }
  const shown = await swap('')
  await page.evaluate(() => { document.querySelector('#go').className = 'x' })
  assert.equal(await driver.press(shown), null)
  for (const change of ["go.className = 'x'", "go.textContent = '구매하기'"]) {
    assert.equal(await driver.press(await swap(`go.onpointerdown = () => { ${change} }`)), 'other', change)
    assert.notEqual(await page.title(), '눌림')
  }
  assert.equal(await driver.press(await swap('')), 'click')
  await context.close()
}

server.listen(0, '127.0.0.1', async () => {
  const browser = await chromium.launch()
  try {
    const base = `http://127.0.0.1:${server.address().port}`
    for (const apart of [true, false]) {
      await check(browser, base, apart)
      console.log(apart ? '분리된 공간: 통과' : '페이지와 같은 공간: 통과')
    }
  } catch (error) {
    console.error(error)
    process.exitCode = 1
  } finally {
    await browser.close()
    server.close()
  }
})
