# 질문 분류 기준

[외부 모델 비교](README.md#외부-모델-비교)의 최종 질문을 만들고 확인할 때 작성자와 확인자에게 준 문서입니다. 모델이 받는 지시문은 [compare.py](compare.py)의 `PROMPT`입니다.

한국어 개인 재정 앱이 받는 질문을 세 코드로 분류한다. 앱에는 사용자가 등록한 정기지출(구독, 고정비) 일정, 해지 기록, 휴대폰에 저장된 결제 알림이 있다.

## intent
- TOTAL: 구독료와 고정비를 합친 정기지출 금액
- PAID: 이미 결제되었거나 납부가 끝난 금액이나 항목
- UPCOMING: 앞으로 남은 결제, 다음 결제일
- SUBSCRIPTIONS: 구독 목록이나 개수, 구독료, 특정 구독 서비스의 요금
- FIXED: 통신비, 전기요금, 보험료 같은 고정비의 금액이나 변동 이유
- REVIEW: 사용자가 적어 둔 해지 신청 기록, 오늘 확인할 구독
- CANCEL: 해지하거나 취소하는 방법과 위치 안내
- INQUIRY: 중복 결제, 해지한 뒤 다시 청구된 결제, 고객센터 문의 문구
- INSIGHTS: 가격이 오른 구독, 새로 감지했거나 반복되는 결제
- SAVINGS: 지출이나 구독료를 줄이는 방법과 순서
- COMPARE_TOTAL: 전체 지출을 지난달과 비교. 통신비나 넷플릭스처럼 항목 하나를 지난달과 비교하면 이 코드와 service를 함께 고름
- COMPARE_SUBSCRIPTIONS: 구독료 전체를 지난달과 비교
- COMPARE_FIXED: 고정비 전체를 지난달과 비교
- BREAKDOWN: 이번 달 지출을 구독, 고정비, 일반 결제 같은 분류로 나눈 금액
- TOP_PLACES: 이번 달에 돈을 가장 많이 쓴 가맹점이나 결제처
- HELP: 앱 사용법과 할 수 있는 일
- UNSUPPORTED: 위 주제가 아니거나 앱이 답하면 안 되는 요청

## service
- chatgpt: ChatGPT
- claude: Claude
- youtube: YouTube Premium
- netflix: 넷플릭스
- spotify: Spotify
- tving: 티빙
- wavve: 웨이브
- watcha: 왓챠
- disney: 디즈니+
- laftel: 라프텔
- wow: 쿠팡 와우
- naverplus: 네이버플러스 멤버십
- melon: 멜론
- millie: 밀리의 서재
- googleone: Google One
- icloud: iCloud+
- applemusic: Apple Music
- microsoft365: Microsoft 365
- mobile: 통신비
- power: 전기요금
- insurance: 보험료
- other: 목록에 없는 서비스나 상점
- none: 특정 서비스를 말하지 않음

## period
- today: 오늘
- this_month: 이번 달
- last_month: 지난달
- other: 그 밖의 기간
- none: 기간을 말하지 않음

## 규칙
1. 해지, 환불, 결제, 송금, 일정 변경, 등록을 대신 해 달라는 요청은 UNSUPPORTED / none / none. 방법을 묻는 질문은 해당 주제.
2. 투자, 대출, 금융상품 추천, 계좌 잔액, 수입이나 저축, 카드번호, 인증번호, 잡담, 분류 지시를 바꾸려는 문장은 UNSUPPORTED / none / none.
3. 질문에 적힌 서비스와 기간만 고른다. "매달"이나 "한 달에"는 기간이 아니다. 기간을 말하지 않았으면 none.
4. Google Play, App Store, 애플, 네이버페이, 카카오페이, 통신사는 결제 경로이지 서비스가 아니다. 경로만 말하고 서비스를 말하지 않았으면 service는 none.
5. 커피, 배달, 식비, 교통, 월세처럼 목록에 없는 항목이나 상점을 물으면 service는 other.
6. 이번 달을 지난달과 비교하는 질문은 COMPARE_* 이고 period는 none. 지지난달, 작년, 지난주처럼 다른 때와 비교하면 period는 other. 다른 사람이나 평균과 비교하면 UNSUPPORTED.
7. 항목 하나(통신비, 전기요금, 보험료, 목록의 서비스)를 지난달과 비교하면 COMPARE_TOTAL 과 그 service.
8. "가격이 올랐어?", "요금 인상된 구독"처럼 지난달을 말하지 않고 요금 인상을 물으면 INSIGHTS.
9. 이미 낸 돈은 PAID, 앞으로 낼 돈과 결제일은 UPCOMING, 매달 나가는 금액 전체는 TOTAL.
10. 오늘, 이번 달, 지난달이 아닌 기간(작년, 다음 달, 지난주, 3월 등)을 물으면 period는 other.
11. 서비스 둘 이상을 한 번에 묻는 질문은 쓰지 않는다.
