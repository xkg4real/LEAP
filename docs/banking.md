# LEAP 입출금

**매월 일정**에는 직접 저장한 예정일과 금액이, **입출금 내역**에는 선택한 금융 앱의 새 알림에서 추정한 거래가 표시됩니다. LEAP는 계좌를 연결하거나 잔액을 조회하지 않으며 이체도 실행하지 않습니다. 실제 입출금은 금융 앱의 거래내역에서 확인하세요.

![합성 알림으로 살펴보는 입출금 화면](banking.png)

## 일정 등록과 확인

- **직접 등록**하려면 **공간 → 입출금 → 매월 일정 → 일정 추가**에서 종류, 예정 금액, 매월 날짜를 입력하고 **일정 저장**을 누르세요. 감지 권한은 필요 없습니다. 이름은 선택 사항입니다. 숫자 6자 이상이나 이메일 기호, 인증 정보로 보이는 표현이 포함된 이름은 저장할 수 없습니다. 실명도 피하세요. 해당 날짜가 없는 달에는 말일로 조정됩니다.
- **알림에서 등록**하려면 **공간 → 입출금 → 입출금 내역 → 일정 등록**에서 금액과 날짜를 검토한 뒤 저장하세요. 최근 35일 안에 온 알림 중 등록한 일정과 연결되거나 비슷한 내역을 제외하고 **반복 후보**만 모아 볼 수 있습니다. 비슷한 일정이 있으면 **일정 대조**에서 금액과 날짜를 확인하세요. 내 계좌 간 이체는 한쪽만 등록하세요.
- 거래를 확인한 뒤 일정을 열어 **이번 달 확인 완료 → 수정 저장**을 누르세요. 비슷한 알림이 와도 자동으로 완료되지 않습니다. 예정 금액은 정기지출 합계에 더하지 않습니다.
- **매월 일정 알림**과 **내 정보 → 결제 알림**을 켜면 미확인 일정 당일 오전 9시 무렵에 알려 줍니다. Android 13 이상에서는 알림 **표시** 권한이 필요합니다. 절전 상태에 따라 늦어질 수 있습니다.

**AI에게 묻기**에서 “이번 달 월급 얼마야?” 또는 “적금 납입일 알려줘”처럼 질문해 보세요. 입출금 답변은 기기 안에서 정해진 질문 유형에 맞춰 **등록한 이번 달 일정**만 조회합니다. 알림 원문이나 실제 거래를 읽어 입금 여부를 판단하지 않습니다. 월급과 정기지출을 모두 등록하면 “월급에서 정기지출 빼면 얼마 남아?”가 추천 질문에 표시됩니다. 적금·CMA·기타 이체와 생활비는 차감하지 않습니다.

## 다음 납입일에 확인하기

[외부 AI 비서](agent.md)를 쓰면 기존 일정의 금액을 바꾸면서 다음 예정일에 확인할 일도 함께 제안받을 수 있습니다. 두 항목을 확인하고 저장하면 LEAP 일정에 바로 반영됩니다. 실제 자동이체 변경은 은행에서 직접 처리하세요. 종류·금액·예정일을 고치면 이전의 확인 표시가 해제되니 변경한 금액으로 이번 달에 납입했는지 다시 확인하세요.

Android에서 지난달 출금 알림으로 등록한 적금·CMA·이체 일정이라면 **매월 일정 → 출금 알림 대조하기**가 나타날 수 있습니다. 예를 들어 예정액을 50만 원에서 70만 원으로 바꾼 뒤 이번 달에 다시 50만 원 알림이 오면 금액을 비교할 수 있습니다. 여러 알림이 같은 거래를 가리킬 수도 있습니다.

- 감지할 수 있는 상태에서 선택한 앱의 보이는 알림만 기기에서 대조합니다. 지난달과 이번 달의 출처와 종류가 같고, 두 알림은 24~35일 간격이며 각각 예정일 전후 이틀 안에 있어야 합니다. 지난달 출금액과 새 예정액만 비교합니다.
- 직접 등록한 일정, 이번 달에 확인한 일정, 다른 일정과 구별하기 어려운 알림은 이 대조에서 제외합니다. 대조 항목이 없어도 거래의 성공 여부는 은행에서 확인하세요.

