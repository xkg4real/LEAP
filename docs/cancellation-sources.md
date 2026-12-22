# 개인 구독 해지 안내의 근거

2026-12-20 한국 시각 기준으로 [해지 안내 목록](../shared/src/commonMain/kotlin/io/github/xkg4real/leap/followup/Catalog.kt)에 쓰는 공식 한국어 도움말과 연결 주소를 확인했다. 서비스의 개인용 정기 구독을 대상으로 한다. 고객지원 문구와 메뉴는 변경될 수 있다.

## 결제처를 고르는 기준

현재 휴대폰과 실제 구독을 결제한 경로가 다를 수 있다. 영수증 또는 가입 확인 메일에서 청구 업체를 먼저 확인한다. 아래 5종은 ‘잘 모르겠어요’에서 공식 도움말로 연결한다. 추가 구독 13종은 영수증 확인과 일반적인 직접 결제 절차를 안내한다. Google Play와 Apple 관리 링크는 실제로 해당 스토어에서 청구된 경우에만 사용한다. 모든 서비스가 두 스토어 결제를 지원한다는 의미는 아니다. LEAP에 이메일이나 결제 수단을 입력할 필요가 없다. 외부 링크는 고정된 HTTPS 주소만 쓴다.

| 서비스 | 확인한 경로 | 공식 안내 |
|---|---|---|
| ChatGPT | 개인 계정의 설정 → 결제 → 플랜 취소. 스토어 구매는 Apple 또는 Google Play에서 취소한다. | [OpenAI 구독 취소](https://help.openai.com/ko-kr/articles/7232927) |
| Claude | 웹과 데스크톱의 설정 → 청구 → 취소. 스토어 구매는 Apple 또는 Google Play에서 취소한다. | [Anthropic 개인 요금제 취소](https://support.claude.com/ko/articles/8325617) |
| YouTube Premium | 직접 결제는 유료 멤버십에서 비활성화 후 취소 완료까지 진행한다. Apple, Google Play, 제휴사 결제는 각 청구처가 담당한다. | [YouTube 멤버십 취소](https://support.google.com/youtube/answer/6308278?hl=ko) · [제휴사 목록](https://support.google.com/youtube/answer/9927383?hl=ko) |
| 넷플릭스 | 멤버십 관리에서 해지 완료 후 이메일을 확인한다. 제휴사 결제는 계정의 멤버십 섹션에서 파트너를 찾는다. Apple 경로는 기존에 Apple에서 청구하는 구독에 한한다. | [넷플릭스 해지](https://help.netflix.com/ko/node/407) · [Apple을 통한 결제](https://help.netflix.com/ko/node/25097) |
| Spotify Premium | 계정의 요금제 변경에서 해지한다. 공유 요금제의 해지는 관리자가 처리한다. 제휴사 결제는 요금제 관리에서 문의처를 찾는다. Google Play 결제는 Google에서 관리한다. | [Spotify Premium 해지](https://support.spotify.com/kr-ko/article/cancel-premium/) · [Google Play 결제](https://support.spotify.com/kr-ko/article/google-play-help/) |

## 공통 경로와 검증 범위

- [Apple 구독 취소](https://support.apple.com/ko-kr/118428)에서 웹 구독 관리 링크와 iPhone의 설정 → 이름 → 구독 경로를 확인했다.
- [Google Play 정기 결제 취소](https://support.google.com/googleplay/answer/7018481?hl=ko)에서 정기 결제 목록 주소와 취소 절차를 확인했다. 앱 삭제만으로 정기 결제는 종료되지 않는다.
- 공식 안내 원문은 모두 열어 보았다. Apple과 YouTube의 관리 화면 링크는 공식 문서에 명시된 주소이지만 이 환경에서 직접 요청하면 HTTP 403이 반환됐다. 나머지 관리 링크도 비로그인 상태에서 첫 화면이나 로그인 경로까지만 확인했다. 구독 해지와 계정 변경은 수행하지 않았다.
- 배포 전 기기에서 외부 링크가 맞는 서비스로 열리는지, 다른 계정으로 접속했을 때 사용자가 결제처를 다시 선택할 수 있는지 확인한다. 링크를 열었다는 사실만으로 해지 성공 여부를 판단할 수 없다.
- 경로를 바꿀 때 공식 도움말과 실제 링크를 다시 확인하고, 이 문서와 [경로 시험](../shared/src/commonTest/kotlin/io/github/xkg4real/leap/followup/CatalogTest.kt)을 함께 갱신한다.
