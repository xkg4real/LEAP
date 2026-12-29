// 금융 비서 AI 구역의 움직임. 스크립트가 없거나 움직임을 줄인 기기에서는 모든 글이 그대로 보인다. 출시할 때 site.js로 옮긴다.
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

  for (const part of document.querySelectorAll('.stop, .pay')) {
    part.classList.add('wait');
    seen(part.querySelector('.days, .split')).then(() => part.classList.remove('wait'));
  }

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
