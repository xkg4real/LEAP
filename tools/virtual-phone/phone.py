"""가상 Android 휴대폰을 만들고 조작한다. 사용법은 README.md에 있다."""
import argparse
import os
import pathlib
import re
import shutil
import struct
import subprocess
import sys
import time

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parent.parent
HOME = pathlib.Path(os.environ.get("LEAP_PHONE", ROOT / "build" / "virtual-phone")).resolve()
IMAGE = "system-images/android-34/default/x86_64"
LEAP = "io.github.xkg4real.leap.preview"
PAYERS = {"com.kbcard.cxh.appcard": "모의 KB Pay", "com.shcard.smartpay": "모의 신한 SOL페이"}


def sdk():
    path = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not path:
        sys.exit("ANDROID_HOME에 Android SDK 위치를 지정하세요.")
    return pathlib.Path(path)


def adb(*args, timeout=100, raw=False):
    # -e: 실제 휴대폰이 함께 연결돼 있어도 에뮬레이터에만 보낸다.
    out = subprocess.run([sdk() / "platform-tools/adb", "-e", *args], capture_output=True, timeout=timeout)
    if raw:
        return out.stdout
    return (out.stdout + out.stderr).decode("utf8", "replace")


def shell(command, timeout=100):
    return adb("shell", command, timeout=timeout)


def quote(text):
    return "'" + text.replace("'", "'\\''") + "'"


# ---- 만들기 -------------------------------------------------------------

def build_apk(name, source, manifest, resources=None, assets=None):
    tools = sorted((sdk() / "build-tools").iterdir())[-1]
    jar = sorted((sdk() / "platforms").iterdir())[-1] / "android.jar"
    work = HOME / "work" / name
    shutil.rmtree(work, ignore_errors=True)
    work.mkdir(parents=True)
    env = {k: v for k, v in os.environ.items() if k not in ("_JAVA_OPTIONS", "JAVA_TOOL_OPTIONS")}

    def run(*args, **more):
        subprocess.run([str(a) for a in args], check=True, env=env, **more)

    run("javac", "-nowarn", "--release", "11", "-encoding", "UTF-8", "-cp", jar, "-d", work / "classes", source)
    run(tools / "d8", "--min-api", "28", "--lib", jar, "--output", work, *(work / "classes").rglob("*.class"))
    (work / "AndroidManifest.xml").write_text(manifest, encoding="utf8")
    compiled = []
    if resources:
        run(tools / "aapt2", "compile", "--dir", resources, "-o", work / "res.zip")
        compiled = [work / "res.zip"]
    extra = ["-A", assets] if assets else []
    run(tools / "aapt2", "link", "-o", work / "raw.apk", "--manifest", work / "AndroidManifest.xml", "-I", jar, *extra, *compiled)
    run("zip", "-q", "raw.apk", "classes.dex", cwd=work)
    run(tools / "zipalign", "-f", "4", work / "raw.apk", work / "aligned.apk")
    key = HOME / "test.keystore"
    if not key.exists():
        run("keytool", "-genkeypair", "-keystore", key, "-storepass", "android", "-alias", "test", "-keyalg", "RSA",
            "-validity", "10000", "-dname", "CN=virtual phone test", stderr=subprocess.DEVNULL)
    run(tools / "apksigner", "sign", "--ks", key, "--ks-pass", "pass:android", "--v4-signing-enabled", "false", "--out", HOME / f"{name}.apk", work / "aligned.apk")


