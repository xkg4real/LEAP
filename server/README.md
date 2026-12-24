# LEAP AI Lab으로 실제 AI 시험하기

## 휴대폰에서 바로 시험하기

LEAP이 뜻을 모르는 문장을 실제 AI가 해석하고, 금액은 휴대폰이 예시 내역으로 계산합니다. 1.0에서 쓸 기능과 같은 화면입니다. PC, USB, Python이 필요 없습니다.

**준비할 것** OpenAI 또는 Anthropic의 API 키 하나. ChatGPT나 Claude의 월 구독과는 별개이며 API 크레딧이 있어야 합니다. 시험용 키를 새로 만들고 회사 콘솔에서 월 한도를 작게 거세요.

1. **LEAP AI Lab** 앱을 설치합니다. LEAP 체험판과 따로 설치되고 기록도 나누지 않습니다.
2. **내 정보 → AI 모델 체험**에서 모델을 고르고 키를 붙여 넣은 뒤 **연결하기**를 누릅니다. 키를 두 번 붙여 넣어도 한 번만 읽습니다. 연결을 확인하려고 예시 문장 하나를 보냅니다.
3. **예시 내역으로 대화하기**를 누르고 “넷플에 저번에 얼마나 줬는지 궁금하네”라고 물어보세요. LEAP이 먼저 답하고, 뜻을 모르면 **이 문장 보내기** 버튼이 나옵니다. 누르면 **11월 넷플릭스 13,500원**처럼 지난달 금액이 나옵니다.
4. **20문제 채점하기**를 누르면 앱에 든 가상 질문으로 정확도, 평균 시간과 비용을 볼 수 있습니다. 모두 197문제입니다.

| 할 일 | 예상 요금 (GPT-6 Luna) |
|---|---|
| 문장 하나 보내기 | 약 $0.0001 |
| 20문제 채점 | 약 $0.0025 |
| 197문제 모두 | 약 $0.025 |

- **보내는 것** 직접 누른 문장, 연결 확인 문장, 시험 문제와 LEAP의 분류 안내문. **보내지 않는 것** 금액, 결제 기록, 직접 입력한 기록. 내 기록 화면에서는 보내기 버튼이 나오지 않습니다.
- 키는 저장하지 않습니다. 앱을 끄거나 10분 넘게 떠나면 지웁니다. 복사한 키는 클립보드에 남을 수 있으니 시험이 끝나면 회사 콘솔에서 폐기하세요.
- 보낸 문장은 **내 정보 → 개인정보 보호 → 외부 AI에 보낸 문장**에서 보고 지울 수 있습니다.
- 개인정보를 적지 마세요. 문장의 보관 기간은 본인 계정에 적용되는 회사의 정책을 따릅니다.

| 화면에 나오는 말 | 할 일 |
|---|---|
| Anthropic 키예요 / OpenAI 키예요 | 고른 모델과 키의 회사가 다릅니다. 모델을 바꾸거나 키를 바꾸세요. |
| 키가 맞지 않아요 | 폐기했거나 덜 복사한 키입니다. 콘솔에서 새로 만드세요. |
| API 크레딧이 없어요 / 호출 한도를 넘었어요 | 회사 콘솔에서 크레딧과 월 한도를 확인하세요. 바꾼 뒤 몇 분 걸릴 수 있습니다. |

아래는 이전 시험 방식입니다. **AI 모델 체험 → 이전 시험 방식 열기**에서 쓸 수 있습니다.

## Mistral 함수 호출 시험

**LEAP AI**의 기본 질문 분류와 계산은 네트워크와 API 키 없이 작동합니다. 일반 대화에서 Mistral을 호출하지 않습니다. 아래 절차는 Mistral의 실제 함수 호출을 확인하려는 시험자용입니다.

