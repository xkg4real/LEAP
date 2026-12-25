# 가상 Android 휴대폰

실제 휴대폰을 쓸 수 없을 때 [점검표](../../docs/device-test.md)를 미리 돌려 보는 도구입니다. Galaxy S23과 화면 크기(360×780dp)가 같은 Android 14 에뮬레이터를 만들고, 화면의 글자를 읽고 누르며, 카드 앱 대신 **지어낸** 결제 알림을 보냅니다.

실제 카드 앱의 알림 문구, 삼성의 절전 정책, Play Protect, TalkBack 음성, 드라이브 저장은 확인하지 못합니다. 그 항목은 실제 휴대폰에서 따로 봅니다.

## 준비

- Linux, JDK 17 이상, Python 3.10 이상, `zip`
- Android SDK의 `cmdline-tools`, `build-tools`, `platforms`
- 디스크 여유 10GB, 메모리 여유 5GB

`ANDROID_HOME`에 SDK 위치를 지정합니다. 만든 파일은 저장소의 `build/virtual-phone`에 쌓이며, `LEAP_PHONE`으로 위치를 바꿀 수 있습니다.

```bash
python3 tools/virtual-phone/phone.py setup
```

## 켜기

첫 명령은 휴대폰이 켜져 있는 동안 끝나지 않으므로 다른 창에서 실행합니다. 두 번째 명령은 부팅이 끝나고 휴대폰이 한가해질 때까지 기다립니다. 가상화 가속(`/dev/kvm`)이 없는 4코어 컴퓨터에서 처음에는 약 15분, 다시 켤 때는 약 9분 걸렸습니다. 부팅하는 동안 다른 빌드를 돌리면 Android가 멈춘 것으로 보고 처음부터 다시 부팅할 수 있습니다.

```bash
python3 tools/virtual-phone/phone.py start --wipe
```

```bash
python3 tools/virtual-phone/phone.py ready
```

기록을 남긴 채 다시 켤 때는 `--wipe`를 빼고 두 명령을 다시 실행합니다. **부팅하는 도중에는 끄지 마세요.**

## 조작하기

앱은 `adb install --no-incremental -r <APK>`로 설치합니다.

```bash
python3 tools/virtual-phone/phone.py do open wait "정기지출 추가" dump shot home
```

| 동작 | 뜻 |
|---|---|
| `open` | LEAP 체험판을 연다 |
| `dump` | 화면의 글자와 위치를 출력한다 |
| `tap 글자`, `find 글자` | 누른다. `find`는 보일 때까지 아래로 내린다 |
| `set 0 값` | 첫 번째 입력란에 적는다. 한글도 된다 |
| `wait 글자`, `gone 글자` | 나타나거나 사라질 때까지 기다린다 |
| `up`, `down`, `back`, `sleep 초` | 위로, 아래로, 뒤로, 기다리기. 글자판이 떠 있으면 첫 `back`은 글자판만 닫는다 |
| `shot 이름` | 화면을 PNG로 저장한다 |

지어낸 결제 알림은 이렇게 보냅니다. **실제 알림 문구를 넣지 마세요.**

```bash
python3 tools/virtual-phone/phone.py post com.kbcard.cxh.appcard 1 "KB Pay" "KB국민카드1234승인 홍*동님 7,700원 일시불 12/25 17:41 새봄공방 누적242,267원"
```

카드 앱과 패키지 이름이 같은 시험용 앱을 설치합니다. 도구는 에뮬레이터에만 명령을 보내며, 이 앱을 실제 휴대폰에 옮겨 설치하지 마세요.
