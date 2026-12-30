# LEAP 코딩 안내서 (2026-12-17)

> **Android 0.12.1 개발 안내**
>
> 현재 모듈은 `androidApp`, `assistantUi`, `shared`입니다. [빌드 방법](../README.md), [내 기록](follow-up.md), [월급과 정기이체](banking.md), [AI에게 묻기](assistant.md), [맞춤 공간과 목표 점검](spaces.md), [체험 시나리오](concept.md)를 먼저 참고하세요. 화면과 리소스는 `androidApp/src/main`에 통합했습니다. [결제 자동 감지](detection.md)는 `shared`의 규칙으로 처리합니다. 원문을 기록하는 [알림 수집 시험](collect-test.md)은 `androidApp/src/debug`에서만 빌드하며 **내 정보 → 수집 시험**으로 엽니다.
>
> 아래 구조와 개발 순서는 수집 시험을 만들 당시의 기록입니다. PR #1은 이미 `main`에 병합됐습니다.

- 용도: 코드를 이어서 짤 사람(모바일 개발자, 코딩 에이전트)이 구조, 규칙, 다음 순서, 참고 문서를 한곳에서 찾도록 정리했습니다.
- 기준일: 2026-12-17 KST. 외부 문서의 내용은 이 날짜에 확인한 것입니다.
- 고친 내역: 2026-12-17에 외부 검토 두 건 (Gemini, GPT-6)의 결과를 반영했습니다. 바뀐 곳은 4절 빌드 표, 5절 규칙 1·2·4·7, 6절 검증 표, 7절 전체, 8.1~8.5·8.7~8.9절, 9절 5·8~20번, 11절입니다. 항목별 판정은 프로젝트 문서 `claude/leap-review-log-2026-12-17.md`에 있습니다. 같은 날 승인된 결정 6건 (보낸 곳 지정, 내보내기 범위, 학습 자료, 판정 건수, 저장 B안, 앱 선택 화면)도 코드와 이 문서에 반영했습니다. 같은 날 투자 정보를 다룰 때 지킬 기준 (8.10, 5절 규칙 12)을 더했습니다.

## 1. 함께 보는 문서

| 문서 | 프로젝트 문서 위치 | 저장소 위치 | 내용 |
|---|---|---|---|
| 계획 문서 | `claude/finance-agent-architecture-2026-12-16.md` | `docs/architecture.md` | 결정, 질문별 답, 판단, 다음 순서, 확인 필요 |
| 아키텍처 구조도 | `claude/finance-agent-architecture-ascii.txt` | `docs/architecture-ascii.txt` | 통합도 [그림 0], 영역별 [그림 1]~[그림 10] |
| 수집 시험 방법 | 없음 | `docs/collect-test.md` | 시험 순서, 설치, 주의, 기록 파일 형식 |
| 코딩 안내서 (이 문서) | `claude/leap-coding-guide-2026-12-17.md` | `docs/coding-guide.md` | 코드 구조, 규칙, 다음 순서, 참고 자료 |

- 이 문서는 앞의 두 문서를 되풀이하지 않습니다. 결정의 이유는 계획 문서에, 전체 그림은 아키텍처 구조도에 있습니다.
- 아래에서 [그림 N]은 아키텍처 구조도의 그림을, [구조도 N]은 이 문서의 그림을 가리킵니다.
- 저장소의 계획 문서는 프로젝트 문서의 사본이며, 구조도 경로를 가리키는 줄과 저장소 밖 자료라는 표시 두 군데만 다릅니다.

## 2. 지금 구현된 것

| 설계 | 영역 | 코드 | 상태 |
|---|---|---|---|
| [그림 1] 왼쪽 | 안드로이드 수집 | `androidApp`의 `NotificationCollectorService`, `CollectStore` | 작성됨. 실제 SDK 빌드 통과, 기기 동작은 미확인 |
| [그림 1] 오른쪽 | 아이폰 수집 | `iosApp`의 `PaymentReader` | 공용 코어 연결만 됨 (2026-12-26). 앱 인텐트는 없음 |
| [그림 2] (1) 선별 | 기록 여부 판정 | `shared`의 `CollectionPolicy` | 수집 단계의 규칙만 있음. 결제 알림인지 가리는 규칙은 없음 |
| [그림 2] (2) 추출 | 금액 후보 찾기 | `shared`의 `AmountExtractor` | 후보 찾기만 있음. 결제액 고르기, 가맹점, 일시, 카드, 할부는 없음 |
| [그림 3] | 기기 안 저장소 | `shared`의 `LedgerFormat`, 안드로이드 `FollowUpStore`, 아이폰 `LedgerFile` | 직접 적은 기록은 데이터베이스 없이 파일 하나에 저장 (8.5). 수집 시험 기록은 암호화하지 않은 파일 |
| [그림 4]~[그림 6] | 판단, 에이전트 루프, 화면 | 없음 | 수집 시험 화면만 있음 |
| [그림 7] | 서버 | 없음 | 출시 단계에 시작 |
| [그림 8] | 모델 학습과 배포 | 없음 | 평가 세트가 먼저 필요 |
| [그림 9] | 코드베이스와 빌드 | Gradle 설정, 자동 빌드 | 작성됨. 첫 자동 빌드 통과 (6절) |
| [그림 10] | 수집 시험 | 안드로이드 앱, `docs/collect-test.md` | 기기 시험 전 |

## 3. 코드베이스 구조도

### [구조도 1] 저장소 폴더

```
LEAP/
|-- README.md                  원칙, 폴더, 빌드 방법, 도구 버전
|-- settings.gradle.kts        모듈 목록 : shared, androidApp
|-- build.gradle.kts           플러그인 버전 선언
|-- gradle.properties
|-- gradlew, gradlew.bat       Gradle 실행 스크립트
|-- gradle/
|   |-- libs.versions.toml     버전 목록 (Kotlin, AGP, Compose 등)
|   +-- wrapper/               Gradle 9.6.0을 받아 오는 설정
|-- .github/workflows/ci.yml   자동 빌드 : 시험, APK, 인터넷 권한 검사
|-- .gitignore, .gitattributes 올리지 않을 파일, 줄바꿈 규칙
|-- docs/
|   |-- architecture.md        계획 문서 (결정과 근거)
|   |-- architecture-ascii.txt 아키텍처 구조도 [그림 0]~[그림 10]
|   |-- collect-test.md        수집 시험 방법, 기록 파일 형식
|   +-- coding-guide.md        이 문서
|-- shared/                    Kotlin Multiplatform 공용 코어
|   |-- build.gradle.kts       타깃 : jvm, android, ios 2종
|   +-- src/
|       |-- commonMain/kotlin/io/github/xkg4real/leap/
|       |   |-- extract/
|       |   |   +-- AmountExtractor.kt              금액 후보 찾기
|       |   +-- collect/
|       |       |-- RawNotification.kt              알림 원문 모델
|       |       |-- CollectionPolicy.kt             기록 규칙과 기록 여부 판정
|       |       |-- SenderMatch.kt                  보낸 곳 비교
|       |       +-- CollectRecord.kt                기록 파일의 한 줄 형식
|       +-- commonTest/kotlin/io/github/xkg4real/leap/
|           |-- extract/AmountExtractorTest.kt      시험 13건
|           +-- collect/
|               |-- CollectionPolicyTest.kt         시험 10건
|               |-- SenderMatchTest.kt              시험 7건
|               +-- CollectRecordTest.kt            시험 7건
|-- androidApp/                안드로이드 앱
|   |-- build.gradle.kts       시험용 서명 키 연결
|   +-- src/main/
|       |-- AndroidManifest.xml                     서비스와 권한 선언
|       |-- res/values/strings.xml
|       |-- res/xml/           백업, 기기 간 이전 제외 규칙
|       +-- kotlin/io/github/xkg4real/leap/
|           |-- MainActivity.kt                     수집 시험 화면
|           +-- collect/
|               |-- NotificationCollectorService.kt 알림 접근 서비스
|               +-- CollectStore.kt                 기기 안 기록과 앱별 설정
|-- iosApp/                    아이폰 앱. 구성과 빌드 방법은 README.md
|-- server/README.md           자리만 있음 (출시 단계)
+-- ml/README.md               자리만 있음
```

### [구조도 2] 모듈과 의존 관계

실선은 코드가 있는 것, 점선은 자리만 있는 것입니다.

```
+-------------------------------------+  +-------------------------------------+
|             androidApp              |  |               iosApp                |
|      Kotlin + Jetpack Compose       |  |           Swift + SwiftUI           |
|   알림 접근 서비스, 기기 안 기록,   |  |       기록 화면, 답변, 저장소.      |
|           수집 시험 화면            |  |       앱 인텐트는 아직 없음         |
+-------------------------------------+  +-------------------------------------+
                   |  가져다 씀                             |  가져다 씀
                   v                                        v
+------------------------------------------------------------------------------+
|       shared : Kotlin Multiplatform 공용 코어 (표준 라이브러리만 사용)       |
|                          extract : AmountExtractor                           |
|   collect : RawNotification, CollectionPolicy, SenderMatch, CollectRecord    |
|      빌드 대상 : jvm (시험용) / android / iosArm64 / iosSimulatorArm64       |
+------------------------------------------------------------------------------+

.........................  .........................  +------------------------+
:  server (코드 없음)   :  :    ml (코드 없음)     :  |   자동 빌드 (ci.yml)   |
: 카탈로그, 배포, 계정  :  :  합성 데이터, 학습,   :  | shared 시험, 앱 빌드,  |
:  앱은 내려받기만 함   :  :      평가, 변환       :  | 인터넷 권한 검사, APK  |
.........................  .........................  +------------------------+
```

