# 스토어에 올리는 방법

> 아직 올리지 않았습니다. 처리방침의 빈칸을 채우고, 최종 실기기 점검을 통과한 뒤 진행합니다.

## 무엇을 올리는가

| 앱 | 식별자 | 쓰는 곳 |
|---|---|---|
| **LEAP** (`release`) | `io.github.xkg4real.leap` | Google Play. 인터넷 권한 없음 |
| LEAP 체험판 (`preview`) | `io.github.xkg4real.leap.preview` | APK를 직접 설치하는 시험용. 스토어용과 코드와 권한이 같음 |
| LEAP 1.0 준비 (`online`) | `io.github.xkg4real.leap.online` | 외부 AI를 넣은 다음 버전. CI에서 만들고 검사만 함 |
| LEAP AI Lab (`lab`) | `io.github.xkg4real.leap.lab` | 가상 데이터로만 AI를 시험 |

- CI는 스토어용 앱을 **서명하지 않고** 만들어 체험판과 권한이 같은지, 인터넷 권한과 외부 AI 코드가 없는지 확인합니다. 서명 키는 저장소와 CI에 두지 않습니다.
- 처리방침에 빈칸 `【 】`이 남아 있으면 서명한 파일을 만들 수 없습니다.
- 코드 축소(R8)는 껐습니다. 켜면 시험한 체험판과 다른 코드가 나가기 때문입니다. 앱 묶음은 약 12MB입니다. 실기기 점검을 마친 뒤 따로 시험하고 켤 수 있습니다.
- 체험판과 식별자가 달라 기록이 자동으로 이어지지 않습니다. 체험판에서 **백업 파일 만들기**를 하고 스토어 앱에서 되살리면 옮길 수 있습니다.

## 1. 업로드 키 만들기 (처음 한 번)

Google Play는 앱 서명 키를 Google이 보관하고, 개발자는 **업로드 키**로 서명한 파일을 올립니다. 업로드 키는 잃어버려도 Play Console에서 재설정을 요청할 수 있습니다. 그래도 파일과 암호를 저장소, 채팅, 이메일에 올리지 말고 따로 보관하세요.

PowerShell에서 실행합니다. JDK가 필요하며 Android Studio를 설치했다면 그 안에 들어 있습니다. 암호는 명령에 적지 않고 물어볼 때 입력합니다.

```powershell
keytool -genkeypair -v -keystore "$HOME\leap-upload.jks" -alias leap-upload -keyalg RSA -keysize 4096 -validity 10000
```

## 2. 올릴 파일 만들기

저장소 폴더의 PowerShell에서 실행합니다. 암호는 화면에 보이지 않게 입력합니다. PowerShell 창을 닫으면 값도 사라집니다.

```powershell
$env:LEAP_UPLOAD_KEYSTORE = "$HOME\leap-upload.jks"
$env:LEAP_UPLOAD_KEY_ALIAS = "leap-upload"
$p = Read-Host "업로드 키 암호" -AsSecureString
$env:LEAP_UPLOAD_STORE_PASSWORD = [Net.NetworkCredential]::new("", $p).Password
$env:LEAP_UPLOAD_KEY_PASSWORD = $env:LEAP_UPLOAD_STORE_PASSWORD
.\gradlew.bat :androidApp:bundleRelease
```

만들어진 파일은 `androidApp\build\outputs\bundle\release\androidApp-release.aab`입니다. 올릴 때마다 `androidApp/build.gradle.kts`의 `versionCode`가 이전보다 커야 합니다.

## 3. 올리는 순서

1. 운영 법인의 이름으로 **조직 계정**을 만들고 확인을 받습니다. D-U-N-S 번호, 법인 소유의 웹사이트, 공식 이메일과 전화번호가 필요합니다. [준비할 것](privacy-release.md#play-개발자-계정은-조직-계정으로-만듭니다)
2. [웹사이트](../web/README.md)를 공개하고 처리방침 주소를 확인합니다. 조직 계정을 확인할 때 웹사이트를 보므로 1번보다 먼저 공개해도 됩니다.
3. [스토어 등록 문구](store-listing.md)와 이미지, 데이터 보안과 금융 기능 답변을 넣습니다.
4. **내부 테스트**에 올려 스토어에서 설치한 앱으로 [최종 실기기 점검표](device-test.md)를 다시 확인합니다.
5. 비공개 테스트를 거쳐 정식 출시를 신청합니다. 새 개인 계정에는 비공개 테스트 인원과 기간 조건이 붙을 수 있으니 Play Console의 안내를 확인하세요.
