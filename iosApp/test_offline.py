import plistlib
import re
import unittest
import xml.etree.ElementTree as ET
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
# 앱에 들어가는 것만 본다. 시험 폴더는 앱에 들어가지 않는다.
APP = [path for path in (ROOT / "iosApp/LEAP").rglob("*") if path.is_file() and not path.name.startswith(".")]
SOURCES = {path.name: path.read_text(encoding="utf-8") for path in APP if path.suffix == ".swift"}

# 지금 쓰는 전부다. 새 것이 필요하면 스스로 통신하지 않는지 확인한 뒤 더한다.
IMPORTS = {"SwiftUI", "UIKit", "Foundation", "FoundationModels", "Observation", "Shared", "UniformTypeIdentifiers", "UserNotifications", "CoreText", "CryptoKit", "CommonCrypto"}
# 위의 프레임워크에 든 통신 코드. 주소를 iOS에 넘기는 openURL은 브라우저나 메일 앱이 여는 것이라 막지 않는다.
NETWORK = re.compile(
    r"URL(Session|Request|Connection|Download|Protocol)|AsyncImage|resourceBytes|socket|CF(Read|Write)?Stream|CFHTTP|CFHost|getStreamsToHost|getaddrinfo|ubiquit"
    r"|(?-i:\b(CF|NS)?NetService|\bNW[A-Z])|WKWebView|registerForRemoteNotifications|\bfor\s+try\s+await\b"
    # HTML을 글로 바꾸면 그 안의 그림을 내려받는다.
    r"|AttributedString\s*\(\s*(data|url|html|fileURL)\s*:|DocumentType|DocumentReadingOption", re.I)
# 인터넷 주소의 `lines`는 내려받으며 한 줄씩 읽는다. 앱이 만든 이 둘은 화면에 보일 줄이다.
LINES = re.compile(r"(\w*[)\]!?]*)\s*\.lines\b")
OWNERS = {"conversation", "day"}
# 파일을 읽는 이름이지만 인터넷 주소를 넘기면 통신한다. 배열에 더하는 append(contentsOf:)는 아니다.
READS = re.compile(r"(?:\b[A-Z]\w*|\.init)\s*\(\s*contentsOf")
FILES = {"LaunchScene.swift": 1, "LedgerFile.swift": 1, "LicenseViews.swift": 1, "MoreView.swift": 1}
# 공용 코드가 쓰는 라이브러리를 적는 여러 방법. `commonMainImplementation(…)`이나 `add("commonMainApi", …)`처럼도 적는다.
LIBRARY = re.compile(r"(?:implementation|api|compileOnly|runtimeOnly)\b\"?\s*[(,)]+\s*([^\n]*[^\s)][^\n]*)", re.I)
OURS = ("io.github.xkg4real.leap.", "kotlin.")


def imports(source):
    return re.findall(r"(?m)(?:^|;)[ \t]*(?:(?:@\w+(?:\([^)\n]*\))?|public|internal|private|fileprivate|package)\s+)*import\s+(?:(?:class|struct|enum|protocol|func|var|let|typealias)\s+)?(\w+)", source)


