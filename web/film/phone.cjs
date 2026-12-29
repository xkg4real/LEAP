// 소개 영상 마지막 장면에 얹을 휴대폰 그림(투명 배경)을 만든다. 사용법: node phone.cjs <앱 화면 폴더> <결과 폴더>
const { chromium } = require('playwright');
const { readFileSync } = require('fs');
const [shots, out] = process.argv.slice(2);

(async () => {
  const browser = await chromium.launch();
  for (const [size, height] of [['wide', 930], ['tall', 740]]) for (const name of ['1-today', '4-ask']) {
    const page = await browser.newPage({ viewport: { width: 760, height: 1120 } });
    const image = readFileSync(`${shots}/${name}.png`).toString('base64');
    // 웹사이트의 .phone과 같은 비율이다. 창이 왼쪽에 있으므로 그림자는 오른쪽 아래로 진다.
    await page.setContent(`<style>
      body { margin: 0; height: 1120px; display: grid; place-items: center; background: none; }
      div { height: ${height}px; aspect-ratio: 1128 / 2388; box-sizing: border-box; padding: ${height * 24 / 2388}px; border-radius: ${height * .063}px;
        background: #0d1a2b; box-shadow: ${height * .035}px ${height * .04}px ${height * .07}px rgb(8 16 26 / .5), inset 0 0 0 1.5px #42536a; }
      img { display: block; width: 100%; height: 100%; border-radius: ${height * .053}px; }
    </style><div><img src="data:image/png;base64,${image}"></div>`);
    await page.waitForFunction(() => document.images[0].complete);
    await page.screenshot({ path: `${out}/${size}-${name}.png`, omitBackground: true });
    await page.close();
  }
  await browser.close();
})();
