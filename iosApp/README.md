# iosApp

아이폰 앱입니다. Swift와 SwiftUI로 만들고, 알림을 읽는 규칙은 안드로이드와 같은 공용 코어(`shared`)를 씁니다.

> 지금은 **1단계 뼈대**입니다. 지어낸 알림 7건을 공용 코어로 읽어 보여 주는 개발용 화면 하나만 있습니다. 실제 알림을 읽거나 기록을 저장하는 기능은 없고, 스토어에 올리지 않습니다.

## 구성

| 파일 | 하는 일 |
|---|---|
| `LEAP/PaymentReader.swift` | Swift에서 공용 코어를 부르는 유일한 곳. 결과를 Swift 타입으로 바꿔 화면에 넘김 |
| `LEAP/ReadingCheckView.swift` | 읽은 결과를 보여 주는 개발용 화면 |
| `LEAP/Example.swift` | 지어낸 알림. 실제 알림 원문을 넣지 않습니다 |
| `LEAPTests/` | 공용 코어의 결과가 Swift로 그대로 넘어오는지 확인 |
| `LEAP.xcodeproj` | 빌드 단계 **공용 코어 빌드**가 Gradle을 불러 `Shared` 프레임워크를 만듦 |

최소 버전은 iOS 26입니다. 결제 알림을 넘겨받을 단축어 알림 자동화는 iOS 27부터 있습니다. 앱 식별자 `io.github.xkg4real.leap.dev`는 개발용이며, 스토어용 식별자는 Apple 계정을 만들 때 정합니다.

## 맥 없이 빌드하기

GitHub의 맥 러너가 [iOS 작업](../.github/workflows/ios.yml)을 실행합니다. **Actions → iOS → Run workflow**를 누릅니다. 이 버튼은 작업 파일이 `main`에 있을 때 보입니다. 비공개 저장소에서는 [분당 요금](https://docs.github.com/en/billing/reference/actions-runner-pricing)이 붙을 수 있어 자동으로 돌리지 않습니다.

한 번 실행하면 다음을 확인합니다.

1. 공용 코어 시험을 아이폰 시뮬레이터에서 실행
2. 앱 빌드와 Swift 시험
3. 밝은 화면, 어두운 화면, 큰 글자 화면 찍기. 실행 결과의 `leap-ios`에서 받습니다
4. 서명하지 않은 실기기용 빌드

## 맥에서 빌드하기

Xcode 27과 JDK 17이 필요합니다. Android SDK는 없어도 됩니다. `LEAP.xcodeproj`를 열어 실행하거나 저장소 루트에서 다음 명령을 씁니다.

```sh
./gradlew --configure-on-demand :shared:iosSimulatorArm64Test
```

## 다음 단계

| 단계 | 할 일 | 먼저 필요한 것 |
|---|---|---|
| 2 | AI 답변, 목표, 자산 계산을 공용 코어로 옮기기 | 없음 |
| 3 | 기록 화면과 저장소. 파일은 OS 파일 보호를 쓰고 iCloud 백업에서 뺌 | 2단계 |
| 4 | 단축어 알림 자동화가 부르는 앱 인텐트 | 실제 아이폰, Apple 개발자 프로그램 |

- iOS에는 안드로이드의 인터넷 권한 같은 것이 없어, 앱이 통신하지 않는다는 것을 권한으로 보여 줄 수 없습니다. 네트워크 코드를 넣지 않고, 실기기에서 **앱 개인정보 보호 리포트**로 확인해야 합니다.
- 알림 자동화가 일부 알림에 실행되지 않는다는 [개발자 보고](https://developer.apple.com/forums/thread/852334)가 있습니다. 4단계를 만들기 전에 실제 아이폰에서 누락률부터 확인합니다.
