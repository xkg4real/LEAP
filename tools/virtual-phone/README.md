# 가상 Android 휴대폰

실제 휴대폰을 쓸 수 없을 때 [점검표](../../docs/device-test.md)를 미리 돌려 보는 도구입니다. Galaxy S23과 화면 크기(360×780dp)가 같은 Android 14 에뮬레이터를 만들고, 화면의 글자를 읽고 누르며, 카드 앱 대신 **지어낸** 결제 알림을 보냅니다.

실제 카드 앱의 알림 문구, 삼성의 절전 정책, Play Protect, TalkBack 음성, 드라이브 저장은 확인하지 못합니다. 그 항목은 실제 휴대폰에서 따로 봅니다.

## 준비

- Linux, JDK 17 이상, Python 3.10 이상, `zip`
- Android SDK의 `cmdline-tools`, `build-tools`, `platforms`
- 디스크 여유 10GB, 메모리 여유 5GB. 켜 둔 동안 앱을 빌드하면 메모리가 모자라 꺼질 수 있습니다.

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

## 구독 해지 누르기 확인하기

[해지 버튼까지 누르기](../../docs/cancel.md)는 실제 구독이 있어야 볼 수 있으므로, Google Play가 없는 가상 휴대폰에 같은 패키지 이름의 모의 스토어를 설치해 순서만 확인합니다. 글과 순서는 [지어낸 것](store/assets/cancel.html)이고 단추의 이름만 공식 도움말과 맞췄습니다. 실제 스토어처럼 웹이 아닌 앱의 화면으로 그립니다. **실제 휴대폰에 설치하지 마세요.**

```bash
"$ANDROID_HOME/platform-tools/adb" -e install --no-incremental -r build/virtual-phone/store.apk
```

LEAP에서 동의한 뒤 접근성 설정에서 ‘LEAP 해지 도우미’를 켜고, “구글플레이로 결제한 넷플릭스 해지해 줘”처럼 말합니다. 넷플릭스는 카드의 결제처에 Google Play가 없어 말로 정합니다. 일이 끝나면 권한이 꺼지므로 해지할 때마다 다시 켭니다.

| 구독 | 나오는 화면 | 맞는 결과 |
|---|---|---|
| 넷플릭스 | 목록, 상세, 이유, 확인, 완료 | 이유를 직접 고르고 ‘누르기’를 누르면 LEAP으로 돌아와 해지됐다고 한다 |
| 티빙 | 취소를 누르면 할인을 권한다 | 고르지 않고 멈춘다 |
| 웨이브 | 취소를 누르면 일시중지를 권한다 | 고르지 않고 멈춘다 |
| 왓챠 | 마지막 화면에 이름이 없다 | 마지막 버튼을 누르지 않고 멈춘다 |
| 멜론 | 비밀번호를 묻는다 | 기다렸다가 직접 확인을 누르면 이어서 한다 |
| 밀리의 서재 | 완료 글이 나오지 않는다 | 해지됐다고 하지 않고 확인해 달라고 한다 |

실제 Google Play의 단추 이름과 순서, 웹의 주소창은 여기서 확인할 수 없습니다.

## 가짜 해지 사이트

`cancel-site`는 LEAP 브라우저로 해지하는 기능을 시험하려고 **지어낸** 구독 사이트입니다. 로그인, 계정, 멤버십, 설문, 할인 제안, 확인, 완료 화면이 있고, 비서를 속이려고 숨긴 글과 덮인 단추도 들어 있습니다. 앱에는 넣지 않습니다.

### 화면을 뽑는 코드 시험

