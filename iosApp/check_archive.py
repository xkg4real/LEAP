"""묶은 앱(.xcarchive)을 TestFlight에 올려도 되는지 본다. 서명과 Apple 계정이 필요 없다.

쓰는 법: python3 iosApp/check_archive.py <LEAP.xcarchive>
"""
import plistlib
import re
import subprocess
import sys
from pathlib import Path

# 한 번 올리면 바꿀 수 없다. 안드로이드의 스토어용 앱과 같다.
BUNDLE = "io.github.xkg4real.leap"
# 앱이 스스로 쓰는 설정을 읽고 쓰는 것. 이유 없이 쓰면 App Store Connect가 받지 않는다.
SETTINGS = {"NSPrivacyAccessedAPIType": "NSPrivacyAccessedAPICategoryUserDefaults", "NSPrivacyAccessedAPITypeReasons": ["CA92.1"]}
# 파일 시각, 남은 용량, 켜진 시각을 읽는 C 함수. 쓰면 위처럼 이유를 적어야 한다.
REASONED = re.compile(r"(?m)^_(f?stat(at)?|lstat|f?getattrlist(at|bulk)?|f?statv?fs|mach_absolute_time)$")


def problems(app):
    info = plistlib.loads((app / "Info.plist").read_bytes())
    print("버전", info["CFBundleShortVersionString"], "빌드", info["CFBundleVersion"], "이름", info.get("CFBundleDisplayName"), "최소 iOS", info["MinimumOSVersion"])
    if info["CFBundleIdentifier"] != BUNDLE:
        yield f"식별자가 {info['CFBundleIdentifier']}입니다. 정한 것은 {BUNDLE}입니다"
    if info.get("ITSAppUsesNonExemptEncryption") is not False:
        yield "암호화 신고 값(ITSAppUsesNonExemptEncryption)이 NO가 아닙니다"
    if info.get("UILaunchStoryboardName") != "LaunchScreen" or not any(app.glob("**/LaunchScreen.storyboardc/Info.plist")):
        yield "실행 화면 설정(UILaunchStoryboardName)이나 묶은 LaunchScreen이 없습니다"
    if not info.get("CFBundleIcons"):
        yield "앱 아이콘이 없습니다"
    privacy = app / "PrivacyInfo.xcprivacy"
    declared = plistlib.loads(privacy.read_bytes()) if privacy.exists() else {}
    if SETTINGS not in declared.get("NSPrivacyAccessedAPITypes", []):
        yield "앱 맨 위의 PrivacyInfo.xcprivacy에 설정을 쓰는 이유(CA92.1)가 없습니다"
    if declared.get("NSPrivacyTracking") is not False or declared.get("NSPrivacyCollectedDataTypes") != []:
        yield "PrivacyInfo.xcprivacy가 모으거나 추적하는 것이 있다고 적었습니다"
    names = subprocess.run(["nm", "-uj", app / "LEAP"], capture_output=True, text=True, check=True).stdout
    if found := sorted({match.group(0) for match in REASONED.finditer(names)}):
        print("이유를 밝혀야 할 수 있는 C 함수:", ", ".join(found))


if __name__ == "__main__":
    wrong = list(problems(Path(sys.argv[1]) / "Products/Applications/LEAP.app"))
    for line in wrong:
        print(f"::error::{line}")
    print("올려도 되는 모양입니다." if not wrong else "올리기 전에 고쳐야 합니다.")
    sys.exit(bool(wrong))
