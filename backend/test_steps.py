"""The talks of the app and this server, word for word. AiGateStepTest.kt and GateBrainTest.kt look at the same file.

  python -m backend.test_steps --export    Write ml/steps.json again after the format or the edition has changed.

The replies are what the real server says when a scripted vendor answers it. Only a state is replaced by its number: it is
sealed anew each time, and the phone hands it back without looking into it.
"""
import contextlib
import json
import sys
import unittest
from unittest import mock

from backend import assistant
from backend import test_assistant as base
from ml import agent, vendors

FILE = agent.FOLDER / "steps.json"
OPEN = {"edition": base.EDITION.key, "today": "2026-12-29"}
CHAT, DAILY = {"kind": "chat", **OPEN}, {"kind": "daily", **OPEN}
PLAIN = {"demo": False, "shops": False}


def calls(*made):
    """GPT-6 Luna calls tools with these arguments, a string that the model wrote."""
    def answer(company):
        data = base.reply(company, *((one, name) for one, name, _ in made))
        for item, (_, _, arguments) in zip(data["output"][1:], made, strict=True):
            item["arguments"] = arguments
        return data
    return answer


def says(text):
    return lambda company: base.reply(company, says=text)


def stop(why):
    return next(data for data, reason in base.TALK["companies"]["luna"]["stops"] if reason == why)


# A step is what the phone sends and how the vendor answers it. "state" is filled in from the reply before.
TALKS = [
    ("묻고 조회하고 고쳐 쓴다", {}, [
        ({**CHAT, **PLAIN, "before": [
            {"mine": True, "text": "넷플릭스 지워줘"},
            {"mine": False, "text": "지울까요?\n아래 카드에서 확인해 주세요.", "cards": [
                {"title": "넷플릭스 삭제", "rows": [["금액", "17,000원"], ["결제일", "매달 12일"]]},
                {"title": "월급 확인", "rows": []}], "state": "저장 전"},
            {"mine": True, "text": "응"},
            {"mine": False, "text": "앱이 답함"},
            {"mine": False, "text": "", "cards": [{"title": "티빙 \"베이직\"", "rows": [["금액", "USD 5.99/월"]]}], "state": "그만둠"}],
          "say": "이번 달 얼마 나가?\n넷플 \\ \"저번\" 거도 🎬"},
         calls(("call_1", "overview", "{}"), ("call_2", "list_charges", '{"month":null,"query":"넷플 \\"저번\\"","kind":"all"}'))),
        ({"results": [{"id": "call_1", "content": '{"month_total":"106,900원","left":"모름"}'},
                      {"id": "call_2", "content": "month는 이번 달부터 12개월 뒤까지예요.", "failed": True}]},
         calls(("call_3", "calculate", '{"expression":"106,900원 / 2","assume":null}'))),
        ({"results": [{"id": "call_3", "content": '{"result":"53,450원"}'}], "note": "이제 도구를 더 부르지 말고 지금까지 조회한 값으로 답해 주세요."},
         says("이번 달 정기지출은 106,900원이에요.\n- 넷플릭스가 가장 커요.")),
        ({"say": "방금 쓴 것은 사용자에게 보이지 않았어요. 아래를 고쳐 처음부터 다시 써 주세요.\n- 17,001원은 조회한 값이 아니에요"},
         says("이번 달 정기지출은 106,900원이에요.")),
    ]),
    ("매일 먼저 살펴본다", {}, [
        ({**DAILY, **PLAIN, "say": "오늘 할 일을 살펴봐 주세요."}, calls(("call_1", "calendar", '{"from":"2026-12-29","to":"2027-01-04"}'))),
        ({"results": [{"id": "call_1", "content": "{}"}]}, calls(("call_2", "report_today", '{"items":[]}'))),
    ]),
    ("예시를 보며 결제한 곳까지 보낸다. AI가 답하지 않는다", {}, [({**CHAT, "demo": True, "shops": True, "say": "달빛식당에서 얼마 썼어?"}, stop("refused"))]),
    ("답이 길어 잘린다", {}, [({**CHAT, **PLAIN, "say": "전부 알려 줘"}, stop("cut"))]),
    ("답은 있지만 이어 갈 수 없다", {"MAX_STATE": 10}, [({**CHAT, **PLAIN, "say": "전부 알려 줘"}, says("답이에요."))]),
]


def fill(value, states):
    return {**value, "state": states[-1]} if "kind" not in value else value


def talks(steps, answer):
    """Hand each request with its real state to the server and give the pairs with the states numbered."""
    states, told = [], []
    for request, vendor in steps:
        reply = answer(fill(request, states), vendor)
        assert reply.status_code == 200, reply.text
        shown = reply.json()
        # In the order of the guide: the state first.
        sent = request if "kind" in request else {"state": f"state_{len(states)}", **request}
        if shown.get("state"):
            states.append(shown["state"])
            shown["state"] = f"state_{len(states)}"
        told.append({"request": sent, "reply": shown})
    return told


