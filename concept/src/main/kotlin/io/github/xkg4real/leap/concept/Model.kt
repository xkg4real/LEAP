package io.github.xkg4real.leap.concept

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Outcome
import java.time.LocalDate

internal enum class Scenario(val label: String) {
    FIRST("처음 사용"), NORMAL("일반 사용"), CHARGED("재결제 발생"), DISCOVERY("자동 탐지 후보"),
}

internal enum class DisplayMode(val label: String) {
    SYSTEM("기기 설정"), GLASS("화이트 글래스"), LIGHT("라이트"), GRAY("그레이"), DARK("다크"),
}

internal enum class Bank(val id: String, val label: String) {
    HANA("hana", "하나은행"),
}

internal data class Expense(
    val id: String,
    val name: String,
    val amount: Int,
    val day: Int,
    val fixed: Boolean = false,
    val previous: Int = amount,
    val autoDebit: Bank? = null,
)

internal data class ConceptUiState(
    val scenario: Scenario = Scenario.DISCOVERY,
    val today: Long,
    val expenses: List<Expense>,
    val records: List<FollowUp>,
    val candidate: Expense?,
    val mode: DisplayMode = DisplayMode.GLASS,
    val reminders: Boolean = true,
    val sources: Set<String> = setOf("카드사 앱", "문자", "메신저"),
    val log: List<String> = emptyList(),
    val documents: Set<String> = emptySet(),
    val applied: Boolean = false,
) {
    // 수기 해지 기록에는 금액이 없다. 사용자가 추적하는 월별 예시 명세만 합산한다.
    val total = expenses.sumOf { it.amount }
    val dayOfMonth = LocalDate.ofEpochDay(today).dayOfMonth
    val paid = expenses.filter { it.day <= dayOfMonth }.sumOf { it.amount }
    val planned = total - paid
    val bills = expenses.filter { it.fixed }.sumOf { it.amount }
    val subscriptions = total - bills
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

    fun load(scenario: Scenario) = ConceptUiState(
        scenario = scenario,
        today = today,
        expenses = if (scenario == Scenario.FIRST) emptyList() else tracked,
        candidate = spotify.takeIf { scenario == Scenario.DISCOVERY },
        records = when (scenario) {
            Scenario.FIRST -> emptyList()
            Scenario.NORMAL -> listOf(chat.copy(dueDay = today + 7))
            Scenario.CHARGED -> listOf(chat.recordResult(Outcome.CHARGED, today), netflix.copy(dueDay = today + 4))
            Scenario.DISCOVERY -> listOf(chat, netflix)
        },
    )
}

/** 이 앱을 사용하는 동안만 유지하는 예시 데이터. 시나리오를 바꾸면 화면 모드를 제외하고 초기화한다. */
internal class ConceptModel : ViewModel() {
    var state by mutableStateOf(Examples.load(Scenario.DISCOVERY))
        private set

    private var lastCandidate: Expense? = null

    fun reset(scenario: Scenario) {
        lastCandidate = null
        state = Examples.load(scenario).copy(mode = state.mode)
    }

    private fun update(next: ConceptUiState, event: String) {
        if (next != state) state = next.copy(log = listOf(event) + state.log)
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

    fun save(record: FollowUp): Boolean {
        val current = state.records
        if (current.any {
                it.id != record.id && it.serviceId == record.serviceId && it.channel == record.channel &&
                    it.requestedDay == record.requestedDay && it.dueDay == record.dueDay
            }) return false
        val previous = current.find { it.id == record.id }
        val next = if (previous == null) listOf(record) + current else current.map { if (it.id == record.id) record else it }
        val action = when (record.outcome) {
            Outcome.WAITING -> when {
                previous == null -> "해지 신청 기록"
                previous.outcome != Outcome.WAITING -> "확인 전으로 복원"
                else -> "날짜 및 알림 수정"
            }
            Outcome.CHARGED -> "추가 결제 확인"
            Outcome.NO_CHARGE -> "결제 내역 없음"
            Outcome.RESOLVED -> "문의 해결"
        }
        update(state.copy(records = next), "${record.service.name} · $action")
        return true
    }

    fun delete(id: String) {
        val item = state.records.find { it.id == id } ?: return
        update(state.copy(records = state.records - item), "${item.service.name} 기록 삭제")
    }

    fun setMode(mode: DisplayMode) {
        state = state.copy(mode = mode)
    }

    fun setReminders(enabled: Boolean) {
        update(state.copy(reminders = enabled), if (enabled) "결제 알림 켜기" else "결제 알림 끄기")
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