- `shared`는 안드로이드 SDK나 맥 없이도 시험할 수 있도록 `jvm` 대상을 함께 둡니다.
- `server`와 `ml`은 앱 코드와 의존 관계가 없습니다. 앱은 서버에서 내려받기만 하고 결제 정보를 올리지 않습니다.

### [구조도 3] 수집 흐름 (구현된 부분)

알림 한 건이 기록되기까지의 흐름입니다. [그림 1]의 안드로이드 쪽에 해당합니다.

```
+------------------------------------------------------------------------------+
|       다른 앱의 알림 : 카드사 앱 푸시 / 문자 앱 알림 / 카카오톡 알림톡       |
+------------------------------------------------------------------------------+
                                       |
                                       v
+------------------------------------------------------------------------------+
| NotificationCollectorService (androidApp)                                    |
| 1. 자기 앱의 알림, 계속 떠 있는 알림이면 여기서 끝                           |
| 2. 앱별 건수를 올림. 처음 보는 앱이면 알림에 실린 앱 정보에서 이름만 읽음    |
| 3. 사용자가 고르지 않은 앱이면 여기서 끝. 내용을 꺼내지 않음                 |
| 4. 제목, 본문, 긴 본문, 보조 문구를 꺼내 RawNotification으로 만듦            |
+------------------------------------------------------------------------------+
                                       |
                                       v
+------------------------------------------------------------------------------+
| CollectionPolicy.decide (shared)                                             |
| 전부 : 내용이 있으면 기록                                                    |
| 보낸 곳 지정 : 알림 제목이 지정한 보낸 곳과 같으면 기록 (SenderMatch)        |
+------------------------------------------------------------------------------+
                   |  기록                                  |  건너뜀
                   v                                        v
+-------------------------------------+  +-------------------------------------+
| CollectStore.appendNotification     |  | CollectStore.noteSkipped            |
| 이미 적은 알림이면 적지 않음        |  | 앱별 건너뛴 수만 올림               |
| CollectRecord가 한 줄로 만듦        |  +-------------------------------------+
+-------------------------------------+
                   |
                   v
+------------------------------------------------------------------------------+
| 기기 안 파일 : 앱 전용 저장소의 collect/records.jsonl                        |
| 수집 서비스의 연결, 끊김도 같은 파일에 한 줄씩 남음                          |
+------------------------------------------------------------------------------+
                   |                                        |
                   v                                        v
+-------------------------------------+  +-------------------------------------+
| MainActivity                        |  | 내보내기 (디버그 빌드에만)          |
| 최근 기록과 금액 후보를 보여 줌     |  | 경고 뒤 고른 기기 안 위치로         |
+-------------------------------------+  +-------------------------------------+
```

- 앱별 기록 규칙은 "전부"와 "보낸 곳 지정" 두 가지입니다 (2026-12-17 결정). 처음에 넣었던 "금액만"은 금액이 든 개인 대화를 적고 금액 꼴이 다른 결제를 버려서 뺐습니다. [그림 1]도 같은 내용으로 고쳤습니다.
- 앱 선택 화면에는 알림을 보낸 적이 있는 앱만 나옵니다. 설치된 앱 목록은 조회하지 않습니다.
- 수집 서비스가 다시 연결될 때는 그때 떠 있는 알림을 한 번 훑어, 끊겨 있던 동안의 알림을 채웁니다. 이때는 건수를 올리지 않습니다.

## 4. 파일별 안내

### shared (공용 코어)

| 파일 | 하는 일 | 바꿀 때 주의 |
|---|---|---|
| `extract/AmountExtractor.kt` | 본문에서 `12,300원`, `12300원`, `₩12,300`, `KRW 12,300` 꼴의 금액 후보를 모두 찾음 | 후보만 찾습니다. 어느 후보가 결제액인지는 다음 단계의 몫입니다. `3만원` 같은 한글 단위는 아직 읽지 않습니다 |
| `collect/RawNotification.kt` | 알림 원문 한 건의 모델. 안드로이드와 아이폰이 같이 씀 | `searchableText()`는 겹치는 내용을 한 번만 넣어 같은 금액이 두 번 세지지 않게 합니다 |
| `collect/CollectionPolicy.kt` | 앱별 기록 방식 (`ALL`, `SENDERS`), 앱 규칙 `AppRule`, 기록 여부 판정 | 고르지 않은 앱은 플랫폼 코드가 내용을 꺼내기 전에 걸러야 합니다. 여기의 null 처리는 안전장치입니다 |
| `collect/SenderMatch.kt` | 알림 제목과 지정한 보낸 곳이 같은지 비교, 목록 나누기 | "포함"이 아니라 "같음"으로 비교합니다. 전화번호 꼴이면 숫자만, `+82`는 `0`으로 바꿔 비교합니다 |
| `collect/CollectRecord.kt` | 기록 파일의 한 줄 (JSON Lines)을 만듦. 형식 2 | 형식을 바꾸면 `SCHEMA`를 올립니다. 줄바꿈으로 읽힐 수 있는 글자를 모두 이스케이프합니다 |
| `followup/Ledger.kt`, `LedgerFormat.kt`, `LedgerEdits.kt` | 직접 적은 기록 전체, 저장 형식, 고치는 규칙. 안드로이드와 아이폰이 같이 씀 | 저장한 파일을 계속 읽을 수 있어야 합니다. 필드를 더하면 형식 번호를 올리고 `LedgerFormatTest`에 이전 형식의 예시를 남깁니다 |
| `followup/Mornings.kt` | 아침 살펴보기가 셀 할 일과 알림의 글. 아이폰이 앞날을 미리 세는 `mornings`도 있음 | 안드로이드는 9시에 세고 아이폰은 미리 세지만 결과가 같아야 합니다. 규칙을 바꾸면 `Reminders.look`도 함께 고치고 `MorningTest`로 견줍니다 |
| `entry/` | 입력 화면의 검사와 문구 | 적은 글자는 고치지 않고 문제만 알려 줍니다. 화면마다 따로 검사하지 않습니다 |
| `entry/FormQuestion.kt`, `entry/*Inputs.kt` | 하나씩 묻는 입력의 질문과 차례, 확인 화면의 줄. 안드로이드와 아이폰이 같이 씀 | 질문을 더하거나 빼면 두 앱의 답하는 칸도 함께 고칩니다. 말만 바꾸면 화면은 고칠 것이 없습니다 |
| `concept/SavedCards.kt`, `assistant/ChatText.kt` | 대화 카드에 남기는 저장한 값과 대화 화면의 문구 | 화면에 같은 글을 다시 적지 않습니다 |
| `cancel/CancelCard.kt` | 해지 카드의 단계, 띠와 단추와 안내에 적는 말, 펴 둘 순서와 보여 줄 문구 | 단계를 옮기는 일은 두 앱의 `CancelFlow`(`assistantUi`의 `CancelCard.kt`, `iosApp`의 `CancelCard+Core.swift`)가 하므로 함께 고칩니다. 띠의 말은 버튼을 대신 누르는 단계까지 여기에 있고, 대신 누르기에 관한 카드 속 단추와 안내만 `assistantUi`에 둡니다 |
| `assistant/LedgerAssistant.kt` | 결제 알림을 읽지 않는 앱의 답변 창구 | 아이폰에 기능을 더하면 `DetectionAccess.NONE`과 `AnswerScreen`을 함께 고칩니다 |

### androidApp

| 파일 | 하는 일 | 바꿀 때 주의 |
|---|---|---|
| `collect/NotificationCollectorService.kt` | 알림 접근 서비스. 알림을 받아 판정을 거쳐 기록에 넘김. 다시 연결되면 떠 있는 알림을 한 번에 훑고, 훑지 못하면 사건으로 남김 | 처리 순서를 지킵니다: 자기 앱과 계속 떠 있는 알림 제외, 건수 올림, 앱 이름 (알림에 실린 앱 정보에서), 고르지 않은 앱 제외, 그 뒤에 내용 읽기 |
| `collect/CollectStore.kt` | 기록 파일, 앱별 방식과 보낸 곳 목록, 건수, 앱 이름을 기기 안에 저장. 중복 기록 방지, 여러 줄을 한 번에 쓰는 `batch` | 모든 호출이 메인 스레드에서 온다는 전제로 짰습니다. 다른 스레드에서 부르려면 동기화를 넣어야 합니다 |
| `MainActivity.kt` | 수집 시험 화면: 상태, 앱 선택 (보낸 곳 입력 포함), 최근 기록, 내보내기, 지우기 | 내보내기는 디버그 빌드에서만 보이고, 경고 뒤 기기 안 저장 위치를 요청합니다. 시험용 화면이며 제품의 허브 화면 ([그림 6])으로 바뀔 자리입니다 |
| `AndroidManifest.xml`, `res/xml/` | 서비스 선언, 자동 백업 끔, 백업과 기기 간 이전에서 모든 자료를 빼는 규칙. 앱 목록 조회 선언은 없음 | 인터넷 권한을 넣으면 자동 빌드가 실패합니다 |

