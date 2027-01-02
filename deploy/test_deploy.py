"""배포 파일의 시험. 저장소 루트에서 python -m unittest discover -s deploy

실제 Caddy를 이 컴퓨터에서만 띄운다. LEAP_CADDY에 실행 파일을 적지 않으면 compose.yaml에 적힌 이미지를 docker로 쓴다."""
import http.client
import http.server
import importlib.util
import json
import os
import re
import secrets
import shutil
import signal
import socket
import sqlite3
import struct
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from pathlib import Path
from unittest import mock

DEPLOY = Path(__file__).resolve().parent
ROOT = DEPLOY.parent
sys.path.insert(0, str(ROOT))
from backend import integrity
from ml import vendors

# 서버와 Caddy는 127.0.0.1을 쓰고 이용자만 다른 주소를 쓴다. 그래서 기록에서 이용자의 주소만 찾을 수 있다.
CLIENT = "127.0.0.9"
MARK = "LEAPMARK"


def tool(folder: Path, name: str, text: str):
    """docker나 curl 대신 돌 가짜 명령."""
    folder.mkdir(exist_ok=True)
    path = folder / name
    path.write_text(f"#!/bin/sh\n{text}\n")
    path.chmod(0o755)


def free_port() -> int:
    with socket.create_server(("127.0.0.1", 0)) as one:
        return one.getsockname()[1]


class Upstream(http.server.BaseHTTPRequestHandler):
    """뒤의 서버. 본문의 첫 낱말대로 늦게 답하거나 답하다 끊는다."""
    protocol_version = "HTTP/1.1"
    seen = []
    # 지금 답을 기다리는 주소와, 그들이 기다리는 문.
    waiting, gate = [], threading.Event()

    def do_POST(self):
        self.seen.append((self.path, self.headers.get("X-Forwarded-For")))
        try:
            word = self.rfile.read(int(self.headers.get("Content-Length") or 0)).decode("latin1")
            if word == "late":
                time.sleep(20)
            if word == "wait":
                self.waiting.append(self.path)
                self.gate.wait(20)
            size = 20_000_000 if word == "large" else 2
            self.send_response(200)
            self.send_header("Content-Length", str(size))
            self.end_headers()
            self.wfile.write(b"o" * (1 if word == "cut" else size))
            self.close_connection = word == "cut"
        except OSError:
            self.close_connection = True

    def log_message(self, *_):
        pass


