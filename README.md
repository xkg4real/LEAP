# LEAP 0.8.3

월급, 적금, CMA, 정기이체와 구독료·고정비를 관리하고 해지 후 재청구를 확인하는 안드로이드 앱입니다. 원하면 선택한 금융 앱의 새 결제 알림에서 중복 결제나 금액 인상 등 확인할 항목을 찾습니다.

## 0.8.3에서 달라진 점

- **AI 질문** “이번 달에 얼마가 자동으로 빠져나가?”, “어떤 구독이 가격을 인상했어?”, “안 쓰는 구독 있어?”처럼 자주 묻는 질문에 답합니다. [질문 목록](docs/assistant.md)
- **결제 감지** 전기요금이나 환율 때문에 조금 달라진 금액을 가격 인상으로 부르지 않습니다. `스타벅스강남점`처럼 붙여 쓴 지점명도 알아봅니다.
- **읽지 못한 알림** 결제로 보이지만 읽지 못한 알림이 이번 달에 몇 건인지, 이유가 무엇인지 [감지 화면](docs/detection.md#읽지-못한-알림)에서 알려 줍니다. 알림 내용은 저장하지 않습니다.

0.8.2 이하에서 같은 서명의 APK를 덮어 설치하면 기록이 유지됩니다.

## 0.8.2에서 달라진 점

화이트 글래스 화면에서 **오늘의 제안 → AI 계산 → 목표 검토 → 점검 예약 → 맞춤 공간**을 이어서 사용할 수 있습니다. [가족 여행 자금 계획 체험](docs/concept.md)으로 실제 금융 알림이나 서버 연결 없이 확인해 보세요.

| 하단 탭 | 할 수 있는 일 |
|---|---|
| 오늘 | 월 정기지출과 확인할 일 보기, 제안을 오늘만 숨기거나 점검 예약하기 |
| 공간 | 맞춤 공간에 목표와 입출금 일정 연결, 보관한 계산과 현재 등록액 비교 |
| LEAP AI | 앞선 주제로 이어서 질문하고 계산 근거 확인, 저축 목표 선택과 계산 보관 |
| 목표 | 저축 진행률과 상한 확인, 한 번 또는 매월 반복할 점검 설정 |
| 내 정보 | 알림 설정, 개인정보 보호, 화면 모드, 혜택 예시와 체험 시나리오 |

<p>
  <img src="docs/screens-082/plan.png" alt="자금 계획 계산과 목표 검토" width="31%">
  <img src="docs/screens-082/review.png" alt="여행 자금 달성률과 점검 예약" width="31%">
  <img src="docs/screens-082/space.png" alt="맞춤 공간의 다음 점검과 보관한 계산" width="31%">
</p>

Android 15 모의 환경에서 합성 데이터로 확인한 화면입니다. [공간과 목표 사용법](docs/spaces.md)에서 저장 범위와 계산 기준을 확인하세요. LEAP이 이체나 구독 해지를 실행하지 않습니다.

## 어떤 APK를 설치할까요?

| 구분 | LEAP 체험판 (Preview) | LEAP AI Lab |
|---|---|---|
| 용도 | 내 일정과 금융 알림 관리 | 합성 데이터로 Mistral 5 Flash 또는 Small 4 연동 시험 |
| 인터넷 권한 | 없음 | 있음. 선택한 시험에 한해 Mistral HTTPS 또는 개발 PC의 루프백 주소 사용 |
| 금융 앱 알림 접근 서비스 | 사용자 선택으로 활성화 | 빌드에서 제외 |
| 데이터 | 0.8.1과 같은 앱 ID, 같은 서명일 때 덮어 설치 가능 | 별도 앱 ID로 설치, Preview의 내역에 접근하지 않음 |

**LEAP AI**의 질문 분류와 계산은 두 앱 모두 기기에서 처리합니다. 휴대폰이나 태블릿 하나로 동작하고 대화 시작 화면에서 합성 질문을 이용한 자체 점검 결과를 확인할 수 있습니다.

AI Lab의 **LEAP AI → AI 모델 체험 → Mistral 직접 시험**에서 본인의 일회성 시험 키로 가상 사례를 시험할 수 있습니다. 고정 주제 3개에 대한 안내 선택만 시험하며 실제 기록과 대화는 전송하지 않습니다. [키와 비용 안내](server/README.md)를 먼저 확인하세요. PC와 USB는 별도의 개발 서버 시험에만 필요합니다.

## 시작하기

- **내 기록**으로 시작합니다. **정기지출 추가**에서 구독 18종과 고정비 3종을 각각 한 건씩 등록할 수 있습니다. **매월 결제일 알림**은 항목별로 켤 수 있습니다. 합계는 예정 금액입니다. 실제 출금은 명세서에서 확인하세요.
- **공간 → [입출금](docs/banking.md) → 일정 추가**에서 매월 일정을 등록합니다. **공간 → 입출금 → 감지 설정**에서 은행·증권 앱을 별도로 선택하면 새 알림에서 반복 후보를 찾습니다. **예시 입출금 보기**로 권한 없이 체험할 수도 있습니다.
- **공간 → 구독 → 해지 방법 찾기**에서 [결제처별 절차](docs/cancellation-sources.md)를 확인하고 해지 신청을 기록합니다. 명세서 확인 알림은 [해지 기록](docs/follow-up.md)마다 선택할 수 있습니다.
- **내 정보 → [결제 자동 감지](docs/detection.md) → 감지 설정**에서 금융 앱을 고르고 감지를 켠 뒤 Android에서 알림 접근을 허용하세요. 기본값은 꺼짐입니다. **일반 결제처도 기록**을 선택하면 가맹점 내역도 확인할 수 있습니다. 감지한 내역은 예정 금액에 더하지 않습니다.
- **LEAP AI** 탭이나 **내 정보**에서 [AI에게 묻기](docs/assistant.md)를 열고 “이번 달 정기지출 얼마야?” 또는 “지출을 줄이려면?”이라고 물어보세요. 답변에서 관련 화면으로 이동해 직접 확인할 수 있습니다.
- 알림 접근을 허용하기 전에 둘러보려면 **내 정보 → [체험 시나리오](docs/concept.md) → 결제 감지 체험 → 선택한 상황 체험하기 → 다시 시작**을 누릅니다. 예시를 바꿔도 내 기록은 유지됩니다. **내 정보 → 내 기록으로 돌아가기**로 복귀합니다.

**0.8.1에서 업데이트할 때** 같은 서명의 APK를 덮어 설치하면 기존 원장과 알림 설정이 유지됩니다. 새 점검이나 공간을 저장한 뒤에는 이전 버전에서 원장을 읽을 수 없습니다. 앱을 삭제하면 기록도 지워집니다.

**0.7.0에서 업데이트할 때** 기존 기록과 알림 설정을 유지합니다. [기기 내 처리](docs/ai-routing.md)에는 별도 생성 모델이 필요 없습니다. 월급 일정과 정기지출을 등록한 뒤 “월급에서 정기지출 빼면 얼마 남아?”라고 물어보세요. 계좌번호나 인증번호로 보이는 입력은 대화에 추가하지 않습니다.

**0.6.1에서 업데이트할 때** 기존 기록과 결제 감지 설정을 유지합니다. 은행·증권 입출금 감지는 선택한 앱 없이 시작합니다.

**0.6.0에서 업데이트할 때** 기존 감지 내역은 유지됩니다. 감지를 켜 두었다면 **내 정보 → 결제 자동 감지 → 감지 설정 → 다시 시도**로 기존 설정을 끈 다음 원할 때 감지를 다시 켜세요. 재확인 전에는 새 알림을 읽지 않습니다.

내 기록에서는 **내 정보 → 혜택**에서 체험 안내를 열 수 있습니다. 기본 화면은 **화이트 글래스**입니다. **내 정보 → 화면 모드**에서 바꿀 수 있습니다.

Android 8.0 이상에서 사용자용 **Preview APK 하나**만 설치하면 됩니다. 기존 수기 체험판과 앱 식별자(`io.github.xkg4real.leap.preview`)가 같으므로 서명 키가 일치하면 덮어 설치할 수 있습니다. 기존 앱을 삭제하면 기록도 사라집니다.

## 개인정보와 실행 범위

Preview는 금융 계정에 연결하거나 문자 메시지를 읽지 않습니다. 목표와 월별 확인액, 입출금 일정, 정기지출과 해지 기록, 감지 내역을 기기에 암호화해 저장합니다. 금융 알림 원문은 저장하지 않습니다. [감지 내역의 보관 기간과 삭제 방법](docs/detection.md)을 확인하세요.

Preview와 Debug에는 인터넷 권한이 없습니다. 사용자가 공식 링크를 누르면 외부 브라우저나 해당 서비스의 앱이 열립니다. 해지와 환불은 사용자가 결제처에 직접 신청합니다.

## 폴더

| 폴더 | 역할 |
|---|---|
| `androidApp/src/main/` | 오늘·공간·LEAP AI·목표·내 정보 화면, 암호화 저장소, 결제 자동 감지, 일정 알림, 체험 시나리오, [서체와 로고](docs/brand-services.md) |
| `androidApp/src/debug/` | 개발자용 알림 수집 시험 |
| `assistantUi/` | 대화 화면, 지출과 감지 내역 안내, 선택적 문의 문장 다듬기 |
| `shared/` | Kotlin Multiplatform 공용 코어. 질문 분류, 해지 확인, 결제·입출금 알림 해석과 검토 후보 선별 |
| `androidApp/src/lab/` | AI Lab 전용 화면과 스트리밍 클라이언트 |
| `server/` | 로컬 FastAPI 서버, 합성 데이터와 교체 가능한 안내 선택기 |
| [`ml/`](ml/README.md) | 0.9.0용 한국 금융 합성 데이터 생성기와 검증 도구. 학습용 3,400건, 검증용 544건, 평가용 1,020건. 외부 모델 4종의 [질문 해석 비교 도구](ml/README.md#외부-모델-비교) 포함 |
| `iosApp/` | 향후 아이폰 앱을 위한 문서 |

## 빌드와 시험

JDK 17 이상과 Android SDK 37이 필요합니다. 윈도우에서는 `./gradlew` 대신 `gradlew.bat`을 씁니다.

```sh
./gradlew :androidApp:assemblePreview :androidApp:assembleLab
./gradlew :shared:jvmTest :assistantUi:testDebugUnitTest :androidApp:testDebugUnitTest
python3 -m unittest discover -s ml -v
python3 ml/generate.py
python3 ml/generate.py --check
```

사용자용 APK는 `androidApp/build/outputs/apk/preview/androidApp-preview.apk`입니다. AI Lab은 `androidApp/build/outputs/apk/lab/androidApp-lab.apk`입니다. [개발 PC 서버 시험](server/README.md)에만 Python 3.11 이상이 필요합니다.

개발자용 [알림 수집 시험](docs/collect-test.md)이 필요하면 `./gradlew :androidApp:assembleDebug`로 빌드하고 **내 정보 → 수집 시험**을 엽니다. 디버그 앱은 별도 식별자로 설치되며 사용자용 앱의 기록을 공유하지 않습니다.

## 시험 범위와 한계

- 공용 코어의 JVM 시험은 합성 알림으로 결제·입출금 감지 규칙을 검사합니다. 해지 확인 상태, 공식 링크 범위와 한국어 질문 분류도 검사합니다.
- 안드로이드 시험은 Robolectric으로 파일 복구·저장·알림(API 26, 35)과 Compose 화면 흐름(API 35)을 확인합니다. Android Keystore를 시험용 메모리 구현으로 대체합니다. 이 의존성은 시험에만 사용합니다.
- 실제 금융 앱의 알림 형식과 감지 정확도는 검증하지 않았습니다. 실제 기기에서 알림 접근과 절전 중 동작, 키 보관, 외부 링크, 백업 제외도 확인해야 합니다.

## 도구 버전

| 도구 | 버전 | 고른 이유 |
|---|---|---|
| Kotlin | 2.5.0 | Xcode 27.0에 맞춰 시험된 버전 |
| Android Gradle Plugin | 9.4.1 | Kotlin 2.5.0과 함께 시험된 범위의 최신 버전. 9.5는 그 범위 밖 |
| Gradle | 9.6.0 | Android Gradle Plugin 9.4의 최소 버전이자 기본 버전 |
| compileSdk, targetSdk | 37 | Android Gradle Plugin 9.4가 지원하는 최고 API 레벨 |
| minSdk | 26 | 알림 채널이 API 26부터 있음. 가칭이며 조정할 수 있음 |
| Compose BOM | 2026.09.00 | 공식 문서에 실린 안정 버전 |
| activity-compose | 1.13.0 | 안정 버전 |
| Robolectric | 4.18.1 | 기기 없이 API 26과 35 동작을 비교하기 위한 JVM 시험 환경 |
| JUnit / AndroidX Test JUnit | 4.13.2 / 1.3.0 | Robolectric과 Compose 화면 시험을 같이 실행하는 테스트 러너. Compose 시험 라이브러리는 기존 BOM 사용 |

근거: [Kotlin Multiplatform 호환성 표](https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html), [Android Gradle Plugin 9.4 릴리스 노트](https://developer.android.com/build/releases/agp-9-4-0-release-notes), [KMP용 안드로이드 라이브러리 플러그인](https://developer.android.com/kotlin/multiplatform/plugin)

## 시험용 서명 키

Preview, AI Lab과 디버그 빌드에는 시험용 키를 사용합니다. GitHub Actions는 저장소 비밀 값 `LEAP_DEBUG_KEYSTORE_BASE64`가 있으면 해당 키를 사용하고, 없으면 러너의 기본 키를 사용합니다. 서명이 다르면 기존 앱을 삭제하지 말고 기존 키로 서명한 APK를 사용하세요. 키 파일은 저장소에 올리지 않습니다.

## 설계 기록

[2026년 12월 검토와 다음 개발 계획](docs/review-2026-12-22.md) · [초기 설계](docs/architecture.md) · [구조도](docs/architecture-ascii.txt) · [수집 시험 개발 당시의 코딩 안내서](docs/coding-guide.md) · [Codex 프로젝트 스킬](.agents/skills/README.md)
