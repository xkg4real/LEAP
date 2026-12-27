# 결제처 로고 규정 조사

2026-12-25에 정리했습니다. 로고를 허락 없이 써도 된다고 밝힌 결제처가 있는지 확인한 자료이며, 결론은 [판례 비교와 판단](logo-decision.md)에 있습니다.

## 결과

| | 수 |
|---|---:|
| 결제처로 분류한 사이트 | 613,935 |
| 규정을 읽은 곳 | 609,807 |
| 유지 가능 | 22 |
| 유지 불가능 | 609,785 |
| 저장된 본문이 부족해 판정하지 못함 | 4,128 |

결제처 한 곳은 인터넷 주소(도메인) 하나입니다. 주문, 결제, 환불처럼 거래를 뜻하는 말이 규정에 세 가지 이상 나오는 곳만 셌습니다.

## 방법

1. Common Crawl에서 나온 공개 자료 [FineWeb](https://huggingface.co/datasets/HuggingFaceFW/fineweb)과 [FineWeb-2](https://huggingface.co/datasets/HuggingFaceFW/fineweb-2)에서 약관, 이용조건, 상표·브랜드 페이지 3,165,631쪽을 골랐습니다.
2. 프로그램이 로고와 상표에 관한 문장을 분류했습니다.
3. 허락으로 보이는 4,138곳은 문장을 다시 읽었고, 통과한 곳은 저장된 페이지 전체를 읽고 확정했습니다.
4. 유명 결제처 102곳은 공식 규정을 하나씩 따로 읽었습니다. 이 판정이 프로그램의 판정보다 우선합니다.

## 정확도와 한계

- 무작위 300곳을 따로 읽은 결과 266곳(88.7%)이 실제 결제처였고, 13곳은 아니었으며, 21곳은 알 수 없었습니다. 이 비율이면 실제 결제처는 약 54만 곳입니다(95% 구간 51만 6천~56만 곳).
- 유지 불가능으로 나온 무작위 400곳에서 놓친 허락은 없었습니다. 표본으로는 최대 0.75%, 약 4천5백 곳까지 놓쳤을 가능성을 배제하지 못합니다.
- ‘금지’와 ‘문장 없음’의 경계는 대략입니다. 같은 표본에서 금지로 센 56곳 중 15곳은 금지 문장이 없었고, 나머지 344곳 중 5곳은 금지를 놓쳤습니다. 둘 다 유지 불가능이라 합계는 바뀌지 않습니다.
- 문서의 86%는 2025년에 저장됐고 86%는 영어 사이트입니다. 지금의 규정과 다를 수 있고, 전 세계 결제처를 모두 본 것도 아닙니다.

## 로고 사용을 허락한 22곳

로고를 넣기 전에 지금의 페이지에서 조건을 다시 확인해야 합니다. 지금 LEAP이 기본 목록으로 보여 주는 서비스는 여기에 없습니다.

| 결제처 | 허락 내용과 조건 | 문서 날짜 |
|---|---|---|
| [aave.com](https://aave.com/brand) | 웹사이트와 홍보물에서 로고를 써도 된다고 적었다. 변형하거나 다른 로고와 합치면 안 된다. | 2025-06-13 |
| [allpay.co.il](https://www.allpay.co.il/terms/terms-of-service) | 이용자와 제3자 모두 회사 평판을 해치지 않으면 로고를 쓸 수 있다. 회사가 언제든 거둘 수 있다. | 2025-06-24 |
| [arduino.cc](https://www.arduino.cc/en/trademark) | 용례표에서 Arduino 제품을 가리킬 때 이름과 로고를 모두 쓸 수 있다고 적었다. 제휴로 보이면 안 된다. | 2025-06-23 |
| [arrayfire.com](https://arrayfire.com/trademark-policy/) | 제품을 가리키거나 설명할 때는 사전 서면 허락 없이 이름과 로고를 써도 된다고 적었다. 보증이나 후원으로 보이거나 혼동을 주면 안 된다. | 2025-05-24 |
| [coderabbit.ai](https://www.coderabbit.ai/brand) | 로고를 자유롭게 가져다 쓰라고 적었다. 모양만 바꾸면 안 된다. | 2025-06-16 |
| [databend.com](https://www.databend.com/brand/) | 브랜드나 서비스를 가리킬 때 로고를 써도 된다. 색과 비율을 바꾸지 말고 여백을 둬야 한다. | 2025-06-17 |
| [eff.org](https://kittens.eff.org/press/logos?language=ar) | 합법적인 목적이면 어디든 로고를 써도 된다. 색을 바꾸거나 변형하면 안 된다. | 2025-06-25 |
| [figma.com](https://www.figma.com/using-the-figma-brand/) | Figma를 가리키는 데 로고를 써도 된다고 분명히 적었고, 지침에서 말하는 표지에는 로고도 들어간다. 따로 승인을 받으라는 조건은 없다. 컬러 아이콘은 흰색이나 검은색 바탕에만 쓰는 등 Brand Book의 [조건](brand-services.md#허락받은-로고를-넣을-때)을 지켜야 한다. | 2026-12-27 |
| [mariadb.com](https://mariadb.com/kb/en/mariadb-trademark-policy/) | 누구나 로고를 보여 줘도 된다고 적었다. 제휴나 보증으로 보이면 안 된다. | 2025-06-21 |
| [measurely.dev](https://measurely.dev/brand) | 다른 프로젝트에서 로고를 써도 된다고 적었다. 변형하거나 자기 제품을 나타내는 데 쓰면 안 된다. | 2025-06-16 |
| [plume.com](https://www.plume.com/legal/trademarks) | 제품과 서비스를 사실대로 알리는 용도는 허가 없이 된다. 로고도 상표에 포함된다. | 2025-06-24 |
| [readycms.io](https://www.readycms.io/en/brand-resources/) | 제품을 가리킬 때 로고를 써도 된다. 공식 보증으로 보이면 안 된다. | 2025-05-20 |
| [scdata.ai](https://scdata.ai/terms-of-service) | 사이트와 서비스를 가리킬 때 로고를 써도 된다. 다른 상품의 홍보나 보증에는 쓸 수 없다. | 2025-04-19 |
| [socontact.com](https://socontact.com/press-kit/) | 보도 자료 페이지에서 로고를 써도 된다고 적었다. 모양을 바꾸면 안 된다. | 2025-04-20 |
| [tgs.com](https://www.tgs.com/media-events/press-kit) | 서면 허락 없이 어떤 매체에든 로고를 복제해도 된다고 적었다. | 2025-06-24 |
| [top-games.net](https://top-games.net/branding) | 변형하지 않고 그 브랜드를 나타내는 한 로고를 자유롭게 쓸 수 있다. | 2025-06-14 |
| [treatyougoods.com](http://www.treatyougoods.com/conditions.php) | 이름과 로고를 개인용, 상업용으로 써도 된다. 오해를 부르는 사용은 안 된다. | 2025-06-13 |
| [twitch.tv](https://legal.twitch.com/legal/trademark/) | 지침에 명시된 사용은 사전 서면 허락이 필요 없다고 하고, 같은 페이지에서 Twitch와 그 서비스를 가리킬 때 브랜드 자산을 쓰라고 한다. LEAP이 결제처를 알아보게 하려고 보여 주는 것은 여기에 맞지만, 아래 조건을 모두 지켜야 한다. | 2025-06-14 |
| [vyopta.com](https://www.vyopta.com/legal/trademarks/) | 온라인 매체에서 해당 제품을 가리킬 때 서면 동의 없이 로고를 쓸 수 있다. ® 표시를 그대로 둬야 한다. | 2025-06-20 |
| [webroot.com](https://www.webroot.com/au/en/about/brand) | Webroot와 제품을 가리킬 때 상표를 쓰라고 허락한다. 로고를 네모 상자나 다른 모양 안에 넣으면 안 된다. | 2025-06-22 |
| [xata.io](https://lite.xata.io/brand) | 제공한 로고를 자유롭게 쓰라고 적었다. 지정한 배경색을 지켜야 한다. | 2025-06-17 |
| [yoast.com](https://yoast.com/about-us/brand-resource-center/) | 브랜드를 해치지 않는 범위에서 회사를 가리키는 데 로고를 쓸 수 있다. 관계가 있는 것처럼 보이면 안 된다. | 2025-06-19 |
