package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.assistant.SampleCharge
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import io.github.xkg4real.leap.automation.DetectionState
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.BankEvent
import io.github.xkg4real.leap.automation.Contract
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.resolved
import io.github.xkg4real.leap.automation.sameShop
import io.github.xkg4real.leap.automation.sumByCurrency
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.retained
import io.github.xkg4real.leap.followup.Backup
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.Reminders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Outcome
import io.github.xkg4real.leap.followup.Stage
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

internal enum class Scenario(val label: String) {
    FIRST("처음 사용"), NORMAL("일반 사용"), CHARGED("재결제 발생"), DISCOVERY("자동 탐지 후보"),
    DETECTION("결제 감지 체험"), BANK("입출금 체험"), TRIP("가족 여행 자금 계획"),
}

internal enum class DisplayMode(val label: String) {
    SYSTEM("기기 설정"), GLASS("화이트 글래스"), LIGHT("라이트"), GRAY("그레이"), DARK("다크");

    fun save(context: Context) = preferences(context).edit().putString(KEY, name).apply()

    companion object {
        private const val KEY = "mode"
        private fun preferences(context: Context) = context.getSharedPreferences("display", Context.MODE_PRIVATE)
        fun saved(context: Context) = preferences(context).getString(KEY, null).let { name -> entries.find { it.name == name } } ?: GLASS
    }
}

internal enum class Bank(val id: String, val label: String) {
    HANA("hana", "하나은행"),
}

internal const val MAX_PRICE = 100_000_000L
internal const val MAX_EXPENSES = 200
internal const val MAX_NAME = 30
internal const val MAX_ALIASES = 10
/** 몇 달에 한 번 내는지. 모두 12의 약수라 1년 금액이 원 단위로 떨어진다. */
internal val CYCLES = listOf(1, 2, 3, 6, 12)
internal fun cycleName(every: Int) = when (every) { 1 -> "매월"; 12 -> "매년"; else -> "${every}개월마다" }

/**
 * One recurring charge. A service used by two accounts is two charges with the same [service].
 * An amount of zero is a subscription [included] in another bill, such as a phone plan.
 * The first charge of a catalog service keeps the catalog ID, as every release before 0.9 saved it.
 */
