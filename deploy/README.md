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

- **web**은 HTTPS 인증서를 자동으로 받고 `/v1/session`, `/v1/route`와 `/v1/agent`만 넘깁니다. 요청은 24KB까지, 비서는 256KB까지 받습니다. 접속 기록을 남기지 않고, 오류를 적을 때도 IP 주소와 머리글을 지웁니다. 머리글을 10초, 본문을 15초 안에 다 보내지 않으면 끊습니다. server로는 연결을 200개까지만 열고(세션과 질문 해석 100개, 비서 100개), 넘는 요청은 온 차례대로 기다리게 합니다. server가 500개부터 누구의 요청이든 503으로 돌려보내기 때문입니다.
- **server**는 밖에서 바로 접속할 수 없습니다. 문장과 비서의 대화를 저장하지 않습니다.
- **limits**는 하루 횟수, 비용, 비서의 걸음 수를 세는 파일입니다. 이 파일이 사라지면 비용 상한도 0부터 다시 셉니다. `docker compose down -v`는 이 파일을 지우므로 쓰지 않습니다. 재시작할 때 디스크를 비우는 서비스에도 올리지 마세요.

서버는 **한 대만** 띄웁니다. 두 대가 각자 파일을 가지면 상한이 두 배가 됩니다.

## 준비할 것

1. 도메인과 리눅스 서버 한 대(우분투, 메모리 2GB 이상). 두 컨테이너가 쓸 수 있는 메모리를 합치면 1GB입니다. 국내에 있는 서버를 쓰면 국외 이전 대상이 하나 줄어듭니다.
2. Google Cloud 프로젝트에서 **Play Integrity API**를 켜고, Play Console의 **앱 무결성**에서 그 프로젝트를 연결합니다.
3. 그 프로젝트에 서비스 계정을 만들고 키 파일을 받습니다. 프로젝트 소유자 같은 넓은 권한을 주지 않습니다.
4. AI 회사의 조직 계정에서 무보관 승인을 받고, LEAP만 쓰는 프로젝트에 이 서버만 쓰는 키를 만듭니다. 관리자 키는 쓰지 않습니다. 콘솔에서 아래도 켭니다. 키가 새면 훔친 사람은 LEAP의 상한을 거치지 않으므로 콘솔의 설정만 남습니다.
   - 월 한도와 비용 알림. 한도가 실제로 막는지, 알리기만 하는지 확인합니다. 확실히 막으려면 선불 크레딧의 자동 충전을 끕니다.
   - 할 수 있으면 필요한 기능만 되는 키와, 이 서버의 IP 주소에서만 되는 키

## 서버 잠그기

이 서버의 root나 docker 권한은 모든 비밀 값을 읽는 권한과 같습니다.

1. **방화벽.** 서버 회사의 방화벽에서 80번과 443번(TCP)만 모두에게 열고, 22번은 내 IP에서만 엽니다. 컨테이너가 연 포트는 서버 안의 `ufw`를 지나칠 수 있어 `ufw`만 믿지 않습니다. 서버 회사의 DDoS 방어도 켭니다.
2. **접속.** 내 계정을 만들고 SSH 키로만 들어갑니다. 계정을 `docker` 그룹에 넣지 않고 `sudo`로 씁니다. 먼저 적힌 설정이 이기므로 파일 이름을 `00-`으로 시작합니다.

   ```
   # /etc/ssh/sshd_config.d/00-leap.conf
   PasswordAuthentication no
   KbdInteractiveAuthentication no
   PermitRootLogin no
   AllowUsers 내계정
   ```

   ```bash
   sudo sshd -t && sudo systemctl reload ssh && sudo sshd -T | grep -E '^(passwordauthentication|permitrootlogin|allowusers)'
   ```

   지금 창을 닫지 말고 새 창으로 들어가 봅니다.
3. **보안 업데이트.** `sudo timedatectl set-timezone Asia/Seoul`로 시간대를 맞춘 뒤, `sudo apt install unattended-upgrades`로 받고 새벽에 다시 켜게 합니다. Docker를 Docker 회사의 저장소에서 깔았으면 여기에 들어가지 않을 수 있어 한 달에 한 번 직접 올립니다.

   ```
   # /etc/apt/apt.conf.d/52leap
   Unattended-Upgrade::Automatic-Reboot "true";
   Unattended-Upgrade::Automatic-Reboot-Time "04:30";
   ```

