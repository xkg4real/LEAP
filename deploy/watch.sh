#!/bin/sh
# 서버를 5분마다 살피고 이상하면 알린다. 건수와 비용만 보내고 문장, 주소, 이용자 번호는 보내지 않는다. 까는 방법은 README.md의 ‘감시’에 있다.
#   watch.sh            한 번 살피기 (root의 cron)
#   watch.sh --test     시험 알림 보내기
#   watch.sh --restore  limits.db가 사라졌을 때 백업한 비용을 되살리기
umask 077
cd "$(dirname "$0")" || exit 1
. ./.env      # LEAP_DOMAIN
. ./watch.env # ALERT_URL, DAY_USD, MONTH_USD
kept=${KEPT:-/var/lib/leap}
spend=$kept/spend.json
mkdir -p "$kept" || exit 1

send() { curl -fsS -m 10 --data "LEAP: $1" "$ALERT_URL" > /dev/null; }

# 이름, 같은 알림을 다시 보내기까지의 분, 글. 보내지 못하면 다음 번에 다시 보낸다.
say() {
  [ -n "$(find "$kept/said-$1" -mmin "-$2" 2> /dev/null)" ] && return
  send "$3" && touch "$kept/said-$1"
}

inside() { docker compose exec -T server python -c "$1"; }

case ${1:-} in
--test)
  send '시험 알림'
  exit ;;
--restore)
  inside '
import json, sqlite3, sys
db = sqlite3.connect("/data/limits.db", timeout=10)
db.executemany("INSERT INTO spend (month, micros) VALUES (?, ?) ON CONFLICT (month) DO UPDATE SET micros = max(micros, excluded.micros)", json.load(sys.stdin).items())
db.commit()
for month, micros in db.execute("SELECT month, micros FROM spend ORDER BY month"):
    print(month, micros / 1e6)' < "$spend"
  exit ;;
esac

# 세션을 여는 주소에 빈 요청을 보낸다. Google에 묻기 전에 422로 끝난다.
code=$(curl -s -m 10 -o /dev/null -w '%{http_code}' -H 'Content-Type: application/json' -d '{}' "https://$LEAP_DOMAIN/v1/session")
if [ "$code" = 422 ]; then rm -f "$kept/said-down"; else say down 60 "서버가 답하지 않음 (HTTP $code)"; fi

log=$(docker compose logs --no-log-prefix --since 6m server 2>&1)
# 찾을 줄, 알릴 건수, 이름, 글. 서버가 묶어 적은 줄은 n=의 수를 더한다.
check() {
  n=$(printf '%s\n' "$log" | awk -v want="$1" '$0 ~ want { sum += match($0, / n=[0-9]+$/) ? substr($0, RSTART + 3) : 1 } END { print sum + 0 }')
  [ "$n" -lt "$2" ] || say "$3" 360 "$4 (6분 동안 $n번)"
}
check '^(agent|route) failed .*(HTTP 40[123]|insufficient_quota)' 1 key 'AI 회사가 키나 크레딧을 거절함'
check '^(agent|route) failed ' 20 failed 'AI 회사를 부르지 못함'
check 'cap .*reached' 1 cap '비용 상한에 걸림'
check '^session refused ' 30 refused '정상 앱으로 확인되지 않음'
check '^session unavailable( reason=busy)?( n=|$)' 20 google 'Google에 확인하지 못함'
check '^session unavailable reason=limit' 1 limit '서버가 정한 정상 앱 확인 횟수에 걸림'

# 오늘 비서에 쓴 돈, 이번 달에 쓴 돈, 백업보다 줄었는지를 첫 줄에, 백업할 비용을 둘째 줄에 적는다.
[ -s "$spend" ] || echo '{}' > "$spend"
now=$(inside '
import json, sqlite3, sys, time
old, db = json.load(sys.stdin), sqlite3.connect("file:/data/limits.db?mode=ro", uri=True, timeout=10)
day = time.strftime("%Y-%m-%d", time.gmtime(time.time() + 9 * 3600))
spend = dict(db.execute("SELECT month, micros FROM spend"))
today = db.execute("SELECT COALESCE(SUM(micros), 0) FROM days WHERE day = ?", (day,)).fetchone()[0]
lost = any(micros - spend.get(month, 0) > 1_000_000 for month, micros in old.items())
print(today / 1e6, sum(micros for month, micros in spend.items() if month.startswith(day[:7])) / 1e6, int(lost))
print(json.dumps(spend))' < "$spend") || {
  # 서버가 답하지 않는 것은 위에서 알렸다.
  [ "$code" != 422 ] || say spend 60 '비용을 읽지 못함. 비용 알림이 멈춰 있음'
  exit 0
}
read -r day month lost << END
$now
END
over() { awk "BEGIN { exit !($1 >= $2) }"; }
over "$day" "$DAY_USD" && say day 720 "오늘 비서 비용 \$$day"
over "$month" "$MONTH_USD" && say month 1440 "이번 달 비용 \$$month"
if [ "$lost" = 1 ]; then
  say lost 60 "비용을 센 파일이 전보다 줄었음. README의 ‘비용 숫자 되살리기’를 볼 것"
else
  printf '%s\n' "$now" | sed 1d > "$spend.new" && mv "$spend.new" "$spend"
fi
