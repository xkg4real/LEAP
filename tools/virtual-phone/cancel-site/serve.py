"""가짜 해지 사이트를 https로 연다. LEAP의 브라우저는 https와 약관을 확인한 이름만 열기 때문이다. 사용법은 README.md에 있다."""
import http.server
import pathlib
import ssl
import subprocess
import sys

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
from phone import HOME  # noqa: E402

WORK = HOME / "cancel-site"
# 사람이 약관을 확인한 네 곳 가운데 하나다. 가상 휴대폰 안에서만 이 이름을 여기로 돌린다.
NAME = "laftel.net"
PORT = 8443


def certificate():
    """이 컴퓨터에서만 쓰는 인증 기관과 인증서. 실제 휴대폰에 넣지 않는다."""
    WORK.mkdir(parents=True, exist_ok=True)

    def openssl(*args):
        return subprocess.run(["openssl", *map(str, args)], check=True, capture_output=True, text=True, cwd=WORK).stdout

    if not (WORK / "site.pem").exists():
        openssl("req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", 30, "-subj", "/CN=LEAP virtual phone test",
                "-addext", "basicConstraints=critical,CA:TRUE", "-keyout", "ca.key", "-out", "ca.pem")
        openssl("req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", 30, "-subj", f"/CN={NAME}", "-CA", "ca.pem", "-CAkey", "ca.key",
                "-addext", f"subjectAltName=DNS:{NAME}", "-addext", "basicConstraints=critical,CA:FALSE", "-addext", "extendedKeyUsage=serverAuth",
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


if __name__ == "__main__":
    print("가상 휴대폰에 넣을 인증서:", certificate())
    server = http.server.ThreadingHTTPServer(("127.0.0.1", PORT), Pages)
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(WORK / "site.pem", WORK / "site.key")
    server.socket = context.wrap_socket(server.socket, server_side=True)
    print(f"https://{NAME}/ 로 답합니다. 멈추려면 Ctrl+C를 누르세요.")
    server.serve_forever()
