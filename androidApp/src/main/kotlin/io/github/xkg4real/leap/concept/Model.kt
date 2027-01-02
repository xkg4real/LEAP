package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.agent.Share
import io.github.xkg4real.leap.agent.noticed
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.Recorded
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import io.github.xkg4real.leap.automation.DetectionState
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.BankEvent
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.resolved
import io.github.xkg4real.leap.automation.shopNames
import io.github.xkg4real.leap.automation.sameShop
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.retained
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.entry.ASSET_UNDONE
import io.github.xkg4real.leap.entry.EXPENSE_UNDONE
import io.github.xkg4real.leap.entry.PLAN_UNDONE
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.followup.cancelCheckpoint
import io.github.xkg4real.leap.followup.resolveCancellation
import io.github.xkg4real.leap.followup.reviewPayment
import io.github.xkg4real.leap.followup.Backup
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.LedgerProblem
import io.github.xkg4real.leap.followup.withAdditionalSaving
import io.github.xkg4real.leap.followup.LedgerView
import io.github.xkg4real.leap.followup.names
import io.github.xkg4real.leap.followup.Reminders
import io.github.xkg4real.leap.followup.WatchStore
import io.github.xkg4real.leap.followup.WatchRules
import io.github.xkg4real.leap.followup.WatchState
import io.github.xkg4real.leap.guide.GuideProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Outcome
import io.github.xkg4real.leap.followup.withBankPlan
import io.github.xkg4real.leap.followup.BankReservation
import io.github.xkg4real.leap.followup.updateReservation
import io.github.xkg4real.leap.followup.withExpense
import io.github.xkg4real.leap.followup.withHolding
import io.github.xkg4real.leap.followup.withRecord
import io.github.xkg4real.leap.followup.withoutBankPlan
import io.github.xkg4real.leap.followup.withoutTask
import io.github.xkg4real.leap.followup.withoutSpace
import io.github.xkg4real.leap.followup.withoutGoalForMonth
import io.github.xkg4real.leap.followup.withoutHolding
import io.github.xkg4real.leap.followup.SavingsGuard
import io.github.xkg4real.leap.followup.withTask
import io.github.xkg4real.leap.followup.withSpace
import io.github.xkg4real.leap.followup.withGoal
import io.github.xkg4real.leap.followup.pausingIdea
import io.github.xkg4real.leap.followup.recording
import io.github.xkg4real.leap.followup.recordEvent
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

internal enum class DisplayMode(val label: String) {
    SYSTEM("기기 설정"), GLASS("화이트 글래스"), LIGHT("라이트"), GRAY("그레이"), DARK("다크");

    fun save(context: Context) = preferences(context).edit().putString(KEY, name).apply()

    companion object {
        private const val KEY = "mode"
        private fun preferences(context: Context) = context.getSharedPreferences("display", Context.MODE_PRIVATE)
        fun saved(context: Context) = preferences(context).getString(KEY, null).let { name -> entries.find { it.name == name } } ?: GLASS
    }
}

internal data class ConceptUiState(
    val scenario: Scenario = Scenario.DISCOVERY,
    val today: Long,
    override val expenses: List<Expense>,
    override val records: List<FollowUp>,
    val candidate: Expense?,
    val demo: Boolean = true,
    val mode: DisplayMode = DisplayMode.GLASS,
    val reminders: Boolean = true,
    /** 아침 살펴보기 알림. */
    val morning: Boolean = false,
    val sources: Set<String> = setOf("카드사 앱", "문자", "메신저"),
    val log: List<String> = emptyList(),
    val documents: Set<String> = emptySet(),
    val applied: Boolean = false,
    val exampleDetection: DetectionState = DetectionState(),
    override val bankPlans: List<BankPlan> = emptyList(),
    override val goals: List<Goal> = emptyList(),
    override val tasks: List<CheckTask> = emptyList(),
    override val spaces: List<CustomSpace> = emptyList(),
    override val ideaPauses: Map<String, Long> = emptyMap(),
    override val holdings: List<Holding> = emptyList(),
    override val savingsGuard: SavingsGuard? = null,
) : LedgerView {
    private val date = LocalDate.ofEpochDay(today)
    private val schedule = MonthSchedule(expenses, date)
    val currentMonth = schedule.month
    val activeExpenses = schedule.active
    val dayOfMonth = date.dayOfMonth
    val month = date.monthValue
    val thisMonth = schedule.billed
    val notThisMonth = schedule.absent
    val total = schedule.total
    val foreign = schedule.foreign
    val charges = schedule.charges
    val renewals = schedule.renewals
    val paid = thisMonth.filter { it.past(date, demo) }.wonTotal()
    val bankToday = bankToday(date)
    val balances = holdings.balances(date)
    val maturing = maturing(today)
    val hasReminder = reminders && hasReminder(date, demo)
    val planned = total - paid
    val bills = thisMonth.filter { it.fixed }.wonTotal()
    val subscriptions = total - bills

    val contracts = expenses.map { it.contract(currentMonth) }
}