internal data class Expense(
    val id: String,
    val name: String,
    val amount: Long, // smallest unit of [currency]
    val day: Int,
    val fixed: Boolean = false,
    val previous: Long = amount,
    val autoDebit: Bank? = null,
    val remind: Boolean = false,
    val excludedFrom: YearMonth? = null,
    val service: String = id,
    val label: String = "",
    val currency: Currency = Currency.KRW,
    /** The shop name read from a notification. The user may have given the item another [name]. */
    val merchant: String = "",
    /** Months between two charges. */
    val every: Int = 1,
    /** Epoch day of a known charge. Nothing is counted before it. A plain monthly charge has none. */
    val first: Long? = null,
    /** The user is on a free trial until [first]. */
    val trial: Boolean = false,
    /** Other shop names the user linked to this charge. */
    val aliases: Set<String> = emptySet(),
) {
    init {
        require(every in CYCLES)
        // The day may be earlier than the first charge only while a short month is shown.
        if (first == null) require(every == 1 && !trial) else require(day <= LocalDate.ofEpochDay(first).dayOfMonth)
        if (amount == 0L) require(first == null && !remind)
        require(aliases.size <= MAX_ALIASES && aliases.all { it.isNotBlank() && it.length <= 60 })
        if (custom) require(validName(name, MAX_NAME))
        require(merchant.isEmpty() || custom)
        if (label.isNotEmpty()) require(validName(label, 12))
    }

    val custom get() = service == CUSTOM_SERVICE
    val title get() = if (label.isEmpty()) name else "$name · $label"
    val price get() = currency.format(amount)
    fun activeIn(month: YearMonth) = excludedFrom == null || month < excludedFrom
    val included get() = amount == 0L
    fun inTrial(today: Long) = trial && first != null && today < first

    private fun monthsFrom(month: YearMonth) =
        if (first == null) 0L else ChronoUnit.MONTHS.between(YearMonth.from(LocalDate.ofEpochDay(first)), month)
    fun billedIn(month: YearMonth) = !included && activeIn(month) && monthsFrom(month).let { it >= 0 && it % every == 0L }

    /** The first charge on or after [from]. None for an included or excluded item. */
    fun nextCharge(from: LocalDate): LocalDate? {
        if (included) return null
        var month = YearMonth.from(from)
        val passed = monthsFrom(month)
        if (passed < 0) month = month.minusMonths(passed)
        else if (passed % every != 0L) month = month.plusMonths(every - passed % every)
        fun on(month: YearMonth) = month.atDay(minOf(day, month.lengthOfMonth()))
        if (on(month) < from) month = month.plusMonths(every.toLong())
        return on(month).takeIf { activeIn(month) }
    }

    /** Days of warning before a charge the user may want to stop: the end of a trial, or a half-year or longer. */
    private fun leadDays(charge: LocalDate) = when {
        trial && charge.toEpochDay() == first -> 2L
        every >= 6 -> 7L
        else -> 0L
    }
    /** The day an early reminder is sent for [charge], if it has one. */
    fun warnsOn(charge: LocalDate): LocalDate? = leadDays(charge).takeIf { it > 0 }?.let(charge::minusDays)

    /** "매월 5일", "매년 3월 5일", "3개월마다 5일" */
    val cycle get() = when {
        included -> "다른 요금에 포함"
        every == 12 && first != null -> "매년 ${LocalDate.ofEpochDay(first).monthValue}월 ${day}일"
        else -> "${cycleName(every)} ${day}일"
    }

    fun charge(today: LocalDate): SampleCharge {
        val month = YearMonth.from(today)
        return SampleCharge(id, name, amount, day.coerceAtMost(month.lengthOfMonth()), fixed, previous, service, label, currency, merchant,
            every, billedIn(month), nextCharge(today)?.toEpochDay(), inTrial(today.toEpochDay()))
    }

    companion object {
        fun validName(text: String, limit: Int) = text.isNotBlank() && text == text.trim() && text.length <= limit &&
            text.none { it.isISOControl() } && !PrivateInput.mayContainSecret(text)
    }
}

/** Won only. The app has no exchange rate, so foreign charges are always shown next to this sum. */
internal fun List<Expense>.wonTotal(): Long = filter { it.currency == Currency.KRW }.sumOf { it.amount }
internal fun List<Expense>.foreign() = filter { it.currency != Currency.KRW }.sumByCurrency({ it.currency }, { it.amount })
internal fun List<Expense>.sums() = sumByCurrency({ it.currency }, { it.amount })
/** What the charges cost in an average month, including yearly ones and trials that will turn into charges. */
internal fun List<Expense>.monthlyAverage() =
    sumByCurrency({ it.currency }, { it.amount * (12 / it.every) }).mapValues { (it.value + 6) / 12 }