4. **로그 30일.** 서버의 기록은 journald에 두고 30일 뒤 지웁니다. 문장, 주소, 설치 번호는 들어 있지 않습니다. 폴더가 없을 수 있어 먼저 만듭니다.

   ```bash
   sudo mkdir -p /etc/systemd/journald.conf.d
   ```

   ```
   # /etc/systemd/journald.conf.d/leap.conf
   [Journal]
   Storage=persistent
   MaxRetentionSec=30day
   MaxFileSec=1day
   SystemMaxUse=1G
   ```

   ```bash
   sudo systemctl restart systemd-journald && systemd-analyze cat-config systemd/journald.conf | grep ^MaxRetentionSec
   ```

   `MaxRetentionSec=30day`가 나와야 합니다. 나오지 않으면 30일이 지나도 지워지지 않습니다.

5. **저장소.** 읽기 전용 배포 키(Deploy key)로 받습니다. 개인 토큰이나 `gh` 로그인을 서버에 두지 않습니다.
6. **계정.** 서버 회사, GitHub, AI 회사, Google, 도메인 회사에 모두 2단계 인증을 켭니다.

## 실행

CI가 통과한 커밋을 `/opt/leap`에 받은 뒤 `/opt/leap/deploy`에서 진행합니다. 비밀 값은 이 폴더에만 적고 채팅이나 저장소에 올리지 않습니다. `docker compose config`와 `docker inspect`의 출력에는 키가 그대로 나오므로 남에게 보이지 않습니다. 설정을 볼 때는 `docker compose config -q`를 씁니다.

1. 도메인을 적습니다.

   ```bash
   echo LEAP_DOMAIN=도메인 | sudo tee .env
   ```

2. 설정 파일을 만들고 값을 채웁니다.

   ```bash
   sudo cp server.env.example server.env && sudo chmod 600 server.env
   ```

3. 서비스 계정 키를 `google.json`으로 저장하고 컨테이너 사용자만 읽게 합니다.

   ```bash
   sudo chown 10001 google.json && sudo chmod 400 google.json
   ```

4. 시작합니다.

   ```bash
   sudo docker compose up -d --build
   ```

5. 시작하지 않으면 이유를 봅니다.

   ```bash
   sudo docker compose logs server
   ```

