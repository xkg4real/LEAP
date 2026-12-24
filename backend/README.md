# 질문 해석 서버

문장 하나를 받아 `주제, 서비스, 기간` 코드를 돌려줍니다. 전체 설계와 출시 조건은 [외부 AI로 질문 해석하기](../docs/ai-gate.md)에 있습니다. `server/`는 AI Lab의 USB 시험용이며 이 서버와 관계가 없습니다.

**아직 배포하지 마세요.** 출시 조건이 남아 있어 `python -m backend`는 빠진 항목을 알려 주고 끝납니다.

## 내 컴퓨터에서 확인하기

저장소 루트에서 실행합니다. API 키가 필요 없고 외부로 아무것도 보내지 않습니다.

```bash
python -m pip install -r backend/requirements.txt
```

```bash
python -m unittest discover -s backend -t .
```

`--mock`은 항상 같은 코드를 돌려주는 시험용 서버를 이 컴퓨터에서만 엽니다.

```bash
python -m backend --mock
```

## 규격

| 요청 | 보내는 값 | 받는 값 |
|---|---|---|
| `POST /v1/session` | `install`(무작위 UUID), `integrity`(Play Integrity 토큰) | `token`, `expires_in`(15분) |
| `POST /v1/route` | `question`(1~200자), `Authorization: Bearer` | `intent`, `service`, `period` |

오류는 `{"code": …}`만 돌려줍니다. `401 session`은 세션 만료, `429 daily_limit`은 하루 횟수 초과, `422 invalid`는 받을 수 없는 문장, `503 unavailable`은 비용 상한이나 모델 장애입니다.

## 저장하는 것

SQLite 파일 하나에 두 가지만 저장합니다. 질문, IP 주소, 설치 UUID 원문은 저장하거나 로그에 남기지 않습니다.

- 설치별 오늘의 횟수: 설치 UUID를 되돌릴 수 없게 바꾼 값과 횟수. 다음 날 첫 요청 때 지웁니다.
- 월별 사용 비용

앞에 프록시나 호스팅 서비스를 두면 그쪽의 접속 기록도 확인해야 합니다.

## 설정

| 환경 변수 | 뜻 |
|---|---|
| `LEAP_MODELS` | 쓸 모델의 순서. 예: `luna,haiku` |
| `LEAP_ZERO_RETENTION` | 무보관 승인을 **확인한** 모델. 여기에 없으면 시작하지 않습니다. |
| `LEAP_MONTHLY_USD` | 월 비용 상한 |
| `LEAP_SESSION_SECRET` | 32바이트 이상의 무작위 값 |
| `LEAP_DATABASE` | 횟수와 비용을 저장할 파일 |
| `OPENAI_API_KEY`, `ANTHROPIC_API_KEY` | 고른 모델의 키. 저장소나 앱에 넣지 않습니다. |