internal data class ConceptUiState(
    val scenario: Scenario = Scenario.DISCOVERY,
    val today: Long,
    val expenses: List<Expense>,
    val records: List<FollowUp>,
    val candidate: Expense?,
    val demo: Boolean = true,
    val mode: DisplayMode = DisplayMode.GLASS,
    val reminders: Boolean = true,
    val sources: Set<String> = setOf("카드사 앱", "문자", "메신저"),
    val log: List<String> = emptyList(),
    val documents: Set<String> = emptySet(),
    val applied: Boolean = false,
    val exampleDetection: DetectionState = DetectionState(),
    val bankPlans: List<BankPlan> = emptyList(),
    val goals: List<Goal> = emptyList(),
    val tasks: List<CheckTask> = emptyList(),
    val spaces: List<CustomSpace> = emptyList(),
    val ideaPauses: Map<String, Long> = emptyMap(),
    val holdings: List<Holding> = emptyList(),
) {
    private val date = LocalDate.ofEpochDay(today)
    // 원장에는 제외한 일정과 원래 알림 선택도 남긴다. 해지 기록만으로 일정을 바꾸지 않는다.
    val currentMonth = YearMonth.from(date)
    val activeExpenses = expenses.filter { it.activeIn(currentMonth) }
    val dayOfMonth = date.dayOfMonth
    val month = date.monthValue
    // Store a 31st unchanged even in February. A date passing does not confirm a payment.
    val thisMonth = activeExpenses.filter { it.billedIn(currentMonth) }.map { it.copy(day = it.day.coerceAtMost(date.lengthOfMonth())) }
    /** 몇 달에 한 번 내거나 무료 체험 중이거나 다른 요금에 포함돼 이번 달 합계에 없는 항목. */
    val notThisMonth = activeExpenses.filterNot { it.billedIn(currentMonth) }
    val total = thisMonth.wonTotal()
    val foreign = thisMonth.foreign()
    val charges = activeExpenses.map { it.charge(date) }
    /** 오늘 미리 알릴 결제. 무료 체험이 끝나거나 여섯 달 넘게 쓴 구독이 갱신되기 전이다. */
    val renewals: List<Pair<Expense, Long>> = activeExpenses.mapNotNull { item ->
        val charge = item.nextCharge(date) ?: return@mapNotNull null
        val warns = item.warnsOn(charge) ?: return@mapNotNull null
        (item to charge.toEpochDay()).takeIf { date >= warns && date < charge }
    }.sortedBy { it.second }
    val paid = thisMonth.filter { it.day < dayOfMonth || demo && it.day == dayOfMonth }.wonTotal()
    val bankToday = bankPlans.filter { it.day.coerceAtMost(date.lengthOfMonth()) == date.dayOfMonth &&
        it.checkedMonth != currentMonth.toString() }
    /** What the assistant may read. An account closed this month still explains the change. */
    val balances = holdings.map { it.balance(date) }.filter { it.amount > 0 || (it.before ?: 0) > 0 }
    /** Balances with a maturity date in the coming week, nearest first. */
    val maturing = holdings.filter { it.endsSoon(today) }.sortedBy { it.maturity }
    val hasReminder = reminders && (
        tasks.any { !it.done && it.remind && it.nextDue(today) <= today } ||
        bankToday.any { it.remind } ||
        records.any { it.remind && it.stage(today) == Stage.DUE } ||
            maturing.any { it.remind } ||
            !demo && (thisMonth.any { it.remind && it.day == dayOfMonth } || renewals.any { it.first.remind })
        )
    val planned = total - paid
    val bills = thisMonth.filter { it.fixed }.wonTotal()
    val subscriptions = total - bills

    val contracts = expenses.map {
        Contract(it.id, if (it.custom) SHOP else it.service, it.amount, it.day, it.currency, it.activeIn(currentMonth),
            if (it.custom) it.merchant.ifEmpty { it.name } else null, it.every, it.aliases)
    }
}

/** 같은 시안은 어느 날 열어도 동일하게 재현한다. 실제 단말의 결제·설정 정보는 읽지 않는다. */
private object Examples {
    private val today = LocalDate.of(2026, 12, 20).toEpochDay()
    private val tracked = listOf(
        Expense("mobile", "통신비", 24_000, 5, fixed = true, previous = 26_000),
        Expense("youtube", "YouTube Premium", 18_000, 8),
        Expense("insurance", "보험료", 15_000, 14, fixed = true),
        Expense("power", "전기요금", 30_000, 22, fixed = true, previous = 24_000, autoDebit = Bank.HANA),
        Expense("claude", "Claude", 9_000, 25),
    )
    private val spotify = Expense("spotify", "Spotify Premium", 10_900, 15)
    private val chat = FollowUp("review-chatgpt", "chatgpt", BillingChannel.GOOGLE_PLAY, today - 5, today, true)
    private val netflix = FollowUp("review-netflix", "netflix", BillingChannel.WEB, today - 7, today - 1, true)

    private val month = YearMonth.from(LocalDate.ofEpochDay(today))
    private val tripPlans = listOf(
        BankPlan("salary", BankKind.SALARY, "월급", 3_000_000, 10, checkedMonth = month.toString()),
        BankPlan("savings", BankKind.SAVINGS, "여행 적금", 500_000, 14, checkedMonth = month.toString()),
        BankPlan("cma", BankKind.CMA, "CMA 이체", 300_000, 16, checkedMonth = month.toString()),
    )
    private val trip = Goal("trip", "가족 여행", GoalKind.COMBINED, 1_250_000,
        month, month.plusMonths(3), setOf("savings", "cma")).reconcile(month, tripPlans)

