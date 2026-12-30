"""The assistant's instructions and tools. The app's shared code writes them and nobody words them again here.

AgentFileTest.kt exports agent.json from Prompt.kt, AgentTools.kt and CancelErrand.kt. A phone cannot send its
own instructions. It names an edition and fills blanks whose values are closed: a date, two switches and a
site that this file already knows.
"""
import hashlib
import json
from datetime import date
from pathlib import Path

FOLDER = Path(__file__).resolve().parent
WEEKDAYS = "월화수목금토일"


class Edition:
    def __init__(self, text: str):
        self.key = hashlib.sha256(text.encode()).hexdigest()[:8]
        data = json.loads(text)
        self._kinds, self._tools, self._sites, self._cancel = (data[name] for name in ("kinds", "tools", "sites", "cancel"))

    def tools(self, kind: str) -> list[dict]:
        return [{"name": name, **self._tools[name]} for name in self._kinds[kind]["tools"]]

    def instructions(self, kind: str, today: date, *, demo: bool = False, shops: bool = False, site: str = "") -> str:
        hint = self._sites.get(site)
        true = {"demo": demo, "shops": shops, "hint": hint is not None}
        parts = [part["text"] for part in self._kinds[kind]["instructions"]
                 if all(true[name] == wanted for name, wanted in part.get("when", {}).items())]
        blanks = {"{{date}}": f"{today.year}년 {today.month}월 {today.day}일", "{{weekday}}": WEEKDAYS[today.weekday()], "{{hint}}": hint or ""}
        text = "\n\n".join(parts)
        for blank, value in blanks.items():
            text = text.replace(blank, value)
        return text

    def cancel(self, service: str) -> str:
        """The one request that starts a cancellation."""
        return self._cancel["first"].replace("{{service}}", service)

    @property
    def again(self) -> str:
        """The only other sentence of the app in a cancellation: use a tool instead of prose."""
        return self._cancel["again"]


def editions(folder: Path = FOLDER) -> dict[str, Edition]:
    """The current file, and agent.<edition>.json for each older app that is still in use."""
    texts = [path.read_text(encoding="utf-8") for path in (folder / "agent.json", *sorted(folder.glob("agent.*.json")))]
    return {edition.key: edition for edition in map(Edition, texts)}
