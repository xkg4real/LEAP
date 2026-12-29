import re
import unittest
from html.parser import HTMLParser

import build

POLICY = build.POLICY.read_text(encoding="utf-8")
READY = re.sub("【[^】]*】", "값", re.sub("(?m)^> .*$", "", POLICY)) + "\n가나다 주식회사\n"
OPERATOR = {
    "company": "가나다 주식회사", "ceo": "김 <값>", "email": "help@example.com", "domain": "example.com",
}
BLANK = {key: f"【{key}】" for key in OPERATOR}
MADE = {file.name for file in build.SITE_DIR.iterdir() if file.suffix in build.ASSETS} | {f"{name}.html" for name in build.PAGES}


class Text(HTMLParser):
    def __init__(self):
        super().__init__()
        self.text, self.links, self.ids, self.files, self.pictures, self.headings = [], [], [], [], [], 0

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if "src" in attrs:
            self.files.append(attrs["src"])
        if tag == "link" and attrs["rel"] != "canonical" and not attrs["href"].startswith("data:"):
            self.files.append(attrs["href"])
        if tag == "img":
            self.pictures.append(attrs.get("alt", ""))
        if tag == "a":
            self.links.append(attrs["href"])
        if "id" in attrs:
            self.ids.append(attrs["id"])
        self.headings += tag == "h1"

    def handle_data(self, data):
        self.text.append(data)


def read(page):
    parser = Text()
    parser.feed(page)
    return parser


def squeeze(text):
    return re.sub(r"\s", "", text)


class Site(unittest.TestCase):
    def test_every_word_of_the_policy_is_on_the_page(self):
        shown = squeeze("".join(read(build.render(POLICY, BLANK, draft=True)["privacy.html"]).text))
        for line in POLICY.splitlines():
            line = re.sub(r"\[([^\]]+)\]\([^)]+\)", r"\1", line).replace("**", "")
            line = re.sub(r"^(#+ (\d+\. )?LEAP |#+ |> |- |\d+\. )", "", line.strip()).split(" (Privacy")[0]
            for part in line.split("|"):
                if not re.fullmatch(r"[:\s-]*", part):
                    self.assertIn(squeeze(part), shown)
        self.assertNotIn("**", shown)
        self.assertNotIn("@@", shown)

    def test_a_draft_cannot_be_published_by_mistake(self):
        wrong = [(READY + "\n【날짜】", OPERATOR), ("> 초안입니다.\n" + READY, OPERATOR), (READY.replace("가나다", "라마바"), OPERATOR)]
        wrong += [(READY, OPERATOR | {key: value}) for key in OPERATOR for value in ("【빈칸】", " ")]
        for policy, operator in wrong:
            with self.subTest(operator=operator), self.assertRaises(SystemExit):
                build.render(policy, operator)
        for name, page in build.render(READY, OPERATOR).items():
            self.assertNotIn("noindex", page, name)
            self.assertNotIn("【", page, name)
        for name, page in build.render(POLICY, BLANK, draft=True).items():
            self.assertIn("noindex", page, name)
            self.assertIn("검토용 초안입니다", page, name)

    def test_pages_use_only_files_that_go_with_them(self):
        for name, page in build.render(READY, OPERATOR).items():
            self.assertEqual([], [file for file in read(page).files if file not in MADE], name)
            self.assertNotRegex(page, r"@import|url\(", name)
        style = (build.SITE_DIR / "site.css").read_text(encoding="utf-8")
        self.assertNotIn("@import", style)
        self.assertEqual([], [file for file in re.findall(r"url\(([^)]+)\)", style) if file not in MADE])
        self.assertNotRegex((build.SITE_DIR / "site.js").read_text(encoding="utf-8"), r"https?:|fetch\(|import|localStorage|cookie")

    def test_links_open_and_point_to_real_places(self):
        found = {name: read(page) for name, page in build.render(READY, OPERATOR).items()}
        self.assertIn("https://www.kopico.go.kr", found["privacy.html"].links)
        for name, page in found.items():
            self.assertEqual(len(page.ids), len(set(page.ids)), name)
            self.assertEqual(1, page.headings, name)
            self.assertIn("mailto:help@example.com", page.links, name)
            self.assertTrue(all(page.pictures), name)
            for link in page.links:
                if link.startswith(("https://", "mailto:")):
                    continue
                file, _, part = link.partition("#")
                self.assertIn(file or name, found, link)
                if part:
                    self.assertIn(part, found[file or name].ids, link)

    def test_the_font_has_every_letter_on_the_pages(self):
        # 글꼴 파일에는 KS X 1001의 한글 2,350자와 쓰는 기호만 넣었다.
        page = "".join("".join(read(page).text) for page in build.render(POLICY, BLANK, draft=True).values())
        self.assertEqual("", "".join(sorted({letter for letter in page if "가" <= letter <= "힣" and len(letter.encode("euc-kr", "replace")) != 2})))

    def test_the_next_site_is_only_a_draft(self):
        policy = build.NEXT_POLICY.read_text(encoding="utf-8")
        pages = {name: read(page) for name, page in build.render(policy, OPERATOR, next=True).items()}
        made = MADE | {file.name for file in build.NEXT_DIR.iterdir() if file.suffix in build.ASSETS}
        letters = set()
        for name, page in pages.items():
            self.assertIn("검토용 초안입니다", "".join(page.text), name)
            self.assertEqual([], [file for file in page.files if file not in made], name)
            self.assertEqual((1, len(page.ids)), (page.headings, len(set(page.ids))), name)
            for link in page.links:
                file, _, part = link.partition("#")
                if not link.startswith(("https://", "mailto:")):
                    self.assertTrue(not part or part in pages[file or name].ids, link)
            letters |= set("".join(page.text))
        self.assertIn("금융 비서 AI", "".join(pages["index.html"].text))
        self.assertEqual("", "".join(sorted(letter for letter in letters if "가" <= letter <= "힣" and len(letter.encode("euc-kr", "replace")) != 2)))
        # 앱에 없는 기능을 지금 사이트에 쓰지 않는다.
        for name, page in build.render(READY, OPERATOR).items():
            self.assertNotIn("next.", page, name)
            self.assertNotIn("금융 비서", page, name)

    def test_text_is_never_read_as_markup(self):
        self.assertIn("김 &lt;값&gt;", build.render(READY, OPERATOR)["index.html"])
        self.assertEqual("&lt;b&gt; <strong>a &amp; b</strong>", build.inline("<b> **a & b**"))
        self.assertEqual("문서", build.inline("[문서](a.md)"))
        for broken in ("**열림", ):
            with self.assertRaises(ValueError):
                build.inline(broken)
        with self.assertRaises(ValueError):
            build.convert("# 가\n## 1. 나\n| a | b |\n|---|---|\n| c |")
        with self.assertRaises(ValueError):
            build.fill("@@TITLE@@ @@NAME@@", {"TITLE": "가"})


if __name__ == "__main__":
    unittest.main()
