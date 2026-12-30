# 질문 해석과 비서 서버

두 가지 일을 합니다.

- **질문 해석**: 문장 하나를 받아 `주제, 서비스, 기간` 코드를 돌려줍니다. 전체 설계와 출시 조건은 [외부 AI로 질문 해석하기](../docs/ai-gate.md)에 있습니다.
- **비서의 한 걸음**: 휴대폰의 말이나 도구 결과를 모델에 전하고, 모델이 부른 도구나 답을 돌려줍니다. 기준은 [회사 키로 누구나 비서 쓰기](../docs/agent-server.md)에 있습니다. 설정을 적었을 때만 열립니다.

`server/`는 예전 USB 시험용이며 이 서버와 관계가 없습니다.

**아직 배포하지 마세요.** 출시 조건이 남아 있어 `python -m backend`는 빠진 항목을 알려 주고 끝납니다.

## 내 컴퓨터에서 확인하기

저장소 루트에서 실행합니다. API 키가 필요 없고 외부로 아무것도 보내지 않습니다.

```bash
python -m pip install -r backend/requirements.txt
```

```bash
python -m unittest discover -s backend -t .
```

`--mock`은 항상 같은 답을 돌려주는 시험용 서버를 이 컴퓨터에서만 엽니다. 비서는 첫 도구 하나를 부른 뒤 정해진 말로 답합니다. `/v1/session`의 `integrity`에는 `local-trial`을 넣습니다.

```bash
python -m backend --mock
```

## 실제 모델로 시험하기

본인 API 키로 실제 모델에 물어봅니다. **유료 호출입니다.** 한 번에 약 $0.0001이고 한 번 실행할 때 $0.05를 넘기 전에 멈춥니다. 세션, 횟수, 비용 상한과 코드 검사까지 서버의 실제 코드를 모두 거치며, 정상 앱 확인만 뺍니다. 포트를 열지 않습니다. 키는 화면에 보이지 않게 입력하고 저장하지 않습니다.

```bash
python -m backend --try luna
```

비서와 대화하려면 `--agent`를 붙입니다. 질문 하나에 여러 번 부릅니다. 질문 하나에 $0.007쯤으로 어림하며 아직 재지 않았습니다. 도구에는 앱의 예시 내역(가족 여행 자금 계획)으로 만든 답이 나가고 내 기록은 쓰지 않습니다. 비용 상한은 같습니다.

```bash
python -m backend --try haiku --agent
```

Claude로 시험하려면 `luna` 대신 `haiku`를 씁니다. 문장은 그대로 회사에 전달되니 개인정보를 적지 마세요. 휴대폰에서 시험하는 방법은 [체험판에서 실제 AI 시험하기](../docs/real-ai.md)에 있습니다.

## 규격

| 요청 | 보내는 값 | 받는 값 |
|---|---|---|
| `POST /v1/session` | `install`(무작위 UUID), `integrity`(Play Integrity 토큰) | `token`, `expires_in`(15분) |
| `POST /v1/route` | `question`(1~200자), `Authorization: Bearer` | `intent`, `service`, `period` |
| `POST /v1/agent` | 비서의 한 걸음, `Authorization: Bearer`. 256KB까지 | `state`와 `calls` 또는 `says`, 아니면 `stopped`. 오늘 남은 질문 수 `left` |

