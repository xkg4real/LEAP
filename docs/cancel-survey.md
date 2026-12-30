# 해지 버튼까지 누를 수 있는 구독 조사 (2026-12-29)

[채팅에서 구독 해지하기](cancel.md)의 2안을 어디에 쓸지 정하려고 구독 63개를 조사했다. 2안은 셋을 모두 만족할 때만 쓴다.

1. 약관이 사용자의 뜻에 따른 화면 자동 조작을 금지하지 않는다.
2. 본인인증, 비밀번호 재입력, 상담 없이 정해진 버튼만으로 끝난다.
3. 안드로이드 앱이나 모바일 웹에서 된다.

| 결과 | 수 | 앱에서 하는 일 |
|---|---|---|
| 2안 후보 | 7 | 실제 휴대폰에서 마지막 화면을 확인한 것부터 2안으로 켠다 |
| 1안 | 27 | 해지 화면을 열어 준다 |
| 확인할 것이 남음 | 25 | 1안으로 시작한다. 확인이 끝나면 옮긴다 |
| 끝났거나 한국에서 팔지 않음 | 4 | 끝난 상품이라고 알린다 |

조사 방법과 한계: 공개된 약관과 도움말, 검색 결과로 확인했다. 로그인하지 않았으므로 **실제 해지 화면은 하나도 보지 못했다.** 원문을 읽지 못하고 검색에 나온 발췌로 본 곳이 많다. 근거가 약하면 1안으로 두었다. 약관 해석은 법률 자문이 아니다.

## 2안 후보

Google Play로 결제한 구독은 어느 서비스든 Play 스토어 앱의 같은 순서로 해지한다. 순서 하나로 가장 많은 구독을 다룰 수 있어 먼저 만든다.

