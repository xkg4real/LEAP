"""Public demo choices and a narrowly scoped, provider-neutral boundary.

Only stdlib imports here: the USB launcher also uses these flags before pip runs.
"""
import argparse
from enum import Enum
from typing import NamedTuple, Protocol


class Profile(Enum):
    FLASH = ("flash", "mistral", "Mistral 5 Flash")
    SMALL = ("small", "mistral-small", "Mistral Small 4")

    def __init__(self, alias: str, source: str, label: str):
        self.alias, self.source, self.label = alias, source, label


def options(parser: argparse.ArgumentParser) -> argparse.Namespace:
    parser.add_argument("--live", action="store_true", help="실제 모델 호출 (비용 발생 가능)")
    profiles = {p.alias: p for p in Profile}
    parser.add_argument("--provider", choices=tuple(profiles), help="실제 모델 선택 (기본 flash)")
    args = parser.parse_args()
    if args.provider and not args.live:
        parser.error("모델을 지정할 때는 --live가 필요합니다.")
    args.profile = profiles[args.provider or "flash"] if args.live else None
    return args


class TipMenu(NamedTuple):
    """Public instruction and approved options only. There is no chat history or ledger."""
    instruction: str
    options: tuple[str, ...]


class TipProvider(Protocol):
    profile: Profile

    async def choose(self, menu: TipMenu) -> str:
        """Choose a single tip. The caller validates it before rendering anything."""
        ...
