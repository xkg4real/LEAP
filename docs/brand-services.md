# LEAP 브랜드 로고와 서체

서비스와 은행을 구별할 수 있도록 이름 옆에 해당 브랜드의 로고를 표시한다. 2026년 12월 20일 확인한 원본과 버전을 아래에 기록했다.

| 표시 대상 | 원본 SVG | 안드로이드 리소스와 색상 |
|---|---|---|
| ChatGPT | [LobeHub Icons 1.107.0 · OpenAI](https://cdn.jsdelivr.net/npm/@lobehub/icons-static-svg@1.107.0/icons/openai.svg) | [brand_chatgpt](../androidApp/src/main/res/drawable/brand_chatgpt.xml) · 흰 바탕에 검은 매듭 |
| Claude | [Simple Icons 16.41.0 · Claude](https://cdn.jsdelivr.net/npm/simple-icons@16.41.0/icons/claude.svg) | [brand_claude](../androidApp/src/main/res/drawable/brand_claude.xml) · 코럴 `#D97757` |
| Spotify | [Simple Icons 16.41.0 · Spotify](https://cdn.jsdelivr.net/npm/simple-icons@16.41.0/icons/spotify.svg) | [brand_spotify](../androidApp/src/main/res/drawable/brand_spotify.xml) · 초록 원 `#1ED760`과 검은 음파 |
| YouTube Premium | [Simple Icons 16.41.0 · YouTube](https://cdn.jsdelivr.net/npm/simple-icons@16.41.0/icons/youtube.svg) | [brand_youtube](../androidApp/src/main/res/drawable/brand_youtube.xml) · 빨간 바탕 `#FF0000`과 흰 재생 기호 |
| 넷플릭스 | [Simple Icons 16.41.0 · Netflix](https://cdn.jsdelivr.net/npm/simple-icons@16.41.0/icons/netflix.svg) | [brand_netflix](../androidApp/src/main/res/drawable/brand_netflix.xml) · 검은 바탕에 빨간 리본 `#E50914`과 양쪽 면 `#B1060F` |
| 하나은행 | [토스 정적 자산 · 하나은행](https://static.toss.im/icons/svg/icn-bank-hana.svg) | [brand_hana](../androidApp/src/main/res/drawable/brand_hana.xml) · 녹색 `#009476`과 빨간 점 `#DA2128` |

다섯 구독 서비스는 원본의 24 × 24 좌표계와 종횡비를 유지하고 SVG의 상대 좌표와 축약 명령을 안드로이드 `VectorDrawable`에서 읽을 수 있는 절대 좌표로 풀었다. OpenAI의 `evenOdd` 채우기 규칙을 유지했다. Spotify, YouTube, Netflix는 색상이 다른 부분을 원본의 하위 경로 단위로 분리했다. 기본색은 [Simple Icons 색상 자료](https://cdn.jsdelivr.net/npm/simple-icons@16.41.0/data/simple-icons.json), 넷플릭스의 양쪽 면 색은 [넷플릭스 아이콘 색상 예시](https://github.com/gilbarbara/logos/blob/master/logos/netflix-icon.svg)를 참고했다. UI에서 기호를 정사각형 영역에 맞추고 바탕을 따로 그리며 색상 필터를 적용하지 않는다.

하나은행 로고는 원본 24 × 24 좌표계에서 반투명 바탕과 바깥 여백을 제외한 14 × 14 영역을 사용한다. 심벌의 경로와 색은 유지하고 앱에서 연한 민트색 바탕을 그린다. 모든 로고는 앱에 포함하며 실행 중에 외부 서버에서 내려받지 않는다.

## 서체와 범용 아이콘

화면에는 [Pretendard Variable 1.3.9](https://github.com/orioncactus/pretendard/tree/v1.3.9)와 [Lucide 0.577.0](https://lucide.dev/) 아이콘을 사용한다. 안드로이드 앱에 [서체 라이선스](../androidApp/src/main/assets/Pretendard-LICENSE.txt)와 [아이콘 라이선스](../androidApp/src/main/assets/Lucide-LICENSE.txt)를 포함한다.

## 사용 조건

- 하나은행 심벌의 원본 SVG에는 별도의 재배포 허가가 표시되어 있지 않다. 공개 배포 전에 자산 이용 조건과 상표 사용 범위를 확인해야 한다.
- LobeHub 아이콘 패키지는 [MIT 라이선스](https://github.com/lobehub/lobe-icons/blob/979a584b5e04a0354532c3ec296092ce57d9a9c9/LICENSE)를 따른다. [저작권 표시와 허가문](../androidApp/src/main/assets/LobeHub-LICENSE.txt)을 앱에 포함했다.
- Simple Icons 모음은 [CC0 1.0](../androidApp/src/main/assets/SimpleIcons-LICENSE.txt)으로 제공되며, [별도 권리 안내](https://cdn.jsdelivr.net/npm/simple-icons@16.41.0/DISCLAIMER.md)에 따라 개별 로고에 별도 조건이 적용될 수 있다.
- 각 상표와 로고의 권리는 해당 소유자에게 있다. 아이콘 모음의 이용 조건만으로 상표 사용 허가가 부여되지는 않는다. LEAP과 각 회사의 제휴나 보증을 뜻하지 않는다. 공개 배포 전에는 서비스별 최신 브랜드 지침과 사용 허가 범위를 확인한다.
