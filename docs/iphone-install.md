# 맥 없이 아이폰에 설치하기

LEAP을 개발자 본인의 아이폰에 TestFlight로 설치하는 순서입니다. 스토어에 공개하지 않고, 다른 사람도 초대하지 않습니다. 화면 이름은 영어로 설정한 아이폰과 Apple 사이트를 기준으로 적었습니다.

> 지금은 미뤄 두었습니다. 2026-12-30에 조사한 내용입니다. 서명하지 않고 앱을 묶는 것까지는 자동 작업으로 확인합니다. 서명하고 올리는 것은 Apple 계정이 생긴 뒤에 처음 해 봅니다.

## 먼저 알아 둘 것

| 항목 | 내용 |
|---|---|
| Apple 등록비 | 1년에 미화 99달러. 원화 금액은 결제 직전에 나온다. [환불되지 않는다](https://developer.apple.com/support/terms/apple-developer-program-license-agreement/) |
| 심사 | 본인만 쓰는 내부 시험(Internal Testing)에는 없는 것으로 보고 있다. 다른 사람을 초대하는 외부 시험에는 있다 |
| 쓸 수 있는 기간 | [빌드마다 90일](https://developer.apple.com/kr/testflight/). 그 전에 새 빌드를 올린다. 지나면 앱이 열리지 않으므로 백업 파일을 자주 만든다 |
| GitHub 맥 | 저장소가 공개이면 무료. 비공개이면 무료 계정의 한 달 몫(12달러)에서 먼저 빠진다. 한 번에 1달러쯤으로 어림한다 |
| 이름 | 개인으로 등록하면 나중에 스토어에 낼 때 [판매자 이름이 본인의 법적 이름](https://developer.apple.com/kr/programs/enroll/)으로 나온다. 내부 시험만 하는 동안에는 나오지 않는다 |

등록이 몇 주 동안 멈추거나, 새 계정에서 TestFlight 설치가 되지 않는다는 개발자 글이 있습니다. 얼마나 흔한지는 모릅니다. 막히면 다시 등록하거나 두 번 결제하지 말고 Apple에 문의합니다.

### 한 번 정하면 바꾸기 어려운 값

| 값 | 정한 것 | 까닭 |
|---|---|---|
| 앱 식별자 (Bundle ID) | `io.github.xkg4real.leap` | 안드로이드 스토어용 앱과 같다. 빌드를 한 번 올리면 [바꿀 수 없다](https://developer.apple.com/documentation/bundleresources/information-property-list/cfbundleidentifier) |
| SKU | `leap-ios` | 본인에게만 보인다. 앱을 만든 뒤 바꿀 수 없다 |
| 등록 유형 | 개인 (Individual) | 조직으로 바꾸려면 법인과 D-U-N-S 번호가 있어야 한다 |
| 암호화 신고 | 쓰지 않음 (`NO`) | 백업 파일을 잠글 때 iOS에 든 암호화만 쓴다. 이런 앱은 [낼 서류가 없다](https://developer.apple.com/help/app-store-connect/reference/app-information/export-compliance-documentation-for-encryption). 다른 암호화를 넣으면 다시 정한다 |

앱 이름, 기본 언어, 홈 화면 이름은 나중에 바꿀 수 있습니다. App Store Connect에서 만든 앱을 지우면 이름과 SKU를 다시 쓰지 못하므로, 잘못 만들었어도 바로 지우지 않습니다.

## 1. Apple 개발자로 등록하기 (아이폰)

준비물은 이중 인증을 켠 Apple 계정, 본인 카드, 여권입니다. 운전면허증은 일부 지역에서만 되고, 한국에서는 확인되지 않았습니다(2026-12-30). Apple 계정에 충전한 돈으로는 낼 수 없습니다.

1. App Store에서 **Apple Developer** 앱을 받아 엽니다.
2. **Account**에서 로그인하고 **Enroll Now**를 누릅니다.
3. 법적 이름과 전화번호를 적고 여권을 찍습니다. 회사 이름이나 별명을 적으면 늦어질 수 있습니다.
4. **Individual**을 고르고, 계약을 읽고 **Agree**를 누릅니다.
5. 원화 금액을 확인하고 **Subscribe**를 누릅니다.

끝날 때까지 같은 아이폰을 씁니다. 해마다 자동으로 갱신되는 구독이며, 미리 끊어도 만료일까지 쓸 수 있습니다. 24시간 안에 확인 메일이 없으면 Apple에 문의합니다. ([Apple 안내](https://developer.apple.com/kr/help/account/membership/enrolling-in-the-app/))

## 2. 앱 만들기 (컴퓨터)

1. [developer.apple.com/account](https://developer.apple.com/account)에서 **Membership details**의 **Team ID**를 확인합니다.
2. **Certificates, Identifiers & Profiles → Identifiers → + → App IDs → App**에서 Explicit을 고르고 `io.github.xkg4real.leap`을 적습니다. Description은 `LEAP`이고, 아래의 기능은 켜지 않습니다.
3. [appstoreconnect.apple.com](https://appstoreconnect.apple.com)에서 약관 알림이 있으면 먼저 동의합니다.
4. **Apps → + → New App**에서 iOS, 이름 `LEAP`, 한국어, 위에서 만든 Bundle ID, SKU `leap-ios`, Full Access를 고릅니다. 이름이 이미 쓰이고 있으면 `LEAP 가계부`처럼 바꿉니다.

## 3. 올리는 키 만들기 (컴퓨터)

App Store Connect의 **Users and Access → Integrations**에서 **Request Access**를 눌러 사용을 신청합니다. 승인되면 **Team Keys → Generate API Key**에서 Access를 **Admin**으로 골라 만듭니다. `.p8` 파일은 [한 번만 받을 수 있습니다](https://developer.apple.com/help/app-store-connect/get-started/app-store-connect-api/). Key ID와 Issuer ID도 확인합니다.

이 키로는 앱을 올리는 것 말고도 계정의 사용자를 만들고 지울 수 있습니다. 채팅, 이메일, 저장소 파일에 붙여 넣지 않습니다. 맥 없이 Apple이 대신 서명하게 하려면 Admin이 필요해서 고른 것이고, 당분간 올릴 일이 없으면 [지워 둡니다](#6-쓰지-않을-때).

## 4. GitHub에 넣고 돌리기 (컴퓨터)

1. 저장소를 비공개로 바꿉니다. **Settings → General → Danger Zone**입니다. 공개인 동안에는 서명 작업이 스스로 멈춥니다.
2. **Settings → Secrets and variables → Actions → New repository secret**에서 네 개를 넣습니다.

| 이름 | 값 |
|---|---|
| `ASC_KEY_P8` | `.p8` 파일을 메모장으로 열어 첫 줄부터 끝 줄까지 모두 |
| `ASC_KEY_ID` | Key ID |
| `ASC_ISSUER_ID` | Issuer ID |
| `APPLE_TEAM_ID` | Team ID |

3. **Actions → TestFlight → Run workflow**에서 `main`과 `sign`을 고릅니다. 서명이 되는지만 보고 올리지 않습니다.
4. 초록색으로 끝나면 같은 방법으로 `upload`를 고릅니다.

## 5. 아이폰에 설치하기

1. Apple이 처리를 마쳤다는 메일이 오면 App Store Connect의 **Apps → LEAP → TestFlight**를 엽니다.
2. **Internal Testing** 옆의 **+**로 그룹을 만들고, 자동 배포를 켜고, **Invite Testers**에서 본인을 고릅니다.
3. 아이폰의 App Store에서 **TestFlight** 앱을 받고, 초대 메일의 링크를 열어 **Install**을 누릅니다.

처음에는 지어낸 기록으로 시험합니다. 볼 것은 [아이폰에서 볼 것](device-test.md#아이폰에서-볼-것)과 [다음 단계](../iosApp/README.md#다음-단계)에 있습니다.

## 6. 쓰지 않을 때

당분간 올릴 일이 없으면 App Store Connect의 **Team Keys**에서 키를 **Revoke**하고 GitHub의 `ASC_KEY_P8`도 지웁니다. 이미 설치한 앱은 그대로 쓸 수 있습니다. 다음에 올릴 때 새 키를 만듭니다.

## 막히면

| 나오는 말 | 할 일 |
|---|---|
| ‘비밀값이 없습니다’ | 적힌 이름의 값을 다시 넣는다 |
| ‘애플이 서명을 허락하지 않았습니다’ | 키가 Team Keys의 Admin인지, App Store Connect에 동의하지 않은 약관이 있는지 본다. 그래도 같으면 인증서를 직접 만드는 방법으로 바꾼다 |
| ‘이 식별자의 앱이 없습니다’ | 2번의 4를 마쳤는지, Bundle ID가 같은지 본다 |
| 맥 작업이 시작되지 않음 | GitHub의 **Settings → Billing**에서 이번 달에 남은 몫을 본다 |
| TestFlight에 ‘requested app is not available’ | 그룹에 본인과 빌드가 모두 있는지 본다. 맞으면 Apple에 문의한다 |

## 고르지 않은 길

- **윈도우의 AltStore, Sideloadly:** 돈은 들지 않지만 Apple 계정 암호를 다른 프로그램에 넣어야 하고 7일마다 다시 설치해야 합니다. 결제 기록을 다루는 앱에 쓰지 않습니다.
- **맥과 무료 Apple 계정:** 맥이 생기면 이 방법이 가장 쉽습니다. 7일마다 다시 설치합니다.
- **대체 앱마켓과 웹 배포:** 한국에서는 열려 있지 않습니다.