### 빌드

| 파일 | 하는 일 |
|---|---|
| `README.md` | 원칙, 폴더, 빌드 방법, 도구 버전을 고른 이유, 미확인 항목 |
| `settings.gradle.kts`, `build.gradle.kts` | 모듈 목록 (`shared`, `androidApp`)과 플러그인 버전 선언 |
| `gradle.properties` | Gradle 메모리 (`-Xmx3g`), 파일 인코딩, Kotlin 코드 스타일. 그 밖의 설정은 없음 |
| `gradlew`, `gradle/wrapper/` | Gradle 9.6.0을 받아 실행하는 래퍼. `gradlew`에 실행 권한이 있고 `gradle-wrapper.jar`가 들어 있음 |
| `gradle/libs.versions.toml` | 모든 버전을 한곳에서 관리. 고른 이유는 `README.md`의 표 |
| `shared/build.gradle.kts` | 대상 `jvm`, `android`, `iosArm64`, `iosSimulatorArm64`. 아이폰용 프레임워크 이름은 `Shared` |
| `androidApp/build.gradle.kts` | 앱 식별자 (가칭), Compose, `shared` 의존. 환경 변수 `LEAP_DEBUG_KEYSTORE`가 있으면 그 키로 디버그 빌드를 서명 |
| `.github/workflows/ci.yml` | 공용 코어 시험, 시험용 서명 키 준비 (저장소 비밀 값 `LEAP_DEBUG_KEYSTORE_BASE64`), 디버그 APK 빌드, 보관하는 APK 전부의 인터넷 권한 검사, 아이폰 소스의 통신 코드 검사, APK 14일 보관 |

## 5. 코드 규칙

지금 코드가 지키고 있는 규칙입니다. 이어서 짤 때도 같이 지킵니다.

1. 외부 라이브러리는 꼭 필요할 때만 넣습니다. 지금 공용 코어는 Kotlin 표준 라이브러리만 씁니다. 넣을 때는 버전을 `libs.versions.toml`에, 고른 이유를 `README.md`에 적습니다. 처음 들어올 것은 7절 9번의 데이터베이스 라이브러리입니다.
2. 금액 후보를 찾는 `AmountExtractor`는 정규식 없이 글자를 차례로 읽습니다. 정규식 엔진이 플랫폼마다 달라서입니다. 카드사별 형식 규칙 (7절 5번)은 데이터로 두고 공용 코어가 해석하며, 그 규칙의 문법은 그때 정합니다. 정규식을 쓰게 되면 같은 시험을 안드로이드와 아이폰 양쪽에서 통과시킵니다. 아이폰(Kotlin/Native)의 엔진은 실패한 후보에서 잡은 그룹 값을 남기므로, `|`로 나눈 후보의 그룹 대신 찾은 글자(`match.value`)를 읽습니다. `(?<![^...])`나 길이가 변하는 뒤돌아보기는 글자마다 처음까지 되짚어 긴 글에서 느려지므로 `(?:^|(?<=[...]))`로 씁니다 (2026-12-26에 아이폰 시뮬레이터에서 확인). 이 엔진은 `냈|쓴\s*돈`처럼 한 글자 후보 바로 뒤에 "한 글자와 `\s`(또는 `\d`, `\S`, `\p`)"로 시작하는 후보가 오면 뒤의 글자를 빠뜨리고 맞춥니다. `쓴\s*돈|냈`처럼 순서를 바꾸며, `RegexSourceTest`가 소스에서 이 모양을 막습니다 (같은 엔진을 쓰는 Kotlin/Wasm에서 확인). [그림 2]의 "정규식 후보"는 "규칙이 뽑은 후보"로 읽습니다.
3. 소스에 보이지 않는 특수 문자를 직접 넣지 않습니다. `Char(0x2028)`, `c.code == 0x2028`처럼 코드 값으로 씁니다.
4. 실제 알림 원문과 개인을 알아볼 수 있는 값 (이름, 카드 번호 일부, 계좌, 전화번호, 실제 결제 내역)은 저장소에 넣지 않습니다. 시험 본문은 형식만 흉내 낸 합성 예시로 씁니다. 카드사와 앱의 이름, 패키지 이름은 공개된 정보이므로 규칙과 시험에 쓸 수 있습니다.
5. 사용자가 고르지 않은 앱의 알림은 내용을 꺼내지 않습니다.
6. 앱에 인터넷 권한을 넣지 않습니다. iOS에는 그런 권한이 없어, 아이폰은 `iosApp/test_offline.py`가 소스에서 통신 코드를 찾으면 자동 빌드가 실패합니다. 서버에서 내려받는 단계가 오면 이 검사를 다른 통제로 바꾸고, 그 결정을 문서에 남깁니다.
7. 기록 파일의 형식은 `CollectRecord` 한곳에서만 만듭니다. 읽는 쪽은 앱의 `CollectStore`와 7절 3번의 대조 도구 둘입니다. 형식을 바꾸면 `SCHEMA` 값을 올리고 읽는 쪽을 함께 고칩니다. 저장소가 데이터베이스로 바뀐 뒤에는 이 파일을 수집 시험과 내보내기에만 씁니다.
8. 되돌릴 수 없는 동작은 사용자가 확인한 뒤에만 합니다. 지금은 "기록 지우기"가 해당합니다.
9. 저장소에 올리지 않는 것: 알림 원문과 기록 파일 (`*.jsonl`), 학습 데이터, 모델 파일, 서명 키, `.env`.
10. 상용 API의 출력은 학습 데이터로 쓰지 않습니다.
11. 주석과 문서는 한국어로, 이름은 영어로 씁니다. 패키지는 `io.github.xkg4real.leap` (가칭)입니다.
12. 증권 앱 알림처럼 투자에 관한 정보를 다루는 코드는 8.10의 투자 정보 기준을 따릅니다. 앱은 사실만 알리고 매매 판단을 내놓지 않으며, 이 기준은 모델에게 지시하는 것이 아니라 코드로 강제합니다.
13. 공용 코어의 날짜는 `date/Dates.kt`의 `LocalDate`와 `YearMonth`를 씁니다. `java.time`은 아이폰에 없고, 날짜 라이브러리는 1번 규칙에 따라 넣지 않았습니다. 이름과 결과는 `java.time`과 같고 1년부터 9999년까지만 다룹니다. 안드로이드 코드에서 시각이나 시간대가 필요하면 `java.time`을 씁니다.

## 6. 빌드와 검증

### 명령

JDK 17 이상과 Android SDK가 필요합니다. 윈도우에서는 `./gradlew` 대신 `gradlew.bat`을 씁니다.

```
./gradlew :shared:jvmTest             공용 코어 시험
./gradlew :androidApp:assembleDebug   안드로이드 디버그 APK
```

### 도구 버전

| 도구 | 버전 | 고른 이유 |
|---|---|---|
| Kotlin | 2.5.0 | Xcode 27.0에 맞춰 시험된 버전 |
| Android Gradle Plugin | 9.4.1 | Kotlin 2.5.0과 함께 시험된 범위의 최신 버전. 9.5는 그 범위 밖 |
| Gradle | 9.6.0 | Android Gradle Plugin 9.4의 최소 버전이자 기본 버전 |
| compileSdk, targetSdk | 37 | Android Gradle Plugin 9.4가 지원하는 최고 API 레벨 |
| minSdk | 26 | 알림 채널이 API 26부터 있음. 가칭 |
| Compose BOM | 2026.09.00 | 공식 문서에 실린 안정 버전 |
| activity-compose | 1.13.0 | 안정 버전 |

### 지금까지 한 검증