internal fun ConceptUiState.goalProgress(goal: Goal) = goal.progress(currentMonth, bankPlans, expenses)
internal fun ConceptUiState.goalContext(id: String) = goals.singleOrNull { it.id == id }?.context(currentMonth, bankPlans, expenses)

/** 예시 기록은 두 앱이 함께 쓴다. 알림에서 찾은 내역은 안드로이드에만 있다. */
private fun exampleState(scenario: Scenario): ConceptUiState {
    val ledger = Examples.ledger(scenario)
    return ConceptUiState(
        scenario = scenario, today = Examples.today, expenses = ledger.expenses, records = ledger.records,
        candidate = Examples.candidate.takeIf { scenario == Scenario.DISCOVERY },
        bankPlans = ledger.bankPlans, goals = ledger.goals, holdings = ledger.holdings,
        exampleDetection = when (scenario) {
            Scenario.DETECTION -> detectionExample(Examples.today)
            Scenario.BANK -> bankExample(Examples.today)
            else -> DetectionState()
        },
    )
}

/** 저장한 기록 그대로의 상태. 아침 알림도 화면과 같은 규칙으로 보려고 쓴다. */
internal fun liveState(ledger: Ledger = Ledger(emptyList(), emptyList()), today: Long = java.time.LocalDate.now().toEpochDay()) = ConceptUiState(
    today = today, expenses = ledger.expenses, records = ledger.records, candidate = null, demo = false, sources = emptySet(),
    bankPlans = ledger.bankPlans, goals = ledger.goals, tasks = ledger.tasks, spaces = ledger.spaces, ideaPauses = ledger.ideaPauses, holdings = ledger.holdings, savingsGuard = ledger.savingsGuard,
)

/** 방금 바꾼 것을 되돌리고 됐는지 알려 준다. 그 뒤에 다른 기록이 바뀌었으면 나중에 적은 것을 지우지 않으려고 그대로 둔다. */
internal typealias Undo = ((Boolean) -> Unit) -> Unit

