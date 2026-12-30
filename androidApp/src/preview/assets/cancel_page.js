// LEAP 브라우저가 해지 화면에서 돌리는 코드. 사람 눈에 보이는 글과 단추만 뽑고, 사용자가 적은 값은 읽지 않는다.
// 앱은 이 파일 뒤에 부를 일을 붙여 돌린다. (…)("look", 3) 확인은 tools/virtual-phone/cancel-site/check.js가 한다.
((command, ...args) => {
  const kept = globalThis.__leap || (globalThis.__leap = { look: 0, items: [], moved: 0, picked: new WeakSet() })
  const view = window.visualViewport
  const now = () => performance.now()
  // 틀마다 시계가 따로 돈다. 견줄 때는 모두 같은 기준으로 바꾼다.
  const stamp = (at = performance.now(), clock = performance) => clock.timeOrigin + at

  // 줄바꿈과 빈칸을 한 칸으로 줄이고, 눈에 보이지 않는 글자를 뺀다. 지시문을 숨기는 데 쓰인다.
  // 자모로 풀어 쓴 한글과 다른 글꼴의 글자는 보통 글자로 바꾼다. 막아야 할 단추의 이름을 앱이 알아보지 못하게 하는 데 쓰인다.
  const clean = (text, most) => text.normalize('NFKC').replace(/[\u00ad\u034f\u061c\u115f\u1160\u17b4\u17b5\u180b-\u180e\u200b-\u200f\u202a-\u202e\u2060-\u206f\u3164\ufe00-\ufe0f\ufeff\uffa0\ufff0-\ufffb]|[\u{e0000}-\u{e0fff}]/gu, '')
    .replace(/\s+/g, ' ').trim().slice(0, most)

  // ---- 나무 오르내리기. 열린 shadow DOM과 같은 출처의 틀은 한 화면으로 본다.

  const up = node => {
    const next = node.assignedSlot || node.parentNode
    if (!next) return null
    if (next.nodeType === 11) return next.host || null
    if (next.nodeType === 9) return next.defaultView ? next.defaultView.frameElement : null
    return next
  }
  const within = (node, box) => {
    for (let at = node; at; at = up(at)) if (at === box) return true
    return false
  }
  const inside = frame => { try { return frame.contentDocument } catch (_) { return null } }
  const below = el => el.shadowRoot ? el.shadowRoot.childNodes
    : el.localName === 'slot' && el.assignedNodes().length ? el.assignedNodes() : el.childNodes

  // ---- 자리 재기. 모든 자리는 맨 바깥 화면의 좌표다.

  const none = { left: 0, top: 0, right: 0, bottom: 0 }
  const meet = (a, b) => ({ left: Math.max(a.left, b.left), top: Math.max(a.top, b.top), right: Math.min(a.right, b.right), bottom: Math.min(a.bottom, b.bottom) })
  const shift = (r, by) => ({ left: r.left + by.x, top: r.top + by.y, right: r.right + by.x, bottom: r.bottom + by.y })
  const styles = new Map(), clips = new Map(), hiddens = new Map(), solids = new Map(), covering = new Map(), stacks = new Map(), colors = new Map()
  let lifted = false
  const style = el => {
    if (!styles.has(el)) styles.set(el, el.ownerDocument.defaultView.getComputedStyle(el))
    return styles.get(el)
  }
  const frameOf = node => node.ownerDocument.defaultView.frameElement
  const offset = node => {
    const frame = frameOf(node)
    if (!frame) return { x: 0, y: 0 }
    const box = frame.getBoundingClientRect(), by = offset(frame)
    return { x: box.left + frame.clientLeft + by.x, y: box.top + frame.clientTop + by.y }
  }
  const boxes = (thing, node) => Array.from(thing.getClientRects(), r => shift(r, offset(node)))
  const screen = () => ({ left: view.offsetLeft, top: view.offsetTop, right: view.offsetLeft + view.width, bottom: view.offsetTop + view.height })

  // 넘치는 것을 자르는 조상과 화면 끝으로 잘라, 그 요소가 보일 수 있는 자리만 남긴다.
  const clip = el => {
    if (clips.has(el)) return clips.get(el)
    const frame = frameOf(el)
    let area = frame ? meet(clip(frame), meet(screen(), boxes(frame, frame)[0] || none)) : screen()
    let position = style(el).position
    for (let at = up(el); at && at !== frame && position !== 'fixed'; at = up(at)) {
      const s = style(at)
      if (position === 'absolute' && s.position === 'static') continue
      if (at !== at.ownerDocument.body && at !== at.ownerDocument.documentElement && (s.overflowX !== 'visible' || s.overflowY !== 'visible') && !s.display.startsWith('inline ')) {
        area = meet(area, boxes(at, at)[0] || none)
      }
      position = s.position
    }
    clips.set(el, area)
    return area
  }

  // ---- 눈에 보이는지

  // 조상까지 곱한 불투명도. 조금씩 여러 번 투명하게 해도 보이지 않게 된다.
  const solid = el => {
    if (!solids.has(el)) {
      const s = style(el), parent = up(el)
      solids.set(el, s.opacity * (/opacity\(([\d.]+)\)/.exec(s.filter) || [0, 1])[1] * (parent ? solid(parent) : 1))
    }
    return solids.get(el)
  }
  // 조상 가운데 하나라도 숨겼는지. 화면 읽기에서 숨긴 것(aria-hidden)과 쓰지 못하게 막은 것(inert)도 뺀다.
  const hidden = el => {
    if (hiddens.has(el)) return hiddens.get(el)
    const s = style(el)
    const parent = up(el)
    const found = s.display === 'none' || solid(el) < 0.1 || /blur\(([2-9]|\d\d)/.test(s.filter)
      || el.getAttribute('aria-hidden') === 'true' || el.hasAttribute('inert') || (!!parent && hidden(parent))
    hiddens.set(el, found)
    return found
  }
  const picture = el => /^(img|picture|video|canvas|svg|iframe|object|embed)$/.test(el.localName)
  // 뒤에 있는 글을 가리는지. 완전히 투명한 것만 가리지 않는다고 본다.
  const covers = el => {
    if (!covering.has(el)) covering.set(el, solid(el) >= 0.1 && (picture(el) || [null, '::before', '::after'].some(part => {
      const s = part ? getComputedStyle(el, part) : style(el)
      return !(part && s.content === 'none') && (s.backgroundImage !== 'none' || color(s.backgroundColor)[3] >= 0.1)
    })))
    return covering.get(el)
  }
  // 손이 지나가는 것(pointer-events: none)은 눈을 가려도 elementsFromPoint에 나오지 않는다. 화면을 재는 동안만 손이 닿게 바꾸고 [lower]로 되돌린다.
  const passed = new Map()
  const lift = root => {
    for (const el of root.querySelectorAll('*')) {
      if (style(el).pointerEvents === 'none') passed.set(el, [el.hasAttribute('style'), el.style.getPropertyValue('pointer-events'), el.style.getPropertyPriority('pointer-events')])
      const more = el.shadowRoot || (el.localName === 'iframe' && inside(el))
      if (more) lift(more)
    }
  }
  const lower = () => {
    for (const [el, [styled, value, priority]] of passed) {
      if (value) el.style.setProperty('pointer-events', value, priority)
      else if (styled) el.style.removeProperty('pointer-events')
      // 먼저 물어야 브라우저가 미뤄 둔 속성을 적는다. 묻지 않고 지우면 빈 속성이 남는다.
      else if (el.hasAttribute('style')) el.removeAttribute('style')
    }
    passed.clear()
  }
  // 그 점에 있는 것을 위에서부터 모두 준다. 가장 오래 걸리는 일이라 같은 점은 한 번만 묻는다.
  const layers = (root, x, y) => {
    if (!stacks.has(root)) stacks.set(root, new Map())
    const known = stacks.get(root), key = `${x} ${y}`
    if (!known.has(key)) known.set(key, root.elementsFromPoint(x, y).filter(e => e.getRootNode() === root).flatMap(e => e.shadowRoot ? [...layers(e.shadowRoot, x, y), e] : [e]))
    return known.get(key)
  }
  // 뒤로 보낸 바탕(z-index가 음수)인지. 글보다 아래에 그려지는데 elementsFromPoint는 그 글을 든 상자보다 위에 있다고 답한다.
  const sunk = (e, el) => {
    for (let at = e; at && at !== el; at = up(at)) if (style(at).zIndex < 0 && style(at).position !== 'static') return within(at, el)
    return false
  }
  // 그 점에서 그 요소를 가리는 것이 위에 없는지. [hand]면 투명해도 손을 대신 받는 것까지 본다.
  const bare = (el, x, y, hand) => {
    if (!lifted) {
      lifted = true
      lift(document)
      for (const e of passed.keys()) e.style.setProperty('pointer-events', 'auto', 'important')
    }
    for (let at = el; at;) {
      const root = at.getRootNode(), by = offset(at), found = layers(root, x - by.x, y - by.y)
      // 글은 제 안에 든 상자에도 가린다. 단추와 바깥의 틀은 안에 든 것까지 하나로 본다.
      const here = found.findIndex(e => e === at || ((hand || at !== el) && within(e, at)))
      if (here < 0 || found.slice(0, here).some(e => (covers(e) && !sunk(e, at)) || (hand && !passed.has(e)))) return false
      at = root.nodeType === 11 ? root.host : frameOf(at)
    }
    return true
  }
  const numbers = text => (text.match(/[\d.]+/g) || []).map(Number)
  // 어떤 방법으로 적은 색이든 [빨강, 초록, 파랑, 불투명도]로 바꾼다.
  const color = text => {
    if (!colors.has(text)) {
      const [r, g, b, a = 1] = numbers(text)
      if (text.startsWith('rgb')) colors.set(text, [r, g, b, a])
      else {
        const pen = new OffscreenCanvas(1, 1).getContext('2d', { willReadFrequently: true })
        pen.fillStyle = text
        pen.fillRect(0, 0, 1, 1)
        const [red, green, blue, alpha] = pen.getImageData(0, 0, 1, 1).data
        colors.set(text, [red, green, blue, alpha / 255])
      }
    }
    return colors.get(text)
  }
  const over = (top, alpha, under) => under.map((v, i) => top[i] * alpha + v * (1 - alpha))
  const light = rgb => {
    const [r, g, b] = rgb.map(v => (v /= 255) <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
  }
  // 글자와 바탕의 색이 비슷해 읽을 수 없는지. 바탕이 그림이면 색을 견줄 수 없어 보인다고 본다.
  const faint = (el, x, y) => {
    const s = style(el)
    if (parseFloat(s.fontSize) < 5) return true
    if ((s.webkitBackgroundClip || s.backgroundClip) === 'text') return false
    const by = offset(el), under = layers(el.getRootNode(), x - by.x, y - by.y)
    const behind = under.filter((e, i) => i >= under.indexOf(el) || sunk(e, el))
    for (let at = el; at; at = up(at)) if (!behind.includes(at)) behind.push(at)
    const sheets = []
    for (const at of behind) {
      if (picture(at) || style(at).backgroundImage !== 'none') return false
      const sheet = color(style(at).backgroundColor)
      sheets.push(sheet)
      if (sheet[3] >= 0.99) break
    }
    const paper = sheets.reduceRight((under, sheet) => over(sheet, sheet[3], under), [255, 255, 255])
    const ink = color(s.webkitTextFillColor || s.color)
    const [a, b] = [light(over(ink, ink[3] * solid(el), paper)), light(paper)].sort((x, y) => y - x)
    return (a + 0.05) / (b + 0.05) < 1.3
  }
  const topAt = (x, y) => {
    let doc = document, found = null
    while (doc) {
      let at = doc.elementFromPoint(x, y)
      while (at && at.shadowRoot) {
        // 끼워 넣은 글(slot)에 닿으면 상자만 나오므로, 그 안에서 바로 아래에 있는 것을 찾는다.
        const deeper = at.shadowRoot.elementsFromPoint(x, y).find(e => e.getRootNode() === at.shadowRoot)
        if (!deeper) break
        at = deeper
      }
      if (!at) return found
      found = at
      doc = at.localName === 'iframe' ? inside(at) : null
      if (doc) {
        const box = at.getBoundingClientRect()
        x -= box.left + at.clientLeft
        y -= box.top + at.clientTop
      }
    }
    return found
  }
  // 보이는 자리 가운데 손이 닿는 점 하나. 없으면 null이다.
  const spot = (el, rects) => {
    if (style(el).visibility !== 'visible' || hidden(el)) return null
    const area = clip(el)
    for (const rect of rects) {
      const r = meet(rect, area), w = r.right - r.left, h = r.bottom - r.top
      if (w < 1.5 || h < 3) continue
      for (const [a, b] of [[0.5, 0.5], [0.15, 0.5], [0.85, 0.5], [0.5, 0.2], [0.5, 0.8]]) {
        const x = r.left + w * a, y = r.top + h * b
        if (bare(el, x, y, true)) return { x, y }
      }
    }
    return null
  }

  // ---- 글 읽기

  const NAME = 300
  const whole = (rect, area) => rect.left >= area.left - 2 && rect.top >= area.top - 2 && rect.right <= area.right + 2 && rect.bottom <= area.bottom + 2
  // 글 한 줄이나 낱말 하나를 가리는 것이 없고 바탕에 묻히지도 않는지.
  const open = (el, rect, area) => {
    const r = meet(rect, area)
    const y = (r.top + r.bottom) / 2
    return [0.1, 0.5, 0.9].map(a => r.left + (r.right - r.left) * a).every(x => bare(el, x, y) && !faint(el, x, y))
  }
  // 글 조각에서 보이는 부분만 준다. 잘리거나 가린 글은 낱말마다 본다.
  const seen = node => {
    let el = up(node)
    while (el && style(el).display === 'contents') el = up(el)
    if (!el || !node.data.trim() || style(el).visibility !== 'visible' || hidden(el)) return ''
    const range = node.ownerDocument.createRange()
    range.selectNodeContents(node)
    const rects = boxes(range, node).filter(r => r.right > r.left && r.bottom > r.top)
    const area = clip(el)
    const on = rects.some(r => { const m = meet(r, area); return m.right > m.left && m.bottom > m.top })
    if (!on || rects[0].bottom - rects[0].top < 6) return ''
    return rects.every(r => whole(r, area) && open(el, r, area)) ? node.data : words(node, el, range)
  }
  const words = (node, el, range) => {
    const found = []
    for (const word of Array.from(node.data.matchAll(/\S+/g)).slice(0, 400)) {
      range.setStart(node, word.index)
      range.setEnd(node, word.index + word[0].length)
      const rects = boxes(range, node), area = clip(el)
      if (rects.length && rects.every(r => { const m = meet(r, area); return m.right - m.left > (r.right - r.left) / 2 && m.bottom - m.top > (r.bottom - r.top) / 2 && open(el, r, area) })) found.push(word[0])
    }
    return found.join(' ')
  }
  // 글 대신 모양으로 그린 말. 사용자에게는 단추 이름의 일부로 보인다. 보이는 자리를 잴 수 없어 짧게만 읽는다.
  const drawn = (el, part) => {
    const s = getComputedStyle(el, part)
    if (s.display === 'none' || s.visibility !== 'visible' || s.opacity < 0.1) return ''
    return Array.from(s.content.matchAll(/"([^"]*\p{L}[^"]*)"/gu), found => found[1]).join('').slice(0, 40)
  }
  const texts = el => {
    if (el.nodeType === 3) return seen(el)
    // 단추 안에 있어도 사용자가 적은 값은 읽지 않는다.
    if (el.nodeType !== 1 || SILENT.has(el.localName) || roleOf(el) === 'FIELD' || hidden(el)) return ''
    const inner = drawn(el, '::before') + Array.from(below(el), texts).join('') + drawn(el, '::after')
    return style(el).display.startsWith('inline') ? inner : ` ${inner} `
  }
  // 그림만 있는 단추는 글이 없다. 이때만 사이트가 붙인 이름을 짧게 읽는다.
  const label = el => {
    const picture = el.querySelector('img[alt], svg title')
    return el.getAttribute('aria-label') || el.alt || el.title || (picture ? picture.alt || picture.textContent : '') || ''
  }
  const name = el => clean(el.localName === 'input' ? (BUTTONS.has(el.type) ? el.value : '') : texts(el), NAME) || clean(label(el), 40)
  const labelled = el => clean(Array.from(el.labels || [], texts).join(' '), 80) || clean(el.getAttribute('aria-label') || el.placeholder || '', 40)

  // ---- 무엇인지

  const SILENT = new Set(['script', 'style', 'noscript', 'template', 'head', 'svg', 'canvas', 'video', 'audio', 'object', 'option', 'optgroup', 'datalist'])
  const BUTTONS = new Set(['button', 'submit', 'reset', 'image'])
  const ROLES = { button: 'BUTTON', tab: 'BUTTON', menuitem: 'BUTTON', link: 'LINK', checkbox: 'CHECK', switch: 'CHECK', menuitemcheckbox: 'CHECK', radio: 'RADIO', menuitemradio: 'RADIO', option: 'OPTION', textbox: 'FIELD', searchbox: 'FIELD', spinbutton: 'FIELD' }
  const roleOf = el => {
    const tag = el.localName
    if (tag === 'input') return el.type === 'hidden' ? null : el.type === 'password' ? 'PASSWORD' : BUTTONS.has(el.type) ? 'BUTTON' : el.type === 'checkbox' ? 'CHECK' : el.type === 'radio' ? 'RADIO' : 'FIELD'
    if (tag === 'textarea' || el.isContentEditable) return 'FIELD'
    if (tag === 'select') return 'SELECT'
    const role = ROLES[(el.getAttribute('role') || '').trim().split(' ')[0]]
    if (role) return role
    if (tag === 'button' || tag === 'summary') return 'BUTTON'
    if ((tag === 'a' || tag === 'area') && el.hasAttribute('href')) return 'LINK'
    return el.hasAttribute('onclick') ? 'BUTTON' : null
  }
  const checked = el => 'checked' in el ? el.checked : (el.getAttribute('aria-checked') || el.getAttribute('aria-selected')) === 'true'
  const enabled = el => !el.matches(':disabled') && el.getAttribute('aria-disabled') !== 'true'
  const steady = text => text.replace(/\d{1,2}:\d{2}(:\d{2})?|\d+\s*(초|분|시간|sec|min)/g, '')
  const wording = el => steady(clean(el.innerText || el.value || '', 2000))
  // 누를 단추가 든 묶음의 글. 앱이 다음 일을 정하는 사이에 다른 화면으로 바뀌었는지 본다. 화면 전체로 견주면 저절로 넘어가는
  // 광고 때문에 아무것도 누르지 못하므로 제목이 있는 가장 가까운 묶음까지만 본다. 남은 시간처럼 저절로 바뀌는 수도 뺀다.
  const around = el => {
    const own = clean(el.textContent || '', 2000).length
    let at = el, text = ''
    while (at && at.nodeType === 1) {
      text = clean(at.textContent || '', 2000)
      if (text.length >= own + 40 || (at !== el && at.querySelector('h1,h2,h3,h4,h5,h6,[role=heading]')) || /^(body|dialog)$/.test(at.localName) || at.getAttribute('role') === 'dialog') break
      at = up(at)
    }
    return steady(text)
  }

  // ---- 화면의 사본

  const look = number => {
    const items = [], done = new Set()
    let run = []
    const add = (role, el, text, more) => { items.push({ role, el, text, enabled: true, checked: null, ...more }) }
    const flush = () => {
      if (!run.length) return
      const role = run.some(p => p.role === 'HEADING') ? 'HEADING' : run.some(p => p.role === 'BUTTON') ? 'BUTTON' : 'TEXT'
      const text = clean(run.map(p => p.text).join('')), el = up(run[0].node)
      if (role === 'BUTTON') { if (text) press(role, el, text.slice(0, NAME)) }
      // 뒤를 자르면 거기 적힌 위약금을 놓치므로 문장이나 낱말 사이에서 나눈다.
      else for (const part of text.match(/.{1,300}$|.{1,300}[.!?](?!\S)|.{1,300}(?!\S)|.{1,300}/gu) || []) add(role, el, part.trim())
      run = []
    }
    // 이름이 길어 끝까지 읽지 못한 것은 무엇을 하는 단추인지 알 수 없어 누르지 않게 한다.
    const press = (role, el, text, more) => add(role, el, text, { ...more, enabled: enabled(el) && text.length < NAME })
    const control = (el, role, target) => {
      done.add(el)
      press(role, target, clean(Array.from(el.labels || [], texts).join(' '), NAME) || name(el), { checked: checked(el), control: el })
    }
    // [mode]는 이 안의 글이 무엇인지다. 제목 안의 글은 제목이고, 손 모양이 나오는 상자 안의 글은 누를 수 있는 글이다.
    const walk = (node, mode) => {
      if (node.nodeType === 3) {
        const text = seen(node)
        if (text) run.push({ text, node, role: mode })
        else if (run.length && !node.data.trim()) run.push({ text: ' ', node, role: mode })
        return
      }
      if (node.nodeType !== 1 || SILENT.has(node.localName) || done.has(node) || hidden(node)) return
      if (node.localName === 'br') { run.push({ text: ' ', node, role: mode }); return }
      const s = style(node)
      if (node.localName === 'iframe') {
        flush()
        const doc = inside(node)
        if (doc && doc.body) walk(doc.body, 'TEXT')
        else if (spot(node, boxes(node, node))) {
          let host = ''
          try { host = new URL(node.src).hostname + (/captcha/i.test(node.src) ? ' captcha' : '') } catch (_) { /* 주소가 없는 틀 */ }
          add('FRAME', node, host)
        }
        flush()
        return
      }
      const linked = node.localName === 'label' ? node.control : null
      if (linked && (linked.type === 'checkbox' || linked.type === 'radio') && !done.has(linked)) {
        flush()
        if (spot(node, boxes(node, node))) control(linked, linked.type === 'radio' ? 'RADIO' : 'CHECK', spot(linked, boxes(linked, linked)) ? linked : node)
        return
      }
      if (linked && done.has(linked)) return
      const role = roleOf(node)
      if (role) {
        flush()
        const shown = spot(node, boxes(node, node))
        if (role === 'SELECT') {
          const options = Array.from(node.options)
          // 태어난 해나 나라처럼 긴 목록은 사용자가 고른다.
          if (!shown) return
          if (options.length > 20) add('FIELD', node, labelled(node), { enabled: enabled(node) })
          else for (const option of options) if (!option.disabled && clean(option.text, 80)) {
            // 사용자가 골라 둔 것은 적은 값이라 알리지 않는다. 비서가 고른 뒤에만 알린다.
            add('OPTION', option, clean(option.text, 80), { enabled: enabled(node), checked: kept.picked.has(node) ? option.selected : null })
          }
        } else if (role === 'FIELD' || role === 'PASSWORD') {
          if (shown) add(role, node, labelled(node), { enabled: enabled(node) })
        } else if (role === 'CHECK' || role === 'RADIO') {
          const label = (node.labels || [])[0]
          if (shown) control(node, role, node)
          else if (label && spot(label, boxes(label, label))) control(node, role, label)
        } else if (shown || !boxes(node, node).length) {
          // 단추 안에 다른 단추가 든 상자는 안의 것을 따로 준다.
          const native = node.localName === 'a' || node.localName === 'button' || node.localName === 'summary'
          if (!native && node.querySelector('a[href],button,input,select,textarea,[contenteditable],[role=button],[role=link],[role=textbox]')) for (const child of below(node)) walk(child, 'BUTTON')
          else {
            const text = name(node)
            if (text && shown) press(role, node, text, { checked: role === 'OPTION' ? checked(node) : null })
          }
        }
        flush()
        return
      }
      const parent = up(node)
      const hand = s.cursor === 'pointer' && mode !== 'BUTTON' && !/^(html|body|label)$/.test(node.localName) && !(parent && style(parent).cursor === 'pointer')
      const inner = /^h[1-6]$/.test(node.localName) || node.getAttribute('role') === 'heading' ? 'HEADING' : hand ? 'BUTTON' : mode
      const block = !s.display.startsWith('inline') && s.display !== 'contents'
      if (block || hand) flush()
      const before = items.length
      for (const child of below(node)) walk(child, inner)
      if (block || hand) flush()
      if (hand && items.length === before && spot(node, boxes(node, node))) {
        const text = clean(label(node), 40)
        if (text) add('BUTTON', node, text)
      }
    }
    walk(document.body, 'TEXT')
    flush()
    kept.look = number
    kept.items = items.slice(0, 150)
    for (const item of kept.items) if (item.role !== 'TEXT' && item.role !== 'HEADING') {
      item.around = around(item.control || item.el)
      item.name = steady(name(item.el))
    }
    return {
      title: clean(document.title, 80),
      items: kept.items.map(i => ({ role: i.role, text: i.text, enabled: i.enabled, checked: i.checked })),
      more: room(scroller()) > 4 || items.length > 150,
    }
  }

  // ---- 움직이기

  const room = el => el.scrollHeight - el.clientHeight - el.scrollTop
  // 화면 한가운데에 있는 것 가운데 내릴 수 있는 상자. 창이 떠 있으면 그 창이 움직인다.
  const scroller = () => {
    const page = document.scrollingElement
    for (let at = topAt(view.offsetLeft + view.width / 2, view.offsetTop + view.height / 2); at && at !== page; at = up(at)) {
      if (at.scrollHeight > at.clientHeight + 4 && /auto|scroll/.test(style(at).overflowY) && at !== document.body) return at
    }
    return page
  }
  const scroll = down => {
    const el = scroller(), before = el.scrollTop
    el.scrollBy({ top: (down ? 0.8 : -0.8) * el.clientHeight, behavior: 'instant' })
    return Math.abs(el.scrollTop - before) > 2
  }
  // 사본을 뜬 뒤로 그 단추의 보이는 이름과 둘레가 그대로일 때만 준다.
  const found = (number, ref) => {
    const item = kept.look === number ? kept.items[ref - 1] : null
    if (!item || item.role === 'TEXT' || item.role === 'HEADING' || item.role === 'FRAME') return null
    const el = item.control || item.el
    return el.isConnected && item.el.isConnected && enabled(el) && item.around === around(el) && item.name === steady(name(item.el)) ? item : null
  }
  // 누를 점을 준다. 눌리는 동안 다른 것이 맞거나 손이 닿은 사이에 단추의 글이 바뀌면 페이지의 코드에 닿기 전에 막는다.
  const aim = (number, ref) => {
    const item = found(number, ref)
    if (!item) return null
    if (item.el.localName === 'option') {
      const select = item.el.closest('select')
      lower()
      item.el.selected = true
      kept.picked.add(select)
      for (const type of ['input', 'change']) select.dispatchEvent(new Event(type, { bubbles: true }))
      return { done: true }
    }
    const at = spot(item.el, boxes(item.el, item.el))
    if (!at) return null
    disarm()
    kept.hit = 'none'
    const said = wording(item.el)
    const windows = new Set([window, item.el.ownerDocument.defaultView])
    kept.late = null
    const guard = event => {
      // 앱이 보냈지만 기다린 뒤에야 도착한 터치. 그 뒤에 사용자가 댄 손은 막지 않는다.
      if (kept.late !== null) {
        if (event.isTrusted && stamp(event.timeStamp, event.view ? event.view.performance : performance) <= kept.late) { event.stopImmediatePropagation(); event.preventDefault() }
        return
      }
      const path = event.composedPath()
      const mine = path.includes(item.el) || (item.control && path.includes(item.control))
      if (mine && (event.type !== 'click' || wording(item.el) === said)) {
        if (event.type === 'click') kept.hit = 'click'
        else if (kept.hit === 'none') kept.hit = 'touch'
      } else {
        event.stopImmediatePropagation()
        event.preventDefault()
        kept.hit = 'other'
      }
    }
    for (const w of windows) for (const type of TOUCHES) w.addEventListener(type, guard, { capture: true, passive: false })
    kept.disarm = () => { for (const w of windows) for (const type of TOUCHES) w.removeEventListener(type, guard, { capture: true }) }
    return { x: (at.x - view.offsetLeft) / view.width, y: (at.y - view.offsetTop) / view.width }
  }
  const TOUCHES = ['touchstart', 'pointerdown', 'mousedown', 'click']
  const disarm = () => { if (kept.disarm) { kept.disarm(); kept.disarm = null } }

  try {
    switch (command) {
      case 'state': {
        if (!kept.watching) {
          kept.watching = true
          kept.moved = now()
          const moved = () => { kept.moved = now() }
          new MutationObserver(moved).observe(document, { subtree: true, childList: true, characterData: true, attributes: true, attributeFilter: ['class', 'hidden', 'disabled', 'open', 'aria-hidden', 'aria-expanded'] })
          new PerformanceObserver(moved).observe({ type: 'resource' })
        }
        const busy = Array.from(document.querySelectorAll('[aria-busy=true],[role=progressbar]')).some(el => spot(el, boxes(el, el)))
        return { ready: document.readyState === 'complete' && !!document.body, busy, quiet: now() - kept.moved }
      }
      case 'look': return look(args[0])
      case 'aim': return aim(args[0], args[1])
      // 터치가 어디에 닿았는지. 그사이 다른 페이지로 넘어갔으면 gone이다.
      case 'hit': return kept.look === args[0] ? kept.hit : 'gone'
      case 'disarm': return disarm()
      // 터치가 페이지에 닿지 않았을 때만 부른다. 마지막 것은 터치를 보낸 지 몇 밀리초가 지났는지다.
      case 'click': {
        // 살펴보는 사이에 닿았다. 눌려서 화면이 이미 달라졌을 수 있으니 단추를 찾기 전에 본다.
        if (kept.look !== args[0]) return true
        if (kept.hit && kept.hit !== 'none') return kept.hit !== 'other'
        const item = found(args[0], args[1])
        if (!item || !spot(item.el, boxes(item.el, item.el))) return false
        lower()
        kept.late = stamp() - (args[2] || 0)
        item.el.click()
        return true
      }
      // 터치가 끝내 닿지 않았다. 뒤늦게 오면 막는다.
      case 'late': {
        if (kept.hit !== 'none') return disarm()
        if (kept.late === null) kept.late = stamp() - args[0]
        return
      }
      case 'scroll': return scroll(args[0])
    }
  } finally {
    lower()
  }
})
