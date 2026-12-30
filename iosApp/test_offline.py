import re
import unittest
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
# 앱에 들어가는 소스만 본다. 시험 폴더는 앱에 들어가지 않는다.
SOURCES = {path.name: path.read_text(encoding="utf-8") for path in (ROOT / "iosApp/LEAP").rglob("*.swift")}

# 지금 쓰는 전부다. 새 것이 필요하면 스스로 통신하지 않는지 확인한 뒤 더한다.
IMPORTS = {"SwiftUI", "UIKit", "Foundation", "Observation", "Shared", "UniformTypeIdentifiers", "UserNotifications", "CoreText", "CryptoKit", "CommonCrypto"}
# 위의 프레임워크에 든 통신 코드. 주소를 iOS에 넘기는 openURL은 브라우저나 메일 앱이 여는 것이라 막지 않는다.
NETWORK = re.compile(r"URL(Session|Request|Connection|Download|Protocol)|AsyncImage|resourceBytes|socket|CF(Read|Write)?Stream|CFHTTP|CFHost|getStreamsToHost|getaddrinfo|NetService|ubiquit", re.I)
# 파일을 읽는 이름이지만 인터넷 주소를 넘기면 통신한다. 배열에 더하는 append(contentsOf:)는 아니다.
READS = re.compile(r"(?:\b[A-Z]\w*|\.init)\(contentsOf")
FILES = {"LedgerFile.swift": 1, "LicenseViews.swift": 1, "MoreView.swift": 1}


def imports(source):
    return re.findall(r"(?m)^\s*(?:(?:@\w+|public|internal|private|fileprivate|package)\s+)*import\s+(?:(?:class|struct|enum|protocol|func|var|let|typealias)\s+)?(\w+)", source)


class OfflineTest(unittest.TestCase):
    """iOS에는 인터넷 권한이 없다. 통신하지 않는다는 약속은 통신하는 코드가 없다는 것으로만 지킨다."""

    def test_the_app_has_no_code_that_connects(self):
        self.assertGreater(len(SOURCES), 50)
        self.assertEqual(IMPORTS, {name for source in SOURCES.values() for name in imports(source)})
        self.assertEqual({}, {name: found[0] for name, source in SOURCES.items() if (found := NETWORK.search(source))})
        self.assertEqual(FILES, Counter(name for name, source in SOURCES.items() for _ in READS.findall(source)))

    def test_nothing_from_outside_comes_with_the_app(self):
        project = (ROOT / "iosApp/LEAP.xcodeproj/project.pbxproj").read_text(encoding="utf-8")
        self.assertNotIn("SwiftPackage", project)
        self.assertEqual({"Shared"}, set(re.findall(r'"-framework",\s*"?(\w+)', project)))
        # 공용 코드에는 iOS의 기능을 부르는 자리도, 외부 라이브러리도 없다.
        self.assertEqual({"commonMain", "commonTest", "exam", "jvmTest"}, {path.name for path in (ROOT / "shared/src").iterdir() if path.is_dir()})
        build = (ROOT / "shared/build.gradle.kts").read_text(encoding="utf-8")
        self.assertEqual(['kotlin("test")'], re.findall(r"\b(?:implementation|api|compileOnly|runtimeOnly)\((.+)\)", build))
        self.assertNotIn("cinterop", build)

    # 찾는 글자가 틀려 아무것도 못 찾는 검사가 되는 것을 막는다.
    def test_the_check_finds_what_it_looks_for(self):
        for line in ("import Network", "  @preconcurrency import WebKit", "import class SafariServices.SFSafariViewController", "internal import CFNetwork"):
            self.assertFalse(set(imports(line)) <= IMPORTS, line)
        for line in ("URLSession.shared.data(from: url)", "var request = URLRequest(url: url)", "AsyncImage(url: url)", "let fd = socket(AF_INET, SOCK_STREAM, 0)", "Stream.getStreamsToHost(withName: host, port: 443)", "NSUbiquitousKeyValueStore.default"):
            self.assertRegex(line, NETWORK)
        for line in ("try Data(contentsOf: url)", "let text: String = try .init(contentsOf: url)"):
            self.assertRegex(line, READS)
        for line in ("openURL(link)", "await UIApplication.shared.open(url)", "head.append(contentsOf: $0)"):
            self.assertIsNone(NETWORK.search(line) or READS.search(line), line)


if __name__ == "__main__":
    unittest.main()
