package io.github.xkg4real.leap.concept

import android.app.Application
import androidx.compose.runtime.*
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.PrivateFile
import io.github.xkg4real.leap.rules.MoneyRules
import io.github.xkg4real.leap.rules.RuleReport
import kotlinx.coroutines.*

/** 원장과 다른 Android Keystore 키. 과거 화면이 다른 창에서 바꾼 규칙을 덮어쓰지 않게 한다. */
internal object RuleVault {
    private val file = PrivateFile("money-rules.v1", "leap.money.rules.v1")
    @Volatile var generation = 0L
        private set

    /** 비운 규칙을 이전 화면에서 되살리지 않는다. 실패해도 원장이 바뀌지 않았음을 확인한 경우에만 복구한다. */
    @Synchronized
    fun restore(app: Application, next: Ledger) = synchronized(FollowUpStore) {
        val before = runCatching { FollowUpStore.read(app) }.getOrNull()
        val rules = runCatching { file.read(app) }.getOrNull()
        generation++
        file.delete(app)
        try {
            FollowUpStore.replace(app, next)
        } catch (failure: Exception) {
            if (before != null && rules != null && runCatching { FollowUpStore.read(app) }.getOrNull() == before) {
                file.write(app, rules)
            }
            throw failure
        }
    }

    @Synchronized
    fun evaluate(app: Application, state: ConceptUiState, expected: String?, version: Long, change: (String) -> String): RuleReport {
        check(version == generation)
        val old = file.read(app).orEmpty()
        check(expected == null || old == expected)
        val next = change(old)
        val report = MoneyRules.evaluate(next, state, state.today)
        if (report.error.isEmpty() && report.raw != old) {
            // 복원·저장과 경합하면 그 시점의 원장으로 다시 시도한다.
            synchronized(FollowUpStore) {
                check(state.today == java.time.LocalDate.now().toEpochDay())
                check(FollowUpStore.read(app) == Ledger(state.records, state.expenses, state.bankPlans,
                    state.goals, state.tasks, state.spaces, state.ideaPauses, state.holdings, state.savingsGuard))
                if (report.raw.isEmpty()) file.delete(app) else file.write(app, report.raw)
                // 지우고 같은 조건을 다시 등록하면 직렬화한 내용도 같다. 이전 삭제창의 승인은 무효다.
                if (expected != null) generation++
                check(file.read(app).orEmpty() == report.raw)
            }
        }
        return report
    }
}

internal class RuleController(private val app: Application, private val vm: ConceptModel, private val scope: CoroutineScope) {
    var report by mutableStateOf<RuleReport?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
        private set
    private var version = RuleVault.generation
    private var refresh by mutableIntStateOf(0)
    private fun current() = vm.state.takeUnless { it.demo || vm.loading || vm.loadFailed || vm.saving }
    fun retry() { refresh++ }

    init {
        scope.launch {
            snapshotFlow { current() to refresh }.collect { (state, revision) ->
                if (state == null || busy) return@collect
                val epoch = RuleVault.generation
                val result = withContext(Dispatchers.IO) {
                    runCatching { RuleVault.evaluate(app, state, null, epoch) { it } }.getOrNull()
                }
                if (current() == state && refresh == revision && !busy && version <= epoch) {
                    version = epoch
                    report = result
                    message = result?.error ?: "규칙을 불러오지 못했어요. 기기 잠금과 저장 공간을 확인해 주세요."
                }
            }
        }
    }

    fun edit(expected: String, transform: (String) -> String, done: () -> Unit) {
        val state = current() ?: return
        if (busy || report?.raw != expected) return
        val epoch = version
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { RuleVault.evaluate(app, state, expected, epoch, transform) }.getOrNull()
            }
            busy = false
            if (result == null || result.error.isNotEmpty() || result.raw == expected || current() != state) {
                report = null
                message = "변경을 확인하지 못했어요. 다시 읽은 뒤 조건을 확인해 주세요."
            } else {
                // 이 요청이 반영한 한 번의 변경까지만 승인한다. 다른 창의 이후 변경은 다시 읽는다.
                version = epoch + 1
                report = result
                message = ""
                done()
            }
        }
    }
}