1. AI Lab에서 **AI 모델 체험 → 이전 시험 방식 열기 → Mistral 직접 시험**을 켜고 모델을 선택합니다. 별도 PC, USB, Python, ADB는 필요하지 않습니다.
2. [Mistral에서 발급한 시험용 키](https://docs.mistral.ai/getting-started/quickstarts/studio/activate-and-generate-api-key)를 이 기기의 마스킹된 입력란에만 입력하세요. 팀 운영 키는 사용하지 마세요. 키를 채팅, APK, 저장소에 넣지 마세요.
3. 예시 질문 하나를 누르면 API 요금이 발생할 수 있습니다. 앱은 고정된 주제와 선택지, 함수 및 모델 설정을 Mistral의 HTTPS API로 보내며 시험 키로 인증합니다. 개인 기록, 대화와 금액은 보내지 않습니다. 제공자는 연결 IP와 계정 등 요청 정보를 처리할 수 있습니다.
4. **Mistral 직접 응답 확인**은 요청 모델과 일치하고 지정된 함수가 허용한 안내 한 가지를 골랐을 때만 나타납니다. 금액과 안내 문구는 기기에서 제공합니다. 인증·한도·응답 검증 실패 시 오류와 기기 계산이 함께 표시됩니다. 자동 재시도하지 않습니다.
5. 키는 요청 직후 입력란에서 지우고 화면을 떠나거나 백그라운드로 이동하면 세션을 비웁니다. 앱은 키를 파일이나 로그에 저장하지 않습니다. 복사한 키가 클립보드나 키보드에 남을 수 있으므로 사용 후 폐기하세요.

일반 사용자에게 키를 배포하는 기능은 없습니다. 상용 서비스에서 키 입력 없는 외부 추론을 제공하려면 사용자 인증, 사용량 제한과 서버 측 키 관리를 갖춘 별도의 HTTPS 서비스가 필요합니다. 아래 개발 서버는 공개 배포용이 아닙니다.

## 선택 사항 · 개발 PC 서버 시험

**기본 실행은 모의 응답입니다.** Mistral API 키가 PC에 있어도 `--live`를 붙이지 않으면 모델을 호출하지 않습니다. 별도 앱인 **LEAP AI Lab**에서 가상 내역으로 세 가지 질문을 시험할 수 있습니다. 기존 LEAP 체험판은 인터넷 권한 없이 동작하고 Lab과 기록을 공유하지 않습니다.

금액과 설명 문구는 PC의 프로그램이 제공합니다. 실제 모델을 사용하면 모델이 질문 주제에 맞는 안내 두 가지 중 하나를 선택합니다. 모델에 계좌나 명세서를 보여 주지 않으며, 송금이나 구독 해지를 실행할 권한도 없습니다. 이 시험으로 개인별 상담 능력이나 계산 정확도를 비교할 수는 없습니다.

## 1. 준비물

| 항목 | 준비할 내용 |
|---|---|
| PC | Windows, macOS 또는 Linux. [Python](https://www.python.org/downloads/) 3.11 이상과 venv, pip. Python 3.12 권장 |
| 권장 사양 | 중계 프로그램용 CPU 1코어, 여유 RAM 1GB, 여유 디스크 500MB. 운영체제와 Python 설치 용량은 별도 |
| 휴대폰 | Android 8 이상, USB 데이터 케이블, [Android Platform Tools](https://developer.android.com/tools/releases/platform-tools)와 [USB 디버깅](https://developer.android.com/studio/debug/dev-options#enable) |
| 네트워크 | 최초 설치 시 Python 패키지 저장소 접속. 실제 모델은 PC에서 `api.mistral.ai`로 HTTPS 443 연결 필요 |
| PC 포트 | `127.0.0.1:8787`만 사용. 방화벽 개방, 공인 IP, 공유기 포트 포워딩은 필요 없음 |

PC는 요청을 검사하고 금액을 계산합니다. 실제 모델은 Mistral 인프라에서 실행하므로 PC에 GPU나 모델 파일이 필요하지 않습니다.

## 2. PC와 휴대폰 연결

1. 휴대폰에 **LEAP AI Lab**을 설치합니다. 기존 LEAP 체험판을 지우지 마세요. 설치할 때만 허용했던 출처 권한은 설치 후 다시 끕니다.
2. PC에서 서버 ZIP을 풀고, Google Platform Tools의 `platform-tools` 폴더를 `server` 폴더 옆에 놓습니다. 이미 `adb`가 PATH에 있다면 생략해도 됩니다.
3. S23의 **설정 → 휴대전화 정보 → 소프트웨어 정보 → 빌드번호**를 7번 누릅니다. **설정 → 개발자 옵션 → USB 디버깅**을 켜고 신뢰하는 PC에 휴대폰 한 대만 연결합니다. 휴대폰에 나타난 PC 인증 요청을 확인합니다.
4. PC에서 `server` 폴더가 보이는 위치에 터미널을 열고 운영체제에 맞는 명령을 실행합니다.

**Windows PowerShell**

```powershell
py -3 server/run_usb.py
```

**macOS 및 Linux**

```sh
python3 server/run_usb.py
```

처음 실행하면 `.venv`에 필요한 패키지를 설치합니다. PC에 **모의 응답 · 연결 코드**와 숫자 8자리가 나타납니다. 사용하는 동안 터미널을 열어 두세요.

5. 휴대폰에서 **LEAP AI Lab → 내 정보 → AI 모델 체험 → 이전 시험 방식 열기**를 누릅니다.
6. **PC 서버로 질문하기**를 켜고 PC에 표시된 8자리 코드를 입력합니다. 맨 앞의 0도 포함하세요. 그림이나 메모로 코드를 공유하지 마세요.
7. 질문을 선택하고 답변의 **PC 서버 · 모의 응답** 표시를 확인합니다. **기기에서 계산한 예시**는 PC에 연결하지 않았거나 응답을 받지 못했을 때 보입니다.

| 질문 | 확인할 결과 |
|---|---|
| 월급에서 정기지출을 빼면 얼마 남아? | 월급 3,000,000원에서 넷플릭스 13,500원과 통신비 29,000원을 빼면 2,957,500원. 적금 30만 원과 CMA 이체 20만 원은 제외 |
| 넷플릭스를 해지하면 얼마나 아껴? | 같은 요금의 결제 12회를 모두 피하면 162,000원. 실제 해지, 위약금, 환불은 반영하지 않음 |
| 지출을 줄이려면 뭘 먼저 확인할까? | 통신 요금제와 실제 이용량, 할인 조건을 먼저 점검 |

## 3. 실제 모델 선택 및 변경

1. [Mistral Studio의 API Keys](https://console.mistral.ai/api-keys)에서 **New key**를 선택합니다. 관리용 키는 필요하지 않습니다. 시험 전용 키의 기한을 짧게 설정하고 발급 직후 비밀번호 관리자에 보관하세요.
2. [결제 설정](https://admin.mistral.ai/organization/billing)과 [사용 한도](https://admin.mistral.ai/organization/spending-limits)를 확인합니다. 시험 한도를 작게 정하고 자동 충전 여부도 살펴보세요.
3. `Ctrl+C`로 모의 서버를 끕니다. 아래 명령 중 **하나만** 실행하세요. Windows PowerShell에서는 첫 단어 `python3`을 `py -3`으로 바꿉니다.

**Mistral 5 Flash**

```sh
python3 server/run_usb.py --live --provider flash
```

**Mistral Small 4**

```sh
python3 server/run_usb.py --live --provider small
```

4. PC 터미널에서 키 입력을 요청하면 API 키를 붙여 넣고 Enter를 누릅니다. 화면에는 키가 표시되지 않습니다. 자동화할 때는 비밀 저장소에서 서버 프로세스의 `MISTRAL_API_KEY` 환경변수로 주입할 수 있습니다. PC 서버 키를 휴대폰, 명령행 인수, 소스 코드나 채팅에 입력하지 마세요.
5. 앱에서 **초기화**한 뒤 새 연결 코드 8자리를 입력합니다. 답변에 **Mistral 5 Flash · 안내 선택** 또는 **Mistral Small 4 · 안내 선택**이 표시되는지 확인합니다.
6. 다른 모델로 바꾸려면 PC 서버를 끄고 원하는 명령으로 다시 시작하세요. 코드는 서버를 재시작할 때마다 바뀝니다. 앱 재설치는 필요 없습니다.

기존 `--live` 명령만 사용하면 Flash가 선택됩니다. `--live` 없이 모델을 지정하거나, 목록에 없는 모델이나 주소를 지정하면 실행을 중단합니다. 실제 모드에서 앱의 질문 한 번에 최대 한 번의 유료 요청이 발생합니다. 응답을 기다리다 중단해도 이미 처리된 요청은 과금될 수 있습니다.

| 설정 | 고정 모델 ID | 추론 설정 | 앱에 전달되는 출처 |
|---|---|---|---|
| 기본 | 외부 모델 없음 | 해당 없음 | `mock` |
| `--live --provider flash` | [mistral-5-0-flash](https://docs.mistral.ai/models/mistral-5-flash) | `low` | `mistral` |
| `--live --provider small` | [mistral-small-2603](https://docs.mistral.ai/models/mistral-small-4-0-26-03) | `none` | `mistral-small` |

[모델 운영 정책](https://docs.mistral.ai/inference/model-lifecycle)에 따르면 Public Preview 모델은 데이터 수집 거부 및 무보관 설정을 지원하지 않습니다. 정식 출시된 모델도 계약과 설정을 별도로 확인하세요. 이 시험은 두 모델 모두 고객 기록을 받지 않습니다.

## 4. 어떤 정보가 전달되나요?

| 경로 | 전달 범위 |
|---|---|
| 휴대폰 → PC | 8자리 인증 코드와 선택한 질문 종류. 0.8.1은 이전 질문 목록을 비워 보냅니다. |
| PC → Mistral | 실제 모드에서만 서버 API 키로 인증하고, 선택한 주제에 해당하는 일반 지시문과 허용된 안내 후보 이름, 함수 정의, 모델 설정을 보냅니다. |
| Mistral → PC | PC는 함수 호출 한 건을 검증하고 허용한 안내 이름만 사용합니다. 자유 형식 답변이나 설명, 추론 과정은 화면에 표시하지 않습니다. |
| PC → 휴대폰 | 출처, PC가 계산한 합성 금액과 검증된 안내 이름에 해당하는 고정 한국어 문구입니다. |

예를 들어 월급 관련 질문을 고르면 외부 모델에는 “정기지출을 뺀 금액을 해석할 때 주의할 점을 고르세요.”와 두 가지 안내 유형을 제공합니다. 개인이나 기기의 식별값, 질문 원문과 이력, 구독 서비스명, 금액, 연결 코드는 보내지 않습니다. 제공자는 요청 주제와 호출 시각, PC의 외부 IP 및 API 계정 같은 통신 정보를 볼 수 있습니다.

## 5. 종료 및 문제 해결

- PC에서 `Ctrl+C`로 종료합니다. 실행 도구는 자신이 만든 USB 포트 연결만 정리합니다. 시험 후에는 USB 디버깅을 끄고 더 이상 쓰지 않는 시험 키를 폐기하세요.
- USB가 인식되지 않으면 데이터 케이블, PC 연결 승인, Windows용 [Samsung USB 드라이버](https://developer.samsung.com/android-usb-driver)를 확인합니다.
- PC에서 `http://127.0.0.1:8787/health`를 열어 서버 상태를 확인할 수 있습니다. 이 요청은 API 키를 검증하지 않습니다. 포트가 이미 사용 중이면 기존 시험 서버부터 종료하세요.
- 잘못된 코드 6회 또는 인증된 요청 12회에 도달하면 1분 구간의 요청을 제한합니다. 휴대폰에서 서버 스위치와 코드를 확인하세요.
- PC에 `Mistral HTTP 401`이 표시되면 키, `402`는 결제 상태, `429`는 제공자 한도를 확인합니다. 공급자 오류와 응답 검증 실패 시 서버는 다른 모델로 바꾸거나 재시도하지 않습니다. 휴대폰에서는 기기 계산 결과와 오류 안내를 확인할 수 있습니다.
- 이 서버는 개발 기기 전용입니다. 인터넷이나 같은 Wi-Fi의 다른 기기에 공개하지 마세요.

## 6. 개발자용 직접 실행과 검증

USB 실행 도구를 사용하면 다음 과정을 반복할 필요가 없습니다. macOS 또는 Linux에서 직접 실행할 때는 저장소 최상위에서 아래 명령을 사용합니다.

```sh
python3 -m venv .venv
.venv/bin/python -m pip install -r server/requirements.txt
.venv/bin/python -m unittest discover -s server -v
adb -d reverse --no-rebind tcp:8787 tcp:8787
.venv/bin/python -m server
```

실제 모드는 마지막 명령에 `--live --provider flash` 또는 `--live --provider small`을 붙입니다. 수동 실행을 끝내면 `adb -d reverse --remove tcp:8787`로 USB 포트 연결을 해제하세요.

Android와 FastAPI의 연결 시험을 할 때는 먼저 PC의 시험 서버를 닫고 아래 명령을 실행합니다. Python 단위 시험과 Android 통합 시험은 실제 모델 요금을 발생시키지 않습니다.

```sh
LEAP_TEST_PYTHON="$PWD/.venv/bin/python" ./gradlew :androidApp:testLabUnitTest --tests 'io.github.xkg4real.leap.lab.*'
```

### 통신 규약과 모델 교체

- 고정 경로 `POST /v1/demo`와 `Authorization: Bearer <연결 코드>`, `Content-Type: application/json`을 씁니다. 본문 예시는 `{"topic":"priority","history":[]}`입니다. 주제는 `budget`, `cancel`, `priority` 중 하나입니다. 이전 버전과 호환되도록 같은 범위의 이력 최대 3건을 받지만 실제 모델에는 전달하지 않습니다. 512바이트 초과, 추가 필드, 중복 키, 자유 입력, 쿼리 문자열과 Origin 헤더는 거절합니다.
- `gateway.py`는 `fixture.py`의 고정 문구로 만든 `TipMenu`만 `TipProvider.choose`에 전달합니다. 모델 어댑터는 `select_demo_tip` 호출의 `tip` 한 개만 반환합니다. 서버는 해당 주제에 허용된 값인지 다시 검사합니다. 실제 모드의 외부 주소는 `https://api.mistral.ai/v1/chat/completions`로 고정하며 환경 프록시와 리디렉션은 사용하지 않습니다.
- 응답은 NDJSON입니다. `start` 뒤에 공급자 응답 전체를 검증합니다. 성공하면 `delta` 두 개와 `done`을, 실패하면 `error`만 보냅니다. 검증 전에는 일부 문장도 보내지 않습니다. 동시 모델 요청은 최대 2개이고 대기 시간을 포함해 45초 안에 종료합니다. 계정 데이터베이스, 대화 저장소, 액세스 로그는 없습니다.
- 다른 제공자를 추가하려면 서버의 `Profile` 허용 목록과 `TipProvider` 구현을 추가하고 앱의 출처 목록도 갱신하세요. 기존 두 모델을 전환할 때는 서버 실행 인수만 바꾸면 됩니다. `test_gateway.py`의 모의 제공자로 허용된 선택과 잘못된 응답을 검증할 수 있습니다.

[공식 키 발급 안내](https://docs.mistral.ai/getting-started/quickstarts/studio/activate-and-generate-api-key) · [함수 호출](https://docs.mistral.ai/inference/conversations/function-calling) · [모델별 추론 옵션](https://docs.mistral.ai/inference/conversations/reasoning) · [무보관 정책](https://docs.mistral.ai/admin/monitor-comply/zero-data-retention)