class CaddyTest(unittest.TestCase):
    image = re.search(r"image: (caddy:\S+)", (DEPLOY / "compose.yaml").read_text())[1]

    @classmethod
    def setUpClass(cls):
        if not os.environ.get("LEAP_CADDY"):
            subprocess.run(["docker", "pull", "-q", cls.image], check=True, stdout=subprocess.DEVNULL)

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)
        self.port, self.behind = free_port(), free_port()
        Upstream.seen.clear()
        Upstream.waiting.clear()
        Upstream.gate.clear()
        config = (DEPLOY / "Caddyfile").read_text()
        self.assertEqual(config.count("server:8790"), 2)
        (self.folder / "Caddyfile").write_text(config.replace("server:8790", f"127.0.0.1:{self.behind}"))
        env = {**os.environ, "LEAP_DOMAIN": f"http://:{self.port}", "XDG_DATA_HOME": folder.name, "XDG_CONFIG_HOME": folder.name}
        if binary := os.environ.get("LEAP_CADDY"):
            command = [binary, "run", "--config", str(self.folder / "Caddyfile")]
        else:
            command = ["docker", "run", "--rm", "--network", "host", "-e", "LEAP_DOMAIN", "-v", f"{folder.name}/Caddyfile:/etc/caddy/Caddyfile:ro",
                       self.image, "caddy", "run", "--config", "/etc/caddy/Caddyfile"]
        self.log = self.folder / "log"
        with self.log.open("wb") as log:
            self.caddy = subprocess.Popen(command, env=env, stdout=log, stderr=log)
        self.addCleanup(self.stop)
        for _ in range(300):
            try:
                socket.create_connection(("127.0.0.1", self.port), 1).close()
                return
            except OSError:
                time.sleep(0.1)
        self.fail(self.log.read_text())

    def stop(self) -> str:
        if self.caddy.poll() is None:
            self.caddy.send_signal(signal.SIGTERM)
            self.caddy.wait(30)
        return self.log.read_text()

    def upstream(self):
        with mock.patch.object(http.server.ThreadingHTTPServer, "request_queue_size", 512):
            server = http.server.ThreadingHTTPServer(("127.0.0.1", self.behind), Upstream)
        server.daemon_threads = True
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)

    def send(self, path: str, body: bytes, length: int | None = None, method="POST") -> socket.socket:
        link = socket.create_connection(("127.0.0.1", self.port), 40, source_address=(CLIENT, 0))
        self.addCleanup(link.close)
        link.sendall(f"{method} {path} HTTP/1.1\r\nHost: {MARK}.example\r\nUser-Agent: {MARK}\r\nAuthorization: Bearer {MARK}\r\n"
                     f"Content-Length: {len(body) if length is None else length}\r\n\r\n".encode() + body)
        return link

    def status(self, link: socket.socket) -> int:
        return int(link.recv(100).split(b" ")[1])

    def reset(self, link: socket.socket):
        """휴대폰의 연결이 갑자기 끊긴 것과 같다."""
        link.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("ii", 1, 0))
        link.close()

    def check_log(self, lines: int):
        log = self.stop()
        errors = [line for line in log.splitlines() if '"http.log.error"' in line or '"http.handlers.reverse_proxy"' in line]
        self.assertGreaterEqual(len(errors), lines, log)
        for line in log.splitlines():
            for word in (CLIENT, "remote_ip", "client_ip", "remote_port", "headers", f"Bearer {MARK}", f'["{MARK}"]'):
                self.assertNotIn(word, line)

    def test_server_down_leaves_the_error_but_not_the_address(self):
        for path in ("/v1/session", "/v1/route", "/v1/agent"):
            self.assertEqual(self.status(self.send(path, b"{}")), 502)
        self.check_log(3)
        self.assertEqual(self.log.read_text().count('"status":502'), 3)

    def test_broken_links_leave_no_address(self):
        self.upstream()
        for _ in range(20):
            link = self.send("/v1/agent", b"{", length=200_000)
            time.sleep(0.05)
            self.reset(link)
        for path in ("/v1/session", "/v1/agent"):
            link = self.send(path, b"large")
            time.sleep(0.5)
            self.reset(link)
            self.assertEqual(self.status(self.send(path, b"cut")), 200)
        time.sleep(0.5)
        self.check_log(5)

    def test_only_the_three_addresses_and_sizes_pass(self):
        self.upstream()
        for path in ("/v1/session", "/v1/route", "/v1/agent"):
            self.assertEqual(self.status(self.send(path, b"{}")), 200)
            self.assertEqual(self.status(self.send(path, b"", method="GET")), 404)
        self.assertEqual(Upstream.seen, [("/v1/session", None), ("/v1/route", None), ("/v1/agent", None)])
        for path in ("/", "/health", "/docs", "/v1/session/x"):
            self.assertEqual(self.status(self.send(path, b"{}")), 404)
        for path, most in (("/v1/session", 24_000), ("/v1/route", 24_000), ("/v1/agent", 262_144)):
            self.assertEqual(self.status(self.send(path, b"a" * most)), 200)
            self.assertEqual(self.status(self.send(path, b"a" * (most + 1))), 413)

    def test_a_crowd_waits_here_and_not_at_the_server(self):
        """서버는 연결이나 하던 일이 CONNECTIONS개가 되면 누구의 요청이든 돌려보낸다. 그만큼 가기 전에 여기서 기다리게 하고, 한쪽이 붐벼도 다른 쪽은 지나간다."""
        self.upstream()
        crowd = [self.send(path, b"wait") for path in ("/v1/session", "/v1/agent") for _ in range(130)]
        until = time.monotonic() + 10
        while len(Upstream.waiting) < 200 and time.monotonic() < until:
            time.sleep(0.05)
        time.sleep(0.5)
        count = {path: Upstream.waiting.count(path) for path in ("/v1/session", "/v1/agent")}
        self.assertEqual(count, {"/v1/session": 100, "/v1/agent": 100})
        # 연결 하나에 끝나 가는 일과 새 일이 함께 있을 수 있다.
        self.assertLess(2 * sum(count.values()), int(re.search(r"(?m)^CONNECTIONS = (\d+)", (ROOT / "backend/__main__.py").read_text())[1]))
        Upstream.gate.set()
        self.assertEqual({self.status(link) for link in crowd}, {200})
        # 붐빈 뒤에는 바로 지나간다.
        start = time.monotonic()
        for path in ("/v1/session", "/v1/agent"):
            self.assertEqual(self.status(self.send(path, b"{}")), 200)
        self.assertLess(time.monotonic() - start, 2)

    def test_slow_links_are_cut_and_slow_answers_are_not(self):
        self.upstream()
        start = time.monotonic()
        late = self.send("/v1/agent", b"late")
        head = socket.create_connection(("127.0.0.1", self.port), 40)
        self.addCleanup(head.close)
        head.sendall(b"POST /v1/session HTTP/1.1\r\nHost: x\r\nX-")
        slow = [self.send("/v1/session", b"{", length=20_000) for _ in range(50)]
        time.sleep(0.5)
        # 본문을 다 받기 전에는 서버에 닿지 않는다.
        self.assertEqual([path for path, _ in Upstream.seen], ["/v1/agent"])
        self.assertEqual(self.status(self.send("/v1/session", b"{}")), 200)
        half = self.send("/v1/agent", b"{", length=200_000)
        head.recv(1000)
        self.assertLess(time.monotonic() - start, 13)
        for link in (*slow, half):
            link.recv(100)
        self.assertTrue(14 < time.monotonic() - start < 18)
        # 회사의 답을 기다리는 시간은 본문의 제한 시간보다 길어도 된다.
        self.assertEqual(self.status(late), 200)
        self.assertGreater(time.monotonic() - start, 19)


