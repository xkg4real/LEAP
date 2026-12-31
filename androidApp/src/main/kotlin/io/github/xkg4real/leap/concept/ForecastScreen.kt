package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.ForecastStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun YearMonth.caption() = "${year}년 ${monthValue}월"

@Composable
internal fun ForecastScreen(c: Concept) {
    if (c.state.demo) return
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var history by remember { mutableStateOf<ForecastHistory?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    LaunchedEffect(generation) {
        history = withContext(Dispatchers.IO) { runCatching { ForecastStore.read(context) }.getOrNull() }
        failed = history == null
    }
    fun write(next: ForecastHistory?) {
        if (busy || !c.showing) return
        val before = history
        busy = true
        focus.clearFocus()
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    if (next == null) ForecastStore.clear(context)
                    else ForecastStore.save(context, requireNotNull(before), next)
                }.isSuccess
            }
            busy = false
            if (!ok) {
                c.feedback("저장하지 못했어요. 기록을 다시 불러와 주세요.")
                failed = true
                history = null
            } else {
                history = next ?: ForecastHistory()
                failed = false
                if (next == null) generation++
                c.feedback(if (next == null) "생활비 예측 기록을 지웠어요." else "생활비 기록을 저장했어요.")
            }
        }
    }

    Gap(12)
    val loaded = history
    if (loaded != null) key(generation, c.state.currentMonth) {
        ForecastEditor(c, loaded, busy, ::write)
    } else if (failed) {
        Note("생활비 예측 기록을 열지 못했어요. 다시 읽거나 이 기기의 예측 기록만 지울 수 있어요.")
        TextAction("다시 불러오기") { if (!busy) { failed = false; generation++ } }
    } else Note("생활비 예측 기록을 불러오고 있어요.")
    if (failed || loaded?.samples?.isNotEmpty() == true) {
        TextAction("예측 기록 초기화", danger = true) { if (!busy) reset = true }
    }
    if (reset) AlertDialog(
        onDismissRequest = { reset = false },
        title = { Section("생활비 예측 기록을 지울까요?") },
        text = { Note("모든 달의 생활비 예상액과 실제 금액을 지워요. 일정과 원장은 그대로 남아요.") },
        confirmButton = { TextAction("기록 지우기", danger = true) { reset = false; write(null) } },
        dismissButton = { TextAction("취소") { reset = false } },
    )
    Gap(24)
}