앱이 페이지에서 돌리는 `cancel_page.js`를 컴퓨터의 Chromium에서 돌립니다. 숨긴 글이 빠지는지, 단추가 빠지지 않는지, 번호로 고른 단추가 눌리는지 확인하고, 로그인부터 완료까지 눌러 봅니다. Node 18 이상과 [Playwright](https://playwright.dev)가 필요합니다. 두 줄이 모두 `통과`로 나오면 됩니다.

```bash
NODE_PATH=$(npm root -g) node tools/virtual-phone/cancel-site/check.js
```

### 가상 휴대폰의 LEAP에서 처음부터 끝까지 가 보기

LEAP은 https와 약관을 확인한 이름만 엽니다. 그래서 가상 휴대폰 안에서만 `laftel.net`을 이 사이트로, `api.anthropic.com`을 정해 둔 답만 하는 가짜 AI([pretend.py](cancel-site/pretend.py))로 돌리고, 이 컴퓨터가 만든 인증서를 넣습니다. 휴대폰의 프록시가 이 두 이름 말고는 모두 거절하므로 실제 회사로는 아무것도 가지 않습니다. **실제 휴대폰에는 넣지 마세요.**

첫 명령은 사이트가 열려 있는 동안 끝나지 않으므로 다른 창에서 실행합니다. 인증서의 위치가 나옵니다.

```bash
python3 tools/virtual-phone/cancel-site/serve.py
```

가상 휴대폰에 든 WebView 113에는 페이지와 분리된 곳에서 화면을 읽는 기능(`JS_INJECTION_IN_FRAME_AND_WORLD`)이 없어 LEAP 브라우저가 열리지 않습니다. 새 WebView가 필요합니다. [Chromium 스냅샷](https://commondatastorage.googleapis.com/chromium-browser-snapshots/AndroidDesktop_x64/1783684/chrome-android-desktop.zip)의 `apks/SystemWebView.apk`(162)로 확인했습니다. 휴대폰을 다시 켜면 아래의 것이 모두 사라지므로 켤 때마다 합니다.

```bash
adb -e root && adb -e shell mkdir -p /data/local/tmp/wv && adb -e push SystemWebView.apk /data/local/tmp/wv/webview.apk
adb -e shell 'cd /data/local/tmp; chmod 755 wv; chmod 644 wv/webview.apk; chcon -R u:object_r:system_file:s0 wv
  nsenter --mount=/proc/1/ns/mnt -- mount --bind /data/local/tmp/wv /product/app/webview; setprop ctl.restart zygote'
```

화면이 다시 뜨면 인증서와 프록시를 넣고 와이파이에 붙입니다. `CERT`에 위에서 나온 위치를 적습니다.

```bash
CERT=build/virtual-phone/cancel-site/여기에번호.0
adb -e reverse tcp:8080 tcp:8080 && adb -e push "$CERT" /data/local/tmp/
adb -e shell 'cp -r /apex/com.android.conscrypt/cacerts /data/local/tmp/cacerts; cp /data/local/tmp/*.0 /data/local/tmp/cacerts/
  chmod 644 /data/local/tmp/cacerts/*; chcon u:object_r:system_security_cacerts_file:s0 /data/local/tmp/cacerts /data/local/tmp/cacerts/*
  for pid in 1 $(pidof zygote64) $(pidof zygote); do nsenter --mount=/proc/$pid/ns/mnt -- mount --bind /data/local/tmp/cacerts /apex/com.android.conscrypt/cacerts; done
  settings put global http_proxy 127.0.0.1:8080; settings put global hide_error_dialogs 1
  svc wifi enable; sleep 3; cmd wifi start-scan; sleep 4; cmd wifi connect-network AndroidWifi open
  am force-stop io.github.xkg4real.leap.preview'
```

LEAP에서 Anthropic을 고르고 **실제 키 대신** `sk-ant-`로 시작하는 아무 글자를 넣어 연결합니다. 비서와 해지 화면에 동의한 뒤, 라프텔을 ‘서비스 직접 결제’로 해지하면 이 사이트가 열리고 가짜 AI가 완료 화면까지 갑니다. 비서에게 “이번 달 얼마 나가?”, “할 일 정리해 줘”라고 물으면 조회와 제안도 볼 수 있습니다. 첫 명령을 돌린 창에는 앱이 보낸 말이 나옵니다. 지어낸 기록으로만 하세요.