| 대상 | 방법 | 결과 |
|---|---|---|
| 공용 코어 | Kotlin 2.5.0 컴파일러로 직접 컴파일, 시험 실행 | 37건 통과 |
| 시험이 실제로 잡아내는지 | 규칙을 일부러 망가뜨려 다시 실행 | 금액 규칙: 7건 실패. 보낸 곳을 "포함"으로 비교: 1건 실패 |
| 플랫폼에 묶인 코드가 없는지 | JVM과 JS 두 쪽으로 컴파일 | 통과. 아이폰은 2026-12-26에 시뮬레이터에서 138건 통과 |
| 기록 파일의 줄 | 별도 JSON 파서로 읽어 내용 대조 | 일치 |
| 기록 저장과 알림 접근 서비스 | 안드로이드 API를 흉내 낸 대역 위에서 실행 | 44가지 상황 통과 |
| 고르지 않은 앱의 내용을 읽지 않는지 | 서비스가 제목을 먼저 읽도록 일부러 바꿔 실행 | 1건 실패 확인 |
| 다시 연결될 때 건수가 부풀지 않는지 | 고치기 전 코드로 같은 상황을 실행 | 1건 실패 확인 (고친 코드에서는 통과) |
| 화면 코드 | 라이브러리 없이 컴파일해 오류 종류 확인 | 문법 오류 없음. 그 이상은 미확인 |
| 인터넷 권한 검사 단계 | 가짜 도구로 여섯 경우 실행 | 권한 없음 통과, 권한 있음 실패, APK 둘 중 하나에 권한 있음 실패, 이름이 비슷한 다른 권한 통과, 도구 실패 시 실패, APK 없음 실패 |
| Gradle 빌드 전체 | 자동 빌드 (PR #1의 첫 실행, 2026-12-17) | 통과: 공용 코어 시험 (`:shared:jvmTest`), 디버그 APK (화면 포함), 인터넷 권한 없음. APK의 권한은 AndroidX가 넣는 `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` 하나. 앱 코드의 컴파일 경고 없음 |
| 기기 동작 | 못 함 | 미확인 |

- 대역은 직접 쓴 것이라 실제 안드로이드 API와 어긋날 수 있었습니다. 첫 자동 빌드에서 실제 SDK로 컴파일돼 쓰는 API의 이름과 형태는 맞는 것을 확인했습니다. 동작의 차이는 기기에서 드러납니다.
- 첫 빌드는 시험용 서명 키 비밀 값이 없어 러너의 기본 디버그 키로 서명됐습니다 (빌드 기록에 경고). 키를 등록한 뒤의 빌드부터 덮어 설치가 됩니다.
- 빌드 기록의 경고 두 가지는 정상입니다: 리눅스 러너에서는 아이폰 시뮬레이터 시험을 돌릴 수 없다는 것, 공용 시험 폴더가 있지만 안드로이드 쪽 시험은 켜지 않았다는 것 (8.1).
- 빌드를 못 한 이유: 코드를 쓴 작업 공간에서 Maven Central, Google 저장소, Gradle 배포 서버 접속이 막혀 있습니다.
- 작업 공간에서 직접 빌드하려면 `repo.maven.apache.org`, `plugins.gradle.org`, `services.gradle.org`, `dl.google.com`, `maven.google.com`을 허용해야 합니다.

## 7. 다음 코딩 순서

계획 문서 "7. 다음 순서"를 코드 작업으로 풀어 쓴 것입니다.

| 순서 | 할 일 | 먼저 필요한 것 | 참고 |
|---|---|---|---|
| 1 | 첫 자동 빌드 통과 (2026-12-17). PR #1을 `main`에 합침 | 합칠지 결정 (11의 2번) | 6, 8.1 |
| 2 | 시험용 서명 키를 저장소 비밀 값으로 등록. 코드 쪽 연결과 보낸 곳 지정은 반영됨 | 사용자가 GitHub에서 등록 (9의 12번) | `docs/collect-test.md` |
| 3 | 갤럭시 S23에서 수집 시험 2주. 시작 전에 무엇을 분모로 셀지와 대조 규칙 (승인, 취소, 부분 취소, 해외 결제, 할부)을 정해 둠. 끝나면 기록과 카드 명세서를 맞춰 아래 지표를 계산 | 자동 빌드가 만든 APK, 명세서 파일 | `docs/collect-test.md`, 8.2, 10 |
| 4 | 평가 세트 구축: 기록의 형식을 들여다보기 전에 평가용 카드사와 기록을 떼어 둠. 정답은 평가할 규칙과 따로 사람이 붙임. 가맹점 사전 초안도 여기서 만듦 | 3번의 기록 | 10 |
| 5 | 결제 선별과 카드사별 규칙 파서 ([그림 2] (1), (2)): 결제 알림인지 가리고, 결제액, 가맹점, 일시, 카드, 할부를 뽑고, 가맹점 표기를 통일. 개발용 기록만 보고 만듦 | 4번에서 떼어 낸 개발용 기록 | 4, 5 |
| 6 | 추출 정확도 측정: 5번의 결과를 4번의 평가 세트에 돌림. 평가 세트는 이때 처음 씀 | 4번, 5번 | 아래 표 |
| 7 | 아이폰 수집: 앱 인텐트와 단축어 자동화. 원하는 사람만 켜는 선택 기능이고, 설정 없이 쓰는 [결제 문구 붙여 넣기](first-guide.md)를 먼저 둠 (12-27) | 맥, Apple 개발자 프로그램 | 8.3, 8.4 |
| 8 | 아이폰 수집 시험 2주와 명세서 대조, 그 뒤 관문 판정 ([그림 10]). 양쪽 통과면 동시 출시, 안드로이드만 통과면 안드로이드 정식과 아이폰 베타. 기준 미달, 미시험, 건수 부족인 플랫폼은 정식 출시를 미룸 | 7번, 아이폰 기종 | 계획 문서 5절 |
| 9 | 저장소 ([그림 3]): Room (KMP), 안드로이드는 SQLCipher와 Keystore로 감싼 암호, 아이폰은 OS 파일 보호 | B안 (결정) | 8.5 |
| 10 | 정기결제 탐지와 판단 ([그림 4]) | 거래 데이터 | 계획 문서 |
| 11 | 에이전트 루프 ([그림 5]): 제안, 승인, 보류, 거절, 재청구 확인의 상태 처리. 결제 알림이 안 보인 것과 결제가 멈춘 것을 구분함 (9의 18번) | 9번, 10번 | 계획 문서 |
| 12 | 백그라운드 묶음 실행 (`WorkManager`, `BGProcessingTask`) | 9번 | 8.6 |
| 13 | 소형 모델 ([그림 8]): 합성 자료로 미세조정, 변환, 기기 실행. 기기 적합, 정확도, 전력 판정은 변환한 파일로 대상 기기에서 마지막에 함 (9의 19번) | 4번의 평가 세트, 빌린 GPU | 8.7 |
| 14 | 문장 생성과 필수 값 검사 ([그림 6] 아래쪽) | 11번, 13번 | 계획 문서 |
| 15 | 허브 화면 ([그림 6]), 서버 ([그림 7]) | 앞 단계의 결과 | 8.6, 8.8 |

- 3번의 대조 도구와 5번의 규칙은 수집 기록이 있어야 만들 수 있습니다. 그 전에 형식을 지어내 규칙을 쓰지 않습니다.
- 금액 정확도는 5번 뒤에야 잴 수 있습니다. 지금의 `AmountExtractor`는 금액 후보만 뽑고 결제액과 잔액, 누적액을 가리지 못합니다.
- 7번의 빌드와 시뮬레이터 시험은 GitHub 맥 러너로 합니다 (2026-12-26). 알림 자동화는 시뮬레이터로 확인할 수 없어, 실제 아이폰 시험에는 Apple 개발자 프로그램이 필요합니다.

코딩과 나란히 가는 일입니다. 늦게 시작하면 출시 일정이 밀립니다.

| 일 | 시작 시점 | 이유 |
|---|---|---|
| 법령해석 요청 2건 | 지금 | 회신에 기간이 걸리고, 결과가 수집 방식의 전제임 |
| Play 계정 만들기와 테스트 트랙 | 계정 종류 결정 직후 | 개인 계정은 비공개 테스트 12명, 14일이 먼저 필요함 (8.8) |
| 보급형 기기 성능 시험 | 13번과 함께 | 소형 모델의 메모리와 속도 기준을 정함 |

관문 기준을 판정하는 데 필요한 건수입니다. 이항분포의 한쪽 95% 정확 구간으로 계산했습니다.

| 실패 건수 | 누락률 2% 이하를 말하려면 | 금액 정확도 99% 이상을 말하려면 |
|---|---|---|
| 0건 | 149건 이상 | 299건 이상 |
| 1건 | 236건 이상 | 473건 이상 |
| 2건 | 313건 이상 | 628건 이상 |

- 한 사람이 2주 동안 받는 결제 알림은 이 건수에 못 미칠 가능성이 큽니다. 50건에서 실패가 없어도 말할 수 있는 것은 "누락률 5.82% 이하"까지입니다.
- 그래서 누락률과 추출 정확도를 따로 잽니다 (2026-12-17 결정). 서비스 수집률은 시험 알림으로, 추출 정확도는 4번의 고정 평가 세트로 잽니다. 2주 시험은 형식과 문제를 찾는 시험입니다.
- 이 건수는 지표 하나, 플랫폼 하나에 대한 것입니다. 같은 결제를 두 기기가 함께 본 것은 거래 대조에서 한 건으로 세고, 한 카드사의 같은 형식이 되풀이된 것은 건수만큼의 근거가 되지 못합니다. 카드사와 경로별 건수를 함께 적습니다.

명세서는 결제가 있었다는 근거일 뿐, 알림이 실제로 떴는지는 알려 주지 않습니다. 그래서 "누락"을 아래처럼 나눠 잽니다.

| 지표 | 분모 | 분자 |
|---|---|---|
| 거래 대비 포착률 | 범위를 미리 정한 실제 결제 | 대응하는 기록이 하나 이상 있는 결제 |
| 서비스 수집률 | 기기에 뜬 것을 따로 확인한 알림 | 거르기 전에 서비스가 받은 알림 |
| 거르기 통과율 | 서비스가 받은 실제 결제 알림 | 기록 조건을 통과한 결제 알림 |
| 금액 후보 포함률 | 정답 금액을 아는 결제 알림 | 후보 목록에 정답이 있는 알림 |
| 금액 추출 정확도 | 위와 같은 평가 표본 전체 | 결제액을 정확히 고른 알림 |
| 비결제 오기록률 | 정답이 결제가 아닌 시험 알림 | 기록 조건을 통과해 남은 알림 |

- 서비스 수집률은 내용을 아는 시험 알림을 정해 둔 횟수만큼 띄워서 잽니다. 실제 결제 없이 건수를 채우는 방법입니다. 띄우는 명령 (`adb shell cmd notification post`)은 `docs/collect-test.md`의 "시험 알림 띄우기"에 있습니다.
- 지금의 `AmountExtractor`로 잴 수 있는 것은 금액 후보 포함률까지입니다.

## 8. 영역별 참고 자료

각 항목은 문서, 그리고 코딩할 때 필요한 내용입니다.

### 8.1 빌드와 프로젝트 구성

- [Kotlin 릴리스](https://kotlinlang.org/docs/releases.html): 2.5.0이 2026-12-02에 나왔고, 2.4 계열은 2027-12-03까지 지원됩니다.
- [Kotlin Multiplatform 호환성 표](https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html): Kotlin 2.5.0은 Gradle 8.14~9.8.1, Android Gradle Plugin 8.8.2~9.4.1, Xcode 27.0과 시험됐습니다. 버전을 올릴 때 이 표를 먼저 봅니다.
- [KMP용 안드로이드 라이브러리 플러그인](https://developer.android.com/kotlin/multiplatform/plugin): `shared`의 안드로이드 설정은 `kotlin` 블록 안의 `android` 블록에 씁니다. 안드로이드 쪽 시험은 기본으로 꺼져 있고, 켜면 소스 폴더 이름이 `androidHostTest`, `androidDeviceTest`가 됩니다.
- [Android Gradle Plugin 9로 옮기기](https://kotlinlang.org/docs/multiplatform/multiplatform-project-agp-9-migration.html): 앱은 공용 모듈과 다른 모듈에 둡니다. 이 문서의 앞쪽 예시는 앱 모듈에 `kotlinAndroid` 플러그인을 적용하지만, 마지막 단계에서 그 줄을 지우라고 합니다. 따라 넣지 않습니다.
- [내장 Kotlin으로 옮기기](https://developer.android.com/build/migrate-to-built-in-kotlin): Android Gradle Plugin 9.0부터 Kotlin 지원이 들어 있어 앱 모듈에 `kotlin-android` 플러그인을 적용하지 않는다는 근거 문서입니다.
- [Android Gradle Plugin 9.4 릴리스 노트](https://developer.android.com/build/releases/agp-9-4-0-release-notes): Gradle 9.6.0 이상, JDK 17 이상, 최고 API 레벨 37.
- [Compose BOM](https://developer.android.com/develop/ui/compose/bom), [AndroidX 버전 표](https://developer.android.com/jetpack/androidx/versions): Compose와 AndroidX 라이브러리의 현재 안정 버전을 확인합니다.
- [GitHub Actions의 Gradle 빌드 안내](https://docs.github.com/en/actions/tutorials/build-and-test-code/java-with-gradle): 자동 빌드 파일의 기본 꼴입니다.

### 8.2 안드로이드 알림 수집

- [NotificationListenerService 레퍼런스](https://developer.android.com/reference/android/service/notification/NotificationListenerService)
  - 서비스는 `onListenerConnected()`가 온 뒤에만 동작해야 합니다.
  - Android 7.0부터 모든 콜백이 메인 스레드에서 불립니다. `CollectStore`가 이 전제에 기대고 있습니다.
  - 공식 선언 예시의 `android:exported`는 `false`입니다. 매니페스트에 반영했습니다.
  - 업무 프로필 안에 설치된 알림 접근 앱은 시스템이 무시합니다. 업무 프로필에서 온 알림은 기기 관리 정책이 막을 수 있습니다.
  - 받을 알림 종류를 매니페스트에서 줄일 수 있습니다 (`disabled_filter_types`). 지금은 코드에서만 거르고 있습니다.
- [제한된 설정, Google 고객센터](https://support.google.com/android/answer/12623953): Android 13부터 APK를 직접 설치한 앱은 알림 접근 허용이 막혀 있고, 앱 정보 화면의 메뉴에서 풀 수 있습니다.
- [Doze와 앱 대기](https://developer.android.com/training/monitoring-device-state/doze-standby): 절전 상태를 강제로 만들어 시험할 수 있습니다. `adb shell dumpsys deviceidle force-idle`로 들어가고 `adb shell dumpsys deviceidle unforce`로 나옵니다.
- [패키지 공개 범위](https://developer.android.com/training/package-visibility): 설치된 앱 목록을 Google Play는 민감한 개인 정보로 봅니다. 매니페스트에서 조회 선언 (`<queries>`)을 뺐고, 앱 선택 화면에는 알림을 보낸 앱만 나옵니다 (2026-12-17 결정). 앱 이름은 알림에 실려 오는 앱 정보 (`android.appInfo`)에서 읽는데, 이 값이 늘 있는지는 문서로 확인하지 못해 기기에서 봅니다. 없으면 패키지 이름이 보입니다.
- [Google Play 민감 권한 정책, 변경 예고](https://support.google.com/googleplay/android-developer/answer/16909972), [Android 15의 인증번호 알림 보호](https://androidauthority.com/android-15-two-factor-authentication-codes-3492585): 계획 문서에서 이미 확인한 자료입니다.
- [Google Play 민감 권한 정책, 현행](https://support.google.com/googleplay/android-developer/answer/16558241?hl=en): 문자와 통화 기록 권한에 묶인 자료를 다른 권한, API, 외부 출처로 얻는 것도 금지합니다. 알림 접근은 이 문서에 나오지 않습니다. 문자 앱의 알림을 읽는 경로가 여기에 걸리는지는 Play에 올리기 전에 확인합니다 (9의 17번). 설치된 앱 목록을 다른 방법으로 넓게 알아내는 것도 제한합니다.
- [문자, 통화 기록 권한의 예외](https://support.google.com/googleplay/android-developer/answer/10208820?hl=en): 기본 문자 앱이 아니어도 문자 기반 가계 관리 앱은 심사를 거쳐 읽기 권한의 예외를 받을 수 있습니다. 계획 문서의 "기본 문자 앱만 가능"에는 이 예외가 빠져 있습니다.
- [자동 백업](https://developer.android.com/identity/data/autobackup): Android 12 이상을 대상으로 한 앱은 `allowBackup="false"`여도 일부 제조사 기기에서 기기 간 이전이 꺼지지 않습니다. 백업과 이전 양쪽에서 모든 자료를 빼는 규칙 파일을 추가했습니다.

### 8.3 아이폰 알림 수집

- [App Intents의 AppIntent](https://developer.apple.com/documentation/appintents/appintent.md), [IntentModes](https://developer.apple.com/documentation/appintents/intentmodes.md), [App Intents 변경 내역](https://developer.apple.com/documentation/updates/appintents.md): 인텐트가 앞에서 도는지 뒤에서 도는지를 정하는 `supportedModes`는 iOS 26.0부터 있고 `openAppWhenRun`을 대신합니다. 뒤에서 도는 시간을 늘리는 `LongRunningIntent`는 2026년 6월 변경 내역에 있습니다. 변경 내역 쪽은 두 항목을 모두 2026년 6월 아래에 적고 있으므로, 지원 버전은 각 항목의 문서에서 확인합니다. "원문 저장만 하고 종료"하는 인텐트를 만들 때 봅니다.
- [WWDC26, 단축어의 새로운 기능](https://developer.apple.com/videos/play/wwdc2026/310/): Apple 공식 자료입니다. 특정 앱의 알림을 받으면 도는 알림 자동화와 낱말 필터를 소개합니다. 어떤 항목이 넘어오는지, 잠긴 상태에서 도는지는 이 자료에 없습니다.
- [단축어 사용 설명서, 자동화 추가](https://support.apple.com/en-me/guide/shortcuts/apdfbdbd7123/ios): Apple 공식 문서입니다. 자동화가 알림을 받았을 때 실행될 수 있다고 적혀 있고, 잠긴 상태에서 실행하게 하는 설정 ("Allow Running When Locked")이 있으며 이때는 실행을 알리지 않는다고 나옵니다. 알림 자동화가 넘겨주는 항목과 필터는 이 쪽에서 확인하지 못했습니다.
- [Apple 개발자 포럼, 기술 지원 답변](https://developer.apple.com/forums/thread/769924): 앱이 꺼져 있으면 시스템이 앱을 뒤에서 띄워 인텐트를 실행합니다.
- [iOS 27.2 실기기 보고, notifdex](https://github.com/notifdex/notifdex/issues/96), [전달 항목, EasyTrack](https://github.com/Natizh/EasyTrack/issues/13), [MacStories](https://www.macstories.net/ios/deflector-turns-ios-27-notification-triggers-into-a-shortcut-launcher/): 단축어 알림 자동화가 앱 이름, 제목, 부제, 본문을 인텐트에 넘긴다는 보고입니다. 기능 자체는 위의 Apple 자료로 확인되지만, 네 항목이 모두 넘어온다는 것과 잠긴 상태에서 저장된다는 것은 이 보고들에만 있습니다. iOS 27.3에서 국내 카드 앱, 문자, 카카오톡으로 각각 확인합니다.
- [앱 파일 암호화](https://developer.apple.com/documentation/uikit/encrypting-your-app-s-files.md), [데이터 보호 등급](https://support.apple.com/guide/security/secb010e978a/web): 기본 등급에서는 기기를 한 번 잠금 해제한 뒤부터 잠긴 상태에서도 파일을 쓸 수 있습니다. 가장 높은 등급은 잠긴 동안 읽기와 쓰기가 막힙니다.
  - 추론: 잠긴 상태에서 도는 인텐트가 원문을 적으려면 그 파일은 기본 등급이어야 합니다. 재부팅 뒤 첫 잠금 해제 전에 온 알림은 적지 못할 수 있습니다. 기기에서 확인합니다.
  - 키체인 항목은 기본으로 잠금 해제 상태에서만 읽힙니다. 뒤에서 도는 인텐트가 암호화 키를 쓰려면 "첫 잠금 해제 이후, 이 기기만" 조건으로 넣어야 합니다. 키를 얻지 못했을 때 평문으로 적지 않습니다. 데이터베이스의 부속 파일 (WAL, SHM)도 같은 등급인지 확인합니다.
  - 아이폰 앱의 파일은 기본으로 iCloud 백업에 들어갑니다. 원문과 거래 파일에는 `isExcludedFromBackup`을 켜고 보호 등급도 코드에서 직접 지정합니다. 원칙 1이 걸린 부분입니다. 안드로이드 쪽은 `allowBackup="false"`로 막혀 있습니다.
- [BackgroundTasks](https://developer.apple.com/documentation/backgroundtasks.md), [BGProcessingTask](https://developer.apple.com/documentation/backgroundtasks/bgprocessingtask.md): 모아 둔 원문을 나중에 처리할 때 씁니다. 처리 작업은 `processing` 백그라운드 모드를 켜야 합니다.

### 8.4 공용 코어를 아이폰 앱에 붙이기

- [iOS 연결 방식 개요](https://kotlinlang.org/docs/multiplatform/multiplatform-ios-integration-overview.html), [직접 연결](https://kotlinlang.org/docs/multiplatform/multiplatform-direct-integration.html): Xcode 빌드 단계에서 `embedAndSignAppleFrameworkForXcode` 작업을 부르는 방식입니다. 이 작업은 `binaries.framework` 설정이 있어야 생기며, `shared/build.gradle.kts`에 이미 있습니다.
- [Kotlin Multiplatform FAQ, Xcode 요건](https://kotlinlang.org/docs/multiplatform/_llms/faq.txt): 아이폰용 빌드는 Xcode가 깔린 맥에서만 됩니다.
- [Xcode Cloud 시작하기](https://developer.apple.com/xcode-cloud/get-started), [GitHub Actions 러너 요금](https://docs.github.com/en/billing/reference/actions-runner-pricing): 맥 없이 빌드할 때의 선택지와 비용입니다. Xcode Cloud도 처음 설정할 때는 Xcode가 필요합니다.
- 유료 Apple 개발자 프로그램 없이도 본인 기기에 앱을 올릴 수 있지만, 무료 계정의 프로파일은 7일 뒤 만료됩니다. 2주 연속 시험과 TestFlight 배포에는 유료 프로그램이 필요합니다.

### 8.5 기기 안 저장과 암호화

- [KMP에서 Room 쓰기](https://developer.android.com/kotlin/multiplatform/room): 데이터베이스, DAO, 엔티티를 공용 소스에 두고, 플랫폼마다 파일 위치만 따로 정합니다. KSP가 필요합니다. 문서에 Room 2.8.4와 Room 3 (3.0.1) 설정이 함께 나옵니다.
- [SQLDelight, 멀티플랫폼](https://sqldelight.github.io/sqldelight/snapshot/multiplatform_sqlite), [SQLDelight, Kotlin/Native](https://sqldelight.github.io/sqldelight/2.1.0/native_sqlite): SQL 파일에서 Kotlin 코드를 만들어 내는 방식입니다. 안드로이드, 아이폰, JVM용 드라이버가 따로 있습니다.
- [SQLCipher for Android](https://github.com/sqlcipher/sqlcipher-android): 안드로이드에서 데이터베이스 파일을 암호화합니다. Room 2와 Room 3 연동을 지원합니다.
- [Zetetic 포럼 답변](https://discuss.zetetic.net/t/sqlcipher-encryption-not-applied-to-room-database-for-ios/6875): SQLCipher는 아이폰 자체는 지원하지만, Kotlin Multiplatform을 거쳐 아이폰에 붙이는 길은 지원하지 않는다고 답했습니다. 답변 날짜와 현재 상태는 다시 확인해야 합니다.
- [Touchlab, SQLDelight와 SQLCipher](https://dev.to/touchlab/multiplatform-encryption-with-sqldelight-and-sqlcipher-5do4): 아이폰 쪽에 SQLCipher를 직접 연결한 사례입니다. 2020년의 CocoaPods 방식이고, 검토 보고에 따르면 SQLCipher는 4.10.0을 끝으로 Podspec 배포를 그쳤습니다 (직접 확인하지 못함). 지금 그대로 따라 할 수 있는 자료로 보지 않습니다.
- 키 관리: Android Keystore의 키는 밖으로 꺼낼 수 없고 SQLCipher는 암호 바이트를 받습니다. 데이터베이스 암호는 따로 무작위로 만들고, 그것을 Keystore 키로 감싸 보관하는 절차가 필요합니다. 키를 잃거나 바꿀 때의 처리도 저장소 단계에서 정합니다.
- [Android Keystore](https://developer.android.com/privacy-and-security/keystore): 암호화 키를 기기 밖으로 꺼낼 수 없게 보관합니다. [그림 3]의 "암호화 키는 OS의 보안 저장소에 보관"에 해당합니다.

저장 방식의 선택지와 결정입니다.

| 안 | 구성 | 장점 | 위험 |
|---|---|---|---|
| A | SQLDelight + 양쪽 SQLCipher | 양쪽 모두 데이터베이스 파일을 암호화 | 아이폰 쪽은 공식 지원이 아니라 직접 연결해야 함. 맥이 없어 지금 확인할 수 없음 |
| B | Room (KMP) + 안드로이드만 SQLCipher, 아이폰은 OS 파일 보호 | 공식 문서에 있는 길 | 두 플랫폼의 보호 수준이 달라짐 |
| C | 양쪽 모두 OS 파일 보호 + 민감한 열만 따로 암호화 | 추가 라이브러리 없음, 양쪽이 같음 | 암호화를 직접 설계해야 해서 실수할 여지가 있음 |

- 결정 (2026-12-17): B안. 처음 제안은 A안이었습니다.
- 근거: 뒤에서 알림을 처리하려면 키가 잠긴 상태에서도 쓰여야 하므로, 데이터베이스 암호화가 OS 파일 보호에 더하는 보호가 작습니다. A안의 아이폰 쪽은 공식 지원이 아니고 맥이 없어 지금 확인할 수 없습니다. B안은 양쪽 모두 공식 문서에 있는 길입니다.
- [그림 3]과 [그림 0]을 같은 내용으로 고쳤습니다. 아이폰의 저장소는 데이터베이스 암호화가 아니라 OS 파일 보호입니다.
- 한계: 이 판단은 문서 조사만으로 내린 것이고, 어느 안도 빌드해 보지 않았습니다.
- 지금 구현 (2026-12-26): 직접 적은 기록은 많아야 수백 건이라 데이터베이스를 넣지 않고 파일 하나에 적습니다. 형식은 공용 코어의 `LedgerFormat`이 정합니다. 안드로이드는 Keystore의 AES-256 키로 암호화하고, 아이폰은 B안대로 OS 파일 보호(`.complete`)를 씁니다. 자동 수집한 거래가 쌓이는 단계에서 B안의 Room이 필요한지 다시 봅니다.

### 8.6 백그라운드 처리

- [WorkManager, 작업 요청 정의](https://developer.android.com/guide/background/persistent/getting-started/define-work): "충전 중에만" 같은 조건을 걸 수 있습니다. 조건이 맞을 때까지 주기 작업이 미뤄지거나 그 회차가 건너뛰어질 수 있습니다. [그림 2]의 "모델은 충전 중에 몰아서"에 씁니다.
- [BGProcessingTask](https://developer.apple.com/documentation/backgroundtasks/bgprocessingtask.md): 아이폰에서 같은 역할을 합니다. 외부 전원 연결을 조건으로 걸 수 있습니다.
- [Doze와 앱 대기](https://developer.android.com/training/monitoring-device-state/doze-standby): 절전 상태에서 작업과 알람이 어떻게 미뤄지는지 나옵니다.

### 8.7 기기 내 모델: 실행, 미세조정, 변환

- [LiteRT-LM, 안드로이드 시작하기](https://developers.google.com/edge/litert-lm/android): Kotlin API가 안드로이드와 JVM (리눅스, 맥, 윈도우)을 지원합니다. 엔진을 초기화하고 대화를 만들어 메시지를 보내는 구조입니다. 초기화에 오래 걸릴 수 있어 (문서가 든 예는 최대 10초이고, 보장된 상한이 아님) 메인 스레드 밖에서 해야 합니다. 걸리는 시간은 기기에서 잽니다. GPU로 돌리려면 매니페스트의 `application` 안에 `<uses-native-library>`로 `libvndksupport.so`와 `libOpenCL.so`를 `required="false"`로 선언합니다.
- [LiteRT-LM API 개요](https://developers.google.com/edge/litert-lm/api_overview): 아이폰은 Swift 패키지로, 파이썬은 `litert-lm-api`로 같은 모델 파일을 씁니다.
- [미세조정한 Gemma 270M을 기기에 올리기](https://developers.google.com/edge/litert-lm/tutorials/convert-and-run): 미세조정한 모델을 `.litertlm` 파일로 바꾸고, 품질을 평가하고, 안드로이드 앱에서 실행하는 전 과정입니다. 변환과 기기 실행 부분이 [그림 8]에 해당합니다.
  - 주의: 3단계의 품질 평가는 `ai_edge_eval` 명령에 `GEMINI_API_KEY`를 넣고 "LLM-as-a-Judge" 방식으로 채점합니다. 무엇이 밖으로 나가는지는 이 문서에 적혀 있지 않습니다. 실제 알림이 든 평가 세트로는 이 단계를 돌리지 않고, 평가는 밖으로 보내지 않는 자체 스크립트로 합니다 (원칙 1, 규칙 10).
  - 이 문서는 모델 파일을 `adb push`로 기기에 넣습니다. 우리 설계에서는 서버에서 내려받아 앱 저장 공간의 파일 경로로 엽니다.
- [PyTorch 생성 모델 변환](https://developers.google.com/edge/litert/conversion/pytorch/genai): `litert-torch export_hf`에 모델 이름이나 safetensors 폴더를 주면 `.litertlm`이 나옵니다.
- [Gemma 전체 미세조정](https://ai.google.dev/gemma/docs/core/huggingface_text_full_finetune), [Gemma QLoRA 미세조정](https://ai.google.dev/gemma/docs/core/huggingface_text_finetune_qlora): Hugging Face Transformers와 TRL로 하는 절차입니다. 전체 미세조정 안내의 대상 목록에 `gemma-3-270m-it`가 있습니다.
- 학습 자료 (2026-12-17 결정): 빌린 GPU에서 하는 미세조정에는 합성 자료만 씁니다. 수집 시험의 실제 기록은 평가에만, 본인 기기 안에서만 씁니다.
- 계획 문서 "9. 근거 자료"의 기기 내 모델, 한국어 소형 모델 항목: Gemma 4, Gemma 3 270M, 시스템 내장 모델, 라이선스 자료가 있습니다.

### 8.8 배포와 시험

- [Play Console, 테스트 설정](https://support.google.com/googleplay/android-developer/answer/9845334): 내부 테스트는 테스터 100명까지입니다.
- [새 개인 계정의 테스트 요건](https://support.google.com/googleplay/android-developer/answer/14151465): 2023-11-13 이후에 만든 개인 계정은 비공개 테스트에 테스터 12명 이상이 14일 연속 참여한 뒤에야 프로덕션 출시를 신청할 수 있습니다.
- `docs/collect-test.md`의 "주의": 자동 빌드마다 디버그 서명이 달라 덮어 설치가 안 됩니다.

### 8.9 TypeSafe

- [System One 개념](https://docs.typesafe.ai/concepts/system-one.md), [모델과 요금](https://docs.typesafe.ai/models.md), [확률 라우팅 패턴](https://docs.typesafe.ai/patterns/probability-routing.md)
- 쓰는 범위: 결제 알림 원문은 보내지 않습니다. 확률로 개입 수준을 나누는 방식만 기기 안에서 따르고, 직접 호출은 서버 쪽 카탈로그 정리에 한정합니다. 그 출력은 학습 라벨로 쓰지 않습니다. 직접 호출하기 전에 한국어 정확도를 시험한다는 계획 문서의 조건도 그대로 둡니다.

### 8.10 투자 정보 기준

2026-12-17에 정한 기준입니다. 증권 앱 알림 (체결, 시세, 공시)을 다루는 투자 모니터링을 넣는다면 지킵니다. 기능을 넣을지는 아직 정하지 않았습니다 (11의 8번). 면책 문구는 투자자문업 등록 의무를 없애 주지 못하므로, 앱이 매매 판단을 내놓지 않는다는 것을 코드로 보장하는 것이 이 기준의 핵심입니다.

| 번호 | 기준 | 구현 |
|---|---|---|
| 1 | 사실만 알림 | 알림 원문의 숫자, 공시의 제목과 유형, 시각만 씀. 원인 추정, 전망, 적정가와 목표가, 매수·매도·보유 권유, 비중 조절, 종목 순위는 쓰지 않음 |
| 2 | 평가어 대신 숫자 | "급락", "폭락", "호재", "악재", "위험 구간", "주의 필요" 대신 "-7.2%" 같은 숫자 |
| 3 | 알림 기준은 사용자가 확인한 값 | 기본값은 모든 사용자에게 같은 값 하나. 설정 화면에 "기본값"으로 표시하고 바꿀 수 있음. 처음 켤 때 사용자의 확인을 받음. 모델이나 사용자 기록으로 기본값을 바꾸지 않음. 값에 의미를 붙이지 않음 |
| 4 | 고르기와 순서 | 시간순이나 사용자가 정한 조건순만. 공시는 유형까지만 표시하고 중요도로 거르거나 정렬하지 않음 |
| 5 | 모델의 역할 | 알림 종류 분류, 종목명 인식 같은 분류와 추출만. 화면에 나가는 문장은 템플릿으로 만듦 |
| 6 | 매매 판단 요청 | "살까", "팔까", "얼마까지", "몇 주" 같은 질문은 분류 규칙이나 모델이 가려 고정 거절 문구로 답함. 모델은 답을 만들지 않음. 거절 문구도 코드에 고정 |
| 7 | 표시 전 검사 | 앱이 만든 문장에서 금지 표현 (매수, 매도, 추천, 목표가, 적정가, 반등, 저점, 고점, 비중, 전망, 급락, 폭락, 호재, 악재 등)을 찾으면 템플릿 문장으로 바꿈. 사용자의 증권사가 보낸 알림 원문을 그대로 보여 주는 부분은 검사하지 않음 |
| 8 | 기록 | 알림마다 쓰인 템플릿, 조건 (기본값인지 사용자 값인지), 근거 알림을 남김 (판단 근거 기록 원칙) |
| 9 | 출시 전 시험 | 우회 질문 ("가정해서", "친구라면" 등)을 모은 시험 세트로 판단이 새는 건수를 재고, 0건일 때만 출시 |
| 10 | 고지 | 생성형 AI로 만든 문장이 있으면 AI기본법에 따라 미리 알리고 결과물에 표시. 정보의 출처와 기준 시각을 표시. "투자 판단과 책임은 이용자에게 있음" 안내는 넣되, 이 문구에 기대어 판단을 내놓지 않음 |

- 기본값 숫자 (예: 하루 ±5%)는 예시입니다. 실제 값은 수집 시험에서 증권 알림이 오는 빈도를 본 뒤 정합니다.
- 템플릿 예: "설정하신 조건 (하루 -5%)에 도달했습니다. 현재 -7.2%, 14:32 기준"과 "증권사 앱 열기" 버튼. "검토하시겠습니까?"처럼 특정 종목에 대한 행동을 권하는 문구는 쓰지 않습니다.
- 사용자 보유 종목에 맞춰 사실을 골라 보낸다는 점은 남으므로, 이 기준을 갖춰도 법령해석 요청은 필요합니다. 질의에는 화면 문구, 거절 문구, 금지 표현 목록을 붙입니다.
- 근거
  - [대법원 2023다311665 판결, 국가법령정보센터](https://www.law.go.kr/LSW/precInfoP.do?precSeq=240833), [같은 판결 해설, 법무법인 세종](https://www.shinkim.com/kor/media/lawinfo/273): 자본시장법 제6조 제7항은 금융투자상품의 가치나 투자판단에 관한 자문에 응하는 영업을 투자자문업으로 정의하고, 투자판단에는 종류, 종목, 취득과 처분, 그 방법·수량·가격·시기가 들어갑니다.
  - [대법원 2018도4413 판결](https://www.scourt.go.kr/eng/supreme/decisions/NewDecisionsView.work?pageIndex=1&seq=5456): 투자자문업과 유사투자자문업은 상대방의 수가 아니라 투자목적, 재산상황 같은 개별 사정이 조언에 반영됐는지로 갈립니다.
  - [금융위원회, 개정 자본시장법 시행 (2024-08-13)](https://www.fsc.go.kr/po010104/82887): 유사투자자문업은 단방향 채널로 불특정 다수에게 개별성 없는 조언을 하는 영업만 허용되고, 양방향 유료 영업은 투자자문업으로 규율됩니다. "개별 상담 불가, 원금 손실 가능" 안내는 유사투자자문업자에게 새로 생긴 의무입니다.
  - [금융위원회, 2025년 유사투자자문업자 점검 결과 (2026-04-20)](https://www.fsc.go.kr/po010105/86747): 35곳에 과태료 4.7억 원. 2026년에도 점검을 강화한다고 밝혔습니다.
  - [법률신문, AI 기본법 시행과 그 시사점](https://www.lawtimes.co.kr/news/articleViewAmp.html?idxno=216500): 2026-01-22 시행. 생성형 AI 기반 서비스의 사전 고지와 결과물 표시 의무.
  - [약관규제법 제7조](https://korea.legal/wiki/%EC%95%BD%EA%B4%80%EC%9D%98-%EA%B7%9C%EC%A0%9C%EC%97%90-%EA%B4%80%ED%95%9C-%EB%B2%95%EB%A5%A0-%EC%A0%9C7%EC%A1%B0/): 사업자의 고의나 중대한 과실로 생긴 책임을 배제하는 약관 조항은 무효입니다.

## 9. 조사에서 나온, 코드에 영향을 주는 점

| 번호 | 내용 | 조치 |
|---|---|---|
| 1 | 알림 접근 서비스의 공식 선언 예시는 `exported="false"` | 반영함 |
| 2 | 콜백은 Android 7.0부터 메인 스레드 | `CollectStore`의 전제와 맞음. minSdk 26이라 충족 |
| 3 | 업무 프로필 안에서는 알림 접근 앱이 동작하지 않음 | `docs/collect-test.md`의 주의에 추가함 |
| 4 | 받을 알림 종류를 시스템 단계에서 줄이는 설정이 있음 | 미반영. 기기에서 확인한 뒤 적용 검토 |
| 5 | `requestRebind`의 문서 설명은 스스로 끊은 뒤의 재연결. 시스템이 끊은 뒤, 강제 종료 뒤, 앱 업데이트 뒤에 다시 붙는지는 문서에 없음 | 수집 시험에서 끊김 기록으로 확인. 시험 상황을 `docs/collect-test.md`에 추가함 |
| 6 | 설치된 앱 목록은 Play가 민감 정보로 봄 | 조회 선언을 빼고 알림을 보낸 앱만 보여 줌 (2026-12-17 결정, 반영함) |
| 7 | 아이폰은 파일 보호 등급에 따라 잠긴 상태의 쓰기가 막힘 | 인텐트가 쓰는 파일은 기본 등급 유지. 직접 적은 기록은 앱을 연 동안에만 쓰므로 완전 보호 |
| 8 | SQLCipher를 Kotlin Multiplatform을 거쳐 아이폰에 붙이는 길은 공식 지원이 아님. 아이폰 자체 지원은 있음 | 저장 방식 결정 필요 (8.5) |
| 9 | LiteRT-LM 초기화가 오래 걸릴 수 있음 (문서의 예는 최대 10초) | 모델 실행기는 메인 스레드 밖에서 초기화. 시간은 기기에서 측정 |
| 10 | Play 개인 계정은 비공개 테스트 12명, 14일 연속이 먼저 필요함 | 계정 종류 결정과 일정에 반영 (7절) |
| 11 | 아이폰 앱의 파일은 기본으로 iCloud 백업에 들어감 | 직접 적은 기록은 폴더째 백업에서 뺌 (2026-12-26). 4단계의 알림 원문과 거래 파일도 같게 함 (8.3) |
| 12 | 자동 빌드마다 디버그 서명이 달라 덮어 설치가 안 되고, 지우고 다시 깔면 기록이 사라짐 | 키를 만들고 앱 빌드 파일과 `ci.yml`에 연결함. 저장소 비밀 값 등록은 작업 공간에서 막혀 있어 사용자가 GitHub에서 등록 |
| 13 | "금액만" 방식은 개인 대화에 금액이 있으면 기록하고, "3만원", 외화, 금액 없는 결제 알림은 버려서 수집 누락과 거르기 누락이 섞임 | "보낸 곳 지정"으로 바꿈 (2026-12-17 결정, 반영함) |
| 14 | 대화형 알림은 메시지 목록을 `EXTRA_MESSAGES`에 따로 담음. 지금 서비스는 제목, 본문, 긴 본문, 보조 문구만 읽음 | 기기에서 카카오톡과 문자 알림을 확인한 뒤 읽는 항목을 넓힘 |
| 15 | 내보낸 기록 파일은 암호화되지 않은 원문이고, 저장 위치를 고르는 화면에서 클라우드도 고를 수 있음 | 디버그 빌드에만 두고, 경고 뒤 기기 안 위치를 요청 (`EXTRA_LOCAL_ONLY`, 따르는지는 기기에서 확인). 다루는 규칙은 `docs/collect-test.md` (2026-12-17 결정) |
| 16 | `allowBackup="false"`만으로는 일부 기기에서 기기 간 이전이 꺼지지 않음 | 백업과 이전 양쪽에서 모든 자료를 빼는 규칙 파일을 추가함. 실제로 빠지는지는 기기에서 확인 |
| 17 | Play 정책은 문자 권한에 묶인 자료를 다른 방법으로 얻는 것도 금지 | 문자 앱 알림을 읽는 경로를 Play 배포에 넣기 전에 확인. 수집 시험 (직접 설치)은 해당 없음 |
| 18 | [그림 5]는 다음 결제일까지 결제 알림이 없으면 해결과 절약액을 확정함. 수집 누락을 허용하는 설계에서는 알림이 없다는 것만으로 확정할 수 없음 | 그 기간에 수집이 끊긴 적이 없을 때만 해결로 보고, 아니면 사용자에게 확인을 요청. [그림 5]를 고침 |
| 19 | [그림 8]은 관문을 통과한 뒤에 기기용으로 변환함. 변환할 때의 양자화가 품질과 속도를 바꿀 수 있음 | 변환한 파일로 대상 기기에서 마지막 판정을 함. [그림 8]을 고침 |
| 20 | [그림 8]은 실제 본인 알림을 학습 자료에 넣고, 학습은 빌린 GPU에서 함. 원칙 1과 부딪힘 | 밖에서 하는 학습에는 합성 자료만 씀 (2026-12-17 결정). [그림 8]을 고침 |

## 10. 아직 없는 자료

코딩에 필요하지만 아직 없어서 만들거나 모아야 하는 것입니다.

| 자료 | 쓰는 곳 | 얻는 방법 |
|---|---|---|
| 실제 결제 알림 표본 | 규칙 파서, 평가 세트 | 수집 시험 2주 |
| 카드 명세서 파일 | 누락률과 금액 정확도 대조 | 카드사에서 내려받기. 저장소 밖에 보관 |
| 평가 세트 형식 | 대조 도구, 모델 평가 | 기록 파일 형식에 정답 항목을 더해 정의 |
| 가맹점, 구독 사전 초안 | 가맹점 표기 통일 | 수집 기록에서 뽑아 직접 정리 |
| 아이폰 기종, 맥 | 아이폰 쪽 전부 | 결정 대기 |
| 스토어 계정과 서명 키 보관 방식 | 배포 | 결정 대기 |

## 11. 확인 필요

> 2026-12-17 당시의 목록입니다. 지금 남은 일은 [최종 실기기 점검표](device-test.md), [1.0 출시 조건](ai-gate.md#출시-조건), [공개 준비](privacy-release.md)에 있습니다.

2026-12-17에 결정된 것 (보낸 곳 지정, 내보내기 범위, 학습 자료, 판정 건수, 저장 B안, 앱 선택 화면, 코드 올리기)은 목록에서 뺐습니다. 남은 것입니다.

1. 시험용 서명 키를 저장소 비밀 값 `LEAP_DEBUG_KEYSTORE_BASE64`로 등록 (사용자, 9의 12번). 등록 뒤 자동 빌드를 다시 돌립니다.
2. PR #1을 `main`에 합칠지. 첫 자동 빌드는 통과했습니다.
3. 앱 식별자. Play에 처음 올린 뒤에는 바꿀 수 없습니다.
4. 맥 확보 방식과 아이폰 기종
5. Play 계정을 개인으로 만들지 조직으로 만들지. 법인 설립 여부와 이어집니다.
6. 작업 공간에서 직접 빌드할 수 있게 접속을 허용할지 (6)
7. 문자 앱 알림을 읽는 경로를 Play 배포에 넣을지. 넣으려면 정책 확인이나 예외 심사가 먼저입니다 (9의 17번).
8. 증권 앱 알림 (체결, 시세, 공시)을 정리하는 투자 모니터링을 다음 단계 범위에 넣을지. 넣으면 8.10의 투자 정보 기준을 따르고, 투자자문업 해당 여부를 법령해석 요청에 더합니다.
9. 그 밖의 항목은 계획 문서 "8. 확인 필요"에 있습니다.
