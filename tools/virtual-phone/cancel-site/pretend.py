"""정해 둔 답만 하는 가짜 AI. 가상 휴대폰의 LEAP이 실제 회사에 보내지 않고 처음부터 끝까지 도는지 본다. 말을 알아듣지 않으므로 답의 질은 볼 수 없다."""
import itertools
import json
import re

numbers = itertools.count(1)


def says(text):
    return "end_turn", [{"type": "text", "text": text}]


def calls(*tools):
    return "tool_use", [{"type": "tool_use", "id": f"toolu_{next(numbers)}", "name": name, "input": given} for name, given in tools]


def results(message):
    """방금 받은 도구의 답을 이름 없이 차례로. 사용자의 말이면 빈 목록이다."""
    content = message["content"]
    return [] if isinstance(content, str) else [b["content"] for b in content if b["type"] == "tool_result"]


def browse(screen):
    """해지 화면에서 다음에 할 일 하나."""
    def ref(*names):
        for name in names:
            for number, role, text, marks in re.findall(r'^\[(\d+)\] (.+?) "(.*?)"(.*)$', screen, re.M):
                if name in text and role in ("단추", "링크", "체크", "하나 고르기", "선택지") and "막힘" not in marks and "누를 수 없음" not in marks and "켜짐" not in marks:
                    return calls(("press", {"ref": int(number), "why": name}))
        return None
    if done := re.search(r'"([^"]*해지가 완료[^"]*)"', screen):
        return calls(("finish", {"result": "cancelled", "seen": done[1], "until": "2027-01-14", "note": None}))
    if "비밀번호" in screen:
        return calls(("hand_over", {"why": "login", "note": None}))
    step = ref("자주 보지 않아요") if "왜 해지하시나요" in screen and "(켜짐)" not in screen else None
    if "달빛뮤직" in screen and not re.search(r'달빛TV 스탠다드"\n\[\d+\] 단추 "이용권 해지"', screen):
        return calls(("scroll", {"down": True}))  # 위에 있는 것은 다른 구독의 단추다.
    step = step or ref("위 내용을 확인했어요", "계속 해지하기", "해지하기", "이용권 해지", "멤버십 관리", "다음")
    if step:
        return step
    return calls(("scroll", {"down": True})) if "더 내릴 수 있어요" in screen else calls(("hand_over", {"why": "lost", "note": None}))


def talk(asked, seen):
    """기록을 보고 답하는 대화. 금액은 받은 결과에서 그대로 옮긴다."""
    if "먼저" not in asked and "해지" in asked:
        return says("해지할지 아래 카드에서 골라 주세요.") if seen else calls(("offer_cancel", {"subscription": "라프텔"}))
    if "정리" in asked:
        form = dict.fromkeys(["id", "key", "name", "label", "kind", "amount", "currency", "day", "every", "date", "month", "trial", "included", "channel", "plan_ids", "monthly"])
        return says("요금제를 살펴볼 할 일을 카드에 적었어요.") if seen else calls(("propose_changes", {"changes": [form | {"action": "add_task", "name": "구독 요금제 살펴보기", "date": "2027-01-20", "monthly": False}]}))
    if not seen:
        return calls(("overview", {}), ("list_charges", {"month": None, "query": None, "kind": "all"}))
    total = json.loads(seen[0]).get("month_total")
    return says(f"이번 달 정기지출은 {total}이에요." if total else "이번 달에 적어 둔 정기지출이 없어요.")


def answer(body):
    """Anthropic Messages의 응답 하나."""
    tools = {tool["name"] for tool in body.get("tools", [])}
    messages = body["messages"]
    seen = results(messages[-1])
    if not tools:  # 연결을 확인하는 문장
        schema = body["output_config"]["format"]["schema"]["properties"]
        stop, content = says(json.dumps({name: "last_month" if name == "period" else "netflix" if name == "service" else "PAID" for name in schema}))
    elif "press" in tools:
        stop, content = browse(seen[-1]) if seen else calls(("look", {}))
    elif "report_today" in tools:
        item = {"title": "이번 달 결제 확인하기", "reason": "남은 결제가 있는지 한 번 살펴보면 좋아요.", "open": "charges", "idea": None}
        stop, content = calls(("report_today", {"items": [item]})) if seen else calls(("overview", {}), ("suggestions", {}))
    else:
        last = next(m for m in reversed(messages) if m["role"] == "user" and not results(m))["content"]
        stop, content = talk(last if isinstance(last, str) else last[-1]["text"], seen)
    return {"id": f"msg_{next(numbers)}", "type": "message", "role": "assistant", "model": body["model"], "content": content, "stop_reason": stop,
            "usage": {"input_tokens": 1200, "output_tokens": 60}}
