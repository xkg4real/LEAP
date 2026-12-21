"""The only records and questions permitted in the demo."""
from typing import Literal

Topic = Literal["budget", "cancel", "priority"]
QUESTIONS = {
    "budget": "월급에서 정기지출을 빼면 얼마 남아?",
    "cancel": "넷플릭스를 해지하면 얼마나 아껴?",
    "priority": "지출을 줄이려면 뭘 먼저 확인할까?",
}

SALARY = 3_000_000
NETFLIX = 13_500
PHONE = 29_000
SAVINGS = 300_000
TRANSFER = 200_000
EXPENSES = NETFLIX + PHONE


def summary(topic: Topic) -> str:
    if topic == "budget":
        return (
            f"예시 월급 {SALARY:,}원에서 정기지출 {EXPENSES:,}원을 빼면 {SALARY - EXPENSES:,}원이 남아요. "
            f"적금 {SAVINGS:,}원과 CMA 이체 {TRANSFER:,}원은 제외했어요."
        )
    if topic == "cancel":
        return (
            f"예시 넷플릭스 요금은 월 {NETFLIX:,}원이에요. "
            f"앞으로 12개월간 같은 요금을 내지 않는다면 {NETFLIX * 12:,}원을 아낄 수 있어요."
        )
    return (
        f"예시 정기지출은 통신비 {PHONE:,}원과 넷플릭스 {NETFLIX:,}원이에요. "
        "먼저 통신 요금제의 실제 사용량과 할인 조건을 확인해 보세요."
    )


def mock_tip(topic: Topic, history: list[Topic]) -> str:
    if topic == "budget":
        return f"정기지출은 통신비 {PHONE:,}원과 넷플릭스 {NETFLIX:,}원이에요. 실제 계좌 잔액과는 달라요."
    if topic == "cancel":
        return "결제처에서 다음 결제일과 이용 종료일을 먼저 확인하세요. 실제로 해지하지는 않았어요."
    if history and history[-1] == "cancel":
        return "앞서 살펴본 넷플릭스도 최근 이용 빈도를 확인해 보세요. 해지 전에는 가족의 이용 여부도 살펴보세요."
    return "넷플릭스를 얼마나 자주 보는지도 확인해 보세요. 적금과 CMA 이체는 소비에 포함하지 않았어요."