6. `sudo reboot` 뒤에 `sudo docker compose ps`로 server와 web이 모두 Up인지 봅니다.
7. 앱으로 한 번 묻고 [키 바꾸기](#키-바꾸기)의 4번처럼 회사마다 답하는지 봅니다.
8. [감시](#감시)를 켭니다.

비서는 `server.env`의 `LEAP_AGENT_MODELS`, `LEAP_AGENT_MONTHLY_USD`, `LEAP_STATE_SECRET`을 모두 채워야 열립니다. 셋을 모두 비우면 질문 해석만 하고, `LEAP_MODELS`를 비우면 비서만 엽니다. 모두의 하루 비용은 월 상한의 10분의 1까지이고 `LEAP_AGENT_DAILY_USD`로 바꿉니다. 그 가운데 처음 온 지 7일이 안 된 설치들이 쓸 수 있는 몫은 `LEAP_AGENT_FRESH_SHARE`이고 비우면 절반입니다. **공개한 첫 7일은 모두가 새 설치이므로 `LEAP_AGENT_FRESH_SHARE=1`로 둡니다.** 그러지 않으면 하루 비용의 절반에서 모두의 비서가 멈춥니다. 8일째에 이 값을 비우고 server를 [다시 만듭니다](#키-바꾸기). 쓰는 모델마다 무보관 승인이 따로 필요하고, 빠지면 서버가 이름을 알려 주고 시작하지 않습니다.

### 앱 만들기

앱은 이 주소, 프로젝트 번호와 AI 회사의 이름을 넣어 빌드합니다. 셋 다 공개되는 값이며 키가 아닙니다. 1.0 처리방침에 빈칸이 있으면 빌드가 실패합니다.

`leap.provider`에는 `LEAP_MODELS`와 `LEAP_AGENT_MODELS`가 쓰는 회사를 모두 적습니다. 둘이면 `"-Pleap.provider=OpenAI, Anthropic"`처럼 적습니다. 앱의 동의 화면에 그대로 나오므로, 빠진 회사가 있으면 동의받지 않은 곳에 기록을 보내게 됩니다. 서버에 회사를 더할 때는 앱을 먼저 새로 내고, 이용자가 다시 동의한 뒤에 켭니다.

내 컴퓨터의 PowerShell에서 [업로드 키의 네 값](../docs/release.md#2-올릴-파일-만들기)을 먼저 넣고, 같은 창에서 Play에 올릴 묶음을 만듭니다. `LEAP_UPLOAD_KEYSTORE`가 없으면 빌드가 실패합니다.

```powershell
.\gradlew.bat :androidApp:bundleOnline "-Pleap.server=https://도메인" "-Pleap.project=프로젝트번호" "-Pleap.provider=OpenAI"
```

만들어진 파일은 `androidApp\build\outputs\bundle\online\androidApp-online.aab`입니다. 서버 주소를 넣으면 앱의 식별자가 `io.github.xkg4real.leap`이고 업로드 키로 서명합니다. `LEAP_PACKAGE`에는 이 식별자를, `LEAP_CERTIFICATE`에는 업로드 키가 아니라 Play의 **앱 서명 키** 지문을 넣습니다.

## 감시

[watch.sh](watch.sh)가 5분마다 서버를 살피고 이상하면 휴대폰으로 알립니다. 건수와 비용만 보내고 문장, 주소, 이용자 번호는 보내지 않습니다.

```bash
sudo cp watch.env.example watch.env && sudo chmod 600 watch.env
```

`watch.env`를 채운 뒤 시험 알림이 휴대폰에 오는지 봅니다.

```bash
sudo ./watch.sh --test
```

```bash
echo '*/5 * * * * root /opt/leap/deploy/watch.sh' | sudo tee /etc/cron.d/leap
```

| 알리는 때 (6분 동안) | 뜻 |
|---|---|
| 빈 요청에 422가 오지 않음 | server나 web이 멈췄거나 인증서가 잘못됨 |
| AI 회사가 401, 402, 403이나 크레딧 부족을 1번이라도 답함 | 키가 폐기됐거나 돈이 없음 |
| AI 회사를 20번 이상 부르지 못함 | 회사의 장애나 분당 한도 |
| 비용 상한에 1번이라도 걸림 | 그날이나 그달에 비서나 질문 해석이 멈춤 |
| 정상 앱 확인 거절 30번, Google 확인 실패 20번 | 공격이거나 `LEAP_CERTIFICATE`를 잘못 적음, Google의 장애 |
| 서버가 정한 정상 앱 확인 횟수에 1번이라도 걸림 | 가짜 요청이 쏟아지거나 새 이용자가 한꺼번에 옴. 새로 깐 이용자는 비서를 쓰지 못함. [로그에서 볼 말](#로그에서-볼-말) |
| 오늘 비용이나 이번 달 비용이 `watch.env`의 값을 넘음 | 평소보다 많이 쓰는 중 |
| 비용을 센 파일이 전보다 줄었음 | [비용 숫자 되살리기](#비용-숫자-되살리기) |
| 서버는 답하는데 비용을 읽지 못함 | 비용 알림이 모두 멈춤. `sudo ./watch.sh`를 돌리면 까닭이 나옴. `/var/lib/leap/spend.json`이 깨진 것이면 지움. 다음 번에 새로 만듦 |

서버 컴퓨터가 통째로 멈추면 이 스크립트도 멈춥니다. 바깥의 가동 확인 서비스 하나로 `POST /v1/session`에 `{}`를 보내 422가 오는지도 봅니다.

## 점검

숫자는 처음 값입니다. 한 달 뒤 실제 값으로 고칩니다. 본 날과 이상 여부만 적고, 로그를 채팅에 붙이지 않습니다.

### 하루에 한 번 (5분)

| 볼 것 | 명령이나 곳 | 이러면 까닭을 찾습니다 |
|---|---|---|
| 둘 다 켜져 있나 | `sudo docker compose ps` | Up이 아니거나 unhealthy |
| 몇 번 다시 켜졌나 | `sudo docker inspect -f '{{.Name}} {{.RestartCount}}' leap-server-1 leap-web-1` | 어제보다 늘었음 |
| 회사를 부르지 못한 수 | `sudo journalctl CONTAINER_TAG=leap-server --since -24h \| grep -cE '(agent\|route) failed'` | 전체 답의 5%를 넘음 |
| 거절 | 같은 로그의 `session refused` | 어제의 세 배 |
| 비용 | 두 회사의 콘솔과 `sudo cat /var/lib/leap/spend.json`(100만이 1달러) | 콘솔이 서버보다 20% 넘게 많음. 키가 밖에서 쓰이는지 의심합니다 |
| 디스크 | `df -h /` | 80%를 넘음 |

### 한 주에 한 번

- `last`와 `sudo journalctl -u ssh --since -7d`에 모르는 로그인이 있는지
- 두 AI 회사 콘솔에 모르는 키나 멤버가 있는지
- `sudo ./watch.sh --test`의 알림이 오는지, `/var/lib/leap/spend.json`이 오늘 바뀌었는지. 이 파일을 서버 밖에도 한 부 둡니다. 달과 쓴 돈만 들어 있습니다.
- Dependabot의 PR. CI가 통과하면 합칩니다. `requirements.txt`를 고친 PR은 그 브랜치에서 `sh deploy/lock.sh`를 돌려야 통과합니다.

### 한 달에 한 번 올리기

1. 저장소에서 [requirements.txt](../backend/requirements.txt)의 버전을 새 판으로 고친 뒤 `sh deploy/lock.sh`를 돌리고 PR을 만듭니다. lock.sh는 거기에 적힌 버전을 그대로 두고 딸려 오는 꾸러미만 올립니다. Dependabot은 requirements.txt만 고치고 [requirements.lock](../backend/requirements.lock)은 읽지 못합니다. Python과 Caddy 이미지의 새 버전은 Dependabot이 해시까지 바꿔 줍니다.
2. PR을 합친 뒤 CI가 통과한 커밋을 서버에서 받고 다시 만듭니다. `--force-recreate`가 없으면 고친 `Caddyfile`이 들어가지 않습니다.

   ```bash
   sudo git fetch && sudo git checkout 커밋번호
   ```

   ```bash
   sudo docker compose build && sudo docker compose up -d --force-recreate
   ```

3. `sudo docker compose ps`로 둘 다 Up인지 보고 앱으로 한 번 묻습니다. 문제가 있으면 앞의 커밋으로 같은 일을 합니다.
4. `sudo apt update && sudo apt upgrade`로 Docker까지 올립니다.

## 로그에서 볼 말

- `session refused reason=certificate`가 계속 나오면 공격이 아니라 `LEAP_CERTIFICATE`를 잘못 적었을 가능성이 큽니다. Play가 다시 서명하는 **앱 서명 키**의 지문이어야 합니다.
- `session unavailable`은 Google 장애, 하루 사용량 초과나 서비스 계정 문제입니다. Play Integrity의 기본 한도는 하루 10,000번입니다. `reason=busy`는 Google의 답이 늦어 기다리는 요청이 꽉 찬 것입니다.
- `session unavailable reason=limit`은 Google에 묻지도 않은 것입니다. 이 서버는 처음 온 설치를 모두 합쳐 1분 60번, 24시간에 6,000번까지만 묻습니다. 전에 확인한 설치는 몫이 따로 있습니다. 가짜 요청이 쏟아진 것이면 새로 깐 이용자만 막힙니다. 그치면 1분 한도는 바로, 하루 한도는 24시간 안에 풀립니다. 이용자가 늘기 전에 Google에 증설을 신청하고 [integrity.py](../backend/integrity.py)의 숫자도 함께 올립니다. Google의 한도만 늘리면 이 서버의 한도에 그대로 걸립니다.
- `monthly cap reached`가 나오면 그 달에는 외부 해석이 멈추고 앱은 원래 답만 보여 줍니다. `agent monthly cap reached`는 비서의 월 상한입니다.
- `agent daily cap of everyone reached`가 나오면 그날 모두의 비서가 멈추고 한국 시각 자정에 다시 열립니다. `agent daily cap of new installs reached`는 처음 온 지 7일이 안 된 설치만 멈춘 것입니다. 이용자 수에 맞지 않게 자주 나오면 앱을 거듭 새로 깔아 쓰는 사람이 있는지 보세요.
- `agent failed`가 이어지면 뒤의 `reason`을 봅니다. `HTTP 401`은 키, `insufficient_quota`는 크레딧 문제입니다.
- web의 기록에 `"status":502`가 있으면 server가 꺼져 있었거나 휴대폰의 연결이 도중에 끊긴 것입니다. 오류 문장에 이용자의 IP 주소가 섞여 들어와 문장은 적지 않습니다.

## 이용자 막기

AI 회사가 규정을 어긴 이용자를 알려 오면 거기에 적힌 32자 번호로 막습니다. 서버를 켜 둔 채로 `/opt/leap/deploy`에서 실행합니다. 다음 요청부터 막히고, 30일까지 막을 수 있습니다.

```bash
sudo docker compose exec server python -m backend --block 번호 --days 7
```

풀 때는 아래를 실행합니다.

```bash
sudo docker compose exec server python -m backend --unblock 번호
```

## 키 바꾸기

90일마다, 서버를 만지던 사람이 바뀔 때, 새어 나간 것 같을 때 바꿉니다. 바꾼 날과 까닭만 적고 값은 적지 않습니다. 샌 것 같으면 [유출 대응](../docs/incident.md)부터 봅니다.

- **평소**: 새 키 만들기 → `server.env` 고치기 → 다시 만들기 → 확인 → 옛 키 폐기
- **샜을 때**: 옛 키 폐기부터 합니다. 그동안 비서는 남은 회사로 답하거나 멈추고, 앱은 휴대폰에서 답합니다.

1. 회사 콘솔에서 이 서버만 쓰는 새 키를 만듭니다.
2. `sudo nano server.env`로 고칩니다. 키 하나만 적습니다. `ls -la`로 편집기가 만든 사본이 없는지 봅니다.
3. 컨테이너를 다시 만듭니다. 무엇을 바꾸든 이 명령 하나입니다. **`docker compose restart`는 새 값을 읽지 않아 옛 키로 계속 돕니다.**

   ```bash
   sudo docker compose up -d --force-recreate server
   ```

   하던 답이 끝나기를 60초까지 기다리고 그동안 새 요청을 받지 않습니다. 이용자가 적은 시간에 합니다.
4. 앱으로 한 번 묻고 로그의 `agent ok model=`이 키를 바꾼 회사인지 봅니다. `luna`는 OpenAI, `haiku`는 Anthropic입니다. `HTTP 401`이면 키가 틀렸습니다. 앞에 적힌 회사가 답하면 다음 회사는 부르지 않으므로, 둘째 회사의 키는 `agent ok`만으로 알 수 없습니다. `LEAP_AGENT_MODELS`의 순서를 잠시 바꿔 3번을 하고 물은 뒤, 순서를 되돌려 3번을 다시 합니다.
5. 콘솔에서 옛 키를 폐기하고, 마지막으로 쓰인 시각이 더 바뀌지 않는지 봅니다.

| 값 | 만드는 법 | 바꾸면 끊기는 것 |
|---|---|---|
| `OPENAI_API_KEY`, `ANTHROPIC_API_KEY` | 회사 콘솔 | 없음 |
| `google.json` | Google Cloud의 서비스 계정에서 새 키를 받고 [실행](#실행)의 3번을 다시 합니다 | 없음 |
| `LEAP_SESSION_SECRET` | `openssl rand -hex 32` | 모든 세션, 하던 비서 대화, 오늘의 설치별 횟수와 비용. 이용자 번호도 모두 바뀌어 막아 둔 이용자가 풀립니다. 모두가 처음 온 설치가 되므로 7일 동안 `LEAP_AGENT_FRESH_SHARE`를 1로 둡니다. 월 비용은 남습니다 |
| `LEAP_STATE_SECRET` | `openssl rand -hex 32` | 하던 비서 대화 |

서버가 뚫렸으면 새 서버를 만들고 넷을 모두 바꿉니다.

## 비용 숫자 되살리기

watch.sh는 달마다 쓴 돈을 `/var/lib/leap/spend.json`에 적어 둡니다. limits.db가 사라져 숫자가 1달러 넘게 줄면 이 파일을 덮어쓰지 않고 알립니다. 되살리면 두 숫자 가운데 큰 것이 남습니다. 서버를 옮길 때도 이 파일을 먼저 옮기고 되살립니다.

```bash
sudo ./watch.sh --restore
```

limits.db를 통째로 백업하지 않습니다. 다음 날 지운다고 약속한 설치별 횟수가 오래 남습니다. `server.env`와 `google.json`도 백업하지 않습니다. 잃으면 새 키를 만듭니다.

## 멈추기와 되돌리기

문제가 생기면 server를 끄면 됩니다. 앱은 휴대폰에서 계속 답합니다. 앱을 다시 배포할 필요가 없습니다. 이렇게 끈 것은 컴퓨터를 다시 켜도 꺼진 채로 있습니다.

```bash
sudo docker compose stop server
```

새 앱을 내면서 지침이나 도구가 바뀌었으면, 이미 나간 앱이 쓰는 `ml/agent.<판>.json`이 이미지에 있는지 확인하고 서버를 먼저 올립니다. 없으면 옛 앱의 비서가 멈춥니다.

## 남은 일

- **나가는 연결 묶기.** server는 인터넷 어디로든 나갈 수 있습니다. 꾸러미에 악성 코드가 들어오면 키와 지나가는 대화를 밖으로 보낼 수 있습니다. 갈 곳은 `api.anthropic.com`, `api.openai.com`, `playintegrity.googleapis.com`, `oauth2.googleapis.com` 넷뿐이므로, 이 넷만 통과시키는 프록시를 두면 막을 수 있습니다. 버전과 해시를 고정해 위험을 줄였고 프록시는 만들지 않았습니다. 그 전까지는 서버 회사의 콘솔에서 컨테이너가 내부 주소(169.254.169.254)에 닿지 못하게 하는 설정을 켭니다.
- **한 사람이 여는 연결 수.** Caddy는 연결을 4,000개쯤까지 받습니다. 그보다 많은 느린 연결이 이어지면 새 이용자가 기다립니다. 요청을 쏟는 연결이 3,000개를 넘으면 세션을 받는 데 몇 초가 걸리고, 앱이 기다리는 9초를 넘길 수도 있습니다. 세션을 받은 정상 설치 25개가 본문을 천천히 보내면 비서의 연결 100개가 차서, 그동안 다른 사람의 비서는 15초를 기다리다 실패합니다. 이 수를 늘리면 세션 없는 연결이 요청을 쏟을 때 세션을 받는 시간이 길어집니다(300개로 두니 10초를 넘었습니다). 서버 회사의 방화벽에 IP별 연결 수 제한이 있으면 켭니다. 통신사가 여러 사람에게 IP 하나를 나눠 주므로 너무 낮게 잡지 않습니다.
- **GitHub.** 저장소 설정에서 비밀 값 푸시 차단(push protection)과 Dependabot 알림을 켭니다.

## 확인한 것과 확인하지 못한 것

2026-12-30에 Docker로 이 폴더의 설정을 그대로 띄워 확인했습니다. 키는 지어낸 값이고 도메인은 `localhost`입니다.

- 잠근 꾸러미로 이미지가 만들어지고, 두 컨테이너가 읽기 전용과 권한 없는 상태로 돕니다.
- Docker를 껐다 켜면 둘 다 살아나고, `stop`으로 끈 server는 꺼진 채로 있습니다.
- server를 끄거나 연결이 도중에 끊겨도 Caddy의 기록에 IP 주소가 없습니다.
- 본문을 보내다 만 연결 3,900개가 붙어 있어도 다른 요청은 0.02초 안에 답을 받았고, 느린 연결은 15초쯤 뒤에 모두 끊겼습니다. 6,000개일 때는 8초 넘게 기다린 요청이 있었고 Caddy는 꺼지지 않았습니다.
- 세션 없는 연결 700개가 두 주소로 요청을 쏟아도 server는 503으로 돌려보내지 않았습니다. 이때 전부터 쓰던 이용자는 세션을 1.5초, 비서의 답을 1초쯤 만에 받았습니다. 3,000개일 때 세션은 4~6초 걸렸습니다. Docker 없이 같은 `Caddyfile`과 가짜 Google로 다른 시험과 함께 잰 값이라 실제 서버와는 다릅니다.
- 앱이 쓰지 않는 HTTP/2는 껐습니다. 켜 둔 때는 연결 150개로 Caddy의 메모리(512MB)가 찼습니다.

실제 서버와 도메인의 인증서 발급, SSH와 자동 업데이트 설정, 30일 뒤 로그가 지워지는 것, 휴대폰으로 오는 알림, Google의 실제 확인 값과 AI 회사 호출은 시험하지 않았습니다. 감시 스크립트는 가짜 `curl`과 실제 server로 돌려 보았습니다.