class WatchTest(unittest.TestCase):
    """가짜 docker와 curl로 watch.sh를 돌린다. 비용은 진짜 서버의 표에서 읽는다."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.at = Path(folder.name)
        shutil.copy(DEPLOY / "watch.sh", self.at)
        (self.at / ".env").write_text("LEAP_DOMAIN=example.com\n")
        (self.at / "watch.env").write_text("ALERT_URL=https://alert.example/x\nDAY_USD=1.5\nMONTH_USD=30\n")
        self.tool("curl", f"""case "$*" in
*alert.example*) printf '%s\\n' "$*" | sed 's/.*--data //; s/ https:.*//' >> {self.at}/sent; exit $(cat {self.at}/alert) ;;
*'-d {{}} https://example.com/v1/session'*) cat {self.at}/code ;;
*) exit 9 ;; esac""")
        # 컨테이너 안에서 돌 코드를 이 컴퓨터의 파일로 돌린다.
        self.tool("docker", f"""case "$*" in
'compose logs --no-log-prefix --since 6m server') cat {self.at}/log ;;
'compose exec -T server python -c '*) for code; do :; done; exec {sys.executable} -c "$(printf '%s' "$code" | sed 's#/data/limits.db#{self.at}/limits.db#')" ;;
*) exit 9 ;; esac""")
        self.put(code="422", alert="0", log="agent ok model=luna step=1 ms=900\n")
        self.ledger()

    def tool(self, name: str, text: str):
        tool(self.at / "bin", name, text)

    def put(self, **files):
        for name, text in files.items():
            (self.at / name).write_text(text)

    def ledger(self):
        from backend.limits import Ledger
        Ledger(str(self.at / "limits.db"))._db.close()
        self.month = time.strftime("%Y-%m", time.gmtime(time.time() + 9 * 3600))

    def spend(self, route: float, agent: float, today: float = 0):
        with sqlite3.connect(self.at / "limits.db") as db:
            for name, usd in ((self.month, route), (f"{self.month} agent", agent), ("2020-01", 9)):
                db.execute("INSERT INTO spend (month, micros) VALUES (?, ?) ON CONFLICT (month) DO UPDATE SET micros = excluded.micros", (name, int(usd * 1e6)))
            day = time.strftime("%Y-%m-%d", time.gmtime(time.time() + 9 * 3600))
            db.execute("DELETE FROM days")
            for install in ("a", "b"):
                db.execute("INSERT INTO days (day, install, micros) VALUES (?, ?, ?)", (day, install, int(today * 1e6 / 2)))
        db.close()

    def watch(self, *options, ok=True) -> list[str]:
        (self.at / "sent").unlink(missing_ok=True)
        env = {"PATH": f"{self.at}/bin:{os.environ['PATH']}", "KEPT": str(self.at / "kept")}
        done = subprocess.run(["sh", str(self.at / "watch.sh"), *options], env=env, capture_output=True, text=True, timeout=60)
        self.said = done.stdout + done.stderr
        if ok:
            self.assertEqual((done.returncode, done.stderr), (0, ""))
        sent = self.at / "sent"
        return sent.read_text().splitlines() if sent.exists() else []

    def test_nothing_to_tell(self):
        self.spend(1, 2, 0.5)
        self.assertEqual(self.watch(), [])
        self.assertEqual(json.loads((self.at / "kept/spend.json").read_text()), {self.month: 1_000_000, f"{self.month} agent": 2_000_000, "2020-01": 9_000_000})
        self.assertEqual((self.at / "kept/spend.json").stat().st_mode & 0o77, 0)

    def test_each_trouble_is_told_once(self):
        self.spend(10, 25, 2)
        self.put(code="502", log="agent failed model=luna step=1 reason=HTTP 401: x\n" + "agent failed model=haiku step=2 reason=연결 끊김\n" * 19 +
                 "agent daily cap of new installs reached n=3\nsession refused reason=device n=12\nsession refused reason=format n=18\n"
                 "session unavailable n=19\nsession unavailable reason=busy n=1\n")
        self.assertEqual(self.watch(), ["LEAP: " + one for one in (
            "서버가 답하지 않음 (HTTP 502)", "AI 회사가 키나 크레딧을 거절함 (6분 동안 1번)", "AI 회사를 부르지 못함 (6분 동안 20번)", "비용 상한에 걸림 (6분 동안 3번)",
            "정상 앱으로 확인되지 않음 (6분 동안 30번)", "Google에 확인하지 못함 (6분 동안 20번)", "오늘 비서 비용 $2.0", "이번 달 비용 $35.0")])
        self.assertEqual(self.watch(), [])
        # 살아났다가 다시 멈추면 바로 알린다.
        self.put(code="422")
        self.assertEqual(self.watch(), [])
        self.put(code="000")
        self.assertEqual(self.watch(), ["LEAP: 서버가 답하지 않음 (HTTP 000)"])

    def test_a_few_refusals_are_not_told(self):
        self.put(log="session refused reason=device n=29\nsession unavailable n=19\n" + "agent failed model=luna step=1 reason=시간 초과\n" * 19)
        self.assertEqual(self.watch(), [])

    def test_the_limit_of_the_server_is_not_told_as_a_trouble_of_google(self):
        self.put(log="session unavailable reason=limit n=500\nsession unavailable n=19\n")
        self.assertEqual(self.watch(), ["LEAP: 서버가 정한 정상 앱 확인 횟수에 걸림 (6분 동안 500번)"])

    def test_costs_that_cannot_be_read_are_told(self):
        self.watch()
        (self.at / "kept/spend.json").write_text("{half")
        self.assertEqual(self.watch(ok=False), ["LEAP: 비용을 읽지 못함. 비용 알림이 멈춰 있음"])
        self.assertEqual(self.watch(ok=False), [])
        # README대로 깨진 파일을 지우면 새로 만든다.
        (self.at / "kept/spend.json").unlink()
        self.spend(1, 2)
        self.assertEqual(self.watch(), [])
        self.assertEqual(json.loads((self.at / "kept/spend.json").read_text())[self.month], 1_000_000)
        # 서버가 멈춘 것은 한 번만 알린다.
        (self.at / "kept/said-spend").unlink()
        self.tool("docker", "exit 1")
        self.put(code="502")
        self.assertEqual(self.watch(ok=False), ["LEAP: 서버가 답하지 않음 (HTTP 502)"])

    def test_an_alert_that_failed_is_sent_again(self):
        self.put(code="502", alert="22")
        self.assertEqual(self.watch(ok=False), self.watch(ok=False))
        self.put(alert="0")
        self.assertEqual(self.watch(), ["LEAP: 서버가 답하지 않음 (HTTP 502)"])
        self.assertEqual(self.watch("--test"), ["LEAP: 시험 알림"])

    def test_a_lost_file_is_told_and_restored(self):
        self.spend(3, 20)
        self.watch()
        (self.at / "limits.db").unlink()
        self.ledger()
        self.assertIn("전보다 줄었음", self.watch()[0])
        self.watch("--restore")
        self.assertIn(f"{self.month} agent 20.0", self.said)
        # 되살린 뒤에 더 쓴 돈은 백업보다 크므로 그대로 둔다.
        self.spend(3, 21)
        self.watch("--restore")
        self.assertIn(f"{self.month} agent 21.0", self.said)
        (self.at / "kept/said-lost").unlink()
        self.assertEqual(self.watch(), [])

    def test_a_stopped_server_does_not_spoil_the_backup(self):
        self.spend(3, 20)
        self.watch()
        kept = (self.at / "kept/spend.json").read_text()
        self.tool("docker", "exit 1")
        self.watch(ok=False)
        self.assertEqual((self.at / "kept/spend.json").read_text(), kept)


class StackTest(unittest.TestCase):
    """가짜 docker와 curl로 test_stack.sh를 돌린다. 진짜로 띄우는 일은 CI가 한다."""

    def stack(self, containers="", volumes="") -> tuple[subprocess.CompletedProcess, list[str]]:
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        at = Path(folder.name)
        shutil.copy(DEPLOY / "test_stack.sh", at)
        # 스왑이 켜진 컨테이너. Go의 eq a b c는 b와 c 가운데 하나만 같아도 참이다.
        tool(at / "bin", "docker", f"""echo "${{COMPOSE_PROJECT_NAME:-leap}} $*" >> {at}/calls