/** The installed app starts from its encrypted file. Only explicit scenarios use Examples. */
internal class ConceptModel(private val app: Application? = null) : ViewModel() {
    var state by mutableStateOf(
        // 첫 화면부터 고른 모드로 그리도록 기록보다 먼저 읽는다.
        if (app == null) exampleState(Scenario.DISCOVERY) else liveState().copy(mode = DisplayMode.saved(app))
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
    var morningAllowed by mutableStateOf(false)
        private set
    var notificationIssue by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    private var lastCandidate: Expense? = null
    /** 예시를 둘러보는 동안에도 내 기록의 이름은 밖으로 보낼 문장에서 가려야 하므로 이름만 남겨 둔다. */
    private var liveNames = emptyList<String>()
    private val shops by derivedStateOf { detection.data.payments.shopNames() }
    val names get() = state.names() + liveNames + shops
    /** 예시의 결제에는 없거나 감지가 멈춰 조회하지 않는 실제 결제처. 비서가 조회하지는 않고, 밖으로 나가는 글에서 가리기만 한다. */
    val veiled get() = if (state.demo || detection.failed) shops else emptyList()
    val noticed by derivedStateOf { bookNow(Share()).noticed() }
    private var syncVersion = 0

    /** 처음 안내. 기록이 있는지 알기 전에는 띄우지 않는다. */
    var guide by mutableStateOf(GuideProgress.done)
        private set
    private var guideRead = false
    fun updateGuide(next: GuideProgress) {
        if (next == guide) return
        guide = next
        app?.let { GuideStore.save(it, next) }
    }

    /** 기록을 처음 읽었을 때 한 번만 정한다. 그 뒤에 첫 지출을 적거나 기록을 모두 지워도 바뀌지 않는다. */
    private fun openGuide(context: Context, empty: Boolean) {
        if (guideRead) return
        guideRead = true
        guide = GuideProgress.opened(GuideStore.saved(context), hasRecords = !empty)
        GuideStore.save(context, guide)
    }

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

    var watch by mutableStateOf<WatchState?>(null)
        private set
    var watchFailed by mutableStateOf(false)
        private set
    var watchAllowed by mutableStateOf(false)
        private set

    val automation by lazy { app?.let { RuleController(it, this, viewModelScope) } }

    init {
        if (app != null) {
            load()
            automation
            viewModelScope.launch {
                WatchStore.changes.collect {
                    watch = withContext(Dispatchers.IO) { runCatching { WatchStore.read(app) }.getOrNull() }
                    watchFailed = watch == null
                }
            }
        }
    }

    fun saveWatch(expected: WatchRules?, next: WatchRules, done: () -> Unit) {
        val context = app ?: return
        if (state.demo || loading || saving || loadFailed) return
        saving = true
        viewModelScope.launch {
            val ok = withContext(NonCancellable + Dispatchers.IO) {
                runCatching { Reminders.configureWatch(context, expected, next) }.isSuccess
            }
            saving = false
            if (!ok) {
                error = "점검 설정을 저장하지 못했어요. 최신 설정과 기기 저장 공간을 확인해 주세요."
                return@launch
            }
            syncReminders()
            done()
        }
    }

    fun load() {
        val context = app ?: return
        if (loading || saving) return
        loading = true
        loadFailed = false
        lastCandidate = null
        viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    liveState(FollowUpStore.read(context)).copy(reminders = Reminders.enabled(context), morning = Reminders.morning(context))
                }
                state = loaded.copy(mode = state.mode)
                openGuide(context, empty = loaded.ledger() == Ledger(emptyList(), emptyList()))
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
            val replaced = withContext(NonCancellable + Dispatchers.IO) { runCatching {
                // 같은 ID가 있어도 복원한 목표에 이전 기기의 위임을 적용하지 않는다.
                Reminders.configureWatch(context, null, WatchRules())
                RuleVault.clear(context)
                io.github.xkg4real.leap.followup.ForecastStore.clear(context)
                FollowUpStore.replace(context, chosen.ledger)
            }.isSuccess }
            val found = chosen.detected
            val merged = !replaced || found == null || withContext(NonCancellable + Dispatchers.IO) {
                runCatching {
                    DetectionStore.update(context) {
                        it.copy(payments = (it.payments + found.payments).distinctBy(Payment::id), bankEvents = (it.bankEvents + found.bankEvents).distinctBy(BankEvent::id),
                            dismissed = it.dismissed + found.dismissed).retained(java.time.LocalDate.now().toEpochDay())
                    }
                }.isSuccess
            }
            saving = false
            error = when {
                !replaced -> "백업을 되살리지 못했어요. 기기 잠금과 저장 공간을 확인한 뒤 다시 시도해 주세요. 백업 파일은 그대로 있어요."
                !merged -> "직접 적은 기록은 되살렸지만 감지한 결제 내역은 합치지 못했어요. 감지 설정을 확인한 뒤 다시 시도해 주세요."
                else -> "백업에서 되살렸어요. 자동 점검은 다시 설정해 주세요. 결제 자동 감지와 알림은 이 휴대폰에서 직접 켜야 해요."
            }
            if (replaced) {
                // 쓰던 기록을 되살린 사람에게는 처음 안내가 필요 없다. 기록을 열지 못해 안내를 읽기 전이어도 남긴다.
                guideRead = true
                guide = GuideProgress.done
                GuideStore.save(context, guide)
                backup.reset()
                done()
            }
            load()
        }
    }

    fun refreshDay() {
        if (state.demo || loading || saving || loadFailed) return
        val day = java.time.LocalDate.now().toEpochDay()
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
        morningAllowed = Reminders.morningAllowed(context)
        watchAllowed = Reminders.watchAllowed(context)
        // 예시를 둘러보는 동안에는 내 할 일이 화면에 없다.
        val seen = !state.demo
        val version = ++syncVersion
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { Reminders.refresh(context, seen = seen) }.getOrDefault(false) }
            if (version == syncVersion) notificationIssue = !ok && notificationAllowed
        }
    }

    fun reset(scenario: Scenario) {
        if (saving || loading || loadFailed) return
        lastCandidate = null
        if (!state.demo) liveNames = state.names()
        state = exampleState(scenario).copy(mode = state.mode)
    }

    private fun update(next: ConceptUiState, event: String) {
        if (next != state) state = next.copy(log = (listOf(event) + state.log).take(50))
    }

    private fun ConceptUiState.ledger() = Ledger(records, expenses, bankPlans, goals, tasks, spaces, ideaPauses, holdings, savingsGuard)

    /** 두 앱이 함께 쓰는 규칙으로 고친 원장. 고칠 수 없으면 까닭을 화면에 알리고 null을 돌려준다. */
    private fun edited(change: Ledger.() -> Ledger): Ledger? = try {
        state.ledger().change()
    } catch (e: LedgerProblem) {
        error = e.message
        null
    }

    // Do not navigate, announce success or publish AI input before the atomic write completes.
    private fun commit(next: ConceptUiState, event: String, failed: () -> Unit = {}, done: () -> Unit) {
        if (loading || saving || loadFailed) return failed()
        if (state.demo) {
            update(next, event)
            done()
            return
        }
        val context = requireNotNull(app)
        val preferencesChanged = next.reminders != state.reminders || next.morning != state.morning
        val original = state.ledger()
        saving = true
        viewModelScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    if (preferencesChanged) {
                        check(Reminders.setEnabled(context, next.reminders) && Reminders.setMorning(context, next.morning))
                        true
                    } else {
                        FollowUpStore.writeIfCurrent(context, original, next.ledger())
                    }
                }
                if (!saved) {
                    saving = false
                    error = "다른 창에서 기록이 바뀌어 최신 내역을 불러왔어요. 확인 후 다시 시도해 주세요."
                    load()
                    failed()
                    return@launch
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "변경 사항을 저장하지 못했어요. 기기 잠금과 저장 공간을 확인해 주세요."
                failed()
                return@launch
            } finally {
                saving = false
            }
            update(next, event)
            syncReminders()
            done()
        }
    }

    /** 저장한 뒤 [done]에 되돌리기를 넘긴다. */
    private fun change(next: Ledger, event: String, undoing: String, failed: () -> Unit = {}, done: (Undo) -> Unit) {
        val before = state
        val after = before.withLedger(next)
        commit(after, event, failed) {
            done { result ->
                if (state.ledger() != after.ledger() || state.demo != before.demo || state.currentMonth != before.currentMonth) result(false)
                else commit(state.withLedger(before.ledger()), undoing, failed = { result(false) }) { result(true) }
            }
        }
    }

    fun saveSpace(space: CustomSpace, done: () -> Unit) {
        val next = edited { withSpace(space) } ?: return
        commit(state.withLedger(next), "맞춤 공간 저장", done = done)
    }

    fun deleteSpace(id: String, done: () -> Unit) =
        commit(state.withLedger(state.ledger().withoutSpace(id)), "맞춤 공간 삭제", done = done)

    fun saveHolding(item: Holding, done: (Undo) -> Unit) {
        val next = edited { withHolding(item) } ?: return
        change(next, "자산 저장", ASSET_UNDONE, done = done)
    }

    /** 대화에서 확인받은 기록을 한 번에 저장한다. 예시에서는 예시 내역만 바뀐다. */
    fun record(entries: List<Entry>, done: (Recorded) -> Unit) {
        val next = try {
            state.ledger().recording(entries, state.today, state.reminders) { UUID.randomUUID().toString() }
        } catch (e: LedgerProblem) {
            return done(Recorded.Failed(e.message))
        }
        change(next, "대화로 기록", "대화 기록 되돌리기", failed = { done(Recorded.Failed("저장하지 못했어요. 잠시 뒤 다시 말해 주세요.")) }) {
            done(Recorded.Done(it))
        }
    }

    fun deleteHolding(id: String, done: (Undo) -> Unit) =
        change(state.ledger().withoutHolding(id), "자산 삭제", ASSET_UNDONE, done = done)

    fun prepareCancellation(offer: CancelOffer, ready: (CheckTask?) -> Unit, failed: (String) -> Unit) {
        if (state.demo || loading || saving || loadFailed) return failed("기록을 불러온 뒤 다시 시도해 주세요.")
        val ledger = state.ledger()
        val task = try {
            ledger.cancelCheckpoint(offer, state.today, UUID.randomUUID().toString())
        } catch (e: LedgerProblem) {
            return failed(e.message)
        } ?: return ready(null)
        val next = ledger.withTask(task, false, state.today, "")
        commit(state.withLedger(next), "해지 결과 점검 준비", failed = {
            failed("점검을 저장하지 못해 해지를 시작하지 않았어요.")
        }) { ready(task) }
    }

    fun resolveCancellation(task: CheckTask, done: (Recorded) -> Unit) {
        val next = try {
            state.ledger().resolveCancellation(task, state.today, state.reminders, UUID.randomUUID().toString())
        } catch (e: LedgerProblem) {
            return done(Recorded.Failed(e.message))
        }
        change(next, "해지 신청 기록", "해지 기록 되돌리기", failed = {
            done(Recorded.Failed("기록을 저장하지 못했어요. 점검 일정에서 다시 확인해 주세요."))
        }) { done(Recorded.Done(it)) }
    }

    fun dismissCancellation(task: CheckTask) {
        if (task.cancelCheck != null && task in state.tasks) deleteTask(task.id) {}
    }

    fun reviewPayment(plan: BankPlan, task: CheckTask, day: Long, done: (Undo) -> Unit) {
        if (state.today != day) {
            error = "날짜가 바뀌었어요. 점검일을 다시 확인해 주세요."
            return
        }
        val next = edited { reviewPayment(plan, task, day) } ?: return
        change(next, "이번 달 거래와 점검 확인", "거래와 점검 확인 되돌리기", done = done)
    }

    fun saveTask(task: CheckTask, savePlan: Boolean = false, done: () -> Unit) {
        val next = edited { withTask(task, savePlan, state.today, UUID.randomUUID().toString()) } ?: return
        commit(state.withLedger(next), if (savePlan) "점검과 자금 계획 저장" else "점검 저장", done = done)
    }

    fun deleteTask(id: String, done: () -> Unit) =
        commit(state.withLedger(state.ledger().withoutTask(id)), "점검 취소", done = done)

    fun pauseIdea(key: String?, done: () -> Unit) =
        commit(state.withLedger(state.ledger().pausingIdea(key, state.today)),
            if (key == null) "제안 다시 보기" else "제안 내일까지 보류", done = done)

    fun saveGoal(goal: Goal, done: (undo: () -> Unit) -> Unit) {
        changeGoals(edited { withGoal(goal, state.currentMonth) } ?: return, "목표 저장", done)
    }

    fun confirmExtra(goal: Goal, month: io.github.xkg4real.leap.date.YearMonth, total: Long, done: (undo: () -> Unit) -> Unit) {
        if (state.demo || state.currentMonth != month || saving) return
        changeGoals(edited { withAdditionalSaving(goal, month, total) } ?: return, "추가 납입 기록", done)
    }

    fun deleteGoal(id: String, done: (undo: () -> Unit) -> Unit) =
        changeGoals(state.ledger().withoutGoalForMonth(id, state.currentMonth), "목표 삭제", done)

    private fun changeGoals(next: Ledger, event: String, done: (undo: () -> Unit) -> Unit) {
        val before = state
        val after = before.withLedger(next)
        commit(after, event) {
            done {
                // Discard stale snackbar actions after a reload, another write or a demo switch.
                if (state.goals === after.goals && state.demo == before.demo && state.currentMonth == before.currentMonth &&
                    state.spaces === after.spaces && state.tasks === after.tasks && state.holdings === after.holdings) {
                    commit(state.copy(goals = before.goals, tasks = before.tasks, spaces = before.spaces, savingsGuard = before.savingsGuard), "목표 변경 되돌리기") {}
                }
            }
        }
    }

    private fun ConceptUiState.withLedger(next: Ledger) = copy(records = next.records, expenses = next.expenses, bankPlans = next.bankPlans,
        goals = next.goals, tasks = next.tasks, spaces = next.spaces, ideaPauses = next.ideaPauses, holdings = next.holdings, savingsGuard = next.savingsGuard)

    /** 은행을 열기 전과 사용자가 결과를 대조한 뒤에만 호출한다. 실제 출금 확인이나 목표 내역은 그대로 둔다. */
    fun saveBankReservation(plan: BankPlan, next: BankReservation?, done: (BankPlan) -> Unit) {
        if (state.demo || saving || loading || loadFailed) return
        val book = try {
            state.ledger().updateReservation(plan, next, java.time.LocalDate.now().toEpochDay())
        } catch (_: IllegalArgumentException) {
            error = "일정이나 날짜가 바뀌었어요. 은행의 기존 예약을 다시 확인해 주세요."
            return
        }
        val changed = book.bankPlans.single { it.id == plan.id }
        commit(state.copy(bankPlans = book.bankPlans), if (next == null) "은행 예약 점검 삭제" else "은행 예약 점검 기록") {
            if (!state.demo && changed in state.bankPlans) done(changed)
        }
    }

    fun saveBankPlan(plan: BankPlan, done: (Undo) -> Unit) {
        if (plan.eventId != null && state.bankPlans.none { it.id == plan.id && it.eventId == plan.eventId }) {
            val row = bankRows.find { it.event.id == plan.eventId }
            if (row == null || row.linked != null) {
                error = if (row == null) "알림을 다시 확인해 주세요." else "이미 연결된 일정이 있어요."
                return
            }
        }
        change(state.ledger().withBankPlan(plan, state.currentMonth), "입출금 일정 저장", PLAN_UNDONE, done = done)
    }

    fun deleteBankPlan(id: String, done: (Undo) -> Unit) {
        change(state.ledger().withoutBankPlan(id, state.currentMonth), "입출금 일정 삭제", PLAN_UNDONE, done = done)
    }

    fun saveExpense(expense: Expense, done: (Undo) -> Unit) {
        if (state.demo && state.scenario != Scenario.DETECTION) return
        val next = edited { withExpense(expense) } ?: return
        change(next, "${expense.title} 정기지출 저장", EXPENSE_UNDONE, done = done)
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
        commit(state.copy(expenses = expenses), "${item.title} 결제처 연결", done = done)
    }

    fun deleteExpense(id: String, done: (Undo) -> Unit) {
        if (state.demo) return
        val item = state.expenses.find { it.id == id } ?: return
        change(state.ledger().copy(expenses = state.expenses - item), "${item.title} 정기지출 삭제", EXPENSE_UNDONE, done = done)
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
        val now = if (state.demo) java.time.LocalDate.ofEpochDay(state.today).atTime(12, 0).atZone(ZoneId.systemDefault())
            else ZonedDateTime.now()
        return record.reviewed(outcome, now.toLocalDate().toEpochDay(), now.toInstant().toEpochMilli())
    }

    fun save(record: FollowUp, done: (Undo) -> Unit = {}): Boolean {
        if (saving || loading || loadFailed) return false
        val next = try { state.ledger().withRecord(record) } catch (_: LedgerProblem) { return false }
        val previous = state.records.find { it.id == record.id }
        change(next, recordEvent(previous, record), "해지 기록 되돌리기", done = done)
        return true
    }

    fun delete(id: String, done: () -> Unit = {}) {
        val item = state.records.find { it.id == id } ?: return
        commit(state.copy(records = state.records - item), "${item.service.name} 기록 삭제", done = done)
    }

    fun setMode(mode: DisplayMode) {
        state = state.copy(mode = mode)
        app?.let(mode::save)
    }

    fun setReminders(enabled: Boolean) {
        if (enabled != state.reminders) commit(state.copy(reminders = enabled), if (enabled) "결제 알림 켜기" else "결제 알림 끄기") {}
    }

    fun setMorning(on: Boolean) {
        if (on != state.morning) commit(state.copy(morning = on), if (on) "아침 살펴보기 켜기" else "아침 살펴보기 끄기") {}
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
