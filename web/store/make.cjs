// 스토어 아이콘(512×512)과 대표 이미지(1024×500)를 docs/store에 만든다.
// 먼저 앱 화면을 만든다: ./gradlew :androidApp:testDebugUnitTest --tests '*StoreShotsTest*'
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 1100, height: 1100 }, deviceScaleFactor: 1 });
  await page.goto('file://' + path.join(__dirname, 'art.html'));
  const ready = await page.evaluate(async () => {
    await document.fonts.load('750 66px Pretendard', '매달');
    await Promise.all([...document.images].map(image => image.decode()));
    return document.fonts.check('750 66px Pretendard', '매달');
  });
  if (!ready) throw new Error('Pretendard를 불러오지 못했습니다.');
  const out = path.join(__dirname, '../../docs/store');
  // Play는 아이콘을 투명도 채널이 있는 32비트 PNG로 받는다. 화면 캡처는 24비트로 나오므로 캔버스로 만든다.
  const icon = await page.evaluate(async () => {
    const canvas = Object.assign(document.createElement('canvas'), { width: 512, height: 512 });
    const draw = canvas.getContext('2d');
    draw.fillStyle = getComputedStyle(document.getElementById('icon')).backgroundColor;
    draw.fillRect(0, 0, 512, 512);
    draw.setTransform(512 / 72, 0, 0, 512 / 72, -18 * 512 / 72, -18 * 512 / 72);
    draw.fillStyle = '#fff';
    draw.fill(new Path2D(document.querySelector('#icon path').getAttribute('d')));
    return canvas.toDataURL('image/png').split(',')[1];
  });
  fs.writeFileSync(path.join(out, 'icon.png'), Buffer.from(icon, 'base64'));
  // Play는 대표 이미지에 투명도를 받지 않는다. 배경을 채웠으므로 결과는 24비트 PNG다.
  await page.locator('#feature').screenshot({ path: path.join(out, 'feature.png') });
  await browser.close();
})();