`/v1/agent`의 요청과 응답의 예, 오류 표, `state`를 다루는 규칙은 [비서 서버의 기준](../docs/agent-server.md#한-걸음의-요청)에 있습니다. 아래는 앞의 둘의 오류입니다.

오류는 `{"code": …}`만 돌려줍니다. `401 session`은 세션 만료, `429 daily_limit`은 하루 횟수 초과, `403 refused`는 정상 앱으로 확인되지 않음, `422 invalid`는 받을 수 없는 문장, `503 unavailable`은 비용 상한이나 모델, Google 장애입니다.

## 저장하는 것

SQLite 파일 하나에 세 가지만 저장합니다. 질문, 답, 도구 결과, IP 주소, 설치 UUID 원문은 저장하거나 로그에 남기지 않습니다.

- 설치별 오늘의 횟수와 비서 비용: 설치 UUID를 되돌릴 수 없게 바꾼 값과 숫자. 다음 날 첫 요청 때 지웁니다. 무엇을 묻는 요청이든 같고, 30초마다 오는 `/health`도 요청입니다.
- 월별 사용 비용. 질문 해석과 비서를 따로 셉니다.
- 비서 대화의 무작위 번호, 걸음 수, 만료 시각. 같은 `state`를 두 번 쓰지 못하게 합니다. 만료된 것도 그 뒤의 첫 요청 때 함께 지웁니다.

비서의 대화는 서버에 두지 않고 암호화해 휴대폰에 맡깁니다. 이 암호(AES-GCM)는 파이썬 표준 라이브러리에 없어 [cryptography](https://cryptography.io)를 씁니다. `google-auth`가 이미 쓰는 라이브러리라 새로 들어오는 것은 없고 버전만 고정했습니다.

앞에 프록시나 호스팅 서비스를 두면 그쪽의 접속 기록도 확인해야 합니다. [배포 설정](../deploy/README.md)의 Caddy는 접속 기록을 남기지 않습니다.

## 설정

| 환경 변수 | 뜻 |
|---|---|
| `LEAP_MODELS` | 쓸 모델의 순서. 예: `luna,haiku` |
| `LEAP_ZERO_RETENTION` | 무보관 승인을 **확인한** 모델. 여기에 없으면 시작하지 않습니다. |
| `LEAP_MONTHLY_USD` | 월 비용 상한 |
| `LEAP_SESSION_SECRET` | 32바이트 이상의 무작위 값 |
| `LEAP_DATABASE` | 횟수와 비용을 저장할 파일 |
| `LEAP_PACKAGE`, `LEAP_CERTIFICATE` | 정상 앱의 패키지 이름과 Play 앱 서명 키의 SHA-256 지문 |
| `GOOGLE_APPLICATION_CREDENTIALS` | Play Integrity를 쓸 서비스 계정 파일의 경로 |
| `LEAP_LEGAL_REVIEW` | 국외 이전 법률 검토와 처리방침 시행을 마친 뒤 `done` |
| `OPENAI_API_KEY`, `ANTHROPIC_API_KEY` | 고른 모델의 키. 저장소나 앱에 넣지 않습니다. |

비서는 아래를 모두 비우면 열리지 않고 `/v1/agent`는 404입니다. 하나라도 적으면 `LEAP_AGENT_DAILY_USD`를 뺀 나머지를 모두 갖춰야 시작합니다.

| 환경 변수 | 뜻 |
|---|---|
| `LEAP_AGENT_MODELS` | 비서가 쓸 회사의 순서. 예: `haiku,luna`. 회사마다 기본 모델을 쓰고, OpenAI는 해지 화면에만 꼼꼼한 모델(`sol`)을 씁니다. |
| `LEAP_AGENT_MONTHLY_USD` | 비서만의 월 비용 상한. `LEAP_MONTHLY_USD`와 따로 셉니다. |
| `LEAP_AGENT_DAILY_USD` | 비서를 쓰는 모든 사람의 하루 비용 상한. 비우면 월 상한의 10분의 1입니다. |
| `LEAP_STATE_SECRET` | `state`를 봉인할 32바이트 이상의 무작위 값. `LEAP_SESSION_SECRET`과 달라야 합니다. |

비서가 쓰는 모델도 `LEAP_ZERO_RETENTION`에 있어야 합니다. `luna`를 고르면 `luna`와 `sol`이 모두 필요합니다. 한 사람의 하루 한도(질문 20번, 0.3달러), 걸음 수와 1분에 받는 요청 수는 [assistant.py](assistant.py)의 맨 위에 있습니다.
