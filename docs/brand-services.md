# LEAP의 서비스 표시와 서체

결제처와 은행은 **이름**으로 구별하고, 로고 자리에는 업종을 나타내는 [카테고리 그림](../pictograms/README.md)이나 범용 아이콘을 둔다. 다른 회사의 로고는 [아래 표](#허락받은-로고를-넣을-때)에 근거를 적은 것만 넣는다. 0.9.6까지 쓰던 로고 6개(ChatGPT, Claude, Spotify, YouTube Premium, 넷플릭스, 하나은행)는 0.9.7에서 뺐고, 0.9.9까지는 그 자리에 이름의 머리글자를 보여 줬다. [판례 비교와 이유](logo-decision.md)

| 화면 | 표시 |
|---|---|
| 구독, 고정비, 직접 추가한 항목, 결제 알림의 가맹점 | 업종 그림 34개 중 하나. 업종을 모르면 영수증 그림 |
| 로고 사용을 공개적으로 허락한 결제처 | 그 회사의 로고. 지금은 Figma 하나 |
| 자산, 월급, 이체, 목표, 점검처럼 앱이 정한 종류 | 직접 그린 그림 33개 중 하나. 이름은 공용 코어의 `KindIcons.kt`가 정한다 |
| 아래쪽 메뉴, 화살표, 뒤로처럼 화면을 조작하는 아이콘 | Lucide 범용 아이콘 |

같은 업종의 서비스는 같은 그림을 쓴다. ChatGPT와 Claude는 모두 로봇이다. **그림에 특정 회사의 색 조합이나 모양을 흉내 내지 않는다.** 흉내 내면 로고를 쓴 것과 비슷해진다. 이름은 항상 옆에 글자로 적고, **내 정보 → 앱 정보**와 스토어 설명에서 제휴 관계가 아니라고 알린다.

## 허락받은 로고를 넣을 때

1. 회사의 서면 허락이나, 제휴가 없는 앱도 쓸 수 있다고 적은 공식 문구를 확인한다.
2. 아래 표에 회사, 허락 문구, 주소, 확인한 날과 조건을 적는다.
3. 그 회사가 배포하는 원본을 쓰고 색과 모양을 바꾸지 않는다.

| 회사 | 허락 근거 | 확인일 | 조건 |
|---|---|---|---|
| Figma | “You may use the Figma marks to identify Figma or its products so long as you are truthful, fair, and not misleading, and you comply with these guidelines, including Figma’s Brand Book.”([사용 규정](https://www.figma.com/using-the-figma-brand/), [Brand Book](https://static.figma.com/uploads/6645755656177435f83e10b48d9947645b55a033)) | 2026-12-27 | 컬러 아이콘은 흰색이나 검은색 바탕에만 둔다. 색과 모양을 바꾸지 않고 여백을 넉넉히 둔다. LEAP의 표지가 더 크고 눈에 띄어야 하며 제휴로 보이면 안 된다. 회사가 허락을 거둘 수 있다. |

Figma 로고 원본은 [`pictograms/logos/figma.svg`](../pictograms/logos/figma.svg)에 있다. 앱에는 원본을 고치지 않고 흰 타일 가운데에 놓는다. 회사가 허락을 거두면 아래를 지운다. 그러면 카테고리 그림이 나온다.

- 공용 코어: `PayeeCategory.kt`의 `logos`에 있는 항목
- 원본: `pictograms/logos.json`의 항목과 `pictograms/logos/figma.svg`. 남겨 두면 `build.py`가 두 앱의 그림을 다시 만든다
- 안드로이드: `Icons.kt`의 `brand-figma`와 `drawable/brand_figma.xml`
- 아이폰: `Assets.xcassets/Payees/brand-figma.imageset`

그다음 `PayeeCategoryTest`와 `ModelTest`에서 로고를 확인하는 줄을 고치고 `pictograms/preview/app.png`를 다시 찍는다.

아이콘 모음(Simple Icons, LobeHub 등)의 라이선스는 그림 파일의 저작권에 관한 것이며 상표 사용 허락이 아니다. 이전 로고 파일은 커밋 `1cbd983`에 있다.

## 서체와 범용 아이콘

화면에는 [Pretendard Variable 1.3.9](https://github.com/orioncactus/pretendard/tree/v1.3.9)와 [Lucide 0.577.0](https://lucide.dev/) 아이콘을 사용한다. 안드로이드 앱에 [서체 라이선스](../androidApp/src/main/assets/Pretendard-LICENSE.txt)와 [아이콘 라이선스](../androidApp/src/main/assets/Lucide-LICENSE.txt)를 포함한다.
