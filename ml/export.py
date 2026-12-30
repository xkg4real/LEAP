"""Write requests.json: the exact requests that the trial app sends with the user's own key.

The phone does not repeat the prompt, the schema or a vendor's request format. It fills in the
question and the key, so a trial on the phone and a comparison on a computer ask the same thing.

It also fills in the requests and steps of talk.json, one talk of the assistant that AgentClient.kt and wire.py
must both build in the same way. The words, tools and replies in that file are written by hand. A request only
adds to the one before it, so the file holds the last one and how many messages each of them had.

  python ml/export.py          Rewrite both after a change here.
"""
import hashlib
import json
from pathlib import Path

if __package__:
    from . import agent as assistant
    from . import compare, recording, routing, vendors, wire
else:
    import agent as assistant
    import compare
    import recording
    import routing
    import vendors
    import wire

PATH = Path(__file__).resolve().parent / "requests.json"
RECORDS = PATH.with_name("records.tsv")
TALK = PATH.with_name("talk.json")
MODELS = {"luna": "OpenAI", "haiku": "Anthropic"}  # The two candidates for 1.0.


def _shuffled(items, name):
    """A fixed order, so any twenty in a row cover many topics."""
    return sorted(items, key=lambda item: hashlib.sha256(name(item).encode()).digest())


def sentences() -> list[list[str]]:
    """User, sentence, wanted records and unsaid values of the held-out set. RecordExam.kt reads them."""
    rows = [line.split("\t") for line in RECORDS.read_text(encoding="utf-8").splitlines()[1:]]
    return [row[2:] for row in _shuffled((r for r in rows if r[0] == "test"), lambda r: r[1])]


def agent(model: vendors.Agent) -> dict:
    return {"name": model.name, "price_in": model.price_in, "price_read": model.price_read,
            "price_write": model.price_in * vendors.CACHE_WRITE, "price_out": model.price_out, "long": model.long, "body": model.body}


def requests() -> dict:
    cases = _shuffled((c for c in compare.load() if c.split == "test"), lambda c: c.id)
    return {
        "codes": {name: list(values) for name, values in routing.FIELDS.items()},
        "models": [{
            "id": model.key, "name": model.name, "company": company, "url": model.url, "prefix": model.prefix,
            "price_in": model.price_in, "price_out": model.price_out, "headers": model.headers("{{key}}"),
            "body": model.body(routing.PROMPT, "{{question}}", routing.SCHEMA),
            "record_body": model.body(recording.PROMPT, "{{question}}", recording.SCHEMA),
            "agent": [agent(one) for one in vendors.AGENTS[model.key]],
        } for model, company in ((vendors.MODELS[key], name) for key, name in MODELS.items())],
        "questions": [[*c.route, c.question] for c in cases],
        "sentences": sentences(),
    }


def text() -> str:
    return json.dumps(requests(), ensure_ascii=False, indent=1) + "\n"


def step(model: vendors.Model, reply: dict) -> tuple[dict, list[dict]]:
    try:
        done, items = wire.read(model, reply)
    except vendors.VendorError:
        return {"stopped": "strange"}, []
    return next({name: value} for name, value in (("calls", list(done.calls)), ("says", done.says), ("stopped", done.stopped)) if value), items


def talk() -> str:
    data = json.loads(TALK.read_text(encoding="utf-8"))
    for key, company in data["companies"].items():
        model, words = vendors.MODELS[key], wire.WIRES[key]
        messages, company["sizes"], company["steps"] = [], [], []
        for turn, reply in zip(data["turns"], company["replies"], strict=True):
            if "results" in turn:
                messages += words.results(turn["results"], turn.get("note"))
            else:
                messages += wire.opening(words, [] if messages else data["before"], turn["say"])
            company["sizes"].append(len(messages))
            company["request"] = wire.body(vendors.AGENTS[key][0], data["instructions"], words.tools(data["tools"]), list(messages))
            done, items = step(model, reply)
            company["steps"].append(done)
            messages += items
        company["stops"] = [[reply, step(model, reply)[0]["stopped"]] for reply, _ in company["stops"]]
        for cost in company["costs"]:
            tokens = wire.used(model, {"usage": cost[0]})
            cost[1] = vendors.AGENTS[key][0].cost(*tokens) if tokens else None
    # Which of the real tools are strict depends on their order and on the vendor.
    current = assistant.Edition((assistant.FOLDER / "agent.json").read_text(encoding="utf-8"))
    data["strict"] = {key: {kind: [tool["name"] for tool in words.tools(current.tools(kind)) if tool.get("strict")] for kind in ("chat", "daily", "cancel")}
                      for key, words in wire.WIRES.items()}
    return json.dumps(data, ensure_ascii=False, indent=1) + "\n"


if __name__ == "__main__":
    for path, content in ((PATH, text()), (TALK, talk())):
        path.write_text(content, encoding="utf-8", newline="\n")
        print(path)
