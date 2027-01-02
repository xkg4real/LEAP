# 질문 해석과 비서 서버

두 가지 일을 합니다.

- **질문 해석**: 문장 하나를 받아 `주제, 서비스, 기간` 코드를 돌려줍니다. 전체 설계와 출시 조건은 [외부 AI로 질문 해석하기](../docs/ai-gate.md)에 있습니다.
- **비서의 한 걸음**: 휴대폰의 말이나 도구 결과를 모델에 전하고, 모델이 부른 도구나 답을 돌려줍니다. 기준은 [회사 키로 누구나 비서 쓰기](../docs/agent-server.md)에 있습니다. 설정을 적었을 때만 열립니다.

`server/`는 예전 USB 시험용이며 이 서버와 관계가 없습니다.

[기존 자동이체 금액 정정 모듈](../docs/standing-orders.md)은 제휴 전 합성 시험용으로 분리했습니다. 이 서버와 앱에서 호출할 수 없고 배포 이미지에도 들어가지 않습니다.

**아직 배포하지 마세요.** 출시 조건이 남아 있어 `python -m backend`는 빠진 항목을 알려 주고 끝납니다.

## 내 컴퓨터에서 확인하기

저장소 루트에서 실행합니다. API 키가 필요 없고 외부로 아무것도 보내지 않습니다.

```bash
python -m pip install -r backend/requirements.txt
```

```bash
python -m unittest discover -s backend -t .
```

`--mock`은 항상 같은 답을 돌려주는 시험용 서버를 이 컴퓨터에서만 엽니다. 비서는 첫 도구 하나를 부른 뒤 정해진 말로 답합니다. `/v1/session`의 `integrity`에는 `local-trial`을, `companies`에는 `openai`를 넣습니다. 이 서버가 흉내 내는 회사는 OpenAI 하나입니다.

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
| `POST /v1/session` | `install`(무작위 UUID), `integrity`(Play Integrity 토큰), `companies`(이용자가 동의한 회사. `anthropic`, `openai` 가운데 하나나 둘), `since`(전에 받은 값. 없으면 뺌) | `token`, `expires_in`(15분), `since` |
| `POST /v1/route` | `question`(1~200자), `Authorization: Bearer` | `intent`, `service`, `period` |
| `POST /v1/agent` | 비서의 한 걸음, `Authorization: Bearer`. 256KB까지 | `state`와 `calls` 또는 `says`, 아니면 `stopped`. 오늘 남은 질문 수 `left` |