@Composable
private fun ForecastEditor(c: Concept, history: ForecastHistory, busy: Boolean, save: (ForecastHistory) -> Unit) {
    val state = c.state
    val month = state.currentMonth
    val next = month.plusMonths(1)
    val draft = c.route.draft
    val statement = draft.statementMonth?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
    val deposits = draft.statementIncome?.takeIf { it > 0L }
    val withdrawals = draft.statementSpending
    val planned = state.plannedIncome()
    val saved = history.sample(next)
    val budget = draft.budget
    val firstIncome = budget?.income ?: if (statement == null) planned else deposits
    var income by remember { mutableStateOf(firstIncome?.toString().orEmpty()) }
    var excluded by remember(statement, withdrawals) { mutableStateOf("") }
    val netFromFile = excluded.amount()?.let { remove -> withdrawals?.takeIf { it >= remove }?.minus(remove) }
    var living by remember { mutableStateOf((budget?.living ?: saved?.planned)?.toString().orEmpty()) }
    var purchase by remember { mutableStateOf(budget?.price?.toString().orEmpty()) }
    var additional by remember { mutableStateOf(budget?.extra?.toString().orEmpty()) }
    var months by remember { mutableIntStateOf(budget?.months ?: 3) }
    val inputs = remember(months, income, living, purchase, additional) {
        val incoming = income.amount()
        val spending = living.amount()
        val once = purchase.ifBlank { "0" }.amount()
        val extra = additional.ifBlank { "0" }.amount()
        if (incoming == null || spending == null || once == null || extra == null) null
        else ForecastInputs(months, incoming, spending, once, extra)
    }
    val forecast = remember(inputs, state, history) { inputs?.let { state.cashForecast(month, it, history) } }
    Panel(bottom = 20) {
        Section("다음 달부터 비교할 기간")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (length in listOf(3, 6, 12)) {
                FilterChip(selected = months == length, onClick = { months = length }, label = { Text("${length}개월") })
            }
        }
        if (statement != null) {
            Note("${statement.caption()} 명세서 · 입금 ${deposits?.let(::bankWon) ?: "미확인"} · 출금 ${withdrawals?.let(::bankWon) ?: "미확인"}")
            Note("입금 합계에서 내 계좌 간 이동 등 일시적인 입금을 빼 주세요. 총출금에는 이체와 정기지출도 들어 있어요.", color = ink)
        } else {
            Note(if (budget != null) "대화에서 가져온 조건을 확인해 주세요. 비워 둔 월 입금과 생활비는 기존 기록이 있으면 채웠어요."
                else if (planned == null) "매월 들어올 금액을 입력해 주세요." else "등록한 월급과 기타 입금을 합했어요. 직접 고쳐도 원장은 그대로예요.")
        }
        Gap(8)
        ForecastAmount("월 입금 합계", "forecastIncome", income) { income = it }
        if (statement != null && planned != null) {
            TextAction("등록한 입금 ${bankWon(planned)} 사용", flush = true) { income = planned.toString() }
        }
        if (statement != null && withdrawals != null && withdrawals > 0L) {
            val remove = excluded.amount()
            Gap(8)
            Note("총출금에서 이번 명세서에 포함된 정기지출·이체·일회성 구매만 빼 주세요. 없으면 0을 입력해 주세요.")
            Gap(8)
            ForecastAmount("총출금에서 제외할 금액", "forecastExclude", excluded) { excluded = it }
            if (netFromFile != null) {
                TextAction("차액 ${bankWon(netFromFile)}을 생활비로 사용", flush = true) { living = netFromFile.toString() }
            } else if (remove != null) Note("제외할 금액이 총출금보다 커요.", color = danger)
        }
        Gap(8)
        ForecastAmount("월 변동 생활비", "forecastLiving", living) { living = it }
        Gap(6)
        Note("정기지출·저축·이체·기타 출금 일정은 따로 빼요. 중복되는 금액은 제외하고, 없으면 0을 입력해 주세요.")
        LineItem("명세서로 확인하기", "월별 입금과 출금 합계 보기", icon = "receipt") { c.open(Page.STATEMENT) }
        Rule()
        Gap(12)
        Section("지출을 더하면")
        Gap(6)
        Note("비워 둔 항목은 0원으로 계산해요.")
        Gap(8)
        ForecastAmount("다음 달 한 번 구매", "forecastPurchase", purchase) { purchase = it }
        Gap(8)
        ForecastAmount("매월 추가 지출", "forecastExtra", additional) { additional = it }
        LineItem("구매 시점 비교", "등록한 월급일과 출금일을 기준으로 일별 잔액 보기", icon = "bank") {
            c.open(Page.PURCHASE) {
                this.budget = budget?.takeIf { io.github.xkg4real.leap.agent.BudgetView.PURCHASE in it.views }
                purchaseAmount = purchase.amount()
                purchaseLiving = forecast?.living?.amount ?: living.amount()
                purchaseExtra = additional.amount()
            }
        }
    }
    Gap(12)
    if (forecast != null && inputs != null) {
        ForecastTotals(forecast)
        Gap(12)
        Panel(bottom = 18) {
            val estimate = forecast.living
            Section("${next.monthValue}월 생활비 예측")
            Gap(8)
            Note("입력 ${bankWon(inputs.living)} · 보정 후 ${bankWon(estimate.amount)}", color = ink)
            Gap(6)
            val error = estimate.meanAbsoluteError
            if (error != null) Note("최근 ${estimate.count}개월 · 평균 절대 오차 ${bankWon(error)}")
            Note(if (estimate.count < 3) "비교할 기록이 세 달 쌓이면 다음 예측부터 보정해요."
                else "실제 지출과 원래 예상액의 차이에서 중앙값을 구해 입력액의 ±20% 안에서 조정했어요.")
            Gap(12)
            val unchanged = saved?.planned == inputs.living && saved.predicted == estimate.amount
            Secondary(when {
                unchanged -> "다음 달 예측 저장됨"
                saved != null -> "다음 달 생활비 예측 수정"
                else -> "다음 달 생활비 예측 저장"
            }, enabled = !busy && !unchanged && saved?.actual == null) {
                save(history.predictNext(month, inputs.living))
            }
            Gap(6)
            Note("가상 구매와 매월 추가 지출은 저장하지 않아요. 생활비 예측과 실적은 이 기기에만 최대 24개월 보관해요.")
        }
        Gap(12)
    }
    ForecastActuals(month, history, statement, withdrawals, netFromFile, busy, save)
}

