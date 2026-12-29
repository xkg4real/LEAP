// 금융 비서 AI 구역의 움직임. 스크립트가 없으면 모든 글이 그대로 보인다. 출시할 때 site.js로 옮긴다.
(() => {
  const calm = matchMedia('(prefers-reduced-motion: reduce)');
  const asks = document.querySelector('.asks'), early = document.querySelector('.early'), tidy = document.querySelector('.tidy');
  if (!asks) return;

  /* 비서가 기록을 찾는 차례대로 한 줄씩 나타난다. 한 번만 보여 준다. */
  if (!calm.matches && 'IntersectionObserver' in window) {
    const watch = new IntersectionObserver(entries => {
      for (const { isIntersecting, target } of entries) {
        if (!isIntersecting) continue;
        watch.unobserve(target);
        target.closest('section').classList.remove('wait');
        target.closest('section').classList.add('hop');
      }
    }, { rootMargin: '0px 0px -22% 0px' });
    for (const [part, first, rows] of [[asks, '.steps-of', '.steps-of > div, .answer'], [early, 'ul', 'li']]) {
      part.querySelectorAll(rows).forEach((row, i) => row.style.setProperty('--i', i));
      part.classList.add('wait');
      watch.observe(part.querySelector(first));
    }
  }

  /* 눈이 마우스를 천천히 따라간다. */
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
  asks.addEventListener('pointermove', event => {
    if (event.pointerType !== 'mouse' || calm.matches) return;
    const box = leap.getBoundingClientRect(), near = value => Math.max(-1, Math.min(1, value));
    to.x = near((event.clientX - box.left - box.width / 2) / 420);
    to.y = near((event.clientY - box.top - box.height / 2) / 360);
    frame ||= requestAnimationFrame(look);
  });

  /* 저장과 되돌리기를 눌러 볼 수 있다. */
  const button = tidy.querySelector('button'), status = tidy.querySelector('[role=status]');
  button.hidden = false;
  button.addEventListener('click', () => {
    const saved = tidy.classList.toggle('saved');
    tidy.querySelector('h3').textContent = saved ? '2건을 바꿨어요' : '2건을 바꿀게요';
    button.textContent = saved ? '되돌리기' : '한 번에 저장';
    status.textContent = saved ? '저장했습니다.' : '되돌렸습니다.';
  });
})();
