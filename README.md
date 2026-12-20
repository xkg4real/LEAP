# LEAP

LEAP은 구독 해지 방법을 찾고 다음 결제일에 재청구 여부를 확인하도록 돕습니다. 현재 안드로이드 앱 두 가지를 함께 설치할 수 있습니다. 두 앱은 기록을 공유하지 않습니다.

| 앱 | 사용하는 자료 | 먼저 해 볼 질문 |
|---|---|---|
| [LEAP Concept 0.4.0](docs/concept.md) | 시나리오별 가상 구독과 고정비 | 이번 달 정기지출 얼마야? |
| [LEAP 체험판 0.2.0](docs/follow-up.md) | 직접 저장한 해지 신청일, 확인 예정일과 결과 | 오늘 확인할 구독은? |

[AI에게 묻기](docs/assistant.md)는 두 앱에서 기기 안의 자료로 답합니다. 질문 분류와 기본 답변에는 Gemini Nano가 필요 없습니다. 지원 기기에서 **문장 다듬기**를 누르면 문의 초안의 요청 문장만 다듬습니다.

- [결제처별 공식 출처](docs/cancellation-sources.md) · 두 앱 모두 금융 계정을 연결하거나 해지·환불을 대신 처리하지 않습니다.
- [수집 시험 방법](docs/collect-test.md) · 원문을 수집하는 기능은 디버그 앱에서만 사용할 수 있습니다.

## 원칙

1. 개인 결제 정보는 휴대폰 밖으로 나가지 않습니다.
2. 결제 알림은 규칙으로 먼저 처리하고, 모델은 규칙이 정하지 못한 건에만 씁니다.
3. 질문 분류 모델은 주제만 고릅니다. 금액과 날짜는 앱이 기록을 바탕으로 계산합니다.
4. 되돌릴 수 없는 행동은 사용자가 승인한 뒤에만 합니다.

## 폴더

| 폴더 | 내용 | 상태 |
|---|---|---|
| `shared/` | Kotlin Multiplatform 공용 코어 | 질문 분류, 결제처별 해지 안내, 명세서 대조 상태와 문의 문안, 금액 후보 추출, 알림 선별 및 기록 형식 |
| `assistantUi/` | 두 앱이 사용하는 안드로이드 대화 화면 | 기록에 따른 답변과 화면 이동, 선택적 문의 문장 다듬기 |
| `androidApp/` | 안드로이드 앱 (Kotlin + Jetpack Compose) | 해지 안내·기록·알림·문의 초안, 디버그 앱의 수집 시험 |
| `concept/` | 안드로이드 UX 시안 (Kotlin + Jetpack Compose) | 가상 데이터와 기기 내 임시 상태로 동작하는 전체·구독·고정비·혜택·기타 탭 |
| `iosApp/` | 아이폰 앱 (Swift + SwiftUI) | 코드 없음. 맥 확보 뒤 시작 |
| `server/` | 카탈로그, 배포, 계정 | 코드 없음. 출시 단계에 시작 |
| `ml/` | 합성 데이터, 학습, 평가, 변환 | 코드 없음 |
| `docs/` | 설계 기록, 시제품과 수집 시험 방법, 코딩 안내서 | 날짜별 결정과 현황 |

## 빌드와 시험

JDK 17 이상과 Android SDK가 필요합니다. 윈도우에서는 `./gradlew` 대신 `gradlew.bat`을 씁니다.

```
./gradlew :concept:assembleRelease          디자인 시안 APK (별도 앱, 시험용 서명)
./gradlew :concept:testDebugUnitTest        시안 데이터와 사용자 동선 시험
./gradlew :shared:jvmTest                   공용 코어와 질문 분류 시험
./gradlew :assistantUi:testDebugUnitTest    AI 답변·문장 검증 시험
./gradlew :androidApp:assemblePreview        체험판 APK (별도 앱, 시험용 서명)
./gradlew :androidApp:assembleDebug          수집 시험을 포함하는 디버그 APK
./gradlew :androidApp:testDebugUnitTest     안드로이드 모의 환경에서 저장·알림·화면 시험
```

아이폰용 빌드는 Xcode가 깔린 맥에서만 만들어집니다.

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

자동 빌드는 저장소 비밀 값 `LEAP_DEBUG_KEYSTORE_BASE64` (시험용 키 파일을 base64로 바꾼 글자)가 있으면 그 키로 디버그 APK를 서명합니다. 그래야 시험 중에 새 APK를 덮어 설치해도 기기 안 기록이 남습니다. 비밀 값이 없으면 러너의 기본 키로 서명하고 빌드 기록에 경고를 남깁니다. 키 파일은 저장소에 넣지 않습니다.

## 아직 정하지 않은 것

- 앱 식별자: `io.github.xkg4real.leap`은 가칭입니다. Play에 처음 올린 뒤에는 바꿀 수 없습니다.
- 맥 확보 방식: 구입 / 클라우드 빌드 / 임대
- 그 밖의 항목은 `docs/architecture-ascii.txt`의 [확인 필요]에 있습니다.

## 문서

- `docs/follow-up.md` · 수동 해지 관리 체험판의 범위와 검증 순서
- `docs/cancellation-sources.md` · 결제처별 이용한 공식 도움말
- `docs/architecture.md`: 결정과 근거 정리
- `docs/architecture-ascii.txt`: 통합 구조도 1장과 영역별 세부도 10장
- `docs/collect-test.md`: 안드로이드 수집 시험 방법과 기록 파일 형식
- `docs/coding-guide.md`: 코드 구조도, 규칙, 다음 순서, 영역별 참고 자료
