"""Write lab.json: the exact requests that the AI Lab app sends with the tester's own key.

The phone does not repeat the prompt, the schema or a vendor's request format. It fills in the
question and the key, so a trial on the phone and a comparison on a computer ask the same thing.

  python ml/export.py          Rewrite lab.json after a change here.
"""
import hashlib
import json
from pathlib import Path

if __package__:
    from . import compare, routing, vendors
else:
    import compare
    import routing
    import vendors

PATH = Path(__file__).resolve().parent / "lab.json"
MODELS = {"luna": "OpenAI", "haiku": "Anthropic"}  # The two candidates for 1.0.


def lab() -> dict:
    # A fixed shuffle, so any twenty questions in a row cover many topics.
    cases = sorted((c for c in compare.load() if c.split == "test"), key=lambda c: hashlib.sha256(c.id.encode()).digest())
    return {
        "codes": {name: list(values) for name, values in routing.FIELDS.items()},
        "models": [{
            "id": model.key, "name": model.name, "company": company, "url": model.url, "prefix": model.prefix,
            "price_in": model.price_in, "price_out": model.price_out, "headers": model.headers("{{key}}"),
            "body": model.body(routing.PROMPT, "{{question}}", routing.SCHEMA),
        } for model, company in ((vendors.MODELS[key], name) for key, name in MODELS.items())],
        "questions": [[*c.route, c.question] for c in cases],
    }


def text() -> str:
    return json.dumps(lab(), ensure_ascii=False, indent=1) + "\n"


if __name__ == "__main__":
    PATH.write_text(text(), encoding="utf-8", newline="\n")
    print(PATH)