class Played:
    """One server for one talk, with the vendor's answers put in as they are needed."""

    def __init__(self, **changes):
        self.case = base.AssistantTest()
        self.case.setUp()
        self.client = self.case.open(engines=[base.LUNA], **changes)

    def __call__(self, request, vendor):
        self.case.company.replies = [vendor]
        return self.case.post(self.client, request)

    def close(self):
        self.case.doCleanups()


def errors():
    """Every refusal of the guide, asked for from the server that gives it."""
    ask, told = {**CHAT, **PLAIN, "say": "질문"}, []

    def refused(name, reply, code):
        assert reply.json().get("code") == code, (name, reply.text)
        told.append({"when": name, "status": reply.status_code, "body": reply.json()})

    def go(state, call="call_1"):
        return {"state": state, "results": [{"id": call, "content": "x"}]}
    tool = calls(("call_1", "overview", "{}"))
    play = Played(usd=9, daily_usd=9)
    refused("세션이 없다", play.client.post("/v1/agent", json=ask), "session")
    refused("모르는 판이다", play({**ask, "edition": "00000000"}, tool), "edition")
    first = play(ask, tool).json()["state"]
    assert play(go(first), tool).status_code == 200
    refused("이미 쓴 state다", play(go(first), tool), "state")
    refused("길이를 적지 않았다", play.client.post("/v1/agent", content=iter([b"{}"]), headers=play.case.headers[base.INSTALL]), "invalid")
    refused("요청이 256KB를 넘는다", play({**ask, "say": "가" * assistant.MAX_BODY}, tool), "too_long")
    refused("휴대폰의 날짜가 다르다", play({**ask, "today": "2026-12-26"}, tool), "date")
    refused("비밀번호로 보인다", play({**ask, "say": "내 비밀번호는 abcd"}, tool), "private")
    refused("형식이 다르다", play({**ask, "model": "x"}, tool), "invalid")
    refused("AI 회사가 잠시 바쁘다", play(ask, base.http(529)), "busy")
    refused("AI 회사가 답하지 못했다", play(ask, base.http(401)), "unavailable")
    assert play({**ask, "kind": "daily"}, tool).status_code == 200
    refused("오늘 이미 살펴봤다", play({**ask, "kind": "daily"}, tool), "daily_done")
    with mock.patch.dict(assistant.STEPS, {"chat": 1}):
        refused("걸음을 다 썼다", play(go(play(ask, tool).json()["state"]), tool), "steps")
    play.close()
    play = Played(questions=1)
    play(ask, tool)
    refused("오늘의 질문을 다 썼다", play(ask, tool), "daily_limit")
    play.close()
    for name, changes, code in (("오늘 쓸 수 있는 비용을 다 썼다", {"daily_usd": 0.001}, "daily_cost"), ("이번 달 전체 비용을 다 썼다", {"usd": 0.001}, "monthly_limit")):
        play = Played(**changes)
        refused(name, play(ask, tool), code)
        play.close()
    return told


def exchange() -> str:
    told = []
    for name, limits, steps in TALKS:
        play = Played(usd=9, daily_usd=9)
        with mock.patch.multiple(assistant, **limits) if limits else contextlib.nullcontext():
            told.append({"name": name, "steps": talks(steps, play)})
        play.close()
    return json.dumps({"edition": base.EDITION.key, "talks": told, "errors": errors()}, ensure_ascii=False, indent=1) + "\n"


class StepsTest(unittest.TestCase):
    def test_the_file_is_what_this_server_says(self):
        self.assertEqual(exchange(), FILE.read_text(encoding="utf-8"), "python -m backend.test_steps --export 로 다시 만드세요.")

    def test_this_server_takes_every_request_of_the_file_as_it_is_written(self):
        file = json.loads(FILE.read_text(encoding="utf-8"))
        self.assertEqual(base.EDITION.key, file["edition"])
        for talk, (name, limits, steps) in zip(file["talks"], TALKS, strict=True):
            self.assertEqual(name, talk["name"])
            play, states = Played(usd=9, daily_usd=9), {}
            with mock.patch.multiple(assistant, **limits) if limits else contextlib.nullcontext():
                for step, (_, vendor) in zip(talk["steps"], steps, strict=True):
                    request = step["request"]
                    if "state" in request:
                        request = {**request, "state": states[request["state"]]}
                    answer = play(request, vendor)
                    self.assertEqual(200, answer.status_code, answer.text)
                    if step["reply"].get("state"):
                        states[step["reply"]["state"]] = answer.json()["state"]
                    self.assertEqual({**step["reply"], "state": None}, {**answer.json(), "state": None})
            play.close()

    def test_the_refusals_are_those_of_the_guide(self):
        guide = (agent.FOLDER.parent / "docs" / "agent-server.md").read_text(encoding="utf-8")
        listed = {(int(line[2:5]), line.split("`")[1]) for line in guide.splitlines() if line[:2] == "| " and line[2:5].isdigit()}
        self.assertEqual(listed, {(one["status"], one["body"]["code"]) for one in json.loads(FILE.read_text(encoding="utf-8"))["errors"]})


if __name__ == "__main__":
    if sys.argv[1:] == ["--export"]:
        FILE.write_text(exchange(), encoding="utf-8")
    else:
        unittest.main()
