# 스토어에 올리는 방법

> 아직 올리지 않았습니다. 처리방침의 빈칸을 채우고, 최종 실기기 점검을 통과한 뒤 진행합니다.

## 무엇을 올리는가

| 앱 | 식별자 | 쓰는 곳 |
|---|---|---|
| **LEAP** (`release`) | `io.github.xkg4real.leap` | Google Play. 인터넷 권한 없음 |
| LEAP 체험판 (`preview`) | `io.github.xkg4real.leap.preview` | APK를 직접 설치하는 시험용. 스토어용 코드에 [실제 AI 연결](real-ai.md)과 인터넷 권한을 더함 |
| LEAP 1.0 준비 (`online`) | `io.github.xkg4real.leap.online`. 서버 주소를 넣고 만들면 `io.github.xkg4real.leap` | 외부 AI를 넣은 다음 버전. CI에서 만들고 검사만 함. 서버 주소를 넣으면 업로드 키가 있어야 만들어진다. 올리기 전에 `src/online`의 앱 이름을 ‘LEAP’으로 바꾼다 |

- CI는 스토어용 앱을 **서명하지 않고** 만들어 인터넷 권한과 외부 AI 코드가 없는지 확인합니다. 체험판의 권한은 여기에 인터넷 하나만 더한 것과 같아야 합니다. 안드로이드 서명 키는 저장소와 CI에 두지 않습니다. 아이폰은 맥이 없어 Apple이 서명 키를 맡고, 올릴 때만 [Apple의 키를 GitHub 비밀값으로](iphone-install.md#3-올리는-키-만들기-컴퓨터) 둡니다.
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

서버에 연결한 1.0도 같은 네 값을 쓰고, 마지막 줄만 [배포 안내](../deploy/README.md#앱-만들기)의 명령으로 바꿉니다.

## 3. 올리는 순서

1. 개발자 계정을 만들고 본인 또는 조직을 확인합니다. 계정 유형은 [공개 준비 문서](privacy-release.md)의 근거를 보고 정합니다.
2. [처리방침 페이지](../web/README.md)를 공개하고 주소를 확인합니다.
3. [스토어 등록 문구](store-listing.md)와 이미지, 데이터 보안과 금융 기능 답변을 넣습니다.
4. **내부 테스트**에 올려 스토어에서 설치한 앱으로 [최종 실기기 점검표](device-test.md)를 다시 확인합니다.
5. 비공개 테스트를 거쳐 정식 출시를 신청합니다. 새 개인 계정에는 비공개 테스트 인원과 기간 조건이 붙을 수 있으니 Play Console의 안내를 확인하세요.
