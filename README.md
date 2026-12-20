# LEAP

휴대폰이 받는 결제 알림을 기기 안에서 읽어 재정 현황을 정리하고 정기지출을 관리해 주는 개인 재정 에이전트 앱입니다. 안드로이드와 아이폰을 함께 개발합니다.

지금은 수집 시험 단계입니다. 안드로이드 앱이 고른 앱의 알림을 기기 안 파일에 적습니다. 시험 방법은 `docs/collect-test.md`에 있습니다.

## 원칙

1. 개인 결제 정보는 휴대폰 밖으로 나가지 않습니다.
2. 규칙으로 먼저 처리하고, 모델은 규칙이 정하지 못한 건에만 씁니다.
3. 모델은 확률을 내고, 무엇을 할지는 코드가 정합니다.
4. 되돌릴 수 없는 행동은 사용자가 승인한 뒤에만 합니다.

## 폴더

| 폴더 | 내용 | 상태 |
|---|---|---|
| `shared/` | Kotlin Multiplatform 공용 코어: 파서, 정기결제 탐지, 판단 정책, 에이전트 루프, DB 구조 | 금액 후보 추출, 알림 원문 모델, 기록 여부 판정, 기록 파일 형식 |
| `androidApp/` | 안드로이드 앱 (Kotlin + Jetpack Compose) | 알림 접근 서비스, 기기 안 기록, 수집 시험 화면 |
| `iosApp/` | 아이폰 앱 (Swift + SwiftUI) | 코드 없음. 맥 확보 뒤 시작 |
| `server/` | 카탈로그, 배포, 계정 | 코드 없음. 출시 단계에 시작 |
| `ml/` | 합성 데이터, 학습, 평가, 변환 | 코드 없음 |
| `docs/` | 설계 기록 (2026-12-16 시점), 수집 시험 방법, 코딩 안내서 | 문서 4개 |

## 빌드와 시험

JDK 17 이상과 Android SDK가 필요합니다. 윈도우에서는 `./gradlew` 대신 `gradlew.bat`을 씁니다.

```
./gradlew :shared:jvmTest             공용 코어 시험
./gradlew :androidApp:assembleDebug   안드로이드 디버그 APK
```

아이폰용 빌드는 Xcode가 깔린 맥에서만 만들어집니다.

## 확인된 것과 아직 아닌 것

- 확인됨: 공용 코어 코드와 시험 37건. Kotlin 2.5.0 컴파일러로 직접 컴파일하고 실행해 통과했습니다.
- 일부 확인됨: 안드로이드의 기록 저장과 알림 접근 서비스. 안드로이드 API를 흉내 낸 대역 위에서 시나리오 44가지를 돌려 통과했습니다. 실제 안드로이드 SDK로 컴파일하거나 기기에서 돌린 것은 아닙니다.
- 확인됨 (2026-12-17, 첫 자동 빌드): Gradle 설정, 공용 코어 시험, 안드로이드 디버그 APK (화면 포함) 빌드, APK에 인터넷 권한 없음.
- 아직 아님: 실제 기기에서의 동작, 공용 코어의 아이폰용 빌드.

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

근거: [Kotlin Multiplatform 호환성 표](https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html), [Android Gradle Plugin 9.4 릴리스 노트](https://developer.android.com/build/releases/agp-9-4-0-release-notes), [KMP용 안드로이드 라이브러리 플러그인](https://developer.android.com/kotlin/multiplatform/plugin)

## 시험용 서명 키

자동 빌드는 저장소 비밀 값 `LEAP_DEBUG_KEYSTORE_BASE64` (시험용 키 파일을 base64로 바꾼 글자)가 있으면 그 키로 디버그 APK를 서명합니다. 그래야 시험 중에 새 APK를 덮어 설치해도 기기 안 기록이 남습니다. 비밀 값이 없으면 러너의 기본 키로 서명하고 빌드 기록에 경고를 남깁니다. 키 파일은 저장소에 넣지 않습니다.

## 아직 정하지 않은 것

- 앱 식별자: `io.github.xkg4real.leap`은 가칭입니다. Play에 처음 올린 뒤에는 바꿀 수 없습니다.
- 맥 확보 방식: 구입 / 클라우드 빌드 / 임대
- 그 밖의 항목은 `docs/architecture-ascii.txt`의 [확인 필요]에 있습니다.

## 문서

- [Codex 프로젝트 스킬](.agents/skills/README.md) — 기획·명세 검토, 네이티브 UI 점검, 웹 화면 설계에 쓰는 스킬과 실행 방법
- `docs/architecture.md`: 결정과 근거 정리
- `docs/architecture-ascii.txt`: 통합 구조도 1장과 영역별 세부도 10장
- `docs/collect-test.md`: 안드로이드 수집 시험 방법과 기록 파일 형식
- `docs/coding-guide.md`: 코드 구조도, 규칙, 다음 순서, 영역별 참고 자료
