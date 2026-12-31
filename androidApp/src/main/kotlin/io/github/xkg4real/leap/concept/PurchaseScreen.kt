package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.shortDate

private fun LocalDate.labelFrom(today: Long) = shortDate(toEpochDay(), today)
private fun Long?.asPurchaseInput() = this?.takeIf { it in 0L..FORECAST_MAX }?.toString().orEmpty()

@Composable
internal fun PurchaseScreen(c: Concept) {
    val state = c.state
    if (state.demo) return
    val today = state.today
    val draft = c.route.draft
    val recorded = state.purchaseCash(today)
    var cash by remember(today, recorded) { mutableStateOf((draft.budget?.cash ?: recorded)?.toString().orEmpty()) }
    var living by remember { mutableStateOf(draft.purchaseLiving.asPurchaseInput()) }
    var amount by remember { mutableStateOf(draft.purchaseAmount.asPurchaseInput()) }
    var extra by remember { mutableStateOf(draft.purchaseExtra.asPurchaseInput()) }
    var reserve by remember { mutableStateOf(draft.budget?.reserve.asPurchaseInput()) }
    var delayed by remember { mutableStateOf(false) }
    val salaries = state.bankPlans.filter { it.kind == BankKind.SALARY }
    val outgoing = state.bankPlans.filter { it.kind != BankKind.SALARY && it.kind != BankKind.DEPOSIT }
    val bills = state.expenses.filter { !it.included && it.activeIn(state.currentMonth) }
    var checked by remember(today, bills, outgoing) { mutableStateOf(false) }
    val incomplete = bills.isEmpty() && outgoing.isEmpty()
    val plan = remember(state, cash, living, amount, reserve, extra, delayed, checked) {
        val held = cash.toLongOrNull()
        val cost = living.toLongOrNull()
        val price = amount.ifEmpty { "0" }.toLongOrNull()
        val buffer = reserve.ifEmpty { "0" }.toLongOrNull()
        val added = extra.ifEmpty { "0" }.toLongOrNull()
        if (held == null || cost == null || price == null || buffer == null || added == null ||
            (incomplete && !checked)) null
        else state.purchasePlan(today, PurchaseInputs(held, cost, price, buffer, added, if (delayed) 3 else 0))
    }
    Gap(12)
    Panel(bottom = 16) {
        Section("얼마까지 쓸 수 있을까요?")
        Gap(6)
        Note(if (draft.budget?.cash != null) "대화에 적은 잔액이에요. 현재 금액을 확인해 주세요."
            else if (recorded == null) "오늘 확인한 현금 합계가 없어요. 지금 쓸 수 있는 잔액을 입력해 주세요."
            else "오늘 확인한 현금 합계를 불러왔어요. 이후 입출금을 반영한 잔액으로 고쳐 주세요.")
        Gap(10)
        ForecastAmount("현재 잔액", "purchaseCash", cash) { cash = it }
        Gap(10)
        ForecastAmount("월 변동 생활비", "purchaseLiving", living) { living = it }
        Gap(6)
        Note("정기지출과 이체를 뺀 한 달 생활비를 입력해야 계산해요. 없다면 0을 입력해 주세요.")
        Gap(10)
        ForecastAmount("구매 금액 (선택)", "purchasePrice", amount) { amount = it }
        Gap(10)
        ForecastAmount("꼭 남겨 둘 돈 (선택)", "purchaseReserve", reserve) { reserve = it }
        Gap(10)
        ForecastAmount("다음 달부터 매월 추가 지출 (선택)", "purchaseExtra", extra) { extra = it }
        Gap(6)
        Note("선택 항목을 비우면 0원으로 계산해요. 구매나 이체를 실행하지 않아요.")
        Rule()
        val pay = if (salaries.isEmpty()) "예정 월급 없음" else "월급 " + salaries.joinToString(" · ") { "매월 ${it.day}일 ${bankWon(it.amount)}" }
        LineItem(pay, "정기지출 ${bills.size}건 · 출금 일정 ${outgoing.size}건", icon = "bank") { c.open(Page.BANK) }
        if (draft.purchaseLiving != null || draft.purchaseAmount != null || draft.purchaseExtra != null) {
            Note("이전 화면에서 가져온 금액은 여기서 고칠 수 있어요. 입금은 등록한 월급 일정만 사용해요.")
        }
        if (incomplete) {
            SwitchLine("빠진 지출이 없는지 확인했어요", "등록된 지출 일정이 없어요. 고정비도 생활비에 포함했는지 확인해 주세요.", checked) { checked = it }
        }
        if (salaries.isNotEmpty()) {
            SwitchLine("월급이 3일 늦으면", "모든 예정 월급을 달력 기준 3일 뒤에 반영해요.", delayed) { delayed = it }
        } else Note("월급 일정이 없어 향후 입금은 0원으로 계산해요.")
    }
    if (plan != null) {
        Gap(12)
        PurchaseResult(c, today, plan)
    }
    Gap(24)
}