| 구독 | 판단과 남은 일 | 근거 |
|---|---|---|
| Google Play 정기 결제 | 한국용 약관 원문을 읽었다(Google 2026-07-30 발효, Google Play 2026-07-29). 자동화를 금지하는 문장은 웹의 `robots.txt`를 어기는 접근뿐이다. Play 스토어 웹의 구독 주소(`/store/account`)는 여기에 걸리므로 **앱 화면에서만** 한다. 할인이나 일시중지 제안이 끼어들면 멈춘다. 실제 마지막 화면 확인이 남았다 | [Google 약관](https://policies.google.com/terms?hl=ko&gl=KR) · [Google Play 약관](https://play.google.com/intl/ko_kr/about/play-terms/index.html) · [해지 안내](https://support.google.com/googleplay/answer/7018481?hl=ko&co=GENIE.Platform%3DAndroid) |
| Google One | Google One 앱에서만 한다. 순서가 짧고 버튼 이름이 분명하다. Google 약관은 읽었고 위와 같다. Google One의 추가 약관(`one.google.com`)은 아직 읽지 못했다. 함께 끝나는 구독이 있으면 먼저 알린다 | [약관](https://policies.google.com/terms?hl=ko&gl=KR) · [해지 안내](https://support.google.com/googleone/answer/9056360?hl=ko&co=GENIE.Platform%3DAndroid) |
| Microsoft 365 | 약관을 읽었다. 화면 자동 조작을 금지하는 문장이 없다. 휴대폰 화면에서 순서 확인이 남았다 | [약관](https://www.microsoft.com/en-us/servicesagreement) · [해지 안내](https://support.microsoft.com/ko-kr/accounts-billing/subscriptions/cancel-a-microsoft-365-subscription) |
| ChatGPT | 약관을 읽었다. 자료의 자동 추출만 금지한다. 휴대폰 화면과 마지막 확인 창 확인이 남았다 | [약관](https://openai.com/policies/row-terms-of-use/) · [해지 안내](https://help.openai.com/en/articles/7232927-canceling-your-chatgpt-subscription) |
| Google AI Pro | Google One과 같은 화면이다 | [약관](https://policies.google.com/terms) · [해지 안내](https://support.google.com/googleone/answer/9056360?hl=ko&co=GENIE.Platform%3DAndroid) |
| GitHub Copilot | 약관을 읽었다. 지나친 대량 자동 활동만 금지한다. 휴대폰 화면에서 순서 확인이 남았다 | [약관](https://docs.github.com/en/site-policy/acceptable-use-policies/github-acceptable-use-policies) · [해지 안내](https://docs.github.com/en/copilot/how-tos/manage-your-account/view-and-change-your-copilot-plan) |
| 라프텔 | 현행 약관을 읽었다. 매크로나 자동 접속 금지가 없다. 해지 사유 단계와 완료 글 확인이 남았다 | [약관](https://policy.laftel.net/service/2026_12/) · [해지 안내](https://help.laftel.net/hc/ko/articles/6011133529231-%EB%9D%BC%ED%94%84%ED%85%94-%EB%A9%A4%EB%B2%84%EC%8B%AD-%ED%95%B4%EC%A7%80) |

## 1안으로 정한 곳

Google Play로 결제했다면 아래 구독도 Play 스토어에서 해지하므로 위의 첫 줄을 따른다.

| 구독 | 까닭 | 근거 |
|---|---|---|
| Apple 구독 | Apple 웹사이트 약관이 자동 프로그램의 접근을 금지한다 | [약관](https://www.apple.com/kr/legal/internet-services/itunes/kr/terms.html) · [해지 안내](https://support.apple.com/en-us/118428?device-type=android) |
| YouTube Premium | 약관이 서면 허가 없는 자동화 접근을 모두 금지한다 | [약관](https://www.youtube.com/static?template=terms&hl=ko&gl=KR) · [해지 안내](https://support.google.com/youtube/answer/6308278?hl=ko&co=GENIE.Platform%3DAndroid) |
| iCloud+ | 약관이 자동화된 수단의 접근을 금지한다. 해지가 환불 요청 방식이다 | [약관](https://www.apple.com/legal/internet-services/icloud/kr/terms.html) · [해지 안내](https://support.apple.com/en-us/121290) |
| Apple Music | Apple 웹사이트 약관이 자동 프로그램의 접근을 금지한다 | [약관](https://www.apple.com/legal/internet-services/terms/site.html) · [해지 안내](https://support.apple.com/en-us/118399) |
| 넷플릭스 | 약관이 자동화된 수단의 접근을 금지한다 | [약관](https://help.netflix.com/legal/termsofuse) · [해지 안내](https://help.netflix.com/ko/node/407) |
| 디즈니+ | 약관이 서면 허락 없는 자동화 접근을 금지한다 | [약관](https://www.disneyplus.com/ko-kr/welcome/subscriber-agreement) · [해지 안내](https://help.disneyplus.com/ko/article/disneyplus-ko-kr-cancel) |
| Spotify | 가이드라인이 자동화된 수단으로 정보를 보거나 접근하는 것을 금지한다 | [약관](https://www.spotify.com/kr-ko/legal/user-guidelines/) · [해지 안내](https://support.spotify.com/kr-en/article/cancel-premium/) |
| Prime Video | Amazon 이용조건의 에이전트 조항을 지킬 방법이 없다 | [약관](https://www.amazon.com/gp/help/customer/display.html?nodeId=GLSBYFE9MGKKQXXM) · [해지 안내](https://www.primevideo.com/help?nodeId=GWGDSNXVPJ93UW5V) |
| Apple TV+ | Apple 웹사이트 약관이 자동 프로그램의 접근을 금지한다 | [약관](https://www.apple.com/kr/legal/internet-services/itunes/kr/terms.html) · [해지 안내](https://support.apple.com/en-us/118398) |
| 크런치롤 | 약관이 자동화 도구의 접근을 금지한다 | [약관](https://www.crunchyroll.com/tos/) · [해지 안내](https://help.crunchyroll.com/hc/en-us/articles/46070271612820-How-can-I-cancel-my-Premium-Membership) |
| X Premium | 자동화 규칙이 웹사이트를 스크립트로 조작하는 것을 금지하고 계정 정지를 예고한다 | [약관](https://x.com/en/tos) · [해지 안내](https://help.x.com/en/using-x/x-premium) |
| Discord Nitro | 사용자 계정의 자동화를 금지하고 계정 정지를 예고한다 | [약관](https://discord.com/terms) · [해지 안내](https://support.discord.com/hc/en-us/articles/19580873036695-How-to-Cancel-your-Nitro-Subscription) |
| Claude | 약관이 봇이나 스크립트의 접근을 금지한다 | [약관](https://www.anthropic.com/legal/consumer-terms) · [해지 안내](https://support.claude.com/en/articles/8325617-cancel-your-pro-max-or-ultra-subscription) |
| Cursor | 허용 이용 정책이 자동 수단의 접근을 금지한다 | [약관](https://cursor.com/acceptable-use-policy) · [해지 안내](https://cursor.com/help/account-and-billing/cancel.md) |
| Adobe Creative Cloud | 해지 도중 위약금을 사용자가 직접 보고 정해야 한다 | [약관](https://www.adobe.com/legal/terms.html) · [해지 안내](https://helpx.adobe.com/manage-account/using/cancel-subscription.html) |
| Figma | 허용 이용 정책이 서면 허락 없는 프로그램 방식 접근을 금지한다 | [약관](https://www.figma.com/legal/aup/) · [해지 안내](https://help.figma.com/hc/en-us/articles/360046216313-Upgrade-or-downgrade-your-plan) |
| LinkedIn Premium | 약관이 허가받지 않은 자동화와 화면 덧씌우기를 금지한다 | [약관](https://www.linkedin.com/legal/user-agreement) · [해지 안내](https://www.linkedin.com/help/linkedin/answer/a545578) |
| 티빙 | 약관이 매크로 등 자동화된 접속을 금지한다 | [약관](https://www.tving.com/policy/terms) · [해지 안내](https://www.tving.com/help/early-termination) |
| 왓챠 | 약관이 매크로와 AI 에이전트의 이용을 금지한다 | [약관](https://watcha.com/ko-KR/legals/agreement) · [해지 안내](https://help.watcha.com/hc/ko/articles/31326576396825-TV%EC%97%90%EC%84%9C-%EA%B5%AC%EB%8F%85-%EC%A4%91%EC%9D%B8%EB%8D%B0-%ED%95%B4%EC%A7%80%ED%95%98%EA%B3%A0-%EC%8B%B6%EC%96%B4%EC%9A%94) |
| 쿠팡플레이 | 약관이 사전 승인 없는 자동화 접근을 금지한다 | [약관](https://www.coupang.com/np/policies/terms) · [해지 안내](https://news.coupang.com/archives/64216/) |
| 벅스 | 해지 화면에서 비밀번호를 묻는다는 공식 안내가 있다 | [약관](https://music.bugs.co.kr/rules) · [해지 안내](https://help-desk.bugs.co.kr/bugs/faq/list?alias=bugs&categoryNo=4612) |
| 밀리의 서재 | 매크로 앱이 있는 휴대폰에서 앱 사용을 막는다고 밝혔다 | [약관](https://corp.millie.co.kr/policy/terms/) · [해지 안내](https://www.millie.co.kr/v3/customer/faq/871?type=category) |
| 리디셀렉트 | 매크로를 이름 그대로 금지하고 첫 적발부터 이용을 정지한다 | [약관](https://policy.ridi.com/legal/terms/) · [해지 안내](https://ridihelp.ridibooks.com/support/solutions/articles/154000207870--%EC%85%80%EB%A0%89%ED%8A%B8-%EA%B5%AC%EB%8F%85-%EC%9B%94%EC%A0%95%EC%95%A1-%ED%95%B4%EC%A7%80-%EB%B0%A9%EB%B2%95) |
| 교보문고 sam | 약관이 본인 확인을 거쳐 해지한다고 정했다 | [약관](https://sam.kyobobook.co.kr/dig/sam/terms) · [해지 안내](https://sam.kyobobook.co.kr/pricing) |
| 쿠팡 와우 멤버십 | 약관이 승인 없는 자동화 접근을 금지한다 | [약관](https://www.coupang.com/np/policies/terms) · [해지 안내](https://news.coupang.com/archives/64216/) |
| 네이버플러스 멤버십 | 허락 없는 자동화 수단과 외부 AI의 로그인을 막는다 | [약관](https://policy.naver.com/policy/service.html) |
| 컬리멤버스 | 매크로를 회원 자격 제한 사유로 적었다 | [약관](https://www.kurly.com/user-terms/agreement) |

## 확인할 것이 남은 곳

| 구독 | 남은 것 | 근거 |
|---|---|---|
| 삼성 갤럭시 스토어 정기 결제 | 한국 약관 원문과 마지막 확인 화면 | [약관](https://terms.account.samsung.com/contents/legal/kor/default/samsungapps.html) · [해지 안내](https://www.samsungsvc.co.kr/solution/885132) |
| 원스토어 정기결제 | 약관 원문과 이용자용 해지 순서 | [약관](https://m.onestore.co.kr/mobilepoc/web/clause/page.omp?termsCode=US010603) · [해지 안내](https://onestore-dev.gitbook.io/dev/tools/billing/v21/subs) |
| Audible | 약관 원문. 한국 이용자가 적어 뒤로 미룬다 | [약관](https://www.audible.com/legal/license-agreement) · [해지 안내](https://help.audible.com/s/article/cancel-membership?language=en_US) |
| Perplexity | 약관 원문. 할인 제안 때문에 순서가 일정하지 않다 | [약관](https://www.perplexity.ai/hub/legal/terms-of-service) · [해지 안내](https://www.perplexity.ai/help-center/en/articles/10354283-canceling-a-subscription) |
| Notion | 현행 약관과 휴대폰에서 되는지 | [약관](https://www.notion.com/terms) · [해지 안내](https://www.notion.com/help/upgrade-or-downgrade-your-plan) |
| Canva | 현행 약관과 허용 이용 정책 | [약관](https://www.canva.com/policies/terms-of-use/) · [해지 안내](https://www.canva.com/help/cancel-canva-plan/) |
| Dropbox | 현행 약관. 마지막 버튼 이름이 두 가지다 | [약관](https://www.dropbox.com/acceptable_use) · [해지 안내](https://help.dropbox.com/plans/downgrade-dropbox-individual-plans) |
| Grammarly | 약관 원문. 휴대폰에서 된다고 공식 안내가 밝혔다. 다음 후보 | [약관](https://www.superhuman.com/legal/acceptable-use) · [해지 안내](https://support.grammarly.com/hc/en-us/articles/115000090172-How-to-cancel-your-subscription) |
| Duolingo | 약관 원문과 마지막 버튼 | [약관](https://www.duolingo.com/terms) · [해지 안내](https://www.duolingo.com/help/12/cancel-my-super-duolingo-subscription) |
| 웨이브 | 약관의 금지행위 목록 전체 | [약관](https://www.wavve.com/customer/agreement?category=service) · [해지 안내](https://wavve.com/customer/notice_view?filterType=all&noticeId=3422&pageNum=1&searchWord=) |
| 멜론 | 약관 원문. 중도해지를 잘못 누르면 손해가 난다 | [약관](https://info.melon.com/terms/web/terms1_1.html) · [해지 안내](https://faqs2.melon.com/web/faq/content.htm?faqId=QUES20140619000020) |
| 지니뮤직 | 약관 원문. 해지할 때 바로 청구될 수 있어 뒤로 미룬다 | [약관](https://pay.genie.co.kr/buy/fUseAgreePopup) · [해지 안내](https://www.genie.co.kr/support/service/helpView?ct=6) |
| FLO | ‘비정상적인 방법의 접근’ 금지가 현행 약관에도 있는지 | [약관](https://www.music-flo.com/docs/cms/1) · [해지 안내](https://www.music-flo.com/purchase/voucher) |
| 윌라 | 약관 원문과 ‘해지 신청’ 뒤의 화면 | [약관](https://static.welaaa.co.kr/app-docs/terms.html) · [해지 안내](https://static.welaaa.co.kr/app-docs/privacy_Subscription.html) |
| 예스24 크레마클럽 | 약관 원문과 ‘해지예약’ 화면 | [약관](https://m.yes24.com/Momo/Member/agree.aspx) · [해지 안내](https://cremaclub.yes24.com/Bookclub/FAQ) |
| 배민클럽 | 고객용 약관과 공식 해지 안내 | [약관](https://terms.baemin.com/) |
| 요기패스X | 현행 약관과 공식 해지 안내 | [약관](https://www.yogiyo.co.kr/tos/) |
| 11번가와 T우주 | 약관과 버튼 순서. 즉시 해지와 예약 해지를 골라야 한다 | [약관](https://m.tworld.co.kr/customer/svc-info/notice/view?ntcId=21818) · [해지 안내](https://m.tworld.co.kr/customer/faq/view?faq_Id=1606010683) |
| KT 구독 | 약관. 상품마다 해지하는 곳이 다르다 | [해지 안내](https://help.kt.com/servicetip/ServiceTipInfo.do?idx=991) |
| LG U+ 유독 | 약관과 마지막 화면 | [약관](https://www.lguplus.com/footer/agreement) · [해지 안내](https://www.lguplus.com/pogg/cucn) |
| 카카오 이모티콘 플러스 | 유료서비스 약관의 ‘비정상적인 방법’에 해당하는지. 순서는 가장 분명하다. 다음 후보 | [약관](https://billing-web.kakao.com/kbill/terms/service) · [해지 안내](https://cs.kakao.com/helps_html/1073198521?locale=ko) |
| 톡서랍 플러스 | 위와 같다. 해지하면 백업한 대화가 지워질 수 있어 뒤로 미룬다 | [약관](https://billing-web.kakao.com/kbill/terms/service) · [해지 안내](https://cs.kakao.com/helps_html/1073207251?locale=ko) |
| 카카오 T 멤버스 | 약관과 공식 해지 안내 | [약관](https://policy.kakaomobility.com/viewer/?pageCode=TERMS) · [해지 안내](https://policy.kakaomobility.com/viewer/?pageCode=PAID_SERVICE) |
| 클래스101+ | 회원용 약관. 환불 버튼까지 누르면 바로 끝난다 | [해지 안내](https://docs.channel.io/classmate/ko/articles/%ED%81%B4%EB%9E%98%EC%8A%A4101-%EA%B5%AC%EB%8F%85-%ED%99%98%EB%B6%88-%EC%8B%A0%EC%B2%AD-%EB%B0%A9%EB%B2%95--feea2a4e) |
| 스픽 | 한국어 약관. 영문 약관은 지나친 요청만 금지한다. 다음 후보 | [약관](https://www.speak.com/terms) · [해지 안내](https://help.speak.com/en/articles/5355569-how-can-i-cancel-the-subscription) |

## 목록에서 뺄 곳

| 구독 | 까닭 | 근거 |
|---|---|---|
| Twitch 구독 | 2024년 2월부터 한국에서 구독을 팔지 않는다 | [약관](https://www.twitch.tv/p/en/legal/terms-of-service/) · [해지 안내](https://help.twitch.tv/s/article/cancelling-subscriptions?language=en_US) |
| 네이버 바이브 | 2026년 12월 31일에 끝난다. 정기결제는 이미 멈췄다 | [해지 안내](https://www.newsis.com/view/NISX20260827_0003765408) |
| 신세계 유니버스 클럽 | 2026년 12월 31일에 끝난다 | [약관](https://member.ssg.com/m/policies/terms.ssg) · [해지 안내](https://m.ssg.com/customer/faqSearchList.ssg?keyword=%ED%95%B4%EC%A7%80&src_area=ssgfaq) |
| 쏘카패스 | 끝난 상품이다 | [해지 안내](https://socar-notice.zendesk.com/hc/ko/articles/44312715187481--%EA%B3%B5%EC%A7%80-%EC%8F%98%EC%B9%B4%ED%8C%A8%EC%8A%A4-%EC%83%81%ED%92%88-%EC%A2%85%EB%A3%8C-%EC%95%88%EB%82%B4-25-04-15) |

## 결제처 613,911곳의 약관 분류

위의 63개는 도움말까지 하나씩 읽은 것이다. 나머지는 [로고 조사](logo-survey.md)에서 모은 저장된 약관 2,396,694쪽을 프로그램으로 다시 읽어 세 가지를 뽑았다: 구독이 있는지, 어떻게 해지한다고 적었는지, 자동화된 도구로 접속하거나 이용하는 것을 금지하는지.

| 분류 | 곳 | 한국 사이트 | LEAP이 하는 일 |
|---|---:|---:|---|
| 온라인으로 해지하고 자동 조작 금지 문장이 없음 | 16,332 | 193 | **3안 후보** |
| 자동화된 접속·이용을 금지 | 10,169 | 78 | 1안 |
| 자료 자동 수집 등만 금지 | 13,611 | 99 | 1안 |
| 자동화 관련 문장이 있어 더 확인해야 함 | 4,882 | 66 | 1안 |
| 메일, 전화, 서면, 앱 스토어 해지만 적혀 있음 | 12,258 | 113 | 1안 |
| 해지 방법이 적혀 있지 않음 | 45,225 | 597 | 1안 |
| 금융 사이트이거나 직접 조사에서 보류한 곳 | 226 | 2 | 1안 |
| **구독이 있는 곳 합계** | **102,703** | **1,148** | |
| 저장된 약관에 구독 문구가 없음 | 505,700 | 2,939 | 할 일 없음 |
| 본문을 읽지 못함 | 5,508 | 80 | 판정하지 않음 |
| **전체** | **613,911** | **4,167** | |

구독이 없는 곳까지 더하면 자동화된 접속·이용을 금지하는 곳은 24,730곳이다.

3안 후보와 금지하는 곳에는 직접 확인한 곳의 판정을 덮어썼다. 은행, 보험, 투자, 도박으로 보이는 주소는 후보에서 뺐다. 한국 사이트는 한국어 약관이거나 주소가 `.kr`로 끝나는 곳으로 세었다.

**얼마나 맞나**: 프로그램의 판정을 가린 채 표본을 따로 읽었다.

| 확인한 것 | 결과 |
|---|---|
| 처음 고른 후보 150곳에서 놓친 금지 문장 | 8곳(5.3%). 기준을 엄격하게 바꿔 4,886곳을 더 뺐다 |
| 엄격하게 고른 뒤 새 표본 240곳에서 놓친 금지 문장 | 0곳. 표본으로는 1.2%, 약 200곳까지 놓쳤을 가능성이 남는다 |
| ‘구독 문구 없음’ 80곳 가운데 실제로는 구독이 있는 곳 | 0곳 |
| 후보 240곳 가운데 실제로는 구독이 없거나 불분명한 곳 | 47곳. 해가 되지는 않지만 후보 수를 그대로 구독 수로 읽으면 안 된다 |

한계: ‘구독 문구 없음’은 저장된 약관에 그런 말이 없었다는 뜻이다. 유튜브, 쿠팡, 디즈니+를 포함해 직접 조사한 주소 10곳이 여기에 잘못 들어가 있어 조사 결과로 바로잡았다. 이름난 곳 말고도 더 있을 수 있다. 표본도 사람이 아니라 AI가 읽었다. 약관은 대부분 2025년에 저장된 것이고 영어 사이트가 많다. 약관이 막지 않는다는 뜻이지 실제 해지 화면에서 된다는 뜻이 아니다. 앱에는 사이트 이름을 담지 않고 확인용 값만 넣는다.

## 법과 플랫폼 규칙

- **Google Play 정책**: 사람이 정한 고정 순서대로 움직이는 자동화는 허용하고, 앱이 스스로 시작하고 계획하고 실행하는 것은 금지한다. 접근성 도구가 아닌 앱은 따로 고지하고 동의를 받고 심사를 받아야 한다. [접근성 API 정책](https://support.google.com/googleplay/android-developer/answer/10964491?hl=en), [고지와 동의](https://support.google.com/googleplay/android-developer/answer/10144311?hl=en)
- **정보통신망법 제48조**: 정당한 권한 없이 접근하는 것을 금지한다. 대법원은 이용자의 심부름꾼처럼 사실행위만 대신하면 이용자가 직접 쓰는 것과 같다고 볼 수 있다고 했고([2005도870](https://casenote.kr/대법원/2005도870)), 접근권한의 범위는 약관과 보호조치를 보고 판단한다고 했다([2021도1533](https://www.law.go.kr/precInfoP.do?precSeq=221765)). 그래서 본인이 자기 휴대폰에서 로그인하고 매번 직접 시작하게 하고, 약관이 금지하는 곳은 뺀다. 구독 해지를 대신 누르는 앱을 다룬 한국 판결은 찾지 못했다.
- **전자상거래법 제21조의2**: 가입보다 해지를 복잡하게 만드는 것을 금지한다. 업체의 의무이고 다른 앱의 자동 조작을 허용한다는 뜻은 아니다. [조문](https://casenote.kr/법령/전자상거래_등에서의_소비자보호에_관한_법률/제21조의2)
- **설치와 권한**: 스토어 밖에서 받은 앱은 안드로이드 13부터 접근성 설정이 막힐 수 있다. 고급 보호 모드에서는 접근성 도구가 아닌 앱의 접근성이 꺼진다. 접근성을 선언한 앱은 브라우저나 파일 앱으로 설치할 때 Play 프로텍트가 막는다. LEAP은 알림 읽기 때문에 이미 이 규칙의 대상이다. 보안 기능을 끄라고 안내하지 않는다.
- **은행 앱**: 토스와 은행 앱은 위험하다고 본 앱이 있으면 실행을 막을 수 있다. 접근성 권한만으로 막는지는 공식 기준을 찾지 못했다. 그래서 일을 마치면 권한을 바로 끈다.

공개하기 전에 변호사에게 정보통신망법 제48조와 업체별 약관을 검토받는다.
