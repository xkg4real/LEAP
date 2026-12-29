"""가짜 해지 사이트와 가짜 AI를 https로 연다. LEAP은 https와 정해 둔 이름만 열기 때문이다. 사용법은 README.md에 있다."""
import http.server
import json
import pathlib
import socket
import socketserver
import ssl
import subprocess
import sys
import threading

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
from phone import HOME  # noqa: E402
from pretend import answer  # noqa: E402

WORK = HOME / "cancel-site"
# 사람이 약관을 확인한 네 곳 가운데 하나다. 가상 휴대폰 안에서만 이 이름을 여기로 돌린다.
NAME = "laftel.net"
# 이 이름으로 온 것은 정해 둔 답만 하는 pretend.py가 받는다. 실제 회사로는 아무것도 가지 않는다.
AI = "api.anthropic.com"
PORT = 8443
PROXY = 8080


def certificate():
    """이 컴퓨터에서만 쓰는 인증 기관과 인증서. 실제 휴대폰에 넣지 않는다."""
    WORK.mkdir(parents=True, exist_ok=True)

    def openssl(*args):
        return subprocess.run(["openssl", *map(str, args)], check=True, capture_output=True, text=True, cwd=WORK).stdout

    if not (WORK / "site.pem").exists():
        openssl("req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", 30, "-subj", "/CN=LEAP virtual phone test",
                "-addext", "basicConstraints=critical,CA:TRUE", "-keyout", "ca.key", "-out", "ca.pem")
        openssl("req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", 30, "-subj", f"/CN={NAME}", "-CA", "ca.pem", "-CAkey", "ca.key",
                "-addext", f"subjectAltName=DNS:{NAME},DNS:{AI}", "-addext", "basicConstraints=critical,CA:FALSE", "-addext", "extendedKeyUsage=serverAuth",
                "-keyout", "site.key", "-out", "site.pem")
    # Android는 이 번호로 인증서를 찾는다.
    number = openssl("x509", "-subject_hash_old", "-noout", "-in", "ca.pem").strip()
    (WORK / f"{number}.0").write_text((WORK / "ca.pem").read_text())
    return WORK / f"{number}.0"


class Pages(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *args):
        super().__init__(*args, directory=HERE)

    def do_GET(self):
        if self.path == "/":
            self.path = "/login.html"
        super().do_GET()

    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        # 키는 적지 않는다. 무엇이 나갔는지 눈으로 볼 수 있게 마지막 말만 보인다.
        print("받음:", json.dumps(body["messages"][-1], ensure_ascii=False)[:1500], flush=True)
        reply = json.dumps(answer(body), ensure_ascii=False).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(reply)))
        self.end_headers()
        self.wfile.write(reply)


class Gate(socketserver.StreamRequestHandler):
    """가상 휴대폰의 프록시. 위의 두 이름만 이 컴퓨터로 잇고 나머지는 모두 거절한다."""
    def handle(self):
        words = self.rfile.readline().decode("latin-1").split()
        while self.rfile.readline().strip():
            pass
        if len(words) < 2 or words[0] != "CONNECT" or words[1] not in (f"{NAME}:443", f"{AI}:443"):
            self.wfile.write(b"HTTP/1.1 403 Forbidden\r\n\r\n")
            return
        with socket.create_connection(("127.0.0.1", PORT)) as there:
            self.wfile.write(b"HTTP/1.1 200 OK\r\n\r\n")
            threading.Thread(target=self.pump, args=(there, self.connection), daemon=True).start()
            self.pump(self.connection, there)

    @staticmethod
    def pump(source, target):
        try:
            while data := source.recv(65536):
                target.sendall(data)
            target.shutdown(socket.SHUT_WR)
        except OSError:
            pass  # 한쪽이 먼저 끊었다.


if __name__ == "__main__":
    socketserver.ThreadingTCPServer.allow_reuse_address = socketserver.ThreadingTCPServer.daemon_threads = True
    threading.Thread(target=socketserver.ThreadingTCPServer(("127.0.0.1", PROXY), Gate).serve_forever, daemon=True).start()
    print("가상 휴대폰에 넣을 인증서:", certificate())
    server = http.server.ThreadingHTTPServer(("127.0.0.1", PORT), Pages)
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(WORK / "site.pem", WORK / "site.key")
    server.socket = context.wrap_socket(server.socket, server_side=True)
    print(f"https://{NAME}/ 와 https://{AI}/ 로 답합니다. 멈추려면 Ctrl+C를 누르세요.")
    server.serve_forever()
