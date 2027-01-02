#!/bin/sh
# compose.yaml을 고치지 않고 그대로 띄워 잠금, 주소, 멈췄을 때의 기록을 본다. 저장소 루트에서 docker build -f deploy/Dockerfile -t leap-server . 을 먼저 한다.
# 키와 비밀 값은 여기서 지어내고 AI 회사와 Google에는 아무것도 보내지 않는다.
# 끝나면 볼륨까지 지우므로 진짜와 다른 프로젝트 이름으로 띄우고, 진짜 설정이나 진짜 서버가 있는 컴퓨터에서는 돌지 않는다.
set -eu
cd "$(dirname "$0")"
for file in .env server.env google.json; do [ ! -e "$file" ] || { echo "$file 파일이 있어 멈춥니다." >&2; exit 1; }; done
real=$(docker ps -aq --filter label=com.docker.compose.project=leap && docker volume ls -q --filter name='^leap_')
[ -z "$real" ] || { echo '이 컴퓨터에 진짜 서버의 컨테이너나 비용 파일이 있어 멈춥니다.' >&2; exit 1; }
# compose.yaml의 이름보다 이 값이 먼저다.
export LEAP_DOMAIN=localhost COMPOSE_PROJECT_NAME=leap-test
trap 'docker compose down -v -t 1 > /dev/null 2>&1; docker rmi leap-test-server > /dev/null 2>&1; rm -f server.env google.json' EXIT
docker tag leap-server leap-test-server

docker run --rm --entrypoint python leap-server -c '
import json
from cryptography.hazmat.primitives import serialization as s
from cryptography.hazmat.primitives.asymmetric import rsa
key = rsa.generate_private_key(65537, 2048).private_bytes(s.Encoding.PEM, s.PrivateFormat.PKCS8, s.NoEncryption()).decode()
print(json.dumps({"type": "service_account", "project_id": "made-up", "private_key_id": "0", "private_key": key, "client_id": "0",
                  "client_email": "made-up@example.iam.gserviceaccount.com", "token_uri": "https://oauth2.googleapis.com/token"}))' > google.json
cat > server.env << END
LEAP_MODELS=luna
LEAP_ZERO_RETENTION=luna,sol
LEAP_MONTHLY_USD=1
LEAP_SESSION_SECRET=$(openssl rand -hex 32)
LEAP_PACKAGE=io.github.xkg4real.leap
LEAP_CERTIFICATE=$(openssl rand -hex 32)
LEAP_LEGAL_REVIEW=done
OPENAI_API_KEY=sk-synthetic-$(openssl rand -hex 24)
LEAP_AGENT_MODELS=luna
LEAP_AGENT_MONTHLY_USD=1
LEAP_STATE_SECRET=$(openssl rand -hex 32)
END

fail() { echo "::error::$1" >&2; docker compose logs --tail 40 >&2; exit 1; }
is() { [ "$2" = "$3" ] || fail "$1: $2 (바란 값 $3)"; }
ask() { curl -sk -m 10 -o /dev/null -w '%{http_code}' "$@"; }
post() { ask -A LEAPMARK -H 'Content-Type: application/json' -d '{}' "https://localhost$1"; }

docker compose up -d --wait --wait-timeout 90 2> /dev/null || fail '시작하지 못함'
is '세션' "$(post /v1/session)" 422
is '비서' "$(post /v1/agent)" 401
is '다른 주소' "$(post /health)" 404
is 'GET' "$(ask https://localhost/v1/session)" 404
is '암호화하지 않은 연결' "$(ask http://localhost/v1/session)" 308
is 'HTTP 판' "$(curl -sk --http2 -o /dev/null -w '%{http_version}' https://localhost/)" 1.1

for one in server web; do
  id=$(docker compose ps -q $one)
  is "$one 잠금" "$(docker inspect -f '{{.HostConfig.ReadonlyRootfs}} {{.HostConfig.CapDrop}} {{.HostConfig.SecurityOpt}} {{.HostConfig.RestartPolicy.Name}} {{.HostConfig.PidsLimit}}' "$id")" \
    'true [ALL] [no-new-privileges:true] unless-stopped 128'
  is "$one 메모리와 스왑" "$(docker inspect -f '{{.HostConfig.Memory}} {{.HostConfig.MemorySwap}}' "$id")" '536870912 536870912'
done
is 'server의 사용자' "$(docker compose exec -T server id -u)" 10001
docker compose logs --no-log-prefix server | grep -q 'Uvicorn running' || fail 'journald에서 server의 기록을 읽지 못함'

# 세션 없는 연결 700개가 요청을 쏟아도 server가 받을 수 있는 만큼만 넘어간다. 넘치면 server는 누구의 요청이든 503으로 돌려보낸다.
flood=$(docker run --rm --network host --entrypoint python leap-server -c '
import asyncio, ssl
trust, seen = ssl._create_unverified_context(), set()
async def guest(path):
    read, write = await asyncio.open_connection("localhost", 443, ssl=trust)
    for _ in range(5):
        write.write(f"POST {path} HTTP/1.1\r\nHost: localhost\r\nContent-Length: 2\r\n\r\n{{}}".encode())
        head = (await read.readuntil(b"\r\n\r\n")).lower()
        await read.readexactly(int(head.split(b"content-length: ")[1].split(b"\r\n")[0]))
        seen.add(head[9:12].decode())
    write.close()
async def main():
    await asyncio.gather(*map(guest, ("/v1/session", "/v1/agent") * 350))
asyncio.run(main())
print(*sorted(seen))')
is '연결 700개' "$flood" '401 422'

docker compose stop server 2> /dev/null
is '멈춘 동안' "$(post /v1/agent)" 502
is '멈춘 동안' "$(post /v1/session)" 502
sleep 1
log=$(docker compose logs --no-log-prefix web)
is '502의 기록' "$(printf '%s\n' "$log" | grep -c '"status":502')" 2
gateway=$(docker network inspect -f '{{(index .IPAM.Config 0).Gateway}}' leap-test_default)
if printf '%s\n' "$log" | grep -E "remote_ip|client_ip|LEAPMARK|$gateway"; then fail 'Caddy의 기록에 이용자의 주소나 머리글이 있음'; fi

docker compose up -d --wait --wait-timeout 90 2> /dev/null || fail '다시 켜지 못함'
is '다시 켠 뒤' "$(post /v1/session)" 422
echo '배포 설정 시험을 모두 통과했습니다.'
