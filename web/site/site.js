// 외부 라이브러리 없이 움직임만 맡는다. 스크롤은 브라우저의 것을 그대로 쓰고, 움직이는 값만 부드럽게 뒤따른다.
(() => {
  const root = document.documentElement;
  const story = document.querySelector('.story');
  const calm = matchMedia('(prefers-reduced-motion: reduce)');
  const mouse = matchMedia('(hover: hover) and (pointer: fine)');
  const clamp = (value, low = 0, high = 1) => Math.min(high, Math.max(low, value));

  // 목표로 천천히 다가가는 값들. 모두 도착하면 멈춘다.
  const values = new Map();
  let frame = 0, before = 0;
  const chase = (name, to, seconds, draw, start = to) => {
    const value = values.get(name) ?? { now: start };
    values.set(name, Object.assign(value, { to, seconds, draw }));
    if (!frame) { before = performance.now(); frame = requestAnimationFrame(step); }
  };
  function step(time) {
    const passed = Math.min((time - before) / 1000, .05);
    before = time;
    let moving = false;
    for (const value of values.values()) {
      if (value.now === value.to) continue;
      const near = Math.abs(value.to - value.now) < .0004;
      value.now = near || calm.matches ? value.to : value.now + (value.to - value.now) * (1 - Math.exp(-passed / value.seconds));
      value.draw(value.now);
      moving = true;
    }
    frame = moving ? requestAnimationFrame(step) : 0;
  }

  /* 햇빛이 마우스를, 손가락으로 볼 때는 스크롤을 따라간다. */
  for (const part of document.querySelectorAll('[data-light]')) {
    const light = part.querySelector('.light');
    const move = (x, y) => {
      chase(part.id + 'x' + part.className, x, .55, v => light.style.setProperty('--x', `${v * part.clientWidth - light.clientWidth / 2}px`), .78);
      chase(part.id + 'y' + part.className, y, .55, v => light.style.setProperty('--y', `${v * part.clientHeight - light.clientHeight / 2}px`), .3);
    };
    part.addEventListener('pointermove', event => {
      if (!mouse.matches || calm.matches) return;
      const box = part.getBoundingClientRect();
      move((event.clientX - box.left) / box.width, (event.clientY - box.top) / box.height);
    });
    addEventListener('scroll', () => {
      if (mouse.matches || calm.matches) return;
      const box = part.getBoundingClientRect();
      const seen = clamp((innerHeight - box.top) / (innerHeight + box.height));
      if (seen > 0 && seen < 1) move(.95 - seen * .55, .1 + seen * .5);
    }, { passive: true });
  }

  if (!story) return;

  /* 해지한 날부터 다음 결제일까지의 칸과 월급의 비율이 화면에 들어올 때 차례로 채워진다. */
  if (!calm.matches && 'IntersectionObserver' in window) {
    const watch = new IntersectionObserver(entries => {
      for (const { isIntersecting, target } of entries) if (isIntersecting) {
        watch.unobserve(target);
        target.closest('section').classList.remove('wait');
      }
    }, { root: document, rootMargin: '99999px 0px -14% 0px' });
    for (const part of document.querySelectorAll('.days, .split')) {
      part.closest('section').classList.add('wait');
      watch.observe(part);
    }
  }

  /* 메뉴가 지금 지나는 구역의 색을 입는다. */
  const top = document.querySelector('.top');
  const parts = document.querySelectorAll('main > section');
  const paint = () => {
    const part = [...parts].findLast(part => part.getBoundingClientRect().top <= 40);
    const under = document.querySelector('.foot').getBoundingClientRect().top <= 40 ? '' : `on-${(part ?? story).classList[0]}`;
    for (const name of [...top.classList]) if (name.startsWith('on-') && name !== under) top.classList.remove(name);
    if (under) top.classList.add(under);
  };
  const film = story.querySelector('.film');
  const video = film.querySelector('video');
  const opening = story.querySelector('.opening');
  const steps = [...story.querySelectorAll('.step')];
  const phones = steps.map(part => part.querySelector('.phone'));

  /* 소개 영상 */
  const reel = opening.querySelector('.reel');
  const pause = reel.querySelector('.pause');
  const marks = [...reel.querySelectorAll('[data-at]')];
  const sum = reel.querySelector('.sum span');
  const cuts = [0, 4, 8.4, 12.8, 19.8]; // film/make.sh의 장면이 바뀌는 시각
  let wanted = !calm.matches && !navigator.connection?.saveData;
  let seen = true;
  const play = () => (wanted && seen && !document.hidden ? video.play().catch(() => { wanted = false; show(); }) : video.pause());
  const show = () => {
    opening.classList.toggle('paused', !wanted);
    pause.setAttribute('aria-label', wanted ? '영상 멈추기' : '영상 재생하기');
  };
  const mark = () => {
    const time = video.currentTime % cuts[4];
    marks.forEach((button, i) => {
      const here = time >= cuts[i] && time < cuts[i + 1];
      here ? button.setAttribute('aria-current', 'true') : button.removeAttribute('aria-current');
      button.style.setProperty('--done', here ? (time - cuts[i]) / (cuts[i + 1] - cuts[i]) : 0);
    });
    // 장면의 항목과 금액. 마지막 장면은 휴대폰 화면에 합계가 나오므로 비운다.
    const now = marks.find(button => button.hasAttribute('aria-current') && button.dataset.sum);
    if (sum.shown !== now) {
      sum.shown = now;
      sum.classList.remove('in');
      setTimeout(() => {
        if (!now || sum.shown !== now) return;
        sum.innerHTML = `<small>${now.textContent}</small> ${now.dataset.sum}`;
        sum.classList.add('in');
      }, sum.textContent ? 350 : 0);
    }
    if (!video.paused) requestAnimationFrame(mark);
  };
  reel.hidden = false;
  video.addEventListener('play', mark);
  video.addEventListener('seeked', mark);
  pause.addEventListener('click', () => { wanted = !wanted; show(); play(); });
  reel.addEventListener('click', event => { if (event.target.dataset.at) video.currentTime = +event.target.dataset.at; });
  document.addEventListener('visibilitychange', play);
  show();
  mark();

  /* 영상이 휴대폰 화면으로 줄어드는 첫 장면. 낮은 화면이나 움직임을 줄인 기기에서는 쓰지 않는다. */
  let pinned = false, place = null, soft = 0;
  // 물건이 나오는 장면은 화면 가운데가, 휴대폰이 나오는 마지막 장면은 영상 속 휴대폰이 앱 화면 자리로 간다.
  const slide = phone => {
    const mix = (a, b) => (a + (b - a) * phone) * soft;
    video.style.transform = `translate(${mix(place.x, place.phone.x).toFixed(1)}px, ${mix(0, place.phone.y).toFixed(1)}px) scale(${(1 + mix(0, place.phone.size - 1)).toFixed(4)})`;
  };
  // 영상 안에서 휴대폰의 가운데와 높이. film/make.sh에서 얹은 자리와 같다.
  const drawn = { wide: { w: 1920, h: 1080, x: 1306, y: 540, tall: 930 }, tall: { w: 720, h: 1280, x: 360, y: 500, tall: 740 } };
  const meet = (x, y, height, stage) => {
    const at = drawn[matchMedia('(orientation: portrait)').matches ? 'tall' : 'wide'];
    const scale = Math.max(stage.width / at.w, stage.height / at.h), size = height / (at.tall * scale);
    return { size, x: x - (at.x - at.w / 2) * scale * size, y: y - (at.y - at.h / 2) * scale * size };
  };
  const measure = () => {
    pinned = !calm.matches && innerHeight >= 540;
    root.classList.toggle('pin', pinned);
    if (!pinned) {
      film.style.cssText = opening.style.cssText = video.style.cssText = '';
      return;
    }
    root.style.setProperty('--rx', '0deg');
    root.style.setProperty('--ry', '0deg');
    const edge = phones[0].clientWidth * .0213, box = phones[0].getBoundingClientRect(), stage = film.parentElement.getBoundingClientRect();
    place = {
      left: box.left - stage.left + edge, right: stage.right - box.right + edge,
      top: box.top - stage.top + edge, bottom: stage.bottom - box.bottom + edge,
      round: box.width * .112, x: box.left + box.width / 2 - stage.width / 2,
    };
    place.phone = meet(place.x, box.top - stage.top + box.height / 2 - stage.height / 2, box.height, stage);
  };
  const draw = at => {
    if (!pinned || !place) return;
    const size = clamp(at / .9);
    soft = size * size * (3 - 2 * size);
    const inset = side => `${(place[side] * soft).toFixed(2)}px`;
    // 위쪽은 먼저 내려와서 메뉴와 겹치지 않는다.
    film.style.clipPath = `inset(${(place.top * clamp(at / .16)).toFixed(2)}px ${inset('right')} ${inset('bottom')} ${inset('left')} round ${(place.round * soft).toFixed(2)}px)`;
    film.style.opacity = 1 - clamp((at - .92) / .2);
    film.style.visibility = at > 1.13 ? 'hidden' : '';
    root.style.setProperty('--shown', clamp((at - .78) / .12));
    chase('phone', video.currentTime > cuts[3] && video.currentTime < cuts[4] ? 1 : 0, .2, slide);
    slide(values.get('phone').now);
    opening.style.opacity = 1 - clamp(at / .26);
    root.style.setProperty('--veil', 1 - clamp((at - .1) / .4));
    opening.style.transform = `translateY(${(-at * 60).toFixed(1)}px)`;
    opening.style.visibility = at > .28 ? 'hidden' : '';
    const now = at < .72 ? -1 : at < 1.9 ? 0 : at < 2.75 ? 1 : 2;
    steps.forEach((part, i) => {
      part.classList.toggle('on', i === now);
      part.classList.toggle('past', i < now);
    });
  };
  const scrolled = () => {
    const at = (scrollY - story.offsetTop) / innerHeight;
    paint();
    top.classList.toggle('over', at < (pinned ? .08 : .9));
    if (seen !== at < 1.1) { seen = at < 1.1; play(); }
    if (pinned) chase('story', at, .11, draw);
  };
  const settle = () => { measure(); scrolled(); if (pinned) draw(values.get('story').now); play(); };
  // 고정된 첫 장면에서는 앱 화면이 자리를 잡는 곳까지 내려간다.
  opening.querySelector('[href="#look"]').addEventListener('click', event => {
    if (!pinned) return;
    event.preventDefault();
    scrollTo({ top: story.offsetTop + innerHeight * 1.25, behavior: 'smooth' });
    document.getElementById('look').focus({ preventScroll: true });
  });
  addEventListener('scroll', scrolled, { passive: true });
  addEventListener('resize', settle);
  calm.addEventListener('change', () => { wanted = !calm.matches; show(); settle(); });
  addEventListener('pointermove', event => {
    if (!pinned || !mouse.matches || (values.get('story')?.now ?? 0) < 1.1) return;
    chase('ry', (event.clientX / innerWidth - .5) * 9, .35, v => root.style.setProperty('--ry', `${v.toFixed(3)}deg`), 0);
    chase('rx', (.5 - event.clientY / innerHeight) * 7, .35, v => root.style.setProperty('--rx', `${v.toFixed(3)}deg`), 0);
  });
  settle();
})();

