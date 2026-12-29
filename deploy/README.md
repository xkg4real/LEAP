# 서버 배포 안내

[질문 해석과 비서 서버](../backend/README.md)를 인터넷에 여는 절차입니다. **아직 실행하지 마세요.** [출시 조건](../docs/ai-gate.md#출시-조건)을 모두 갖춘 뒤에만 진행합니다. 조건이 하나라도 빠지면 서버는 빠진 항목을 알리고 시작하지 않습니다.

## 무엇을 띄우나요

```mermaid
flowchart LR
  A[휴대폰] -- HTTPS --> B[web: Caddy]
  B --> C[server: 질문 해석, 비서]
  C --> D[AI 회사]
  C --> E[Google Play 정상 앱 확인]
  C --> F[(limits: 횟수와 비용)]
```

- **web**은 HTTPS 인증서를 자동으로 받고 `/v1/session`, `/v1/route`와 `/v1/agent`만 넘깁니다. 접속 기록을 남기지 않습니다. 요청은 24KB까지, 비서는 256KB까지 받습니다.
- **server**는 밖에서 바로 접속할 수 없습니다. 문장과 비서의 대화를 저장하지 않습니다.
- **limits**는 하루 횟수, 비용, 비서의 걸음 수를 세는 파일입니다. 이 파일이 사라지면 비용 상한도 0부터 다시 셉니다. 재시작할 때 디스크를 비우는 서비스에는 올리지 마세요.

서버는 **한 대만** 띄웁니다. 두 대가 각자 파일을 가지면 상한이 두 배가 됩니다.

## 준비할 것

1. 도메인과 리눅스 서버 한 대(메모리 1GB 이상). 80번과 443번 포트만 엽니다. 국내에 있는 서버를 쓰면 국외 이전 대상이 하나 줄어듭니다.
2. Google Cloud 프로젝트에서 **Play Integrity API**를 켜고, Play Console의 **앱 무결성**에서 그 프로젝트를 연결합니다.
3. 그 프로젝트에 서비스 계정을 만들고 키 파일을 받습니다. 프로젝트 소유자 같은 넓은 권한을 주지 않습니다.
4. AI 회사의 조직 계정에서 무보관 승인을 받고, 이 서버만 쓰는 키를 만듭니다. 회사 콘솔에도 월 한도를 겁니다.

## 실행

서버에서 저장소를 받은 뒤 `deploy` 폴더에서 진행합니다.

1. 설정 파일을 만들고 값을 채웁니다. 키는 이 파일에만 적고 채팅이나 저장소에 올리지 않습니다.

   ```bash
   cp server.env.example server.env && chmod 600 server.env
   ```

2. 서비스 계정 키를 `google.json`으로 저장하고 컨테이너 사용자만 읽게 합니다.

   ```bash
   sudo chown 10001 google.json && sudo chmod 400 google.json
   ```

3. 도메인을 넣고 시작합니다.

   ```bash
   LEAP_DOMAIN=도메인 docker compose up -d --build
   ```

4. 시작하지 않으면 이유를 봅니다.

   ```bash
   LEAP_DOMAIN=도메인 docker compose logs server
   ```

비서는 `server.env`의 `LEAP_AGENT_MODELS`, `LEAP_AGENT_MONTHLY_USD`, `LEAP_STATE_SECRET`을 모두 채워야 열립니다. 셋을 모두 비우면 질문 해석만 합니다. 모두의 하루 비용은 월 상한의 10분의 1까지이고 `LEAP_AGENT_DAILY_USD`로 바꿉니다. 쓰는 모델마다 무보관 승인이 따로 필요하고, 빠지면 서버가 이름을 알려 주고 시작하지 않습니다.

앱은 이 주소, 프로젝트 번호와 AI 회사의 이름을 넣어 빌드합니다. 셋 다 공개되는 값이며 키가 아닙니다. 1.0 처리방침에 빈칸이 있으면 빌드가 실패합니다.

`leap.provider`에는 `LEAP_MODELS`와 `LEAP_AGENT_MODELS`가 쓰는 회사를 모두 적습니다. 둘이면 `-Pleap.provider="OpenAI, Anthropic"`처럼 적습니다. 앱의 동의 화면에 그대로 나오므로, 빠진 회사가 있으면 동의받지 않은 곳에 기록을 보내게 됩니다. 서버에 회사를 더할 때는 앱을 먼저 새로 내고, 이용자가 다시 동의한 뒤에 켭니다.

```bash
./gradlew :androidApp:assembleOnline -Pleap.server=https://도메인 -Pleap.project=프로젝트번호 -Pleap.provider=OpenAI
```

지금의 `online` 빌드는 시험용 키로 서명하고 앱 이름이 `io.github.xkg4real.leap.online`입니다. Play에 올릴 때 정식 이름과 서명으로 바꾸고, `LEAP_PACKAGE`와 `LEAP_CERTIFICATE`도 같은 값으로 맞춥니다.

## 켜 둔 동안 볼 것

- `session refused reason=certificate`가 계속 나오면 공격이 아니라 `LEAP_CERTIFICATE`를 잘못 적었을 가능성이 큽니다. Play가 다시 서명하는 **앱 서명 키**의 지문이어야 합니다.
- `session unavailable`은 Google 장애, 하루 사용량 초과나 서비스 계정 문제입니다. Play Integrity의 기본 한도는 하루 10,000번입니다. 이용자가 늘기 전에 증설을 신청하세요.
- `monthly cap reached`가 나오면 그 달에는 외부 해석이 멈추고 앱은 원래 답만 보여 줍니다. `agent monthly cap reached`는 비서의 월 상한입니다.
- `agent daily cap of everyone reached`가 나오면 그날 모두의 비서가 멈추고 한국 시각 자정에 다시 열립니다. 이용자 수에 맞지 않게 자주 나오면 앱을 거듭 새로 깔아 쓰는 사람이 있는지 보세요.
- `agent failed`가 이어지면 뒤의 `reason`을 봅니다. `HTTP 401`은 키, `insufficient_quota`는 크레딧 문제입니다.

## 멈추기와 되돌리기

문제가 생기면 server를 끄면 됩니다. 앱은 휴대폰에서 계속 답합니다. 앱을 다시 배포할 필요가 없습니다.

```bash
LEAP_DOMAIN=도메인 docker compose stop server
```

AI 키가 새어 나갔다면 회사 콘솔에서 먼저 폐기하세요. `LEAP_SESSION_SECRET`을 바꾸면 발급한 세션이 모두 끊기고, 그날의 설치별 횟수도 새로 셉니다. `LEAP_STATE_SECRET`을 바꾸면 그때 하던 비서의 대화만 끊깁니다.

새 앱을 내면서 지침이나 도구가 바뀌었으면, 이미 나간 앱이 쓰는 `ml/agent.<판>.json`이 이미지에 있는지 확인하고 서버를 먼저 올립니다. 없으면 옛 앱의 비서가 멈춥니다.

## 확인한 것과 확인하지 못한 것

2026-12-24에 이미지와 같은 파일만 모아 서버를 실행했고, Caddy 설정을 실제 Caddy로 띄워 허용한 주소만 통과하는지 확인했습니다. Docker 이미지 만들기는 CI에 넣었지만 아직 실행 결과가 없습니다. 실제 도메인의 인증서 발급, Google의 실제 확인 값, AI 회사 호출은 시험하지 않았습니다.
