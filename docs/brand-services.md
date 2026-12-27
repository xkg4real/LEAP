# LEAP의 서비스 표시와 서체

서비스와 은행은 **이름**으로 구별하고, 로고 자리에는 머리글자나 범용 아이콘을 둔다. 다른 회사의 로고 그림은 앱에 넣지 않는다. 0.9.6까지 쓰던 로고 6개(ChatGPT, Claude, Spotify, YouTube Premium, 넷플릭스, 하나은행)는 0.9.7에서 뺐다. [판례 비교와 이유](logo-decision.md)

| 화면 | 표시 |
|---|---|
| 구독 서비스 | 이름의 첫 글자. ChatGPT(Ch)와 Claude(Cl)처럼 첫 글자가 같으면 두 글자 |
| 은행, 통신비, 전기요금, 직접 추가한 항목 | Lucide 범용 아이콘 |

머리글자는 LEAP의 서체와 공통 색으로 그린다. **그 회사의 글꼴, 색 조합, 글자 모양을 흉내 내지 않는다.** 흉내 내면 로고를 쓴 것과 비슷해진다. 이름은 항상 옆에 글자로 적고, **내 정보 → 앱 정보**와 스토어 설명에서 제휴 관계가 아니라고 알린다.

## 허락받은 로고를 넣을 때

1. 회사의 서면 허락이나, 제휴가 없는 앱도 쓸 수 있다고 적은 공식 문구를 확인한다.
2. 아래 표에 회사, 허락 문구, 주소, 확인한 날과 조건을 적는다.
3. 그 회사가 배포하는 원본을 쓰고 색과 모양을 바꾸지 않는다.

| 회사 | 허락 근거 | 확인일 | 조건 |
|---|---|---|---|
| Figma | “You may use the Figma marks to identify Figma or its products so long as you are truthful, fair, and not misleading”([사용 규정](https://www.figma.com/using-the-figma-brand/), [Brand Book](https://static.figma.com/uploads/6645755656177435f83e10b48d9947645b55a033)) | 2026-12-27 | 컬러 아이콘은 흰색이나 검은색 바탕에만 둔다. 색과 모양을 바꾸지 않고 여백을 넉넉히 둔다. LEAP의 표지가 더 크고 눈에 띄어야 하며 제휴로 보이면 안 된다. 회사가 허락을 거둘 수 있다. |

Figma 로고 원본은 [`pictograms/logos/figma.svg`](../pictograms/logos/figma.svg)에 있고 **아직 앱에는 넣지 않았다.**

아이콘 모음(Simple Icons, LobeHub 등)의 라이선스는 그림 파일의 저작권에 관한 것이며 상표 사용 허락이 아니다. 이전 로고 파일은 커밋 `e92b9b1`에 있다.

## 서체와 범용 아이콘

화면에는 [Pretendard Variable 1.3.9](https://github.com/orioncactus/pretendard/tree/v1.3.9)와 [Lucide 0.577.0](https://lucide.dev/) 아이콘을 사용한다. 안드로이드 앱에 [서체 라이선스](../androidApp/src/main/assets/Pretendard-LICENSE.txt)와 [아이콘 라이선스](../androidApp/src/main/assets/Lucide-LICENSE.txt)를 포함한다.