// 금융 비서 AI가 답하는 모습. 스크립트가 없거나 움직임을 줄인 기기에서는 모든 글이 그대로 보인다.
(() => {
  const asks = document.querySelector('.asks');
  if (!asks) return;
  const calm = matchMedia('(prefers-reduced-motion: reduce)');
  const sleep = time => new Promise(done => setTimeout(done, time));
  /* 화면에 들어왔거나 이미 지나갔으면 끝난다. 다른 사이트 안에 넣어도 여백이 맞도록 root를 정한다. */
  const seen = part => new Promise(done => {
    const watch = new IntersectionObserver(entries => {
      if (!entries.some(entry => entry.isIntersecting)) return;
      watch.disconnect();
      done();
    }, { root: document, rootMargin: '99999px 0px -14% 0px' });
    watch.observe(part);
  });

  /* 눈이 마우스와 지금 찾는 기록을 천천히 따라간다. */
  const leap = asks.querySelector('.leap'), now = { x: 0, y: 0 }, to = { x: 0, y: 0 };
  let frame = 0;
  const look = () => {
    let far = 0;
    for (const side of ['x', 'y']) {
      now[side] += (to[side] - now[side]) * .09;
      far = Math.max(far, Math.abs(to[side] - now[side]));
      leap.style.setProperty(`--look-${side}`, now[side].toFixed(3));
    }
    frame = far > .004 ? requestAnimationFrame(look) : 0;
  };
  const aim = (x, y) => {
    const box = leap.getBoundingClientRect(), near = value => Math.max(-1, Math.min(1, value));
    to.x = near((x - box.left - box.width / 2) / 420);
    to.y = near((y - box.top - box.height / 2) / 360);
    frame ||= requestAnimationFrame(look);
  };
  const hop = () => {
    leap.classList.remove('hop');
    leap.getBoundingClientRect();
    leap.classList.add('hop');
  };

  /* 저장과 되돌리기를 눌러 볼 수 있다. */
  const turn = asks.querySelector('.turn'), save = turn.querySelector('button'), status = turn.querySelector('[role=status]');
  save.hidden = false;
  save.addEventListener('click', () => {
    const saved = turn.classList.toggle('saved');
    turn.querySelector('h3').textContent = saved ? '2건을 바꿨어요' : '2건을 바꿀게요';
    save.textContent = saved ? '되돌리기' : '한 번에 저장';
    status.textContent = saved ? '저장했습니다.' : '되돌렸습니다.';
  });
  if (calm.matches || !('IntersectionObserver' in window)) return;

  /* 묻는 말이 올라오면 기록을 하나씩 찾고, 금액을 계산하고, 답을 써 내려간다. */
  const state = asks.querySelector('.state'), doing = state.querySelector('span'), button = state.querySelector('button');
  const rows = [...asks.querySelectorAll('.steps-of > div')], answer = asks.querySelector('.answer'), note = asks.querySelector('.reply .small');
  const sum = rows.at(-1).querySelector('dd'), total = sum.textContent, words = answer.textContent;
  let turnOf = 0, playing = false, finished;
  const answered = new Promise(done => { finished = done; });

  const end = () => {
    turnOf++;
    playing = false;
    asks.classList.remove('play', 'sending');
    for (const part of [...rows, answer, note]) part.classList.remove('in', 'got');
    sum.textContent = total;
    sum.style.minWidth = '';
    answer.textContent = words;
    button.textContent = '다시 보기';
    to.x = to.y = 0;
    frame ||= requestAnimationFrame(look);
    finished();
  };
  const count = async going => {
    const goal = Number(total.replace(/\D/g, '')), start = performance.now();
    for (let part = 0; part < 1 && going();) {
      part = Math.min(1, (performance.now() - start) / 900);
      sum.textContent = `${(Math.round(goal * (1 - (1 - part) ** 3) / 1000) * 1000).toLocaleString('ko-KR')}원`;
      await new Promise(requestAnimationFrame);
    }
  };
  const write = async going => {
    const shown = document.createElement('span'), rest = document.createElement('span');
    shown.className = 'shown';
    rest.className = 'rest';
    rest.textContent = words;
    answer.replaceChildren(shown, rest);
    for (let at = 0; at < words.length && going();) {
      at = Math.min(words.length, at + 1 + at % 2);
      shown.textContent = words.slice(0, at);
      rest.textContent = words.slice(at);
      await sleep(/[.]\s?$/.test(shown.textContent) ? 260 : 38);
    }
  };
  const play = async () => {
    const mine = ++turnOf, going = () => mine === turnOf;
    playing = true;
    sum.style.minWidth = `${sum.offsetWidth}px`;
    asks.classList.add('play');
    doing.textContent = '';
    button.textContent = '바로 보기';
    hop();
    await sleep(900);
    for (const row of rows) {
      await seen(row);
      if (!going()) return;
      doing.textContent = row.dataset.doing;
      const box = row.getBoundingClientRect();
      aim(box.left + box.width / 2, box.top + box.height / 2);
      row.classList.add('in');
      await sleep(row === rows.at(-1) ? 600 : 850);
      if (!going()) return;
      row.classList.add('got');
      if (row === rows.at(-1)) await count(going);
      await sleep(260);
    }
    if (!going()) return;
    doing.textContent = answer.dataset.doing;
    await seen(answer);
    if (!going()) return;
    answer.classList.add('in');
    await write(going);
    if (!going()) return;
    note.classList.add('in');
    await sleep(500);
    if (!going()) return;
    end();
    hop();
  };

  state.hidden = false;
  asks.classList.add('play', 'sending');
  turn.classList.add('wait');
  seen(asks.querySelector('h2')).then(async () => {
    asks.classList.remove('sending');
    await sleep(350);
    if (!turnOf) play();
  });
  button.addEventListener('click', () => playing || !turnOf ? end() : play());

  /* 이어서 부탁하면 바꿀 내용을 적어 보여 준다. 앞의 답을 읽는 중이면 잠시 기다린다. */
  seen(turn.querySelector('.said')).then(async () => {
    if (answer.getBoundingClientRect().bottom > innerHeight * .3) await Promise.race([answered, sleep(2500)]);
    turn.classList.replace('wait', 'busy');
    await sleep(1300);
    turn.classList.remove('busy');
  });
  asks.addEventListener('pointermove', event => {
    if (event.pointerType === 'mouse' && !playing) aim(event.clientX, event.clientY);
  });
})();
