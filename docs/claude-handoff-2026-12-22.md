# LEAP 개발 인계서 · Claude용

**2026년 12월 22일 · Android 0.8.2 기반 · 기기 단독 사용 및 결제처 식별 변경분**

이 문서는 `feature/leap-083`을 기준으로 작성했다. 이 브랜치에는 기기 단독 시험, 구독 18종과 결제처 조회 변경분이 포함돼 있다. **별도의 패치가 필요 없다.**

## 1. 검토 기준

| 구분 | 확인한 상태 |
|---|---|
| 저장소 | [xkg4real/LEAP](https://github.com/xkg4real/LEAP) |
| 기준 커밋 | `feature/leap-082` · [`09a01b93`](https://github.com/xkg4real/LEAP/commit/09a01b93b5a1cebf25f306ee253299da4e6b59cb) |
| 대상 | [PR #7](https://github.com/xkg4real/LEAP/pull/7)의 작업 브랜치인 `feature/leap-082`에 제안하는 후속 변경이다. [PR #6](https://github.com/xkg4real/LEAP/pull/6)과 #7의 병합 상태는 GitHub에서 확인한다. |
| 범위 | 기존 파일 37개 수정, 신규 Kotlin 파일 3개, 이 인계서 1개 |
| 버전 | `versionName = 0.8.2`, `versionCode = 11`. 브랜치 이름과 앱 버전이 다르므로 검토할 때 커밋 SHA와 Actions 실행 번호를 기록한다. |

새 디렉터리에서 검토하려면 저장소 읽기 권한이 있는 계정으로 다음 명령을 실행한다.

```bash
git clone --branch feature/leap-083 https://github.com/xkg4real/LEAP.git LEAP-review
cd LEAP-review
git rev-parse HEAD
git diff --stat 09a01b93b5a1cebf25f306ee253299da4e6b59cb HEAD
git diff --check 09a01b93b5a1cebf25f306ee253299da4e6b59cb HEAD
```

직접 시험과 결제처 조회를 검토할 때는 다음 신규 파일부터 확인한다.

- [MobileMistral.kt](../androidApp/src/lab/kotlin/io/github/xkg4real/leap/lab/MobileMistral.kt)
- [MobileMistralTest.kt](../androidApp/src/testLab/java/io/github/xkg4real/leap/lab/MobileMistralTest.kt)
- [ReceiptAnswers.kt](../assistantUi/src/main/kotlin/io/github/xkg4real/leap/assistant/ReceiptAnswers.kt)

## 2. 제품이 해결하려는 문제

사용자는 휴대폰이나 태블릿 한 대에서 **어디에 얼마를 냈고 다음에 얼마가 나갈지** 확인하고 싶다. 구독, 공과금, 급여, 적금, CMA와 정기이체를 함께 관리한다. 결제 알림은 검토할 근거로 사용한다. 사용자가 확정한 일정과 감지 알림을 이중 합산하지 않는다.

- **화면**  화이트 글래스 스타일과 하단의 오늘·공간·LEAP AI·목표·내 정보 구성을 유지한다. 오늘의 제안에서 관련 내역을 열고 계산 근거를 확인한 뒤 목표와 점검 일정으로 이어진다.
- **기기 내 처리**  알림 해석, 질문 분류, 금액 계산, 일정과 목표 관리는 PC·USB·API 키 없이 작동한다. 기본 대화는 한국어 TF-IDF 분류와 규칙, 정해진 문구를 사용한다. Gemma와 Gemini Nano는 탑재하지 않았다.
- **실행 범위**  은행 계좌·카드 명세서 전체 조회, 실제 잔액 확인, 송금, 자동 구독 해지, 투자 주문은 지원하지 않는다. 해지 안내는 사용자가 결제처에서 직접 처리하고 결과를 기록하는 흐름이다.
- **검증 원칙**  개발과 회귀 시험에는 합성 자료를 쓴다. 실사용자의 금융 알림, 계좌번호, API 키, 서명 키를 채팅·로그·테스트 데이터로 옮기지 않는다.

## 3. 현재 두 앱에서 되는 일

| 항목 | LEAP Preview | LEAP AI Lab |
|---|---|---|
| GitHub Actions 빌드 결과물 | `leap-preview-apk` | `leap-ai-lab-apk` |
| 앱 ID | `io.github.xkg4real.leap.preview` | `io.github.xkg4real.leap.lab` |
| 기기 내 질문·계산 | 지원 | 지원 |
| 금융 앱 알림 읽기 | 앱 선택 및 Android 권한 허용 시 지원 | 수신 서비스가 빌드에서 제외됨 |
| 인터넷 | 권한 없음 | 권한 있음 |
| Mistral | 호출 경로 없음 | 사용자가 직접 고른 합성 질문 3개만 시험 |
| PC 연결 | 불필요 | 직접 시험에는 불필요. 기존 PC 서버 경로는 개발용 선택 사항 |

**두 앱은 별도로 설치되며 기록을 공유하지 않는다.** 사용자가 원하는 최종 형태는 PC나 개인 API 키 없이 쓰는 금융 앱이다. 이번 변경으로 기기 단독 시험은 가능해졌지만, 일반 사용자용 클라우드 AI가 Preview에 통합되지는 않았다.

### Mistral 연결의 정확한 의미

1. **LEAP AI → AI 모델 체험 → Mistral 직접 시험**에서 `mistral-5-0-flash` 또는 `mistral-small-2603`을 선택한다. 고정 주제는 잔여 예산 해석, 해지 시 확인 사항, 절약 우선순위다.
2. Lab이 `https://api.mistral.ai/v1/chat/completions`로 시험 키를 이용해 인증한다. 모델 입력에는 공개 지시문·선택지·함수 정의·모델 설정만 들어간다. 자유 입력, 금융 알림, 금액, 이전 대화는 모델에 보내지 않는다.
3. 요청한 모델과 응답 모델이 같고 `select_demo_tip` 호출 한 건이 허용된 `tip` 하나를 고른 경우에만 **Mistral 직접 응답 확인**을 표시한다. 모델은 두 가지 안내 중 하나를 고른다. 금액 계산과 한국어 문구는 기기에서 제공한다.
4. 실패하면 오류와 함께 기기 계산 결과를 표시한다. 자동 재시도하지 않는다. 입력란은 요청 시 비우고 앱이 백그라운드로 가면 세션을 지운다. 시험 키 자체는 사용자가 제공자 콘솔에서 폐기해야 한다.
5. 일반 대화 시작 화면의 **기기 내 질문 분류·계산 정상**은 합성 구독료와 통신비를 사용한 자체 점검 결과다. 이 표시는 Mistral 인증 성공을 증명하지 않는다.

| 관찰 결과 | 해석 및 다음 확인 |
|---|---|
| 인증 없는 모델 목록 요청에서 HTTP 401 | 서버에 도달했다. 실제 추론 성공 여부는 미확인이다. |
| 직접 시험에서 401 또는 403 | 시험 키와 모델 접근 권한 확인 |
| 402 또는 429 | 각각 결제 상태·API 잔액 또는 호출 한도 확인 |
| 400, 404, 422 | 모델 ID, 사용 가능 여부, 요청 스키마 확인 |
| 기기에서 계산한 예시만 표시 | 외부 모델 성공으로 기록하지 않는다. 직접 시험 선택 여부와 오류 안내를 확인한다. |

[공식 API 키 발급 안내](https://docs.mistral.ai/getting-started/quickstarts/studio/activate-and-generate-api-key) · [Flash 모델](https://docs.mistral.ai/models/mistral-5-flash) · [Small 모델](https://docs.mistral.ai/models/mistral-small-4-0-26-03)

## 4. 결제와 입출금 처리

### 새로 달라진 점

| 항목 | 현재 동작 |
|---|---|
| 구독 목록 | 기존 5종에 13종 추가. 등록 화면, 알림 해석, 질문 분류가 같은 서비스 목록과 별칭을 사용한다. |
| 등록 한도 | 구독 18종과 고정비 3종을 항목별 한 건씩, 총 21건까지 저장한다. 같은 서비스의 복수 계정·카드는 별도로 구별하지 않는다. |
| 가맹점 확인 | 판매자, 결제 경로, 알림을 보낸 앱을 구분한다. 한 번 결제한 내역도 표시할 수 있다. 알림만으로 실제 지점이나 판매자를 확정할 수 없으면 추측하지 않는다. |
| 일반 상점 | **일반 결제처도 기록**을 별도로 켠 뒤부터 지원한다. 일반 상점은 구독 후보와 정기지출 합계에서 제외한다. |
| AI 조회 | “최근 어디서 결제했어?”, “티빙 결제 경로 알려줘”, “이번 달 결제 내역”을 지원한다. 답변에는 최근 5건을 요약하고 전체는 감지 내역에서 연다. 이 5건은 구독 감지 한도와 무관하다. |
| 보관 | 입출금과 결제 기록을 합쳐 최근 90일·최대 500건. 기기에서 암호화해 보관한다. 감지 중지와 기존 기록 삭제는 별도 동작이다. |

**기존 5종**  ChatGPT, Claude, YouTube Premium, 넷플릭스, Spotify Premium.

**추가 13종**  티빙, 웨이브, 왓챠, 디즈니+, 라프텔, 쿠팡 와우, 네이버플러스 멤버십, 멜론, 밀리의 서재, Google One, iCloud+, Apple Music, Microsoft 365.

**고정비 3종**  통신비, 전기요금, 보험료. 신규 구독의 해지 안내는 공통 절차와 스토어 관리 경로를 사용한다. 13종 각각의 직접 해지 링크와 메뉴는 추가 검증이 필요하다.

### 알림을 해석할 때 중요한 구분

- Preview의 **내 정보 → 결제 자동 감지 → 감지 설정**에서 금융 앱을 고른다. 자동 감지를 켜고 Android의 알림 접근을 허용해야 이후 수신한 알림부터 읽는다. 알림을 표시하는 권한은 별개다.
- 결제 출처 9개는 KB Pay, 신한 SOL페이, 현대카드, 하나Pay, 디지로카, 우리WON카드, 페이북, 삼성 월렛, 카카오뱅크다. 앱 패키지 ID로 비교한다. 결제 경로에 네이버페이가 보인다고 네이버페이 앱 자체를 수신 출처로 허용한 것은 아니다.
- 일반 가맹점은 ‘가맹점’, ‘상호’, ‘사용처’, ‘이용처’처럼 라벨이 붙은 제한된 문자열 또는 사전에 등록한 일부 상점을 처리한다. 모든 결제 문구를 해석하지는 못한다. 상점명에 지점명이나 개인 이름이 섞이는 경우를 따로 점검한다.
- 은행·증권 알림은 **공간 → 입출금 → 감지 설정**에서 따로 선택한다. 급여, 적금, CMA, 계좌 간 이체와 일반 입출금을 구분한다. 저축·내부 이체를 구독 소비에 더하지 않는다.
- 감지 저장 형식은 v3이고 v1·v2 읽기를 지원한다. 이전 알림에서 누락된 결제 경로는 복원할 수 없다. 구버전은 v3을 읽지 못할 수 있으므로 업데이트 시험에 실제 사용 중인 원장을 쓰지 않는다.

### 합성 사례로 확인할 기대 동작

| 입력 또는 조건 | 기대 결과 |
|---|---|
| KB Pay가 보낸 `Google Play *티빙 9,900원 승인` | 서비스 티빙, 결제 경로 Google Play, 알림 앱 KB Pay. 승인 한 번만으로 정기결제를 확정하지 않는다. |
| 일반 결제처 기록을 켜고 `네이버페이 4,500원 승인` 다음 줄에 `가맹점: 새봄카페 강남점` | 가맹점과 결제 경로를 구분한다. 정기결제 후보는 생기지 않는다. |
| `APPLE.COM/BILL 3,300원 승인`만 있고 일반 결제처 기록이 켜져 있음 | Apple 결제, 가맹점 미확인. 임의로 iCloud+로 분류하지 않는다. |
| `쿠팡 9,900원 승인`과 `쿠팡 와우 9,900원 승인` | 일반 구매와 멤버십을 구분한다. |
| 동일 서비스의 승인 간격 27~34일 | 최근 금액이 증가하면 가격 인상, 같거나 감소하면 정기결제 후보를 검토한다. 승인 취소와 이미 등록한 금액을 고려한다. |
| 같은 항목·금액으로 2분 이내 연속 알림 | 감지 계산에서 중복 알림을 걸러낸다. 2분 초과 24시간 이내의 두 승인은 중복 결제 의심 후보가 될 수 있다. |
| 해지 신청 후 예정일 부근 승인 | 해지 요청일, 결과 확인 시각과 예정일을 대조해 재청구 의심으로 표시한다. 직접 확인할 때까지 실제 청구를 확정하지 않는다. |

## 5. 코드 탐색 순서

Kotlin 패키지의 공통 경로는 `io/github/xkg4real/leap/`이다. 아래 파일명으로 검색하면 된다.

| 위치 | 먼저 읽을 파일과 역할 |
|---|---|
| `shared/src/commonMain` | `followup/Catalog.kt`에 서비스와 별칭, `automation/PaymentParser.kt`에 알림 해석, `Payment.kt`에 정규화된 결제와 경로, `PaymentDetector.kt`에 반복·인상·중복·재청구 규칙이 있다. |
| `androidApp/src/main` | `PaymentListener.kt` → `PaymentIntake.kt` → `DetectionStore.kt`가 수신·동의·암호화 저장을 담당한다. 수기 원장은 `FollowUpStore.kt`에 분리돼 있다. |
| `androidApp/src/main` 화면 | `DetectionController.kt`, `DetectionScreen.kt`, `ExpenseEntry.kt`, `GlassApp.kt`에서 감지 스위치, 결제 내역, 항목 검색, AI 전달 범위를 확인한다. |
| `shared`와 `assistantUi` | `IntentModel.kt` → `AssistantScope.kt` → `Assistant.kt`, `Conversation.kt`, `ReceiptAnswers.kt` → `AssistantScreen.kt`. 은행·목표 전용 대화에 카드 내역이 노출되지 않는지 확인한다. |
| `androidApp/src/lab` | `DemoApplication.kt`는 화면과 세션을, `MobileMistral.kt`는 직접 HTTPS 요청과 응답 검증을 맡는다. `DemoClient.kt`는 기존 개발 PC용이다. |
| `server/` | `fixture.py`, `mistral.py`, `gateway.py`는 합성 주제와 허용된 함수 호출을 다룬다. 기존 로컬 서버를 인터넷에 그대로 공개하지 않는다. |
| `ml/` | 0.9.0 검토용 한국어 금융 합성 데이터 생성기다. 모델 학습 완료나 앱 배포를 뜻하지 않는다. |

추가 참고 문서는 `README.md`, `server/README.md`, `docs/detection.md`, `docs/assistant.md`, `docs/banking.md`, `docs/spaces.md`다. **문서 불일치**가 한 곳 있다. `docs/ai-routing.md`의 Lab 설명은 PC 연결만 다루므로 현재 직접 HTTPS 경로는 `MobileMistral.kt`와 `server/README.md`를 기준으로 확인한다.

## 6. 검증 결과와 재현 절차

아래는 이 브랜치에 포함된 변경분의 로컬 시험 결과다. GitHub Actions 결과는 PR의 Checks 탭에서 별도로 확인한다. 실기기 동작과 인증된 외부 모델의 응답은 아직 검증하지 않았다.

| 범위 | 통과 건수 | 확인한 내용 |
|---|---:|---|
| 공용 코어 JVM | 88 | 21개 항목 × 8개 월간 간격을 포함한 합성 사례, 별칭, 금액, 승인·취소 |
| Assistant UI | 51 | 기기 내 계산, 서비스별 조회, 질문 범위, 후속 대화 |
| Android Debug | 201 | Robolectric 저장·복구, 감지, 화면과 일정. Android Keystore는 시험 대역 사용 |
| Android Lab | 11 | 가짜 HTTPS 응답 검증, 키 초기화, 기존 개발 서버 모의 연동 |
| Python 개발 서버 | 18 | 합성 입력, 허용 목록 및 오류 처리 |
| **합계** | **369** | Gradle 351건과 서버 18건. 위 168가지 월간 조합은 공용 시험 내부에 포함된다. |

Preview·Lab APK 빌드 및 서명 검증 성공. Preview·Lab·Assistant UI Lint 모두 문제 없음. 최종 권한 검사에서 Preview의 인터넷 권한 부재와 Lab의 금융 알림 수신 서비스 부재를 확인했다. 두 APK 모두 SMS 읽기 권한이 없다.

### 개발 환경에서 재현

JDK 17, Android SDK 37, Python 3.11 이상을 사용한다. Android 최소 API는 26이다. Python은 개발 서버 시험에만 필요하다. 아래 명령은 의존성을 설치한 개발용 가상환경에서 저장소 루트를 기준으로 실행한다. Windows에서는 Gradle 명령에 `gradlew.bat`을 사용한다.

```bash
python3 -m pip install -r server/requirements.txt
python3 -m unittest discover -s server -v
./gradlew :shared:jvmTest :assistantUi:testDebugUnitTest :androidApp:testDebugUnitTest
export LEAP_TEST_PYTHON="$(command -v python3)"
./gradlew :androidApp:testLabUnitTest --tests 'io.github.xkg4real.leap.lab.*'
./gradlew :androidApp:assemblePreview :androidApp:assembleLab :androidApp:lintPreview :androidApp:lintLab :assistantUi:lintDebug
```

개발 서버 모의 시험에는 로컬 포트 8787이 필요하다.

## 7. 다음 담당자가 확인할 순서

### P0 · 휴대기기 한 대로 동작하는지 확인

- [ ] **설치**  Galaxy Tab S8+ 또는 S23에서 기종, Android·One UI 버전, 설치 경로, APK 이름, 서명 일치 여부를 기록한다. 이전 체험판은 Google Play Protect에서 민감 정보 접근 경고로 차단된 적이 있다. 현재 APK 설치 성공은 미확인이다. 차단되면 보안 기능을 끄지 말고 서명·배포 경로를 확인하고 내부 테스트 배포를 검토한다.
- [ ] **로컬 AI**  네트워크를 끈 상태에서 티빙 9,900원과 통신비 20,000원만 등록한 별도 시험 데이터로 “이번 달 정기지출 합계”를 묻는다. 29,900원, “티빙 구독료 얼마야?”는 9,900원이어야 한다. 앱 재실행 후 저장값도 확인한다.
- [ ] **Mistral 실호출**  Lab의 직접 시험에서 본인 시험용 키로 예시 한 건을 요청한다. 유료 호출일 수 있다. 모델명, 성공 표시 또는 오류 종류만 기록한다. 키와 금융 자료를 공유하지 않는다. 모의 응답이나 로컬 계산을 성공으로 세지 않는다.
- [ ] **결제 감지**  Preview를 설치한 기기에서 선택한 금융 앱의 새 알림이 실제로 도착하는지 먼저 확인한다. 휴대폰에만 도착한 알림은 태블릿에서 읽을 수 없다. 일반 결제처 설정을 켜기 전후, 승인·취소, 감지 중지·삭제를 각각 대조한다. 실기기 없이도 체험 시나리오에서 합성 사례를 볼 수 있다.

### P1 · 배포 전 검토 제안

1. **인증과 비용**  일반 사용자에게 API 키를 요구하지 않는 운영 구조가 필요하다. 서버 인증·사용량 제한·비용 상한·키 보관·오류 시 기기 내 처리 방식을 먼저 설계한다. 사용자 금융정보를 외부로 보내는 동의나 법률 검토가 완료됐다고 가정하지 않는다.
2. **결제처 정확도**  PG만 표시된 알림, 복수 카드·계정, 숫자나 지점명이 섞인 가맹점, 상점명에 포함된 개인정보를 합성 사례로 늘린다. 알려지지 않은 이름을 다른 구독으로 오인하는 비율과 누락률을 나눠 측정한다.
3. **범위 확대**  현재 합계는 21건 × 1억 원까지 허용한다. 최대 합계 21억 원이 32비트 정수 상한에 가깝다. 구독 종류·복수 계정 수를 더 늘리기 전에 원장, 월 합계와 차트 계산을 `Long` 기준으로 점검한다.
4. **배포 준비**  다음 릴리스의 버전 번호와 서명을 정한다. 기기에 있는 APK와 새 APK의 서명이 일치하는지 확인한다. 설치에 실패해도 앱을 삭제하면 기기 내 기록을 잃을 수 있으므로 먼저 원인을 확인한다.

## 8. 빌드 결과 확인

PR의 Checks에서 검토한 커밋에 대응하는 CI 실행을 열고 [워크플로](../.github/workflows/ci.yml)의 빌드 및 권한 검사를 확인한다. 성공한 실행의 Artifacts에서 용도에 맞는 ZIP을 받아 APK를 꺼낸다. 금융 알림 감지 시험은 `leap-preview-apk`, 합성 예시로 Mistral을 확인할 때는 `leap-ai-lab-apk`를 사용한다. 두 빌드는 개발용 서명을 사용하며 자동 보관 기간은 14일이다.

## Claude에게 전달할 첫 메시지

> xkg4real/LEAP의 `feature/leap-083`에서 이 인계서와 기준 커밋 이후의 변경을 검토해 줘. 기기 내 처리, 모의 응답, 인증된 Mistral 응답을 구분하고 P0 항목별로 완료 근거와 남은 실기기 검증을 정리해 줘. 화이트 글래스 UI와 현재 데이터 보호 범위를 유지해 줘. 실제 금융정보·API 키를 채팅으로 요청하지 말고, 작업 범위가 정해지기 전에는 배포나 외부 유료 호출을 진행하지 마.
