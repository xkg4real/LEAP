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