def patient_ramdisk(source, target):
    """가속 없이 느리게 도는 에뮬레이터가 부팅할 수 있도록 Android의 대기 시간을 늘린다.

    시스템 모듈은 1초 안에 붙지 않으면 빠지고, 두 번째 부팅부터 그 때문에 재시작을 반복한다.
    화면 관리자는 20초 안에 켜지지 않으면 강제로 꺼져 화면이 검게 남는다.
    """
    data = source.read_bytes()
    if data[:4] != b"\x02\x21\x4c\x18":
        sys.exit("ramdisk 형식이 달라 설정을 덧붙일 수 없습니다: " + str(source))

    def entry(name, body, mode, inode):
        title = name.encode() + b"\0"
        fields = (inode, mode, 0, 0, 1, 0, len(body), 0, 0, 0, 0, len(title), 0)
        head = b"070701" + b"".join(b"%08X" % value for value in fields) + title
        return head + b"\0" * (-len(head) % 4) + body + b"\0" * (-len(body) % 4)

    props = ("apexd.config.dm_create.timeout=30000\napexd.config.dm_delete.timeout=5000\napexd.config.loop_wait.attempts=200\n"
             "ro.hw_timeout_multiplier=10\n")
    cpio = (entry("force_debuggable", b"", 0o100644, 900001) + entry("adb_debug.prop", props.encode(), 0o100644, 900002)
            + entry("TRAILER!!!", b"", 0, 0))
    cpio += b"\0" * (-len(cpio) % 512)
    rest = len(cpio) - 15
    block = b"\xf0" + b"\xff" * (rest // 255) + bytes([rest % 255]) + cpio  # 압축하지 않은 LZ4 블록
    target.write_bytes(data + data[:4] + struct.pack("<I", len(block)) + block)


def setup(_):
    HOME.mkdir(parents=True, exist_ok=True)
    manager = next(iter(sorted((sdk() / "cmdline-tools").glob("*/bin/sdkmanager"))), None)
    if manager is None:
        sys.exit("Android SDK의 cmdline-tools가 필요합니다.")
    subprocess.run([manager, "emulator", "platform-tools", IMAGE.replace("/", ";")], check=True)
    device = HOME / "avd" / "phone.avd"
    device.mkdir(parents=True, exist_ok=True)
    (HOME / "avd" / "phone.ini").write_text(f"avd.ini.encoding=UTF-8\npath={device}\ntarget=android-34\n")
    (device / "config.ini").write_text("\n".join([
        "AvdId=phone", "abi.type=x86_64", "hw.cpu.arch=x86_64", "hw.cpu.ncore=4", f"image.sysdir.1={IMAGE}/", "tag.id=default",
        "hw.lcd.width=720", "hw.lcd.height=1560", "hw.lcd.density=320", "hw.ramSize=4096", "vm.heapSize=512",
        "disk.dataPartition.size=6442450944", "hw.keyboard=yes", "hw.gpu.enabled=yes", "hw.audioInput=no", "hw.audioOutput=no",
        "hw.camera.back=none", "hw.camera.front=none", "hw.gps=no", "hw.sdCard=no", ""]))
    patient_ramdisk(sdk() / IMAGE / "ramdisk.img", HOME / "ramdisk.img")
    build_apk("helper", HERE / "helper/Helper.java", (HERE / "helper/AndroidManifest.xml").read_text("utf8"), HERE / "helper/res")
    template = (HERE / "payer/AndroidManifest.xml").read_text("utf8")
    for package, label in PAYERS.items():
        build_apk(package, HERE / "payer/Post.java", template.replace("PACKAGE", package).replace("LABEL", label))
    build_apk("store", HERE / "store/Store.java", (HERE / "store/AndroidManifest.xml").read_text("utf8"), assets=HERE / "store/assets")
    print("준비를 마쳤습니다:", HOME)


def start(args):
    env = dict(os.environ, ANDROID_AVD_HOME=str(HOME / "avd"))
    command = [str(sdk() / "emulator/emulator"), "-avd", "phone", "-no-window", "-no-audio", "-no-boot-anim", "-no-metrics",
               "-no-snapshot", "-gpu", "swangle_indirect", "-ramdisk", str(HOME / "ramdisk.img"),
               # 잠금이 풀린 상태로 부팅해야 ramdisk에 넣은 대기 시간을 읽는다.
               "-append-userspace-opt", "androidboot.verifiedbootstate=orange"]
    if not os.access("/dev/kvm", os.W_OK):
        # 가상화 가속이 없으면 모두 소프트웨어로 돌린다. 여러 코어로는 부팅하지 못한다.
        env["ANDROID_I_WANT_MY_TCG"] = "yes"
        command += ["-accel", "off", "-cores", "1"]
    os.execve(command[0], command + (["-wipe-data"] if args.wipe else []), env)


def ready(_):
    """부팅을 기다렸다가 시험용 앱과 설정을 넣는다."""
    while shell("getprop sys.boot_completed", 30).strip() != "1":
        time.sleep(5)
    shell("wm dismiss-keyguard")
    for apk in ["helper", *PAYERS]:
        print(apk, adb("install", "--no-incremental", "-r", str(HOME / f"{apk}.apk"), timeout=300).split("\n")[-2:][0])
    for package in PAYERS:
        shell(f"pm grant {package} android.permission.POST_NOTIFICATIONS")
    shell("""settings put global window_animation_scale 0; settings put global transition_animation_scale 0
        settings put global animator_duration_scale 0; settings put global auto_time 0; settings put global auto_time_zone 0
        cmd alarm set-timezone Asia/Seoul; svc power stayon true; locksettings set-disabled true
        settings put secure enabled_accessibility_services leap.helper/leap.helper.Helper
        settings put secure accessibility_enabled 0; settings put secure accessibility_enabled 1
        cmd bluetooth_manager disable""")
    # 부팅 직후에는 밀린 작업이 많아 앱을 설치하거나 여는 데 몇 분씩 걸린다.
    end = time.time() + 600
    while time.time() < end and float(shell("cat /proc/loadavg").split()[0]) > 4:
        time.sleep(5)
    print(shell("date").strip())


# ---- 조작하기 -----------------------------------------------------------

def helper(op, text="", n=0):
    out = shell(f"am broadcast -a leap.helper.DO --receiver-registered-only --es op {op} --es text {quote(text)} --ei n {n}")
    found = re.search(r'data="(.*)"\s*$', out, re.S)
    return found[1] if found else None


def nodes():
    for _ in range(4):
        out = helper("dump")
        if out is not None:
            rows = [line.split("\t") for line in out.split("\n")]
            return [dict(box=[int(v) for v in r[0].split(",")], flags=r[1], app=r[2], text=r[3], label=r[4], state=r[5])
                    for r in rows if len(r) == 6]
        time.sleep(1)
    return []


def look(text, items=None):
    items = nodes() if items is None else items
    exact = [n for n in items if text in (n["text"], n["label"])]
    loose = [n for n in items if text in n["text"] or text in n["label"]]
    return next(iter(exact + loose), None)


def tap(text, scrolls=0):
    for left in range(scrolls or 10, -1, -1):  # 화면이 늦게 바뀔 수 있어 몇 번 더 본다
        node = look(text)
        if node:
            x1, y1, x2, y2 = node["box"]
            shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
            time.sleep(1)
            return
        if left:
            if scrolls:
                helper("scroll")
            time.sleep(.6)
    sys.exit(f"화면에 없습니다: {text}")


def wait(text, there=True, limit=90):
    end = time.time() + limit
    while time.time() < end:
        items = nodes()
        hung = look("Wait", items=[n for n in items if n["app"] == "android"])
        if hung:  # 느려서 뜨는 '응답 없음' 창
            shell(f"input tap 360 {(hung['box'][1] + hung['box'][3]) // 2}")
        elif bool(look(text, items=items)) == there:
            return
        time.sleep(1)
    sys.exit(f"기다렸지만 {'나타나지' if there else '사라지지'} 않았습니다: {text}")


def do(args):
    words = list(args.steps)
    while words:
        step = words.pop(0)
        if step == "dump":
            for n in nodes():
                if n["text"] or n["label"] or n["state"]:
                    print(n["box"], n["flags"], n["text"], *(f"[{v}]" for v in (n["label"], n["state"]) if v))
        elif step == "tap":
            tap(words.pop(0))
        elif step == "find":
            tap(words.pop(0), scrolls=8)
        elif step == "set":
            index, text = int(words.pop(0)), words.pop(0)
            if helper("set", text, index) != "true":
                sys.exit(f"{index}번째 입력란이 없습니다.")
        elif step in ("wait", "gone"):
            wait(words.pop(0), step == "wait")
        elif step in ("down", "up"):
            helper("scroll", n=int(step == "up"))
        elif step == "back":
            shell("input keyevent BACK")
        elif step == "sleep":
            time.sleep(float(words.pop(0)))
        elif step == "shot":
            target = HOME / "shots" / f"{words.pop(0)}.png"
            target.parent.mkdir(exist_ok=True)
            target.write_bytes(adb("exec-out", "screencap", "-p", raw=True))
            print(target)
        elif step == "open":
            shell(f"am start -n {LEAP}/io.github.xkg4real.leap.MainActivity")
        else:
            sys.exit(f"모르는 동작입니다: {step}")


def post(args):
    print(shell(f"am broadcast --include-stopped-packages -n {args.package}/leap.payer.Post --ei id {args.id}"
                f" --es title {quote(args.title)} --es text {quote(args.text)}").strip().split("\n")[-1])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(required=True)
    commands.add_parser("setup").set_defaults(run=setup)
    begin = commands.add_parser("start")
    begin.add_argument("--wipe", action="store_true", help="모든 기록을 지우고 새 휴대폰으로 시작한다")
    begin.set_defaults(run=start)
    commands.add_parser("ready").set_defaults(run=ready)
    steps = commands.add_parser("do")
    steps.add_argument("steps", nargs="+")
    steps.set_defaults(run=do)
    notice = commands.add_parser("post")
    notice.add_argument("package", choices=PAYERS)
    notice.add_argument("id", type=int)
    notice.add_argument("title")
    notice.add_argument("text")
    notice.set_defaults(run=post)
    args = parser.parse_args()
    args.run(args)


if __name__ == "__main__":
    main()
