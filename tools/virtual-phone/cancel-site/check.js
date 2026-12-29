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
  ['<div style="pointer-events:none"><button disabled>꺼진 단추</button><p>손이 닿지 않는 글</p></div>', 'BUTTON 꺼진 단추|TEXT 손이 닿지 않는 글'],
  ['<div inert><button>막힌 단추</button></div><p style="clip-path:inset(100%)">잘라 낸 글</p><div style="transform:rotateY(90deg)">옆으로 돌린 글</div>', ''],
  ['<div style="position:relative;z-index:0;height:40px"><p style="position:absolute;z-index:-1;margin:0">뒤에 깔린 글</p><div style="background:#eee;height:40px"></div></div>', ''],
  ['<style>body{cursor:pointer}</style><p>그냥 글</p><label style="cursor:pointer">이름 <input value="적은 값"></label>', 'TEXT 그냥 글|TEXT 이름|FIELD 이름'],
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

  for (const [html, expected] of pieces) {
    await page.setContent(`<!doctype html><meta name="viewport" content="width=device-width"><body>${html}`)
    await driver.look()
    assert.equal(driver.items.map(item => `${item.role} ${item.text}`).join('|'), expected, html)
  }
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