@Composable
private fun ForecastTotals(result: CashForecast) {
    var details by remember { mutableStateOf(false) }
    val last = result.rows.last()
    val span = result.rows.size
    Panel(bottom = 18) {
        Section("${span}개월 누적 현금 흐름")
        Gap(12)
        Text(bankWon(last.scenarioTotal), color = if (last.scenarioTotal < 0L) danger else ink,
            style = MaterialTheme.typography.headlineSmall)
        Gap(4)
        Note("기존 ${bankWon(last.baselineTotal)} · 차이 ${bankWon(last.impact)}", color = ink)
        result.firstDeficit?.let { Gap(6); Note("${it.caption()}부터 월 지출이 입금보다 큰 달이 있어요.", color = danger) }
        Gap(10)
        Note("기존 잔액을 더하지 않은 월별 입출금 차이예요. 입금과 예정 출금 ${bankWon(result.outgoing)}, 변동 생활비 ${bankWon(result.living.amount)}은 매월 같다고 봐요.")
        Gap(4)
        Note("정기지출은 실제 예정 월에 빼요. 월중 잔액과 이자는 계산하지 않아요.")
        if (result.excludedCurrencies.isNotEmpty()) {
            Gap(6)
            Note("원화만 합산했어요. 제외한 통화 · ${result.excludedCurrencies.joinToString { it.name }}", color = danger)
        }
        TextAction(if (details) "월별 비교 닫기" else "월별 비교 보기", flush = true) { details = !details }
        if (details) for (row in result.rows) {
            Rule()
            Gap(10)
            Section(row.month.caption())
            Gap(6)
            Note("정기지출 ${bankWon(row.bills)}")
            Note("기존 ${bankWon(row.baseline)} → 변경 ${bankWon(row.scenario)}", color = ink)
            Note("변경 후 누적 ${bankWon(row.scenarioTotal)} · 누적 차이 ${bankWon(row.impact)}")
            Gap(10)
        }
    }
}

@Composable
private fun ForecastActuals(
    current: YearMonth, history: ForecastHistory, statement: YearMonth?, withdrawals: Long?, netFromFile: Long?,
    busy: Boolean, save: (ForecastHistory) -> Unit,
) {
    val usable = statement?.takeIf { it.monthsUntil(current) in 1L..12L }
    var selected by remember(statement) { mutableStateOf(usable ?: current.minusMonths(1)) }
    val prior = history.sample(selected)
    var predicted by remember(selected, prior) { mutableStateOf(prior?.predicted?.toString().orEmpty()) }
    var actual by remember(selected, prior) { mutableStateOf(prior?.actual?.toString().orEmpty()) }
    Panel(bottom = 18) {
        Section("지난 생활비와 비교")
        Gap(6)
        Note("지난 1년 중 실적을 확인한 최근 여섯 달만 반영해요. 총출금에서 정기지출과 이체는 빼 주세요.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (selected.monthsUntil(current) < 12L) TextAction("이전 달", flush = true) { selected = selected.minusMonths(1) }
            if (selected < current.minusMonths(1)) TextAction("다음 달", flush = true) { selected = selected.plusMonths(1) }
        }
        Section(selected.caption())
        Gap(8)
        if (prior == null) ForecastAmount("당시 예상한 생활비", "forecastPrior", predicted) { predicted = it }
        else {
            Note("저장한 예측 ${bankWon(prior.predicted)}", color = ink)
            prior.error?.let { Note("실제 지출과 예측의 차이 ${bankWon(it)}") }
        }
        Gap(8)
        ForecastAmount("실제 변동 생활비", "forecastActual", actual) { actual = it }
        if (selected == usable && withdrawals != null) {
            Gap(6)
            Note("이달 명세서 총출금은 ${bankWon(withdrawals)}이에요. 등록한 일정과 일회성 지출은 제외해 주세요.")
            if (netFromFile != null && netFromFile != actual.amount()) {
                TextAction("명세서 차액 ${bankWon(netFromFile)} 입력", flush = true) { actual = netFromFile.toString() }
            }
        }
        Gap(12)
        val value = actual.amount()
        val base = predicted.amount()
        Secondary(if (prior?.actual == null) "실적 기록" else "실적 수정",
            enabled = !busy && value != null && base != null && prior?.actual != value) {
            save(history.recordActual(current, selected, requireNotNull(value), base.takeIf { prior == null }))
        }
    }
}

private fun String.amount(): Long? = toLongOrNull()?.takeIf { it in 0L..FORECAST_MAX }

@Composable
internal fun ForecastAmount(label: String, tag: String, value: String, change: (String) -> Unit) {
    val invalid = value.isNotEmpty() && value.amount() == null
    OutlinedTextField(value, { next -> if (next.length <= 12 && next.all { it in '0'..'9' }) change(next) },
        modifier = Modifier.fillMaxWidth().testTag(tag), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        visualTransformation = remember { AmountText("") }, suffix = { Text("원") },
        shape = RoundedCornerShape(14.dp), isError = invalid)
    if (invalid) Note("0원부터 ${bankWon(FORECAST_MAX)}까지 입력해 주세요.", color = danger)
}