## 자동 감지 설정

1. **공간 → 입출금 → 감지 설정 → 은행·증권 앱 선택**에서 필요한 앱만 켭니다. 처음에는 아무 앱도 선택되어 있지 않습니다.
2. 아래의 **자동 감지 켜기**를 누르고 동의 화면에서 읽을 정보와 목적을 확인합니다. **동의하고 계속**을 누르면 열리는 Android 설정에서 **LEAP 결제 자동 감지**를 허용합니다. 이 권한은 다른 앱의 알림도 볼 수 있는 넓은 권한이며, 일정 알림 표시와는 별개입니다.
3. **입출금 내역**에서 선택한 앱 수를 확인합니다. LEAP는 선택한 앱의 새 알림만 읽습니다. 이전 내역을 불러오거나 문자·메신저를 읽지 않습니다.

[결제 감지](detection.md)와 입출금은 **앱을 따로 선택하고 자동 감지 스위치는 함께 사용**합니다. 이미 감지 중이면 앱을 선택하는 즉시 적용됩니다. 다만 입출금 앱이 하나도 없던 상태에서 처음 고를 때는 동의를 먼저 받습니다. 카카오뱅크를 양쪽에서 선택하면 결제로 인식한 알림은 입출금에 중복 저장하지 않습니다.

## 감지 범위와 보관

- 월급, 적금, CMA, 이체, 일반 입금·출금 중 원화 거래 한 건을 구분할 수 있는 알림을 처리합니다. 예를 들어 `급여 3,215,000원 입금`은 월급 후보입니다. 잔액만 있거나 거래가 여러 건이면 건너뜁니다. 인증·광고·예약·예정·실패·취소·외화 알림도 제외합니다.
- 같은 앱에서 종류와 방향이 같고 전월 알림과 24~35일 간격이며 두 달의 일자 차이가 4일 이내인 후보가 하나면 매월 반복을 추정합니다. 월급 외에는 금액도 같아야 합니다. 2분 안에 같은 금액의 입금과 출금이 한 쌍으로 보이면 한 번의 이체인지 확인하도록 안내합니다. 한쪽을 등록하면 반대쪽은 같은 일정을 엽니다. 우연히 금액이 같은 별개 거래라면 **매월 일정 → 일정 추가**로 직접 등록하세요.
- 출처 앱, 종류, 방향, 금액, 수신 일시와 중복 확인용 식별값을 기기에 암호화해 저장합니다. 알림 원문은 저장하거나 전송하지 않으며 계좌번호, 거래 상대 이름, 잔액도 기록하지 않습니다. 앱 실행과 알림 수신 때 정리하며 결제·입출금을 합쳐 최근 **90일 이내 최대 500건**을 보관합니다.
- **숨기기**는 목록에서만 가립니다. **숨긴 입출금 다시 보기**로 되돌릴 수 있습니다. 감지를 끄거나 앱 선택을 해제해도 이전 기록은 남습니다. Android의 알림 접근은 기기 설정에서 별도로 해제하세요.
- **감지 설정 → 감지 내역 삭제 → 삭제**는 자동 감지를 끄고 **결제와 입출금 양쪽**의 앱 선택 및 감지 내역을 지웁니다. 직접 저장한 일정과 해지 기록은 유지됩니다. 일정을 지우려면 **매월 일정**에서 해당 항목을 열고 **일정 삭제 → 삭제**를 누르세요.

## 선택 가능한 금융 앱 18개

[BankSources.kt](../androidApp/src/main/kotlin/io/github/xkg4real/leap/automation/BankSources.kt)의 표시 이름과 패키지 ID입니다. 2026년 12월 20일(UTC)에 각 링크에서 Google Play 한국 등록 정보를 확인했습니다. **패키지 ID 확인만으로 실기기에서 알림이 정상 감지되는지 알 수 없습니다.** 앱 버전과 알림 내용 공개 설정에 따라 형식이 달라질 수 있습니다.

