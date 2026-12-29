"""Write requests.json: the exact requests that the trial app sends with the user's own key.

The phone does not repeat the prompt, the schema or a vendor's request format. It fills in the
question and the key, so a trial on the phone and a comparison on a computer ask the same thing.

  python ml/export.py          Rewrite requests.json after a change here.
"""
import hashlib
import json
from pathlib import Path

if __package__:
    from . import compare, recording, routing, vendors
else:
    import compare
    import recording
    import routing
    import vendors

PATH = Path(__file__).resolve().parent / "requests.json"
RECORDS = PATH.with_name("records.tsv")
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


if __name__ == "__main__":
    PATH.write_text(text(), encoding="utf-8", newline="\n")
    print(PATH)