@Composable
private fun PurchaseResult(c: Concept, today: Long, plan: PurchasePlan) {
    val first = plan.firstDeficit
    val below = plan.firstBelowReserve
    val low = plan.lowest
    val available = plan.availableToday
    val price = plan.inputs.price
    val candidate = plan.earliest
    val end = plan.days.last().date.labelFrom(today)
    val until = plan.lastCandidate.labelFrom(today)
    Panel(bottom = 16) {
        if (plan.foreign.isNotEmpty()) {
            Section("외화 지출이 있어 계산을 멈췄어요")
            Gap(8)
            Note("기간 중 ${plan.foreign.joinToString { it.name }} 결제가 있어 원화 잔액만으로 구매 시점을 정하기 어려워요.")
            return@Panel
        }
        Section("오늘부터 ${end}까지")
        Gap(10)
        when {
            first != null -> {
                Note("구매하지 않아도 돈이 부족해져요.", color = danger)
                Note("${first.date.labelFrom(today)}에 처음 ${bankWon(-first.low)} 부족해요. 입출금 일정을 먼저 확인해 주세요.", color = ink)
            }
            below != null -> Note("구매하지 않아도 ${below.date.labelFrom(today)}에 남겨 둘 돈보다 ${bankWon(plan.inputs.reserve - below.low)} 모자라요.", color = danger)
            available != null -> {
                Text("오늘 최대 ${bankWon(available)}", style = MaterialTheme.typography.headlineSmall, color = ink)
                Gap(6)
                if (price > 0L) {
                    val date = candidate?.labelFrom(today)
                    Note(when {
                        candidate == null -> "${bankWon(price)} 구매는 ${until}까지 미뤄도 여유가 부족해요."
                        candidate.toEpochDay() == today -> "${bankWon(price)}을 오늘 쓴 뒤에도 예상 잔액이 설정한 금액 이상이에요."
                        else -> "${bankWon(price)} 구매 후보일은 ${date}이에요."
                    }, color = ink)
                    plan.firstDeficitIfBoughtToday?.let {
                        Note("오늘 사면 ${it.date.labelFrom(today)}에 처음 ${bankWon(-it.low)} 부족해요.", color = danger)
                    }
                    if (candidate != null) {
                        val after = plan.days.filter { it.date >= candidate }.minBy { plan.lowAfterPurchase(it) }
                        Note("후보일 구매 후 최저 ${bankWon(plan.lowAfterPurchase(after))} · ${after.date.labelFrom(today)}")
                    }
                }
            }
        }
        Gap(8)
        Note("구매 전 예상 최저 잔액 ${bankWon(low.low)} · ${low.date.labelFrom(today)}")
        Gap(8)
        Note("구매 후보는 ${until}까지 찾아요. 주말·공휴일과 미등록 지출은 반영하지 않으니 실제 입금과 잔액을 확인해 주세요.")
        val outside = outsideAi
        val helper = outside?.secretary
        if (outside != null && helper != null && !outside.lapsed && price > 0L) {
            Gap(10)
            Secondary("비서와 검토하기", enabled = !c.assistant.waiting && helper.spent == null) {
                if (c.showing && c.vm.state.today == today && outside.secretary === helper && !outside.lapsed) {
                    if (c.assistant.preparePurchaseReview(plan.reviewQuestion(today), today, helper)) c.open(Page.ASSISTANT)
                    else c.feedback("검토 질문을 준비하지 못했어요. 연결과 계산 결과를 확인해 주세요.")
                }
            }
            Gap(6)
            Note(if (helper.spent != null) "비서 사용 한도에 도달했어요." else
                "LEAP AI에서 질문 초안을 확인하고 보내기를 눌러야 외부 비서에 전달돼요.")
        }
        PurchaseDays(today, plan)
    }
    Gap(12)
    Note("오늘까지의 월급은 따로 더하지 않고 기타 입금은 제외해요. 예정일에 출금과 생활비를 먼저 빼고 월급을 더해요. 짧은 달의 일정은 말일로 당겨요.")
    Gap(6)
    Note("지난 정기지출은 결제된 것으로 보고 오늘을 포함해 앞으로 예정된 결제만 빼요. 이번 달 확인한 출금 일정은 제외하고 기한이 지난 미확인 출금은 오늘 빼요. 생활비는 날짜별로 나누고 추가 지출은 매월 1일에 빼요.")
}

