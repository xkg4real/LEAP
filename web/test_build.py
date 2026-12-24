import re
import unittest
from html.parser import HTMLParser

import build

POLICY = build.POLICY.read_text(encoding="utf-8")
READY = re.sub("【[^】]*】", "값", re.sub("(?m)^> .*$", "", POLICY))


class Text(HTMLParser):
    def __init__(self):
        super().__init__()
        self.text, self.links, self.ids, self.outside = [], [], [], []

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if tag == "script" or "src" in attrs:
            self.outside.append(tag)
        if tag == "link" and not attrs["href"].startswith("data:"):
            self.outside.append(attrs["href"])
        if tag == "a":
            self.links.append(attrs["href"])
        if "id" in attrs:
            self.ids.append(attrs["id"])

    def handle_data(self, data):
        self.text.append(data)


def read(page):
    parser = Text()
    parser.feed(page)
    return parser


def squeeze(text):
    return re.sub(r"\s", "", text)


class PolicyPage(unittest.TestCase):
    def test_every_word_of_the_policy_is_on_the_page(self):
        shown = squeeze("".join(read(build.render(POLICY, draft=True)).text))
        for line in POLICY.splitlines():
            line = re.sub(r"\[([^\]]+)\]\([^)]+\)", r"\1", line).replace("**", "")
            line = re.sub(r"^(#+ (\d+\. )?LEAP |#+ |> |- |\d+\. )", "", line.strip()).split(" (Privacy")[0]
            for part in line.split("|"):
                if not re.fullmatch(r"[:\s-]*", part):
                    self.assertIn(squeeze(part), shown)
        self.assertNotIn("**", shown)
        self.assertNotIn("@@", shown)

    def test_a_draft_cannot_be_published_by_mistake(self):
        for text in (READY + "\n【날짜】", "> 초안입니다.\n" + READY):
            with self.assertRaises(SystemExit):
                build.render(text)
        self.assertNotIn("noindex", build.render(READY))
        self.assertIn("noindex", build.render(READY, draft=True))

    def test_the_page_loads_nothing_from_other_sites(self):
        page = build.render(READY)
        self.assertEqual([], read(page).outside)
        self.assertNotRegex(page, r"@import|url\(")

    def test_links_open_and_contents_point_to_sections(self):
        found = read(build.render(READY.replace("값", "help@example.com", 1)))
        self.assertIn("https://www.kopico.go.kr", found.links)
        self.assertIn("https://policies.google.com/privacy", found.links)
        inside = [link[1:] for link in found.links if link.startswith("#")]
        self.assertEqual([], [name for name in inside if name not in found.ids])
        self.assertEqual(len(found.ids), len(set(found.ids)))
        self.assertTrue(all(link.startswith(("#", "https://", "mailto:")) for link in found.links))

    def test_text_is_never_read_as_markup(self):
        self.assertEqual("&lt;b&gt; <strong>a &amp; b</strong>", build.inline("<b> **a & b**"))
        self.assertEqual("문서", build.inline("[문서](a.md)"))
        for broken in ("**열림", ):
            with self.assertRaises(ValueError):
                build.inline(broken)
        with self.assertRaises(ValueError):
            build.convert("# 가\n## 1. 나\n| a | b |\n|---|---|\n| c |")


if __name__ == "__main__":
    unittest.main()