`/v1/agent`의 요청과 응답의 예, 오류 표, `state`를 다루는 규칙은 [비서 서버의 기준](../docs/agent-server.md#한-걸음의-요청)에 있습니다. 아래는 앞의 둘의 오류입니다.

오류는 `{"code": …}`만 돌려줍니다. `401 session`은 세션 만료, `403 refused`는 정상 앱으로 확인되지 않음, `409 edition`은 이용자가 동의한 회사를 이 서버가 쓰지 않음, `422 invalid`는 형식이 다르거나 받을 수 없는 문장, `429 daily_limit`은 하루 횟수를 다 썼거나 막힌 설치, `503 unavailable`은 비용 상한이나 모델, Google 장애이거나 정상 앱 확인이 몰린 것, `503 busy`는 같은 설치의 앞 문장이 아직 끝나지 않은 것입니다. `429`에는 다시 될 때까지 남은 초 `resets_in`이 함께 있습니다.

- **동의한 회사만 부릅니다.** `companies`를 세션의 서명에 묶어 두고 `/v1/route`와 `/v1/agent`가 그 회사만 부릅니다. 하나도 없으면 회사를 부르기 전에 `409 edition`을 돌려줍니다.
- **처음 온 날은 휴대폰이 맡습니다.** 서버는 그날을 설치 번호와 함께 서명해 `since`로 주고, 저장하지 않습니다. 돌려받은 `since`가 없거나 서명이 틀리면 오늘 처음 온 설치로 봅니다. 정상 앱 확인이 하루 세 번 거절된 설치는 `since`가 맞아도 그날은 처음 온 설치의 몫으로 Google에 묻습니다.
- **회사마다 다른 이용자 번호를 보냅니다.** 설치 번호를 되돌릴 수 없게 바꾼 값을 회사별로 한 번 더 바꾼 32자입니다. OpenAI에는 `safety_identifier`, Anthropic에는 `metadata.user_id`로 갑니다. 규정을 어긴 이용자를 회사가 이 번호로 알려 주면 LEAP이 그 이용자만 막습니다. 설치 번호를 바꾼 값 그대로는 보내지 않습니다.
- **회사가 거절한 말은 다른 회사로 넘기지 않습니다.** 거절이 하루 3번이면 그 설치는 두 주소 모두 자정까지 `429 daily_limit`을 받습니다. 세기 전에 한꺼번에 나가지 않게 `/v1/route`는 한 설치에서 한 번에 하나만 받습니다.

## 이용자 막기

AI 회사가 규정 위반을 알려 오면 거기에 적힌 이용자 번호로 막습니다. 30일까지 막을 수 있고 `--days`를 빼면 30일입니다. 서버를 끄지 않아도 되고 다음 요청부터 막힙니다. 서버와 같은 곳에서 실행합니다(`LEAP_DATABASE`를 읽습니다).

```bash
python -m backend --block 번호 --days 7
```

```bash
python -m backend --unblock 번호
```

`LEAP_SESSION_SECRET`을 바꾸면 이용자 번호가 모두 바뀌어, 전에 막은 번호는 아무도 막지 않습니다. 앱을 지우고 다시 깔아도 새 번호가 됩니다.

## 저장하는 것

SQLite 파일 하나에 다음 다섯 가지를 저장합니다. 질문, 답, 도구 결과, IP 주소, 설치 UUID 원문은 저장하거나 로그에 남기지 않습니다.

- 설치별 오늘의 횟수, 회사가 거절한 횟수, 비서 비용, 처음 온 지 7일이 안 됐는지: 설치 UUID를 되돌릴 수 없게 바꾼 값과 숫자. 다음 날 첫 요청 때 지웁니다. 무엇을 묻는 요청이든 같고, 30초마다 오는 `/health`도 요청입니다.
- 월별 사용 비용. 질문 해석과 비서를 따로 셉니다. 회사를 부르는 동안 잡아 둔 돈은 쓴 돈과 다른 칸에 두고, 서버가 도중에 꺼져 남은 것은 다시 켤 때 쓴 돈으로 옮깁니다.
- 비서 대화의 무작위 번호, 걸음 수, 만료 시각. 같은 `state`를 두 번 쓰지 못하게 합니다. 만료된 것도 그 뒤의 첫 요청 때 함께 지웁니다.

- 막은 이용자 번호와 풀리는 날. 그날이 되면 지웁니다.
- 한국 날짜·업무 종류·모델별 호출 수, 토큰 수, 사용료 집계. 오늘을 포함한 30일치만 보여 주고 그보다 오래된 행은 서버가 다음 요청을 처리할 때 정리합니다. 이 표에는 이용자·설치·대화 식별자나 요청 시각을 남기지 않습니다.

메모리에만 두는 것도 있습니다. 1분 동안의 요청 수와, 정상 앱 확인을 전에 통과한 설치가 지난 24시간 동안 Google에 물은 횟수, 그 설치가 오늘 거절된 횟수입니다. 서버를 다시 켜면 새로 셉니다.

비서의 대화는 서버에 두지 않고 암호화해 휴대폰에 맡깁니다. 이 암호(AES-GCM)는 파이썬 표준 라이브러리에 없어 [cryptography](https://cryptography.io)를 씁니다. `google-auth`가 이미 쓰는 라이브러리라 새로 들어오는 것은 없고 버전만 고정했습니다.

앞에 프록시나 호스팅 서비스를 두면 그쪽의 접속 기록도 확인해야 합니다. [배포 설정](../deploy/README.md)의 Caddy는 접속 기록을 남기지 않습니다.

## 업무별 AI 사용료

서버 파일을 읽을 수 있는 운영자가 같은 환경에서 실행합니다. 기존 SQLite 파일을 읽기 전용으로 열어 JSON을 출력합니다. 앱에 비용을 보내거나 외부에서 조회할 수 있는 주소를 추가하지 않습니다.

```bash
python -m backend --costs
```

서버와 같은 `LEAP_DATABASE`를 지정하세요. 업데이트 전의 호출 내역을 복원하지 않습니다. `rows`가 비어 있으면 이 기간에 집계된 호출이 없습니다. 업무 종류는 `route`(질문 해석), `chat`(비서 대화), `daily`(매일 점검), `cancel`(해지 안내)입니다.

| 값 | 해석 |
|---|---|
| `started` / `calls` | 첫 모델에 업무를 맡긴 횟수와 모델을 호출한 전체 횟수입니다. 모델을 바꾸거나 도구 결과로 재질문하면 호출만 늘어납니다. |
| `answered` | 업무마다 첫 유효한 분류 결과, 대화 답변 또는 마무리 도구 요청을 한 번 셉니다. 앱의 최종 검증·사용자 승인·실제 업무 완료 여부는 알 수 없습니다. |
| `metered` / `unbilled` / `unknown` | 사용량이 있는 호출, 과금되지 않는 것으로 처리한 오류, 과금 가능성이 있으나 사용량을 알 수 없는 호출입니다. 세 값을 더하면 `calls`입니다. |
| `fresh` / `cache_read` / `cache_write` / `output` | 일반 입력·캐시 읽기·캐시 쓰기·출력 토큰 수입니다. 질문 해석과 비서 대화에 같은 계산 방식을 씁니다. |
| `known_usd` / `known_nanos` | 사용량이 확인된 호출의 토큰과 호출 당시 [설정 단가](../ml/vendors.py)로 계산한 달러 소계입니다. 내부 합계는 10억분의 1달러 단위입니다. 할인·계약 단가·세금 등은 회사 청구서로 확인합니다. |
| `unknown_ceiling_usd` / `unknown_ceiling_micros` | 사용량을 확인하지 못해 한도에서 차감한 상한액입니다. 내부 합계는 100만분의 1달러 단위입니다. |

OpenAI의 `input_tokens`에는 캐시 토큰이 포함됩니다. `input_tokens_details`에서 읽기(`cached_tokens`)와 쓰기(`cache_write_tokens`)를 한 번씩 빼고 남은 수만 일반 입력으로 셉니다. Anthropic의 `input_tokens`는 일반 입력만 나타내므로 `cache_read_input_tokens`와 `cache_creation_input_tokens`를 별도로 더합니다. 두 회사 모두 쓰기 단가를 일반 입력 단가의 1.25배로 설정했습니다. 계약 단가와 다르면 [설정](../ml/vendors.py)을 조정하세요.

생략된 선택 캐시 항목은 0으로 봅니다. 필수 사용량이 없거나 숫자 형식이 잘못된 경우, 캐시 수가 전체 입력보다 큰 경우, 공급사가 보낸 `total_tokens`가 합계와 다른 경우는 `unknown`으로 집계하고 예산 예약액을 유지합니다. 답변 자체가 유효하면 앱에 결과를 보냅니다.

다른 모델이 이어받거나 자정을 넘긴 업무는 시작과 응답이 다른 행에 기록될 수 있습니다. 여러 모델을 합쳐 업무별로 비교하고 `unknown`이 있으면 소계를 전체 비용으로 해석하지 마세요. 기기에서만 처리한 일은 서버 집계에 포함되지 않습니다. 호출 도중 서버가 종료되면 예산 원장에는 예약액이 남고, 응답을 받지 못한 그 호출은 이 집계에 포함되지 않을 수 있습니다.

## 로그

시작할 때 한 줄로 쓰는 회사와 이번 달에 센 비용을 적습니다. 앱을 만들 때 넣은 `leap.provider`와 견주고, 비용은 회사 콘솔의 청구액과 견줍니다.

```
start route=OpenAI agent=Anthropic, OpenAI cancel=off month=2026-12 route_usd=0.0400 agent_usd=1.5000
```

거절은 같은 까닭끼리 1분에 한 줄로 묶고 `n=`에 건수를 적습니다(`session refused reason=device n=12`). 그래서 1분쯤 늦게 나옵니다. 회사를 부른 결과(`agent ok`, `agent failed`, `route failed`)는 그때그때 적습니다. 회사가 보낸 글은 적지 않고, 오류 코드의 낱말만 적습니다.

## 설정

| 환경 변수 | 뜻 |
|---|---|
| `LEAP_MODELS` | 질문 해석에 쓸 모델의 순서. 예: `luna,haiku`. 비우면 `/v1/route`를 열지 않고, `LEAP_AGENT_MODELS`가 있으면 비서만 엽니다. |
| `LEAP_ZERO_RETENTION` | 무보관 승인을 **확인한** 모델. 여기에 없으면 시작하지 않습니다. |
| `LEAP_MONTHLY_USD` | 질문 해석의 월 비용 상한. `LEAP_MODELS`를 비우면 없어도 됩니다. |
| `LEAP_SESSION_SECRET` | `openssl rand -hex 32`로 만든 값. 다른 모양은 받지 않습니다. |
| `LEAP_DATABASE` | 횟수와 비용을 저장할 파일 |
| `LEAP_PACKAGE`, `LEAP_CERTIFICATE` | 정상 앱의 패키지 이름과 Play 앱 서명 키의 SHA-256 지문 |
| `GOOGLE_APPLICATION_CREDENTIALS` | Play Integrity를 쓸 서비스 계정 파일의 경로 |
| `LEAP_LEGAL_REVIEW` | 국외 이전 법률 검토와 처리방침 시행을 마친 뒤 `done` |
| `OPENAI_API_KEY`, `ANTHROPIC_API_KEY` | 고른 모델의 키 하나씩. 저장소나 앱에 넣지 않습니다. |

빠진 조건은 이름만 알려 주고 적힌 값은 되풀이하지 않습니다. 키를 다른 줄에 잘못 붙여도 로그에 남지 않습니다.

비서는 `LEAP_AGENT_MODELS`, `LEAP_AGENT_MONTHLY_USD`, `LEAP_AGENT_DAILY_USD`, `LEAP_STATE_SECRET`을 모두 비우면 열리지 않고 `/v1/agent`는 404입니다. 하나라도 적으면 `LEAP_AGENT_DAILY_USD`를 뺀 셋을 모두 갖춰야 시작합니다.

| 환경 변수 | 뜻 |
|---|---|
| `LEAP_AGENT_MODELS` | 비서가 쓸 회사의 순서. 예: `haiku,luna`. 회사마다 기본 모델을 쓰고, OpenAI는 해지 화면에만 꼼꼼한 모델(`sol`)을 씁니다. |
| `LEAP_AGENT_MONTHLY_USD` | 비서만의 월 비용 상한. `LEAP_MONTHLY_USD`와 따로 셉니다. |
| `LEAP_AGENT_DAILY_USD` | 비서를 쓰는 모든 사람의 하루 비용 상한. 비우면 월 상한의 10분의 1입니다. |
| `LEAP_AGENT_FRESH_SHARE` | 처음 온 지 7일이 안 된 설치들이 모두 합쳐 쓸 수 있는 하루 비용의 몫. 0보다 크고 1 이하이며 비우면 0.5입니다. 앱을 거듭 새로 깔아도 전부터 쓰던 사람의 몫은 남습니다. 공개한 첫 7일은 모두가 새 설치이니 1로 두고, 그 뒤에 비웁니다. |
| `LEAP_AGENT_CANCEL` | `on`이면 해지 요청(`cancel`)을 받습니다. 비우거나 `off`면 422입니다. 지금 앱은 쓰지 않습니다. |
| `LEAP_STATE_SECRET` | `state`를 봉인할 값. `openssl rand -hex 32`로 만들고 `LEAP_SESSION_SECRET`과 달라야 합니다. |

비서가 쓰는 모델도 `LEAP_ZERO_RETENTION`에 있어야 합니다. `luna`를 고르고 `LEAP_AGENT_CANCEL`을 켜면 `luna`와 `sol`이 모두 필요합니다. 한 사람의 하루 한도(질문 20번, 0.3달러), 걸음 수와 1분에 받는 요청 수는 [assistant.py](assistant.py)의 맨 위에, Google에 묻는 횟수는 [integrity.py](integrity.py)의 맨 위에 있습니다.

잡아 둔 돈 때문에만 모자라면 `503 busy`, 쓴 돈으로 이미 모자라면 `429 daily_cost`나 `503 monthly_limit`입니다. 앞의 것은 잠시 뒤에 다시 됩니다.