| LEAP 표시 이름 · Google Play | Android 패키지 ID |
|---|---|
| [KB스타뱅킹](https://play.google.com/store/apps/details?id=com.kbstar.kbbank&hl=ko&gl=KR) | `com.kbstar.kbbank` |
| [신한 슈퍼SOL](https://play.google.com/store/apps/details?id=com.shinhan.sbanking&hl=ko&gl=KR) | `com.shinhan.sbanking` |
| [하나원큐](https://play.google.com/store/apps/details?id=com.hanabank.oqf&hl=ko&gl=KR) | `com.hanabank.oqf` |
| [우리WON뱅킹](https://play.google.com/store/apps/details?id=com.wooribank.smart.npib&hl=ko&gl=KR) | `com.wooribank.smart.npib` |
| [NH스마트뱅킹](https://play.google.com/store/apps/details?id=nh.smart.banking&hl=ko&gl=KR) | `nh.smart.banking` |
| [NH올원뱅크](https://play.google.com/store/apps/details?id=com.nonghyup.nhallonebank&hl=ko&gl=KR) | `com.nonghyup.nhallonebank` |
| [NH콕뱅크](https://play.google.com/store/apps/details?id=nh.smart.nhcok&hl=ko&gl=KR) | `nh.smart.nhcok` |
| [i-ONE Bank 개인](https://play.google.com/store/apps/details?id=com.ibk.android.ionebank&hl=ko&gl=KR) | `com.ibk.android.ionebank` |
| [카카오뱅크](https://play.google.com/store/apps/details?id=com.kakaobank.channel&hl=ko&gl=KR) | `com.kakaobank.channel` |
| [케이뱅크](https://play.google.com/store/apps/details?id=com.kbankwith.smartbank&hl=ko&gl=KR) | `com.kbankwith.smartbank` |
| [토스](https://play.google.com/store/apps/details?id=viva.republica.toss&hl=ko&gl=KR) | `viva.republica.toss` |
| [미래에셋증권](https://play.google.com/store/apps/details?id=com.miraeasset.trade&hl=ko&gl=KR) | `com.miraeasset.trade` |
| [한국투자증권](https://play.google.com/store/apps/details?id=com.truefriend.neosmartarenewal&hl=ko&gl=KR) | `com.truefriend.neosmartarenewal` |
| [삼성증권 mPOP](https://play.google.com/store/apps/details?id=com.samsungpop.android.mpop&hl=ko&gl=KR) | `com.samsungpop.android.mpop` |
| [신한 SOL증권](https://play.google.com/store/apps/details?id=com.shinhaninvest.nsmts&hl=ko&gl=KR) | `com.shinhaninvest.nsmts` |
| [키움 영웅문S#](https://play.google.com/store/apps/details?id=com.kiwoom.heromts&hl=ko&gl=KR) | `com.kiwoom.heromts` |
| [나무증권](https://play.google.com/store/apps/details?id=com.wooriwm.txsmart&hl=ko&gl=KR) | `com.wooriwm.txsmart` |
| [하나증권 원큐프로](https://play.google.com/store/apps/details?id=com.hanasec.stock&hl=ko&gl=KR) | `com.hanasec.stock` |

## 실기기에서 확인하기

1. **예시 입출금 보기**로 합성 데이터의 일정 등록을 연습한 뒤 **내 기록으로 돌아가기**를 누릅니다. 실기기 검증에는 사용자가 동의한 기기와 계좌만 사용하세요.
2. 금융 앱 한 곳의 입출금 알림을 켜고 LEAP에서도 그 앱만 선택합니다. 새 알림이 오면 출처·방향·금액·수신 시각을 대조합니다. 잔액을 거래액으로 잘못 읽거나 동일 알림이 두 번 저장되는지 확인하세요.
3. 미선택 앱의 알림과 감지를 끈 뒤 도착한 알림은 새로 기록되지 않아야 합니다. 기기 모델과 OS·앱 버전, 성공·누락·오탐 건수만 남기고 실제 금융 알림 원문과 화면은 공유하지 마세요.