/** 금액·날짜와 계산 결과만 사용한다. 입력 파일, 원문, 거래처와 보유 잔액은 포함하지 않는다. */
internal fun PurchasePlan.reviewQuestion(today: Long): String = buildString {
    append("일시불 ${bankWon(inputs.price)} 구매를 검토해 줘. ")
    append("앱에서 ${days.last().date.labelFrom(today)}까지 계산했어. ")
    if (inputs.salaryDelay > 0) append("월급은 ${inputs.salaryDelay}일 늦게 반영했어. ")
    val available = availableToday
    val candidate = earliest
    when {
        firstDeficit != null -> append("구매하지 않아도 ${firstDeficit?.date?.labelFrom(today)}부터 잔액이 부족해. ")
        firstBelowReserve != null -> append("구매하지 않아도 ${firstBelowReserve?.date?.labelFrom(today)}에 남길 돈이 부족해. ")
        available != null -> {
            append("오늘 구매 한도는 ${bankWon(available)}이야. ")
            if (candidate == null) append("${lastCandidate.labelFrom(today)}까지 구매 후보일이 없어. ")
            else append("첫 구매 후보일은 ${candidate.labelFrom(today)}이야. ")
        }
    }
    append("추가 조회나 변경 없이 이 계산의 주의점과 확인할 것만 설명해 줘.")
}

@Composable
private fun PurchaseDays(today: Long, plan: PurchasePlan) {
    var open by remember { mutableStateOf(false) }
    var offset by remember(today) { mutableIntStateOf(0) }
    TextAction(if (open) "일별 잔액 닫기" else "일별 잔액 보기", flush = true) { open = !open }
    if (!open) return
    Note("구매 전 일별 최저액과 하루가 끝날 때 남는 금액이에요.")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        if (offset > 0) TextAction("이전 7일") { offset -= 7 }
        if (offset + 7 < plan.days.size) TextAction("다음 7일") { offset += 7 }
    }
    for (row in plan.days.drop(offset).take(7)) {
        Rule()
        Gap(8)
        Note("${row.date.labelFrom(today)} · 최저 ${bankWon(row.low)} · 마감 ${bankWon(row.close)}", color = if (row.low < 0L) danger else ink)
        Note("월급 ${bankWon(row.salary)} · 출금 ${bankWon(row.bills + row.transfers + row.extra)} · 생활비 ${bankWon(row.living)}")
        if (plan.earliest?.let { row.date >= it } == true) Note("후보일에 샀다면 최저 ${bankWon(plan.lowAfterPurchase(row))}")
        Gap(8)
    }
}