    private fun months(vararg amounts: Long) =
        amounts.reversed().mapIndexed { back, amount -> month.minusMonths(back.toLong()) to amount }.toMap()
    private val holdings = listOf(
        Holding("deposit", AssetKind.DEPOSIT, "정기예금", months(5_000_000, 5_000_000, 5_000_000, 5_000_000, 5_000_000, 5_000_000), today - 1,
            LocalDate.of(2027, 1, 15).toEpochDay()),
        Holding("fund", AssetKind.SAVINGS, "여행 적금", months(500_000, 1_000_000, 1_500_000, 2_000_000, 2_500_000, 3_000_000), today - 1,
            LocalDate.of(2027, 6, 30).toEpochDay()),
        Holding("wallet", AssetKind.CMA, "비상금 CMA", months(1_400_000, 1_700_000, 2_000_000, 1_600_000, 1_900_000, 2_200_000), today - 1),
        Holding("loan", AssetKind.LOAN, "학자금 대출", months(3_000_000, 2_800_000, 2_600_000, 2_400_000, 2_200_000, 2_000_000), today - 1),
    )

    fun load(scenario: Scenario) = ConceptUiState(
        scenario = scenario,
        today = today,
        expenses = if (scenario == Scenario.FIRST) emptyList() else tracked,
        candidate = spotify.takeIf { scenario == Scenario.DISCOVERY },
        records = when (scenario) {
            Scenario.FIRST, Scenario.BANK, Scenario.TRIP -> emptyList()
            Scenario.NORMAL -> listOf(chat.copy(dueDay = today + 7))
            Scenario.CHARGED -> listOf(chat.recordResult(Outcome.CHARGED, today), netflix.copy(dueDay = today + 4))
            Scenario.DISCOVERY -> listOf(chat, netflix)
            Scenario.DETECTION -> listOf(chat)
        },
        bankPlans = if (scenario == Scenario.TRIP) tripPlans else emptyList(),
        goals = if (scenario == Scenario.TRIP) listOf(trip) else emptyList(),
        holdings = if (scenario == Scenario.TRIP) holdings else emptyList(),
        exampleDetection = when (scenario) {
            Scenario.DETECTION -> detectionExample(today)
            Scenario.BANK -> bankExample(today)
            else -> DetectionState()
        },
    )
}

private fun liveState() = ConceptUiState(
    today = LocalDate.now().toEpochDay(), expenses = emptyList(), records = emptyList(), candidate = null,
    demo = false, sources = emptySet(),
)

/** The installed app starts from its encrypted file. Only explicit scenarios use Examples. */
internal class ConceptModel(private val app: Application? = null) : ViewModel() {
    var state by mutableStateOf(
        // 첫 화면부터 고른 모드로 그리도록 기록보다 먼저 읽는다.
        if (app == null) Examples.load(Scenario.DISCOVERY) else liveState().copy(mode = DisplayMode.saved(app))
    )
        private set
    var loading by mutableStateOf(false)
        private set
    var loadFailed by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    var notificationAllowed by mutableStateOf(false)
        private set
    var notificationIssue by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    private var lastCandidate: Expense? = null
    private var syncVersion = 0

    val detection = DetectionController(app, app?.let { viewModelScope })
    val backup = BackupController(app, app?.let { viewModelScope })
    val journal get() = if (state.demo) state.exampleDetection else detection.data
    /** Receipts with linked shop names replaced by the registered item. Totals, suggestions and answers all use this. */
    val payments by derivedStateOf { journal.payments.resolved(state.contracts) }
    val signals by derivedStateOf {
        if (!state.demo && (detection.failed || detection.stopping || detection.loading)) emptyList()
        else detectedSignals(state, journal)
    }
    val hiddenSignals by derivedStateOf {
        if (journal.dismissed.isEmpty()) emptyList()
        else detectedSignals(state, journal.copy(dismissed = emptySet())).filter { it.id in journal.dismissed }
    }

    val bankEvents by derivedStateOf {
        if (!state.demo && (detection.failed || detection.stopping || detection.loading)) emptyList()
        else journal.bankEvents.filterNot { "bank:${it.id}" in journal.dismissed }
    }

