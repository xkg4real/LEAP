"""The only records and questions permitted in the demo."""
from typing import Literal

from .providers import TipMenu

Topic = Literal["budget", "cancel", "priority"]
# Build a fresh menu exclusively from public constants. Never interpolate inputs,
# service names, amounts or history, even for simulated records.
INSTRUCTIONS = {
    "budget": "정기지출을 뺀 금액을 해석할 때 주의할 점을 고르세요.",
    "cancel": "구독 해지를 검토할 때 먼저 확인할 사항을 고르세요.",
    "priority": "매월 반복되는 비용을 줄이기 위한 첫 단계를 고르세요.",
}
TIPS = {
    "budget": {
        "account_balance": "이 금액은 남은 예산의 예시예요. 실제 계좌 잔액은 은행 앱에서 확인하세요.",
        "variable_expenses": "식비와 교통비 같은 변동 지출도 고려해야 실제로 쓸 수 있는 금액을 알 수 있어요.",
    },
    "cancel": {
        "billing_channel": "영수증에서 결제처를 확인한 뒤 그곳에서 해지 절차를 확인하세요. 실제 해지는 진행하지 않았어요.",
        "end_date": "다음 결제일과 이용 종료일을 먼저 확인하세요. 이 예시로 구독이 해지되지는 않아요.",
    },
    "priority": {
        "usage_review": "최근 구독 서비스를 얼마나 자주 썼는지 살펴보세요. 가족과 함께 쓰는지도 확인하면 좋아요.",
        "discount_terms": "요금제 변경 전에 약정 기간과 결합 할인이 유지되는지 확인하세요.",
    },
}


def tip_menu(topic: Topic) -> TipMenu:
    return TipMenu(INSTRUCTIONS[topic], tuple(TIPS[topic]))


def approved_tip(topic: Topic, choice: str) -> str:
    if type(choice) is not str or choice not in TIPS[topic]:
        raise ValueError
    return TIPS[topic][choice]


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
