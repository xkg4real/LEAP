# LEAP 0.5.0

매달 나갈 구독료와 고정비를 직접 기록하고, 해지 신청 뒤에 다시 청구됐는지 확인하는 안드로이드 앱입니다. **내 기록**과 **체험 시나리오**를 한 앱에서 전환합니다. 금융 계정을 연결하거나 결제 문자와 알림을 읽지 않습니다.

![LEAP 0.5.0에서 내 기록을 사용하는 화면](docs/unified.png)

## 시작하기

- **내 기록**으로 시작합니다. **정기지출 추가**에서 항목과 월 금액, 결제일을 입력합니다. **매월 결제일 알림**은 항목별로 켤 수 있습니다. 합계는 예정 금액입니다. 실제 출금은 명세서에서 확인하세요.
- **구독 → 해지 방법 찾기**에서 [결제처별 절차](docs/cancellation-sources.md)를 확인하고 해지 신청을 기록합니다. 명세서 확인 알림은 [해지 기록](docs/follow-up.md)마다 선택할 수 있습니다.
- 상단이나 **기타**에서 [AI에게 묻기](docs/assistant.md)를 열고 “이번 달 정기지출 얼마야?”라고 물어보세요. 질문과 기록은 기기에서 처리합니다.
- 예시로 먼저 둘러보려면 **기타 → [체험 시나리오](docs/concept.md)**를 엽니다. **기타 → 내 기록으로 돌아가기**로 복귀합니다. 예시를 변경해도 내 기록은 유지됩니다.

Android 8.0 이상에서 사용자용 **Preview APK 하나**만 설치하면 됩니다. 기존 수기 체험판과 앱 식별자(`io.github.xkg4real.leap.preview`)가 같으므로 서명 키가 일치하면 덮어 설치할 수 있습니다. 기존 앱을 삭제하면 기록도 사라집니다.

## 개인정보와 실행 범위

정기지출과 해지 기록은 기기에 암호화해 저장합니다. 앱에는 인터넷 권한이 없으며, 사용자가 공식 링크를 누르면 외부 브라우저나 해당 서비스의 앱이 열립니다. 해지와 환불은 사용자가 결제처에 직접 신청합니다.

## 폴더

| 폴더 | 역할 |
|---|---|
| `androidApp/src/main/` | 전체·구독·고정비·혜택·기타 화면, 암호화 저장소, 알림, 체험 시나리오, [서체와 로고](docs/brand-services.md) |
| `androidApp/src/debug/` | 개발자용 알림 수집 시험 |
| `assistantUi/` | 대화 화면, 예정 금액과 해지 기록 안내, 선택적 문의 문장 다듬기 |
| `shared/` | Kotlin Multiplatform 공용 코어. 질문 분류, 해지 안내와 확인 상태, 알림 선별과 금액 후보 추출 |
| `iosApp/`, `server/`, `ml/` | 향후 아이폰 앱, 서버, 결제 알림 분석 모델을 위한 문서 |

## 빌드와 시험

JDK 17 이상과 Android SDK 37이 필요합니다. 윈도우에서는 `./gradlew` 대신 `gradlew.bat`을 씁니다.

```sh
./gradlew :androidApp:assemblePreview
./gradlew :shared:jvmTest :assistantUi:testDebugUnitTest :androidApp:testDebugUnitTest
```

사용자용 APK는 `androidApp/build/outputs/apk/preview/androidApp-preview.apk`입니다. 디자인 시안은 앱에 통합했으며 별도 빌드는 없습니다.

개발자용 [알림 수집 시험](docs/collect-test.md)이 필요하면 `./gradlew :androidApp:assembleDebug`로 빌드하고 **기타 → 수집 시험**을 엽니다. 디버그 앱은 별도 식별자로 설치되며 사용자용 앱의 기록을 공유하지 않습니다.

## 확인된 것과 아직 아닌 것

- 공용 코어의 JVM 시험은 알림 처리와 수기 해지 기록의 상태 전이, 공식 링크 범위와 한국어 질문 분류를 검사합니다.
- 안드로이드 시험은 Robolectric으로 파일 복구·저장·알림(API 26, 35)과 Compose 화면 흐름(API 35)을 확인합니다. Android Keystore를 시험용 메모리 구현으로 대체합니다. 이 의존성은 시험에만 사용합니다.
- 실제 기기에서 절전 중 알림, 키 보관, 외부 링크, 수집 접근, 백업 제외와 Gemini Nano 동작은 추가 확인이 필요합니다. 아이폰 앱과 결제 알림 자동 분석 모델은 아직 없습니다.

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
| ML Kit GenAI Prompt | 1.0.0 | 기기에서 사용할 수 있는 Gemini Nano로 문의 문장 다듬기 |
| Robolectric | 4.18.1 | 기기 없이 API 26과 35 동작을 비교하기 위한 JVM 시험 환경 |
| JUnit / AndroidX Test JUnit | 4.13.2 / 1.3.0 | Robolectric과 Compose 화면 시험을 같이 실행하는 테스트 러너. Compose 시험 라이브러리는 기존 BOM 사용 |

근거: [Kotlin Multiplatform 호환성 표](https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html), [Android Gradle Plugin 9.4 릴리스 노트](https://developer.android.com/build/releases/agp-9-4-0-release-notes), [KMP용 안드로이드 라이브러리 플러그인](https://developer.android.com/kotlin/multiplatform/plugin)

## 시험용 서명 키

Preview와 디버그 빌드에는 시험용 키를 사용합니다. GitHub Actions는 저장소 비밀 값 `LEAP_DEBUG_KEYSTORE_BASE64`가 있으면 해당 키를 사용하고, 없으면 러너의 기본 키를 사용합니다. 서명이 다르면 기존 앱을 삭제하지 말고 기존 키로 서명한 APK를 사용하세요. 키 파일은 저장소에 올리지 않습니다.

## 설계 기록

[초기 설계](docs/architecture.md) · [구조도](docs/architecture-ascii.txt) · [수집 시험 개발 당시의 코딩 안내서](docs/coding-guide.md)
