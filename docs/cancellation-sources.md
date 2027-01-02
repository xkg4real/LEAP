# 개인 구독 해지 안내의 근거

2026-12-20 한국 시각 기준으로 [해지 안내 목록](../shared/src/commonMain/kotlin/io/github/xkg4real/leap/followup/Catalog.kt)에 쓰는 공식 한국어 도움말과 연결 주소를 확인했다. 서비스의 개인용 정기 구독을 대상으로 한다. 고객지원 문구와 메뉴는 변경될 수 있다.

## 결제처를 고르는 기준

현재 휴대폰과 실제 구독을 결제한 경로가 다를 수 있다. 영수증 또는 가입 확인 메일에서 청구 업체를 먼저 확인한다. 아래 5종은 ‘잘 모르겠어요’에서 공식 도움말로 연결한다. 추가 구독 13종은 [2026-12-29에 더한 주소](#2026-12-29에-더한-주소)를 쓴다. Google Play와 Apple 관리 링크는 실제로 해당 스토어에서 청구된 경우에만 사용한다. 모든 서비스가 두 스토어 결제를 지원한다는 의미는 아니다. LEAP에 이메일이나 결제 수단을 입력할 필요가 없다. 외부 링크는 고정된 HTTPS 주소만 쓴다.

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

## 2026-12-29에 더한 주소

[구독 63개 조사](cancel-survey.md)에서 공식 문서로 확인한 주소만 넣었다. 로그인하지 않고 조사해서 **실제 해지 화면은 보지 못했다.** 첫 출시 전에 휴대폰에서 하나씩 열어 본다. ‘열기’라고 적은 단추는 해지하거나 구독을 관리하는 화면을, ‘해지 안내 보기’라고 적은 단추는 공식 도움말을 연다. 해지 화면의 주소를 공식 문서에서 찾지 못한 곳은 짐작하지 않고 도움말을 연다.

### 카탈로그의 추가 구독 13종

| 서비스 | 직접 결제했을 때 여는 곳 | 공식 안내 |
|---|---|---|
| 티빙 | 도움말 | [중도 해지 안내](https://www.tving.com/help/early-termination) |
| 웨이브 | 도움말 | [자동결제 해지 공지](https://wavve.com/customer/notice_view?filterType=all&noticeId=3422&pageNum=1&searchWord=) |
| 왓챠 | 도움말 | [구독 해지](https://help.watcha.com/hc/ko/articles/31326576396825) |
| 디즈니+ | [해지 화면](https://www.disneyplus.com/account/cancel-subscription) | [멤버십 취소](https://help.disneyplus.com/ko/article/disneyplus-ko-kr-cancel) |
| 라프텔 | 도움말 | [멤버십 해지](https://help.laftel.net/hc/ko/articles/6011133529231) |
| 쿠팡 와우 | 도움말 | [쿠팡 뉴스룸의 자주 묻는 질문](https://news.coupang.com/archives/64216/) |
| 네이버플러스 멤버십 | 없음. 순서와 요청 문구만 준다 | 공식 해지 안내를 찾지 못했다 |
| 멜론 | 도움말 | [이용권 해지](https://faqs2.melon.com/web/faq/content.htm?faqId=QUES20140619000020) |
| 밀리의 서재 | 도움말 | [정기구독 해지](https://www.millie.co.kr/v3/customer/faq/871?type=category) |
| Google One | [Google One](https://one.google.com/)의 설정 | [멤버십 취소](https://support.google.com/googleone/answer/9056360?hl=ko) |
| iCloud+ | 도움말 | [Apple 기기 없이 iCloud+ 취소](https://support.apple.com/en-us/121290) |
| Apple Music | [Apple Music 웹](https://music.apple.com/)의 설정 | [웹에서 구독 취소](https://support.apple.com/en-us/118399) |
| Microsoft 365 | [구독 관리](https://account.microsoft.com/services/microsoft365) | [구독 취소](https://support.microsoft.com/ko-kr/accounts-billing/subscriptions/cancel-a-microsoft-365-subscription) |

- Google One의 설정 주소(`one.google.com/settings`)는 공식 도움말이 아니라 커뮤니티 글에서만 보여 쓰지 않는다.
- 티빙, 웨이브, 디즈니+, 라프텔, 밀리의 서재는 통신사나 제휴사로도 판다는 것을 확인해 ‘통신사·제휴사’를 더했다. 업체마다 해지하는 곳이 달라 주소 없이 [T 우주](https://m.tworld.co.kr/customer/faq/view?faq_Id=1606010683), [KT](https://help.kt.com/servicetip/ServiceTipInfo.do?idx=991), [LG U+ 유독](https://www.lguplus.com/pogg/cucn)의 메뉴 이름을 알려 준다.

### 카탈로그에 없는 구독

[해지하는 곳 목록](../shared/src/commonMain/kotlin/io/github/xkg4real/leap/cancel/CancelPlaces.kt)에 이름과 순서를 둔다. 카탈로그에 넣으면 결제 알림의 가맹점 이름과 저장 형식까지 달라지므로 따로 두었다. 주소는 조사 문서의 표에 있는 ‘해지 안내’와 같다. 주소 끝에 붙은 글 제목은 빼고 번호까지만 쓴다. 다음은 도움말이 아니라 관리하는 화면을 연다.

| 구독 | 여는 곳 | 근거 |
|---|---|---|
| Apple TV | `tv.apple.com` | [Apple TV 구독 취소](https://support.apple.com/en-us/118398) |
| Google AI Pro | `one.google.com` | [Google One 멤버십 취소](https://support.google.com/googleone/answer/9056360?hl=ko) |
| GitHub Copilot | `github.com/settings/billing` | [Copilot 요금제 변경](https://docs.github.com/en/copilot/how-tos/manage-your-account/view-and-change-your-copilot-plan) |
| Cursor | `cursor.com/dashboard/billing` | [구독 취소](https://cursor.com/help/account-and-billing/cancel.md) |
| Adobe Creative Cloud | `account.adobe.com/plans` | [구독 취소](https://helpx.adobe.com/manage-account/using/cancel-subscription.html) |
| LG U+ 유독 | `www.lguplus.com/pogg` | [유독 고객지원](https://www.lguplus.com/pogg/cucn) |
| 카카오 이모티콘 플러스, 톡클라우드 | `my.kakao.com` | [이모티콘 플러스 해지](https://cs.kakao.com/helps_html/1073198521?locale=ko), [톡서랍 플러스 해지](https://cs.kakao.com/helps_html/1073207251?locale=ko) |

- 원스토어, 배민클럽, 요기패스X, 컬리멤버스, 카카오 T 멤버스는 이용자용 공식 해지 안내를 찾지 못해 순서와 요청 문구만 준다.
- 끝난 상품은 해지할지 묻지 않고 끝났다고 알린다. 네이버 바이브와 신세계 유니버스 클럽은 2026-12-31, 쏘카패스는 2025-04-15, 트위치 한국 구독은 2024-02-27이다. 바이브의 날짜는 언론 보도로 확인했다.
- 앱이 모르는 구독과 직접 적은 항목은 고른 결제처가 스토어면 스토어의 구독 목록을 열고, 아니면 순서와 문구를 준다.

### 메일로 요청하는 곳

받는 사람이 해지 창구라고 회사가 밝힌 메일만 쓴다. 조사한 63개 가운데 **Grammarly 하나**다. 이용약관 8.8조가 해지 의사를 `care@superhuman.com`으로 보낼 수 있다고 적었다([약관](https://www.superhuman.com/legal/terms), 공개 약관 보관소의 사본으로 읽었다). 영어로 답하는 회사라 요청도 영어로 써 둔다. [웹](https://account.grammarly.com/subscription)에서도 해지할 수 있어 순서에 함께 적는다.

다음은 해지 창구라는 문장을 보지 못해 쓰지 않는다: 디즈니+ `help@disneyplus.kr`, 웨이브 `helpdesk@wavve.com`, 왓챠 `cs@watcha.com`, 라프텔 `help@laftel.net`, 윌라 `cs@welaaa.com`(일반 문의), Cursor `hi@cursor.com`(결제 문의와 청약철회), 리디 `help@ridi.com`(환불 요청).

### Android의 해지 후 추가 결제 문의

**왓챠 직접 결제**에서 명세서를 보고 추가 결제를 확인한 경우에만 메일 초안을 열 수 있다. [왓챠 홈페이지](https://watcha.com/ko-KR)에서 수집한 [2026년 3월 20일 공개 자료](https://github.com/rhfo0509/AEKKIM/blob/db82303a4627dd746a0319cdf6b3b9c5c17f775f/AI/scraper/result/test_result_20260320_101801.txt#L1214)에 ‘고객센터(이용 및 결제 문의)’로 `cs@watcha.com`이 적혀 있다. [수집 코드의 원본 주소](https://github.com/rhfo0509/AEKKIM/blob/db82303a4627dd746a0319cdf6b3b9c5c17f775f/AI/scraper/ott/watcha.py#L29)도 확인했다. 공식 홈페이지, 고객센터, Google Play에는 이 환경에서 403이 돌아와 현재 수신처를 다시 확인할 수 없었다. 주소와 본문을 먼저 보여 주고 고객센터의 현재 안내와 대조하도록 한다. 주소가 바뀌었거나 메일 앱이 없으면 문구 복사를 이용한다. 해지 신청에는 이 주소를 쓰지 않는다.

- **근거 확인** · 동의한 결제 앱의 숨기지 않은 재청구 후보 한 건이 있고 취소·일부 환불·다른 결제와 섞이지 않을 때 날짜와 금액을 보여 준다. 사용자가 명세서에서 대조하고 직접 선택할 때만 이번 문의에 넣는다. 날짜는 승인 알림이 도착한 기기 날짜다. 값이 다르면 넣지 않아도 된다. 선택과 금액은 해지 기록에 저장하지 않는다.
- **메일 전달** · 사용자가 ‘메일 앱 열기’를 누르면 고정 수신처, 제목, 화면에서 검토한 본문만 메일 앱에 전달한다. 발송은 사용자가 결정한다. 앱을 열었다가 돌아와도 발송·답변·해결을 추정하지 않는다. 예시 화면에서는 메일을 열지 않는다. 다른 결제처에는 초안 복사와 해당하는 도움말을 제공한다.
- **점검일** · 추가 결제를 확인한 날부터 3일 뒤로 정한다. 결제일 알림에 동의한 경우에만 휴대폰 알림을 예약한다. 점검일을 지우면 미해결 기록은 남는다. 날짜가 지나면 3일 뒤로 미루거나, 기록에서 직접 문의 해결을 선택할 수 있다. 해결하거나 확인 전으로 되돌리면 예약이 사라진다. 예전에 저장한 기록에는 점검일을 임의로 추가하지 않는다.