case "$*" in
'ps '*) printf '{containers}' ;;
'volume ls '*) printf '{volumes}' ;;
'inspect -f {{{{eq '*) echo true ;;
'inspect '*MemorySwap*) echo '536870912 1073741824' ;;
'inspect '*) echo 'true [ALL] [no-new-privileges:true] unless-stopped 128' ;;
esac""")
        tool(at / "bin", "curl", """case "$*" in
*--http2*) printf 1.1 ;;
*'-d {} https://localhost/v1/session') printf 422 ;;
*'-d {} https://localhost/v1/agent') printf 401 ;;
*http://*) printf 308 ;;
*) printf 404 ;;
esac""")
        done = subprocess.run(["sh", str(at / "test_stack.sh")], env={"PATH": f"{at}/bin:{os.environ['PATH']}"}, capture_output=True, text=True, timeout=60)
        self.assertEqual({one.name for one in at.iterdir()}, {"test_stack.sh", "bin", "calls"}, "지어낸 키를 남겼습니다.")
        return done, (at / "calls").read_text().splitlines()

    def test_it_stops_next_to_the_real_server(self):
        for real in ({"containers": "0123456789ab"}, {"volumes": "leap_limits"}):
            done, calls = self.stack(**real)
            self.assertEqual(done.returncode, 1)
            self.assertIn("진짜 서버", done.stderr)
            self.assertEqual([one for one in calls if not one.startswith(("leap ps ", "leap volume ls "))], [])

    def test_it_never_touches_the_project_of_the_real_server(self):
        _, calls = self.stack()
        compose = [one for one in calls if " compose " in one]
        self.assertIn("leap-test compose down -v -t 1", compose)
        self.assertEqual([one for one in compose if not one.startswith("leap-test ")], [])

    def test_it_finds_swap(self):
        done, _ = self.stack()
        self.assertEqual(done.returncode, 1)
        self.assertIn("server 메모리와 스왑: 536870912 1073741824", done.stderr)


class GuideTest(unittest.TestCase):
    """안내에 적힌 명령과 숫자가 코드와 맞는지 본다."""
    README, INCIDENT = (DEPLOY / "README.md").read_text(), (ROOT / "docs/incident.md").read_text()

    def line(self, text: str, start: str) -> str:
        return next(line for line in text.splitlines() if line.startswith(start))

    def test_the_blanks_of_the_incident_guide_stay_blank(self):
        """저장소에 이름과 전화번호를 올리지 않는다. 채운 사본은 저장소 밖에 둔다."""
        person = "【이름, 전화번호】"
        self.assertEqual(re.findall("【[^】]*】", self.INCIDENT), [
            "【 】", person, person, person, "【전화번호나 주소】", "【회사마다 하나】", "【전화 118과 신고 페이지 주소 확인】", "【신고 페이지 주소 확인】", "【페이지 주소】", "【계약한 뒤 적기】",
            "【항목】", "【때와 까닭. 의심하는 단계면 그렇게 적기】", "【앱에서 비서를 끄기 등 구체적으로】", "【내용】", "【담당과 연락처】", "【내용. 개인정보 보호법 제39조, 제39조의2, 제43조】", "【날짜, 걸린 시간】", "【 】"],
            "docs/incident.md의 빈칸을 저장소에서 채우지 마세요. 이름과 전화번호를 적었으면 커밋하지 말고 되돌리세요. 양식을 고친 것이면 이 목록도 고칩니다.")
        for line in self.INCIDENT.splitlines():
            if "【 】" in line:
                self.assertIn("저장소 밖", line)
        self.assertNotRegex(self.INCIDENT, r"\b0\d{1,2}[- .]?\d{3,4}[- .]?\d{4}\b")

    def test_the_evidence_has_the_records_of_every_container(self):
        tag = re.search(r"driver: journald\n +options: \{tag: (\S+)\}", (DEPLOY / "compose.yaml").read_text())[1]
        self.assertIn(f"journalctl CONTAINER_TAG={tag} ", self.INCIDENT)
        # sudo 명령 > 파일은 내 계정이 파일을 만든다. root의 폴더에서는 거절된다.
        for block in re.findall(r"```bash\n(.*?)```", self.README + self.INCIDENT, re.S):
            self.assertNotRegex(block, r"(^|[;&|]) *sudo (?!sh -c)[^;&|\n]*>")

    def test_the_incident_guide_tells_what_each_file_holds(self):
        row = self.line(self.INCIDENT, "| `limits.db` |")
        for word in ("설치 번호", "횟수", "비용", "처음 왔는지", "대화의 무작위 번호", "막은 이용자 번호"):
            self.assertIn(word, row)
        # 키를 바꾸는 값은 모두 샜을 때의 줄도 있다. 회사의 키는 이름을 적지 않는다.
        for name in re.findall(r"^\| `([a-zA-Z_.]+)` \| (?!회사 콘솔)", self.README, re.M):
            self.assertIn(f"\n| `{name}` |", self.INCIDENT)

    def test_the_app_is_built_as_the_guide_says(self):
        gradle, release = (ROOT / "androidApp/build.gradle.kts").read_text(), (ROOT / "docs/release.md").read_text()
        for name in set(re.findall(r"LEAP_UPLOAD_[A-Z_]+", gradle)):
            self.assertIn(f"$env:{name} = ", release)
        command = self.line(self.README, ".\\gradlew.bat ")
        self.assertIn(" :androidApp:bundleOnline ", command)
        # PowerShell은 따옴표가 없으면 -Pleap.server를 점에서 자른다.
        self.assertEqual(set(re.findall(r'"-P([a-z.]+)=', command)), set(re.findall(r'gradleProperty\("([a-z.]+)"\)', gradle)))
        package = re.search(r'applicationId = "(\S+)"', gradle)[1]
        self.assertNotIn(f"{package}.online", self.README)
        self.assertIn(f"\nLEAP_PACKAGE={package}\n", (DEPLOY / "server.env.example").read_text())

    def test_a_new_key_is_checked_at_its_own_company(self):
        line = self.line(self.README, "4. 앱으로 한 번 묻고")
        self.assertIn("LEAP_AGENT_MODELS", line)
        self.assertEqual({key: {"OpenAI": "openai", "Anthropic": "anthropic"}[name] for key, name in re.findall(r"`([a-z]+)`는 ([A-Za-z]+)", line)},
                         {key: vendors.MODELS[key].company for key in vendors.AGENTS})

    def test_the_limits_of_the_server_are_told(self):
        line = self.line(self.README, "- `session unavailable reason=limit`")
        for word in (f" 1분 {integrity.NEW_A_MINUTE}번", f" {integrity.NEW_A_DAY:,}번", "backend/integrity.py"):
            self.assertIn(word, line)

    def test_a_user_is_blocked_as_the_guide_says(self):
        self.assertIn("LEAP_DATABASE=/data/limits.db", (DEPLOY / "Dockerfile").read_text())
        with tempfile.TemporaryDirectory() as folder:
            database = Path(folder) / "limits.db"
            database.touch()
            for word, said in (("block", "막았습니다"), ("unblock", "막은 것을 풀었습니다")):
                command = self.line(self.README, f"sudo docker compose exec server python -m backend --{word} ").split()[6:]
                done = subprocess.run([sys.executable, *("0" * 32 if one == "번호" else one for one in command)], cwd=ROOT, env={**os.environ, "LEAP_DATABASE": str(database)},
                                      capture_output=True, text=True, timeout=60)
                self.assertIn(said, done.stdout, done.stderr)

    def test_the_folder_of_the_journal_setting_is_made_first(self):
        folder, name = re.search(r"# (/etc/systemd/\S+)/(\S+[.]conf)\n", self.README).groups()
        before, after = self.README.split(f"# {folder}/{name}\n")
        self.assertIn(f"sudo mkdir -p {folder}\n", before)
        # 기본 설정에는 # MaxRetentionSec이 설명으로만 적혀 있다.
        self.assertIn("systemd-analyze cat-config systemd/journald.conf | grep ^MaxRetentionSec\n", after)


class LockTest(unittest.TestCase):
    def test_lock_follows_requirements(self):
        """Dependabot은 requirements.txt만 고친다. 그때 잠금 파일도 sh deploy/lock.sh로 다시 만들어야 한다."""
        wanted = dict(line.split("==") for line in (ROOT / "backend/requirements.txt").read_text().split())
        lock = (ROOT / "backend/requirements.lock").read_text()
        locked = {name: version for name, version in re.findall(r"^([a-z0-9._-]+)==(\S+) ", lock, re.M)}
        del wanted["httpx"]  # 시험에만 쓴다.
        self.assertEqual({name: locked.get(name) for name in wanted}, wanted)
        self.assertFalse({"httpx", "httpcore"} & set(locked))
        # 꾸러미마다 해시가 있다.
        for block in re.split(r"\n(?=[a-z0-9])", lock.split("\n", 2)[2]):
            self.assertRegex(block, r"^[a-z0-9._-]+==\S+ \\\n    --hash=sha256:[0-9a-f]{64}")

    def test_images_are_pinned(self):
        docker, compose = (DEPLOY / "Dockerfile").read_text(), (DEPLOY / "compose.yaml").read_text()
        self.assertRegex(docker, r"(?m)^FROM python:3[.]12[.]\d+-slim@sha256:[0-9a-f]{64}$")
        self.assertRegex(compose, r"(?m)^    image: caddy:[\d.]+-alpine@sha256:[0-9a-f]{64}$")
        self.assertIn("--require-hashes --only-binary :all: -r backend/requirements.lock", docker)

    def audit(self):
        spec = importlib.util.spec_from_file_location("audit", DEPLOY / "audit.py")
        audit = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(audit)
        return audit

    def test_audit(self):
        audit = self.audit()
        text = "# via\none==1.0 \\\n    --hash=sha256:0\ntwo==2.0 \\\n    --hash=sha256:0\n"
        self.assertEqual(audit.audit(text, lambda *_: []), (["2개를 확인했습니다."], 0))
        self.assertEqual(audit.audit(text, lambda name, _: [{"id": "X-1", "fixed_in": []}] if name == "two" else [])[1], 0)
        lines, code = audit.audit(text, lambda name, _: [{"id": "X-1", "fixed_in": ["2.1"]}] if name == "two" else [])
        self.assertEqual((code, "two 2.0: X-1 고친 판 2.1" in lines[0]), (1, True))

        def silent(*_):
            raise OSError("https://pypi.org")
        lines, code = audit.audit(text, silent)
        self.assertEqual((code, len(lines)), (0, 3))
        self.assertEqual(audit.audit("", silent)[1], 1)

        def cut(*_):
            raise http.client.IncompleteRead(b"{")
        self.assertEqual(audit.audit(text, cut)[1], 0)
        # 답이 없는 일이 세 번 이어지면 나머지는 기다리지 않는다.
        asked = []
        lines, code = audit.audit("".join(f"p{n}==1.0 \\\n" for n in range(9)), lambda name, _: [] if asked.append(name) or name == "p1" else cut())
        self.assertEqual((code, asked), (0, ["p0", "p1", "p2", "p3", "p4"]))
        self.assertIn("4개는 묻지 않았습니다", lines[-1])

    def test_audit_tells_how_to_raise_a_version(self):
        """lock.sh는 requirements.txt에 적힌 버전을 그대로 둔다."""
        audit = self.audit()
        found = lambda *_: [{"id": "X-1", "fixed_in": ["9.9"]}]
        lines, _ = audit.audit(audit.LOCK.read_text(), found, audit.DIRECT.read_text())
        first = {line.split("::")[2].split(" ")[0] for line in lines[:-1] if "requirements.txt의 버전을 먼저" in line}
        self.assertEqual(first, {line.split("==")[0] for line in audit.DIRECT.read_text().split()} - {"httpx"})
        self.assertLess(len(first), len(lines) - 1)


class SecretTest(unittest.TestCase):
    # 진짜 키의 길이만 찾는다. 시험에 쓰는 지어낸 키는 모두 이보다 짧다.
    SHAPES = (r"sk-[A-Za-z0-9_-]{40}", r"AIza[A-Za-z0-9_-]{35}", r"BEGIN [A-Z ]*PRIVATE[ ]KEY", r"gh[pousr]_[A-Za-z0-9]{36}", r"github_pat_[A-Za-z0-9_]{60}",
              r"AKIA[0-9A-Z]{16}", r"LEAP_(SESSION|STATE)_SECRET=[0-9A-Fa-f]{32}")

    def git(self, *words, at=ROOT):
        return subprocess.run(["git", *words], cwd=at, capture_output=True, text=True)

    def find(self, at, *more) -> list[str]:
        done = self.git("grep", "-nIE", *more, *(word for shape in self.SHAPES for word in ("-e", shape)), at=at)
        self.assertIn(done.returncode, (0, 1), done.stderr)
        # 기록에 키가 남지 않게 파일과 줄 번호만 돌려준다.
        return [":".join(line.split(":")[:2]) for line in done.stdout.splitlines()]

    def test_no_key_in_repository(self):
        self.assertEqual(self.find(ROOT), [], "키 모양의 값이 있습니다. 진짜 키면 회사 콘솔에서 먼저 폐기하세요.")

    def test_the_search_finds_keys(self):
        long = secrets.token_hex(48)
        keys = ["sk-ant-api03-" + long, "sk-proj-" + long, "sk-" + long[:48], "AIza" + long[:35], "-----BEGIN PRIVATE" + " KEY-----", '"private_key": "-----BEGIN RSA PRIVATE' + ' KEY-----',
                "ghp_" + long[:36], "github_pat_" + long[:70], "AKIA" + long[:16].upper(), "LEAP_SESSION_SECRET=" + long[:64], "LEAP_STATE_SECRET=" + long[:64]]
        with tempfile.TemporaryDirectory() as folder:
            (Path(folder) / "leap-123-abc.json").write_text("\n".join(keys) + "\nsk-ant-api03-0123456789abcdefghij-AA\nLEAP_SESSION_SECRET=\n")
            self.assertEqual(self.find(folder, "--no-index"), [f"leap-123-abc.json:{n}" for n in range(1, len(keys) + 1)])

    def test_copies_of_secrets_are_ignored(self):
        for path in ("deploy/server.env", "deploy/server.env.save", "deploy/.server.env.swp", "deploy/server.env~", "deploy/google.json.bak", "deploy/leap-prod-1a2b3c.json",
                     "deploy/limits.db", "deploy/watch.env", "deploy/.env", "server.env", "server.env.old", ".server.env.swp", "google.json", "limits.db", "upload.p12", "key.pem"):
            self.assertEqual(self.git("check-ignore", "-q", "--no-index", path).returncode, 0, path)
        # 이미 올라간 파일이 가려지지 않았는지 본다.
        self.assertEqual(self.git("ls-files", "-ci", "--exclude-standard").stdout, "")
        for path in DEPLOY.iterdir():
            if path.name in ("Caddyfile", "Dockerfile", "README.md", "compose.yaml") or path.suffix in (".example", ".sh", ".py"):
                self.assertEqual(self.git("check-ignore", "-q", "--no-index", str(path)).returncode, 1, path)


if __name__ == "__main__":
    unittest.main()