    val bankRows by derivedStateOf {
        if (bankEvents.isEmpty()) emptyList()
        else bankHistory(journal.bankEvents, state.bankPlans, journal.dismissed)
    }

    fun hideBank(event: BankEvent) {
        if (state.demo) state = state.copy(exampleDetection = journal.copy(dismissed = journal.dismissed + "bank:${event.id}"))
        else detection.dismissBank(event)
    }

    fun restoreBanks() {
        if (state.demo) state = state.copy(exampleDetection = journal.copy(dismissed = journal.dismissed.filterNot { it.startsWith("bank:") }.toSet()))
        else detection.restoreBanks()
    }

    fun dismiss(signal: Signal) {
        if (state.demo) state = state.copy(exampleDetection = journal.copy(dismissed = journal.dismissed + signal.id))
        else detection.dismiss(signal)
    }

    fun restoreSignals() {
        if (state.demo) state = state.copy(exampleDetection = journal.copy(dismissed = emptySet()))
        else detection.restore()
    }

    init { if (app != null) load() }

    fun load() {
        val context = app ?: return
        if (loading || saving) return
        loading = true
        loadFailed = false
        lastCandidate = null
        viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val ledger = FollowUpStore.read(context)
                    liveState().copy(records = ledger.records, expenses = ledger.expenses, bankPlans = ledger.bankPlans, goals = ledger.goals,
                        tasks = ledger.tasks, spaces = ledger.spaces, ideaPauses = ledger.ideaPauses, holdings = ledger.holdings,
                        reminders = Reminders.enabled(context))
                }
                state = loaded.copy(mode = state.mode)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                loadFailed = true
            } finally {
                loading = false
            }
            syncReminders()
        }
    }

    /** 확인을 받은 백업으로 직접 적은 기록을 바꾼다. 감지 내역은 지금 있는 것과 합치고 감지 설정은 건드리지 않는다. */
    fun restore(chosen: Backup, done: () -> Unit) {
        val context = app ?: return
        if (state.demo || loading || saving) return
        saving = true
        viewModelScope.launch {
            val replaced = withContext(NonCancellable + Dispatchers.IO) { runCatching { FollowUpStore.replace(context, chosen.ledger) }.isSuccess }
            val found = chosen.detected
            val merged = !replaced || found == null || withContext(NonCancellable + Dispatchers.IO) {
                runCatching {
                    DetectionStore.update(context) {
                        it.copy(payments = (it.payments + found.payments).distinctBy(Payment::id), bankEvents = (it.bankEvents + found.bankEvents).distinctBy(BankEvent::id),
                            dismissed = it.dismissed + found.dismissed).retained(LocalDate.now().toEpochDay())
                    }
                }.isSuccess
            }
            saving = false
            error = when {
                !replaced -> "백업을 되살리지 못했어요. 기기 잠금과 저장 공간을 확인한 뒤 다시 시도해 주세요. 백업 파일은 그대로 있어요."
                !merged -> "직접 적은 기록은 되살렸지만 감지한 결제 내역은 합치지 못했어요. 감지 설정을 확인한 뒤 다시 시도해 주세요."
                else -> "백업에서 되살렸어요. 결제 자동 감지와 알림은 이 휴대폰에서 직접 켜야 해요."
            }
            if (replaced) {
                backup.reset()
                done()
            }
            load()
        }
    }

    fun refreshDay() {
        if (state.demo || loading || saving || loadFailed) return
        val day = LocalDate.now().toEpochDay()
        if (state.today != day) {
            state = state.copy(today = day)
            detection.reload()
            syncReminders()
        }
    }

    fun syncReminders() {
        val context = app ?: return
        if (loading || loadFailed) return
        notificationAllowed = Reminders.allowed(context)
        val version = ++syncVersion
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { Reminders.refresh(context) }.getOrDefault(false) }
            if (version == syncVersion) notificationIssue = !ok && notificationAllowed
        }
    }

    fun reset(scenario: Scenario) {
        if (saving || loading || loadFailed) return
        lastCandidate = null
        state = Examples.load(scenario).copy(mode = state.mode)
    }

    private fun update(next: ConceptUiState, event: String) {
        if (next != state) state = next.copy(log = (listOf(event) + state.log).take(50))
    }

    private fun ConceptUiState.ledger() = Ledger(records, expenses, bankPlans, goals, tasks, spaces, ideaPauses, holdings)

    // Do not navigate, announce success or publish AI input before the atomic write completes.
    private fun commit(next: ConceptUiState, event: String, done: () -> Unit) {
        if (loading || saving || loadFailed) return
        if (state.demo) {
            update(next, event)
            done()
            return
        }
        val context = requireNotNull(app)
        val preferencesChanged = next.reminders != state.reminders
        val original = state.ledger()
        saving = true
        viewModelScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    if (preferencesChanged) {
                        check(Reminders.setEnabled(context, next.reminders))
                        true
                    } else {
                        FollowUpStore.writeIfCurrent(context, original, next.ledger())
                    }
                }
                if (!saved) {
                    saving = false
                    error = "다른 창에서 기록이 바뀌어 최신 내역을 불러왔어요. 확인 후 다시 시도해 주세요."
                    load()
                    return@launch
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "변경 사항을 저장하지 못했어요. 기기 잠금과 저장 공간을 확인해 주세요."
                return@launch
            } finally {
                saving = false
            }
            update(next, event)
            syncReminders()
            done()
        }
    }

    fun saveSpace(space: CustomSpace, done: () -> Unit) {
        if (state.spaces.any { it.id != space.id && it.title == space.title }) {
            error = "같은 이름의 공간이 있어요. 다른 이름을 사용해 주세요."
            return
        }
        commit(state.withSpace(space), "맞춤 공간 저장", done)
    }

    fun deleteSpace(id: String, done: () -> Unit) =
        commit(state.copy(spaces = state.spaces.filterNot { it.id == id }), "맞춤 공간 삭제", done)

    fun saveHolding(item: Holding, done: () -> Unit) {
        val others = state.holdings.filterNot { it.id == item.id }
        if (others.any { it.name == item.name }) {
            error = "같은 이름의 자산이 있어요. 구분할 이름을 붙여 주세요."
            return
        }
        if (others.size >= MAX_HOLDINGS) {
            error = "자산은 ${MAX_HOLDINGS}개까지 적을 수 있어요."
            return
        }
        commit(state.copy(holdings = (others + item).sortedWith(compareBy({ it.kind }, { -it.amount }))), "자산 저장", done)
    }

    fun deleteHolding(id: String, done: () -> Unit) =
        commit(state.copy(holdings = state.holdings.filterNot { it.id == id }), "자산 삭제", done)

    fun saveTask(task: CheckTask, savePlan: Boolean = false, done: () -> Unit) {
        if (task.goalId != null && state.goals.none { it.id == task.goalId }) {
            error = "연결할 목표가 없어졌어요. 목록을 다시 확인해 주세요."
            return
        }
        val previous = state.tasks.firstOrNull { it.id == task.id }
        val completing = previous != null && previous != task && previous.complete(state.today) == task
        if (!completing && !task.done && state.tasks.any { old ->
            old.id != task.id && !old.done && (
                task.ideaKey != null && old.ideaKey == task.ideaKey ||
                task.goalId != null && old.goalId == task.goalId && old.nextDue(state.today) == task.nextDue(state.today)
            )
        }) {
            error = "이미 같은 점검이 있어요. 점검 일정에서 수정해 주세요."
            return
        }
        if (savePlan && (task.goalId == null || state.planSnapshot() == null)) {
            error = "자금 계획을 다시 확인해 주세요."
            return
        }
        commit(state.withTask(task, savePlan), if (savePlan) "점검과 자금 계획 저장" else "점검 저장", done)
    }

    fun deleteTask(id: String, done: () -> Unit) =
        commit(state.copy(tasks = state.tasks.filterNot { it.id == id }), "점검 취소", done)

    fun pauseIdea(key: String?, done: () -> Unit) {
        val pauses = if (key == null) emptyMap()
            else state.ideaPauses.filterValues { it > state.today } + (key to state.today + 1)
        commit(state.copy(ideaPauses = pauses), if (key == null) "제안 다시 보기" else "제안 내일까지 보류", done)
    }

    fun saveGoal(goal: Goal, done: (undo: () -> Unit) -> Unit) {
        val old = state.goals.find { it.id == goal.id }
        if (goal.start != (old?.start ?: state.currentMonth) ||
            old != null && (old.kind != goal.kind || old.history.keys.any { it > goal.deadline })) {
            error = "기간과 기존 납입 기록을 확인해 주세요."
            return
        }
        val updated = goal.copy(history = old?.history.orEmpty()).reconcile(state.currentMonth, state.bankPlans)
        val goals = if (old == null) listOf(updated) + state.goals
            else state.goals.map { if (it.id == goal.id) updated else it }
        changeGoals(goals, "목표 저장", done)
    }

    fun deleteGoal(id: String, done: (undo: () -> Unit) -> Unit) {
        changeGoals(state.goals.filterNot { it.id == id }, "목표 삭제", done)
    }

    private fun changeGoals(next: List<Goal>, event: String, done: (undo: () -> Unit) -> Unit) {
        val before = state
        val after = before.withGoals(next)
        commit(after, event) {
            done {
                // Discard stale snackbar actions after a reload, another write or a demo switch.
                if (state.goals === next && state.demo == before.demo && state.currentMonth == before.currentMonth &&
                    state.spaces === after.spaces && state.tasks === after.tasks) {
                    commit(state.copy(goals = before.goals, tasks = before.tasks, spaces = before.spaces), "목표 변경 되돌리기") {}
                }
            }
        }
    }

    private fun withPlans(plans: List<BankPlan>): ConceptUiState {
        val kept = plans.mapTo(mutableSetOf()) { it.id }
        return state.copy(
            bankPlans = plans, goals = state.goals.map { it.reconcile(state.currentMonth, plans) },
            spaces = state.spaces.map { it.copy(planIds = it.planIds.intersect(kept)) },
        )
    }

    fun saveBankPlan(plan: BankPlan, done: () -> Unit) {
        if (plan.eventId != null && state.bankPlans.none { it.id == plan.id && it.eventId == plan.eventId }) {
            val row = bankRows.find { it.event.id == plan.eventId }
            if (row == null || row.linked != null) {
                error = if (row == null) "알림을 다시 확인해 주세요." else "이미 연결된 일정이 있어요."
                return
            }
        }
        val plans = state.bankPlans.filterNot { it.id == plan.id } + plan
        commit(withPlans(plans.sortedBy { it.day }), "입출금 일정 저장", done)
    }

    fun deleteBankPlan(id: String, done: () -> Unit) {
        commit(withPlans(state.bankPlans.filterNot { it.id == id }), "입출금 일정 삭제", done)
    }

    fun saveExpense(expense: Expense, done: () -> Unit) {
        if (state.demo && state.scenario != Scenario.DETECTION) return
        val others = state.expenses.filterNot { it.id == expense.id }
        // Two rows with the same name cannot be told apart in a total, a reminder or an answer.
        if (others.any { it.title == expense.title }) {
            error = "같은 이름의 정기지출이 있어요. 구분할 이름을 붙여 주세요."
            return
        }
        if (others.size >= MAX_EXPENSES) {
            error = "정기지출은 ${MAX_EXPENSES}건까지 등록할 수 있어요."
            return
        }
        commit(state.copy(expenses = (others + expense).sortedBy { it.day }), "${expense.title} 정기지출 저장", done)
    }

    /** Later charges under [shop] belong to this item. A shop name is linked to one item only. */
    fun linkShop(id: String, shop: String, done: () -> Unit) {
        if (state.demo && state.scenario != Scenario.DETECTION) return
        val item = state.expenses.find { it.id == id } ?: return
        if (item.aliases.size >= MAX_ALIASES) {
            error = "항목 하나에 결제처를 ${MAX_ALIASES}곳까지 연결할 수 있어요. 수정 화면에서 쓰지 않는 연결을 해제해 주세요."
            return
        }
        val expenses = state.expenses.map {
            val others = it.aliases.filterNot { alias -> sameShop(alias, shop) }.toSet()
            it.copy(aliases = if (it.id == id) others + shop else others)
        }
        commit(state.copy(expenses = expenses), "${item.title} 결제처 연결", done)
    }

    fun deleteExpense(id: String, done: () -> Unit) {
        if (state.demo) return
        val item = state.expenses.find { it.id == id } ?: return
        commit(state.copy(expenses = state.expenses - item), "${item.title} 정기지출 삭제", done)
    }

    fun track() {
        val item = state.candidate ?: return
        lastCandidate = item
        val tracked = (state.expenses + item).sortedBy { it.day }
        update(state.copy(expenses = tracked, candidate = null), "${item.name} 추적 시작")
    }

    fun ignore() {
        val item = state.candidate ?: return
        lastCandidate = item
        update(state.copy(candidate = null), "${item.name} 후보 제외")
    }

    fun undoCandidate() {
        // 알림 설정이나 이후 저장한 기록까지 이전 값으로 되돌리지 않는다.
        val item = lastCandidate ?: return
        lastCandidate = null
        val tracked = state.expenses.filterNot { it.id == item.id }
        update(state.copy(expenses = tracked, candidate = item), "${item.name} 후보로 복원")
    }

    fun reviewResult(record: FollowUp, outcome: Outcome): FollowUp? {
        // 날짜와 시각은 한 번에 읽는다. 체험은 예시 알림이 도착한 뒤인 정오로 고정한다.
        val now = if (state.demo) LocalDate.ofEpochDay(state.today).atTime(12, 0).atZone(ZoneId.systemDefault())
            else ZonedDateTime.now()
        val today = now.toLocalDate().toEpochDay()
        if (outcome != Outcome.WAITING && today < record.requestedDay) return null
        if (outcome == Outcome.NO_CHARGE && today < record.dueDay) return null
        return record.recordResult(outcome, today, now.toInstant().toEpochMilli())
    }

    fun save(record: FollowUp, done: () -> Unit = {}): Boolean {
        if (saving || loading || loadFailed) return false
        val current = state.records
        // Cancelling two accounts of one service on the same day needs two records.
        val accounts = state.expenses.count { it.service == record.serviceId }.coerceAtLeast(1)
        if (current.count {
                it.id != record.id && it.serviceId == record.serviceId && it.channel == record.channel &&
                    it.requestedDay == record.requestedDay && it.dueDay == record.dueDay
            } >= accounts) return false
        val previous = current.find { it.id == record.id }
        val next = if (previous == null) listOf(record) + current else current.map { if (it.id == record.id) record else it }
        val action = when (record.outcome) {
            Outcome.WAITING -> when {
                previous == null -> "해지 신청 기록"
                previous.outcome != Outcome.WAITING -> "확인 전으로 복원"
                else -> "날짜 및 알림 수정"
            }
            Outcome.CHARGED -> "추가 결제 확인"
            Outcome.NO_CHARGE -> "확인 시점까지 청구 없음"
            Outcome.RESOLVED -> "문의 해결"
        }
        commit(state.copy(records = next), "${record.service.name} · $action", done)
        return true
    }

    fun delete(id: String, done: () -> Unit = {}) {
        val item = state.records.find { it.id == id } ?: return
        commit(state.copy(records = state.records - item), "${item.service.name} 기록 삭제", done)
    }

    fun setMode(mode: DisplayMode) {
        state = state.copy(mode = mode)
        app?.let(mode::save)
    }

    fun setReminders(enabled: Boolean) {
        if (enabled != state.reminders) commit(state.copy(reminders = enabled), if (enabled) "결제 알림 켜기" else "결제 알림 끄기") {}
    }

    fun setSource(name: String, enabled: Boolean) {
        val sources = if (enabled) state.sources + name else state.sources - name
        update(state.copy(sources = sources), if (enabled) "$name 감지 켜기" else "$name 감지 끄기")
    }

    fun setDocument(name: String, checked: Boolean) {
        val documents = if (checked) state.documents + name else state.documents - name
        update(state.copy(documents = documents), if (checked) "$name 준비 완료" else "$name 준비 표시 해제")
    }

    fun setApplied(value: Boolean) {
        update(state.copy(applied = value), if (value) "혜택 신청 체험 완료" else "혜택 신청 체험 취소")
    }
}