class OfflineTest(unittest.TestCase):
    """iOS에는 인터넷 권한이 없다. 통신하지 않는다는 약속은 통신하는 코드가 없다는 것으로만 지킨다."""

    def test_model_route_is_limited_to_device_examples(self):
        local = "LocalRuleHelp.swift"
        self.assertEqual([local], [name for name, source in SOURCES.items() if "FoundationModels" in imports(source)])
        source = SOURCES[local]
        self.assertIn("SystemLanguageModel.default.availability", source)
        self.assertIn("example(for: output.content, in: choices)", source)
        self.assertNotRegex(source, r"\b(Ledger|LedgerModel|LedgerFile|URL)\b")

    def test_the_app_has_no_code_that_connects(self):
        self.assertGreater(len(SOURCES), 50)
        self.assertEqual(IMPORTS, {name for source in SOURCES.values() for name in imports(source)})
        self.assertEqual({}, {name: found[0] for name, source in SOURCES.items() if (found := NETWORK.search(source))})
        self.assertEqual(OWNERS, {owner for source in SOURCES.values() for owner in LINES.findall(source)})
        self.assertEqual(FILES, Counter(name for name, source in SOURCES.items() for _ in READS.findall(source)))
        # Xcode는 이 폴더에 넣은 Objective-C나 C도 앱에 넣는다.
        self.assertEqual({".swift", ".md", ".xcprivacy", ".storyboard"}, {path.suffix for path in APP if "Assets.xcassets" not in path.parts})
        # Apple에 내는 선언도 같은 약속을 한다.
        declared = plistlib.loads((ROOT / "iosApp/LEAP/PrivacyInfo.xcprivacy").read_bytes())
        self.assertEqual((False, [], []), tuple(declared[f"NSPrivacy{name}"] for name in ("Tracking", "TrackingDomains", "CollectedDataTypes")))

    def test_launch_screen_is_static(self):
        screens = [path for path in APP if path.suffix == ".storyboard"]
        self.assertEqual([ROOT / "iosApp/LEAP/LaunchScreen.storyboard"], screens)
        screen = ET.parse(screens[0]).getroot()
        self.assertEqual("YES", screen.get("launchScreen"))
        for node in screen.iter():
            self.assertNotIn(node.tag, {"connections", "webView", "wkWebView"})
            self.assertNotIn("customClass", node.attrib)
            self.assertFalse(any("://" in value for value in node.attrib.values()))

    def test_nothing_from_outside_comes_with_the_app(self):
        project = (ROOT / "iosApp/LEAP.xcodeproj/project.pbxproj").read_text(encoding="utf-8")
        self.assertNotIn("SwiftPackage", project)
        self.assertEqual({"Shared"}, set(re.findall(r'"-framework",\s*"?(\w+)', project)))
        # 앱에 들어가는 폴더는 LEAP 하나다. 확장이나 위젯을 더하면 그 폴더도 위의 APP에 넣는다.
        self.assertEqual(["LEAP", "LEAPTests", "LEAPUITests"], sorted(re.findall(r"isa = PBXFileSystemSynchronizedRootGroup;\s*path = (\w+)", project)))
        self.assertEqual(3, project.count("isa = PBXNativeTarget"))
        self.assertNotIn(".swift", project)
        # 공용 코드에는 iOS의 기능을 부르는 자리도, 외부 라이브러리도 없다.
        self.assertEqual({"commonMain", "commonTest", "jvmTest"}, {path.name for path in (ROOT / "shared/src").iterdir() if path.is_dir()})
        build = (ROOT / "shared/build.gradle.kts").read_text(encoding="utf-8")
        self.assertEqual(['kotlin("test"))'], LIBRARY.findall(build))
        self.assertNotIn("cinterop", build)
        shared = [path.read_text(encoding="utf-8") for path in (ROOT / "shared/src/commonMain").rglob("*.kt")]
        self.assertGreater(len(shared), 50)
        self.assertEqual([], [name for source in shared for name in re.findall(r"(?m)^import\s+(\S+)", source) if not name.startswith(OURS)])

    # 찾는 글자가 틀려 아무것도 못 찾는 검사가 되는 것을 막는다.
    def test_the_check_finds_what_it_looks_for(self):
        for line in ("import Network", "  @preconcurrency import WebKit", "import class SafariServices.SFSafariViewController", "internal import CFNetwork",
                     "import Foundation; import Network", "import Foundation;import WebKit", "@_spi(X) import Network"):
            self.assertFalse(set(imports(line)) <= IMPORTS, line)
        for line in ("URLSession.shared.data(from: url)", "var request = URLRequest(url: url)", "AsyncImage(url: url)", "let fd = socket(AF_INET, SOCK_STREAM, 0)", "Stream.getStreamsToHost(withName: host, port: 443)", "NSUbiquitousKeyValueStore.default",
                     "NetServiceBrowser()", "CFNetServiceCreate(nil)", "NWConnection(host: host, port: 443, using: .tls)", "UIApplication.shared.registerForRemoteNotifications()",
                     "for try await line in page\n    .lines {", "for try await line in feed {",
                     "NSAttributedString(data: html, options: [:], documentAttributes: nil)", "let kind: NSAttributedString.DocumentType = .html"):
            self.assertRegex(line, NETWORK)
        for line in ("url.lines", "page\n    .lines", 'page.appending(path: "a").lines', "URL(string: site)!.lines"):
            self.assertFalse(set(LINES.findall(line)) <= OWNERS, line)
        for line in ("try Data(contentsOf: url)", "let text: String = try .init(contentsOf: url)", "try String(\n    contentsOf: url, encoding: .utf8\n)"):
            self.assertRegex(line, READS)
        for line in ("implementation(libs.ktor)", "commonMainImplementation(libs.ktor)", '"commonMainImplementation"("io.ktor:ktor-client-core:3")', 'add("commonMainApi", libs.ktor)', "implementation(\n    libs.ktor.client.core\n)"):
            self.assertTrue(LIBRARY.findall(line), line)
        for line in ("openURL(link)", "await UIApplication.shared.open(url)", "head.append(contentsOf: $0)", "await say(day.lines)", "conversation.lines.count", "enum InternetService {"):
            self.assertIsNone(NETWORK.search(line) or READS.search(line), line)
            self.assertLessEqual(set(LINES.findall(line)), OWNERS, line)


if __name__ == "__main__":
    unittest.main()
