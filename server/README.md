# LEAP 0.8.0 · Mistral 5 Flash 시험 안내

**먼저 API 키 없이 모의 응답으로 연결을 확인하세요.** 실제 Mistral 요청은 PC에서 `--live`로 시작하고 휴대폰에서 예시 질문을 선택할 때 발생합니다. 기본 LEAP 체험판에는 인터넷 권한이 없습니다. **LEAP AI Lab**은 별도 앱으로 설치되고 기존 기록을 공유하지 않습니다.

## 1. 준비물

| 항목 | 개발용 PC 한 대와 S23 한 대 기준 |
|---|---|
| PC | Windows, macOS 또는 Linux. Python 3.11 이상과 venv, pip. Python 3.12 권장 |
| 연산 및 저장 공간 | 중계 프로세스용 CPU 1코어, 여유 RAM 1GB, 여유 디스크 500MB 권장. 운영체제, Android 빌드 도구와 Python 설치 용량은 별도 |
| GPU 및 데이터베이스 | 필요 없음. 모델은 Mistral의 인프라에서 실행 |
| 외부 연결 | 최초 설치 때 Python 패키지 저장소 접속. 실제 모드는 PC에서 `api.mistral.ai`로 HTTPS 443 연결 필요 |
| 휴대폰 | Android 8 이상, USB 데이터 케이블, [Android Platform Tools](https://developer.android.com/tools/releases/platform-tools)와 [USB 디버깅](https://developer.android.com/studio/debug/dev-options#enable) |
| PC 포트 | 루프백 `127.0.0.1:8787`만 사용. 외부 방화벽 개방, 공인 IP, 공유기 포트 포워딩은 필요 없음 |

사양은 개발용 권장치입니다. Linux와 Python 3.12에서 모의 요청 12건을 순차 처리할 때 서버 프로세스의 최대 상주 메모리는 약 39MiB였습니다. 실제 모델 응답 지연이나 운영 서비스의 동시 접속 한도를 측정한 수치는 아닙니다.

## 2. PC와 휴대폰 연결

1. 휴대폰에 **LEAP-0.8.0-AI-Lab.apk**를 설치합니다. 기존 LEAP 체험판을 지우지 마세요. 설치를 위해 허용한 출처 권한은 설치 후 다시 끕니다.
2. PC에 [Python](https://www.python.org/downloads/)을 설치하고 서버 ZIP을 풉니다. Google의 Platform Tools를 풀어 `platform-tools`와 `server` 폴더가 같은 위치에 오도록 합니다. 이미 `adb`가 PATH에 있으면 이 단계를 건너뜁니다.
3. S23의 **설정 → 휴대전화 정보 → 소프트웨어 정보 → 빌드번호**를 7번 누릅니다. **설정 → 개발자 옵션 → USB 디버깅**을 켜고 신뢰하는 PC에 한 대만 연결합니다. 휴대폰에 나타난 PC 인증 요청을 확인합니다.
4. PC에서 `server` 폴더가 보이는 위치에 터미널을 열고 아래 명령을 실행합니다.

**Windows PowerShell**

```powershell
py -3 server/run_usb.py
```

**macOS 및 Linux**

```sh
python3 server/run_usb.py
```

처음 실행하면 `.venv`에 필요한 패키지를 설치합니다. PC 화면에 **모의 응답 · 연결 코드**와 8자리 숫자가 나타납니다. 서버를 사용하는 동안 창을 열어 두세요.

5. 휴대폰의 **LEAP AI Lab → 기타 → Mistral 5 Flash 체험**을 엽니다. 상단 **AI에게 묻기**에서도 들어갈 수 있습니다. **PC 서버로 질문하기**를 켜고 8자리 연결 코드를 입력한 다음 질문을 선택합니다. 연결 코드는 서버를 재시작하면 바뀝니다.
6. **PC 서버 · 모의 응답** 표시를 확인합니다. **기기에서 계산한 예시**는 서버 연결을 쓰지 않았거나 연결에 실패했을 때 나타납니다. 같은 금액이 보이더라도 응답 출처를 확인하세요.

| 질문 | 기대 결과 |
|---|---|
| 월급에서 정기지출을 빼면 얼마 남아? | 월급 3,000,000원에서 넷플릭스 13,500원과 통신비 29,000원을 빼면 2,957,500원. 적금 30만 원과 CMA 이체 20만 원은 제외 |
| 넷플릭스를 해지하면 얼마나 아껴? | 같은 요금의 결제 12회를 모두 피하면 162,000원. 실제 해지, 위약금, 환불은 반영하지 않음 |
| 지출을 줄이려면 뭘 먼저 확인할까? | 통신 요금제와 실제 이용량 확인. 직전에 해지 질문을 했다면 모의 답변에서 넷플릭스 이용 빈도도 언급 |

## 3. API 키 발급과 실제 모델 사용

1. [Mistral Studio의 API Keys](https://console.mistral.ai/api-keys)에서 **New key**를 선택합니다. 관리용 Admin API 키는 필요하지 않습니다.
2. 이름은 `leap-s23-test` 등으로 지정하고 짧은 만료일과 **Shared connectors only**를 선택합니다. 생성 직후 한 번만 보이는 키를 비밀번호 관리자에 보관하세요.
3. [결제 설정](https://admin.mistral.ai/organization/billing)과 [구독 상태](https://admin.mistral.ai/subscription)를 확인합니다. API 사용량이 포함된 요금제 또는 선불 크레딧과 종량제 활성화가 필요합니다. 무료 계정에서 키를 생성해도 모델 호출은 거절될 수 있습니다. [사용 한도](https://admin.mistral.ai/organization/spending-limits)에서 시험 키의 한도를 작게 설정하고 자동 충전 여부를 확인하세요.
4. 모의 서버를 `Ctrl+C`로 중지하고 아래 명령으로 다시 시작합니다.

**Windows PowerShell**

```powershell
py -3 server/run_usb.py --live
```

**macOS 및 Linux**

```sh
python3 server/run_usb.py --live
```

5. **PC 터미널의 API 키 입력 안내**가 보이면 키를 붙여 넣고 Enter를 누릅니다. 입력값은 화면에 표시되지 않습니다. 자동화 환경에서는 비밀 저장소로 `MISTRAL_API_KEY`를 서버 프로세스에 주입할 수 있습니다. APK, 휴대폰 연결 코드란, 명령행 인수, 소스, 채팅에는 키를 입력하지 마세요.
6. 앱에서 **초기화**를 누른 뒤 새로 표시된 연결 코드 8자리만 입력합니다. 질문을 누르고 답변이 끝난 뒤 **Mistral 5 Flash · 서버 계산 포함** 표시를 확인합니다. 응답이 중단되면 기기 계산과 오류 안내로 대체됩니다.

**요금과 데이터**  실제 모드는 질문 한 번에 최대 두 번의 모델 호출을 사용합니다. 한 번은 허용된 조회 함수 선택, 다음은 설명 생성입니다. 답변 중지나 연결 끊김이 이미 처리한 호출의 요금을 취소하지는 않습니다. [공식 요금과 모델 상태](https://docs.mistral.ai/models/mistral-5-flash)를 확인하세요. Public Preview에서는 [수집 거부와 무보관 설정](https://docs.mistral.ai/inference/model-lifecycle)을 지원하지 않아 이 버전은 가상 내역만 사용합니다.

## 4. 종료 및 문제 해결

- 종료할 때 PC에서 `Ctrl+C`를 누릅니다. 실행 도구는 자신이 만든 USB 포트 연결을 정리합니다. 휴대폰에서 USB 디버깅을 끄고 시험용 키를 더 이상 사용하지 않으면 폐기하세요.
- USB가 인식되지 않으면 데이터 케이블, 연결 승인, Windows용 [Samsung USB 드라이버](https://developer.samsung.com/android-usb-driver)를 확인합니다. PC의 8787 포트가 사용 중이면 기존 서버를 종료합니다.
- `http://127.0.0.1:8787/health`에서 상태를 확인할 수 있습니다. 이 주소는 서버를 실행한 PC 안에서만 유효합니다. 상태 확인은 Mistral 키의 유효성을 검사하지 않습니다.
- 연결 오류가 나면 PC 프로세스와 앱 스위치, 현재 8자리 코드를 확인합니다. 잘못된 코드 6회나 인증된 요청 12회 후에는 1분 내에 추가 호출이 제한됩니다.
- 서버 터미널의 `Mistral HTTP 401`은 키, `402`는 결제 상태, `429`는 공급자 한도부터 확인합니다. 네트워크 또는 응답 검증 실패도 기기 계산으로 전환됩니다. 자동 재시도는 없습니다.
- 이 서버는 개발 기기 전용입니다. 인터넷이나 같은 Wi-Fi의 다른 기기에 공개하지 마세요. 실제 고객 서비스에는 별도 인증, 통신 보호, 보관·삭제 및 국외 처리 검토가 필요합니다.

## 개발자용 직접 실행

저장소 최상위에서 아래와 같이 실행합니다. USB 실행 도구를 사용하면 같은 작업을 반복할 필요가 없습니다.

```sh
python3 -m venv .venv
.venv/bin/python -m pip install -r server/requirements.txt
.venv/bin/python -m unittest discover -s server -v
adb -d reverse --no-rebind tcp:8787 tcp:8787
.venv/bin/python -m server
```

실제 모드는 마지막 명령에 `--live`를 붙입니다. 수동 실행을 끝내면 `adb -d reverse --remove tcp:8787`로 해당 연결을 해제하세요. 전체 소스에서 Android와 FastAPI의 연결 시험을 할 때는 먼저 실행 중인 서버를 닫고 아래 명령을 사용합니다.

```sh
LEAP_TEST_PYTHON="$PWD/.venv/bin/python" ./gradlew :androidApp:testLabUnitTest --tests 'io.github.xkg4real.leap.lab.*'
```

### 요청과 응답

- 앱은 고정된 `POST /v1/demo`에 연결 코드와 JSON을 보냅니다. 예시는 `{"topic":"priority","history":["budget","cancel"]}`입니다. 질문은 `budget`, `cancel`, `priority`만 가능합니다. 성공한 서버 질문의 종류를 최대 세 개까지 포함합니다. 추가 필드나 자유 입력, 512바이트 초과 요청은 거절합니다.
- 서버는 합성 자료로만 문맥을 구성하고 `mistral-5-0-flash`의 `/v1/chat/completions`를 호출합니다. 조회 전용 `read_demo_summary` 한 개만 허용합니다. 코드로 계산한 금액을 먼저 보내고 모델 설명을 문장 단위로 검사해 전송합니다. 필터가 설명의 정확성을 보장하지는 않습니다.
- 응답 형식은 NDJSON입니다. `start` 뒤에 `delta`가 이어지고 `done` 또는 `error`로 끝납니다. 동시 처리 한도는 모델 요청 흐름 2개이며 대기 시간을 포함해 45초 안에 종료합니다. 서버에 계정 데이터베이스, 대화 저장소 또는 액세스 로그가 없습니다.
- 기기의 기존 질문, 알림, 일정, 금액은 PC로 보내지 않습니다. PC가 만든 예시 질문과 예시 금액만 Mistral로 전달합니다. 화면을 닫거나 모드를 바꾸거나 초기화하면 앱 메모리의 체험 대화와 입력 코드를 지웁니다. 실제 송금이나 해지 실행 기능은 없습니다.

[공식 키 발급 안내](https://docs.mistral.ai/getting-started/quickstarts/studio/activate-and-generate-api-key) · [함수 호출](https://docs.mistral.ai/inference/conversations/function-calling) · [무보관 정책](https://docs.mistral.ai/admin/monitor-comply/zero-data-retention)
