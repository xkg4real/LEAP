// LEAP 브라우저가 해지 화면에서 돌리는 코드. 사람 눈에 보이는 글과 단추만 뽑고, 사용자가 적은 값은 읽지 않는다.
// 앱은 이 파일 뒤에 부를 일을 붙여 돌린다. (…)("look", 3) 확인은 tools/virtual-phone/cancel-site/check.js가 한다.
((command, ...args) => {
  const kept = globalThis.__leap || (globalThis.__leap = { look: 0, items: [], moved: 0, picked: new WeakSet() })
  const view = window.visualViewport
  const now = () => performance.now()

  // 줄바꿈과 빈칸을 한 칸으로 줄이고, 눈에 보이지 않는 글자를 뺀다. 지시문을 숨기는 데 쓰인다.
  const clean = (text, most) => text.replace(/[\u00ad\u034f\u061c\u115f\u1160\u17b4\u17b5\u180b-\u180e\u200b-\u200f\u202a-\u202e\u2060-\u206f\u3164\ufe00-\ufe0f\ufeff\uffa0\ufff0-\ufffb]|[\u{e0000}-\u{e0fff}]/gu, '')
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
  const styles = new Map(), clips = new Map(), hiddens = new Map()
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

  // 조상 가운데 하나라도 숨겼는지. 화면 읽기에서 숨긴 것(aria-hidden)과 쓰지 못하게 막은 것(inert)도 뺀다.
  const hidden = el => {
    if (hiddens.has(el)) return hiddens.get(el)
    const s = style(el)
    const parent = up(el)
    const found = s.display === 'none' || parseFloat(s.opacity) < 0.1 || /opacity\(0(\.0\d*)?%?\)/.test(s.filter)
      || el.getAttribute('aria-hidden') === 'true' || el.hasAttribute('inert') || (!!parent && hidden(parent))
    hiddens.set(el, found)
    return found
  }
  const numbers = color => (color.match(/[\d.]+/g) || []).map(Number)
  const light = ([r, g, b]) => {
    const part = v => (v /= 255) <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4
    return 0.2126 * part(r) + 0.7152 * part(g) + 0.0722 * part(b)
  }
  // 글자와 바탕의 색이 같아 읽을 수 없는지. 바탕이 그림이거나 색을 견줄 수 없으면 보인다고 본다.
  const faint = (el, rect) => {
    const s = style(el)
    if (parseFloat(s.fontSize) < 5) return true
    if ((s.webkitBackgroundClip || s.backgroundClip) === 'text') return false
    const pen = s.webkitTextFillColor || s.color, ink = pen.startsWith('rgb') ? numbers(pen) : null
    if (ink && ink.length === 4 && ink[3] < 0.1) return true
    const by = offset(el), root = el.getRootNode()
    const under = root.elementsFromPoint((rect.left + rect.right) / 2 - by.x, (rect.top + rect.bottom) / 2 - by.y)
    const behind = under.includes(el) ? under.slice(under.indexOf(el)) : []
    for (let at = el; at; at = up(at)) if (!behind.includes(at)) behind.push(at)
    let paper = 'rgb(255, 255, 255)'
    for (const at of behind) {
      const b = style(at)
      if (/^(img|video|canvas|picture)$/.test(at.localName) || b.backgroundImage !== 'none') return false
      const alpha = numbers(b.backgroundColor)[3]
      if (b.backgroundColor.startsWith('rgb') && alpha !== undefined) {
        if (alpha < 0.1) continue
        if (alpha < 0.9) return false
      }
      paper = b.backgroundColor
      break
    }
    if (!ink || !paper.startsWith('rgb')) return pen === paper
    const [a, b] = [light(ink), light(numbers(paper))].sort((x, y) => y - x)
    return (a + 0.05) / (b + 0.05) < 1.15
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
  // 그 자리의 맨 위가 정말 그 요소인지. 손이 닿지 않게 한 글(pointer-events: none)은 바로 아래의 조상까지 받는다.
  const touches = (x, y, el) => {
    const top = topAt(x, y)
    return !!top && (within(top, el) || (style(el).pointerEvents === 'none' && within(el, top)))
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
        if (touches(x, y, el)) return { x, y }
      }
    }
    return null
  }

  // ---- 글 읽기

  const whole = (rect, area) => rect.left >= area.left - 2 && rect.top >= area.top - 2 && rect.right <= area.right + 2 && rect.bottom <= area.bottom + 2
  // 글 조각에서 보이는 부분만 준다. 잘린 글은 낱말마다 본다.
  const seen = node => {
    let el = up(node)
    while (el && style(el).display === 'contents') el = up(el)
    if (!el || !node.data.trim()) return ''
    const range = node.ownerDocument.createRange()
    range.selectNodeContents(node)
    const rects = boxes(range, node).filter(r => r.right > r.left && r.bottom > r.top)
    const area = clip(el)
    const first = rects.map(r => meet(r, area)).find(m => m.right > m.left && m.bottom > m.top)
    if (!first || faint(el, first)) return ''
    if (rects.every(r => whole(r, area))) return rects.every(r => spot(el, [r])) ? node.data : words(node, el, range)
    return words(node, el, range)
  }
  const words = (node, el, range) => {
    const found = []
    for (const word of Array.from(node.data.matchAll(/\S+/g)).slice(0, 400)) {
      range.setStart(node, word.index)
      range.setEnd(node, word.index + word[0].length)
      const rects = boxes(range, node), area = clip(el)
      if (rects.length && rects.every(r => { const m = meet(r, area); return m.right - m.left > (r.right - r.left) / 2 && m.bottom - m.top > (r.bottom - r.top) / 2 }) && spot(el, rects)) found.push(word[0])
    }
    return found.join(' ')
  }
  const texts = el => {
    if (el.nodeType === 3) return seen(el)
    if (el.nodeType !== 1 || SILENT.has(el.localName) || hidden(el)) return ''
    const inner = Array.from(below(el), texts).join('')
    return style(el).display.startsWith('inline') ? inner : ` ${inner} `
  }
  // 그림만 있는 단추는 글이 없다. 이때만 사이트가 붙인 이름을 짧게 읽는다.
  const label = el => {
    const picture = el.querySelector('img[alt], svg title')
    return el.getAttribute('aria-label') || el.alt || el.title || (picture ? picture.alt || picture.textContent : '') || ''
  }
  const name = el => clean(el.localName === 'input' ? (BUTTONS.has(el.type) ? el.value : '') : texts(el), 120) || clean(label(el), 40)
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
    return text.replace(/\d{1,2}:\d{2}(:\d{2})?|\d+\s*(초|분|시간|sec|min)/g, '')
  }

  // ---- 화면의 사본

  const look = number => {
    const items = [], done = new Set()
    let run = []
    const add = (role, el, text, more) => { items.push({ role, el, text, enabled: true, checked: null, ...more }) }
    const flush = () => {
      if (!run.length) return
      const role = run.some(p => p.role === 'HEADING') ? 'HEADING' : run.some(p => p.role === 'BUTTON') ? 'BUTTON' : 'TEXT'
      const text = clean(run.map(p => p.text).join(''), role === 'TEXT' ? 300 : 120)
      if (text) add(role, up(run[0].node), text)
      run = []
    }
    const control = (el, role, target) => {
      done.add(el)
      const text = clean(Array.from(el.labels || [], texts).join(' '), 120) || name(el)
      add(role, target, text, { enabled: enabled(el), checked: checked(el), control: el })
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
          try { host = new URL(node.src).hostname } catch (_) { /* 주소가 없는 틀 */ }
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
          if (!native && node.querySelector('a[href],button,input,select,textarea,[role=button],[role=link]')) for (const child of below(node)) walk(child, 'BUTTON')
          else {
            const text = name(node)
            if (text && shown) add(role, node, text, { enabled: enabled(node), checked: role === 'OPTION' ? checked(node) : null })
          }
        }
        flush()
        return
      }
      const parent = up(node)
      const press = s.cursor === 'pointer' && mode !== 'BUTTON' && !/^(html|body|label)$/.test(node.localName) && !(parent && style(parent).cursor === 'pointer')
      const inner = /^h[1-6]$/.test(node.localName) || node.getAttribute('role') === 'heading' ? 'HEADING' : press ? 'BUTTON' : mode
      const block = !s.display.startsWith('inline') && s.display !== 'contents'
      if (block || press) flush()
      const before = items.length
      for (const child of below(node)) walk(child, inner)
      if (block || press) flush()
      if (press && items.length === before && spot(node, boxes(node, node))) {
        const text = clean(label(node), 40)
        if (text) add('BUTTON', node, text)
      }
    }
    walk(document.body, 'TEXT')
    flush()
    kept.look = number
    kept.items = items.slice(0, 150)
    for (const item of kept.items) if (item.role !== 'TEXT' && item.role !== 'HEADING') item.around = around(item.control || item.el)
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
  // 사본을 뜬 뒤로 그 단추와 둘레가 그대로일 때만 준다.
  const found = (number, ref) => {
    const item = kept.look === number ? kept.items[ref - 1] : null
    if (!item || item.role === 'TEXT' || item.role === 'HEADING' || item.role === 'FRAME') return null
    const el = item.control || item.el
    return el.isConnected && item.el.isConnected && enabled(el) && item.around === around(el) ? item : null
  }
  // 누를 자리를 화면 안으로 옮기고 그 점을 준다. 눌리는 동안 다른 것이 맞으면 페이지에 닿기 전에 막는다.
  const aim = (number, ref) => {
    const item = found(number, ref)
    if (!item) return null
    if (item.el.localName === 'option') {
      const select = item.el.closest('select')
      item.el.selected = true
      kept.picked.add(select)
      for (const type of ['input', 'change']) select.dispatchEvent(new Event(type, { bubbles: true }))
      return { done: true }
    }
    let at = spot(item.el, boxes(item.el, item.el))
    if (!at) {
      item.el.scrollIntoView({ block: 'center', inline: 'nearest', behavior: 'instant' })
      clips.clear()
      at = spot(item.el, boxes(item.el, item.el))
    }
    if (!at) return null
    disarm()
    kept.hit = 'none'
    const windows = new Set([window, item.el.ownerDocument.defaultView])
    const guard = event => {
      const path = event.composedPath()
      if (path.includes(item.el) || (item.control && path.includes(item.control))) {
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
    // 터치가 페이지에 아예 닿지 않았을 때만 부른다.
    case 'click': {
      const item = found(args[0], args[1])
      if (!item || !spot(item.el, boxes(item.el, item.el))) return false
      item.el.click()
      return true
    }
    case 'scroll': return scroll(args[0])
  }
})
