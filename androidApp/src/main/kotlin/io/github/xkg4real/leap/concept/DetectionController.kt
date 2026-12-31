package io.github.xkg4real.leap.concept

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.xkg4real.leap.automation.*
import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import io.github.xkg4real.leap.outside.OutsideAi
import io.github.xkg4real.leap.followup.Reminders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/** Keep notification writes independent of manual edits and demo navigation. */
internal class DetectionController(
    private val app: Application?,
    private val scope: CoroutineScope?,
) {
    var data by mutableStateOf(DetectionState())
        private set
    var failed by mutableStateOf(false)
        private set
    /** 저장한 내역을 한 번도 읽지 못했거나 마지막에 읽지 못했다. 감지 중지를 확인하지 못한 것은 [failed]여도 내역은 읽은 것이다. */
    var unread by mutableStateOf(app != null && scope != null)
        private set
    var busy by mutableStateOf(false)
        private set
    var loading by mutableStateOf(app != null && scope != null)
        private set
    var stopping by mutableStateOf(false)
        private set
    var stopFailed by mutableStateOf(false)
        private set
    var needsConfirmation by mutableStateOf(false)
        private set
    private var retryStop: (() -> Unit)? = null
    private var pendingStop: (() -> Unit)? = null
    private var version = 0

    init {
        scope?.launch {
            DetectionStore.changes.collectLatest { if (!busy) refresh() }
        }
    }

    suspend fun refresh() {
        val context = app ?: return
        val expected = ++version
        try {
            val (current, missingPermit) = withContext(Dispatchers.IO) {
                val state = DetectionStore.update(context) { it.retained(LocalDate.now().toEpochDay()) }
                state to DetectionStore.missingPermit(context, state)
            }
            if (expected == version) {
                data = current
                val paused = DetectionStore.pauseRequested
                needsConfirmation = missingPermit && !paused
                stopFailed = missingPermit || paused
                failed = stopFailed
                unread = false
                loading = false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (expected == version) {
                stopFailed = DetectionStore.pauseRequested
                needsConfirmation = false
                if (!stopFailed) data = DetectionState()
                failed = true
                unread = true
                loading = false
            }
        }
    }

    private fun edit(restrict: Boolean = false, transform: ((DetectionState) -> DetectionState)?) {
        val context = app ?: return
        val worker = scope ?: return
        if (stopping || (!restrict && (busy || stopFailed))) return
        ++version // Ignore a refresh that started before the request.
        if (restrict) {
            DetectionStore.requestPause()
            stopping = true
            stopFailed = false
            needsConfirmation = false
            // Accessibility actions can arrive while a normal edit is saving.
            // Close intake now, then apply the opt-out to the latest journal.
            if (busy) {
                pendingStop = { edit(true, transform) }
                return
            }
            retryStop = { edit(true, transform) }
        }
        busy = true
        worker.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                // A confirmed opt-out must survive the screen being closed.
                withContext(if (restrict) NonCancellable + Dispatchers.IO else Dispatchers.IO) {
                    if (transform == null) {
                        DetectionStore.clear(context)
                        PaymentListener.missed.value = false
                        // 비서가 오늘 먼저 살펴본 글에도 지운 가게의 이름과 금액이 있을 수 있다.
                        (context as? OutsideAi)?.daily?.forget()
                    } else if (restrict) {
                        DetectionStore.restrict(context, transform)
                    } else DetectionStore.update(context, transform)
                    Reminders.onFinancialChange(context)
                }
                if (pendingStop == null) {
                    retryStop = null
                    refresh()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                stopFailed = restrict
                failed = true
            } finally {
                loading = false
                stopping = false
                busy = false
                val pending = pendingStop
                pendingStop = null
                pending?.invoke()
            }
        }
    }

    fun clear() = edit(restrict = true, transform = null)
    fun reload() { if (!busy) scope?.launch { refresh() } }
    fun retry() {
        if (stopFailed) retryStop?.invoke() ?: enable(false)
        else reload()
    }
    fun enable(value: Boolean) = edit(restrict = !value) {
        it.copy(enabled = value && (it.sources.isNotEmpty() || it.bankApps.isNotEmpty()))
    }
    fun includeShops(value: Boolean) = edit(restrict = !value) { it.copy(includeShops = value) }
    fun select(source: String, value: Boolean) = edit(restrict = !value) {
        require(source in paymentSources)
        val sources = if (value) it.sources + source else it.sources - source
        it.copy(sources = sources, enabled = it.enabled && (sources.isNotEmpty() || it.bankApps.isNotEmpty()))
    }
    fun selectBank(source: String, value: Boolean) = edit(restrict = !value) {
        require(source in bankSources)
        val apps = if (value) it.bankApps + source else it.bankApps - source
        it.copy(bankApps = apps, enabled = it.enabled && (it.sources.isNotEmpty() || apps.isNotEmpty()))
    }
    fun dismiss(signal: Signal) = edit {
        if (it.payments.none { item -> item.id == signal.payment.id }) it
        else it.copy(dismissed = it.dismissed + signal.id)
    }
    fun dismissBank(event: BankEvent) = edit {
        if (it.bankEvents.none { item -> item.id == event.id }) it
        else it.copy(dismissed = it.dismissed + ("bank:" + event.id))
    }
    fun restore() = edit { state ->
        state.copy(dismissed = state.dismissed.filterTo(mutableSetOf()) { it.startsWith("bank:") })
    }
    fun restoreBanks() = edit { state ->
        state.copy(dismissed = state.dismissed.filterNotTo(mutableSetOf()) { it.startsWith("bank:") })
    }
}

internal fun detectedSignals(state: ConceptUiState, journal: DetectionState): List<Signal> =
    PaymentDetector.detect(journal.payments.resolved(state.contracts), state.records, state.today, state.contracts)
        .filter { it.id !in journal.dismissed }

/** Readable counts cover the same month and app, so the two numbers can be compared with a statement. */
internal data class MissSummary(val reasons: List<Pair<MissReason, Int>>, val apps: List<AppReading>) {
    val total get() = reasons.sumOf { it.second }
}
internal data class AppReading(val name: String, val read: Int, val missed: Int)

internal fun DetectionState.missSummary(today: Long): MissSummary? {
    val month = monthOf(today)
    val current = misses.filter { it.month == month && it.source in paymentSources }.ifEmpty { return null }
    val read = payments.filter { monthOf(it.day) == month }.groupingBy { it.source }.eachCount()
    return MissSummary(
        MissReason.entries.map { reason -> reason to current.filter { it.reason == reason }.sumOf { it.count } }
            .filter { it.second > 0 }.sortedByDescending { it.second },
        current.groupBy { paymentSources.getValue(it.source) }.map { (name, items) ->
            AppReading(name, read[name] ?: 0, items.sumOf { it.count })
        }.sortedByDescending { it.missed },
    )
}

// The walkthrough runs the same parser and detector, entirely in memory.
internal fun detectionExample(today: Long): DetectionState {
    val notifications = listOf(
        Triple(-60, 9, "Spotify 10,900원 승인"),
        Triple(-30, 9, "Spotify 10,900원 승인"),
        Triple(0, 9, "Spotify 10,900원 승인"),
        Triple(-32, 10, "넷플릭스 13,500원 승인"),
        Triple(-2, 10, "넷플릭스 17,000원 승인"),
        Triple(-1, 13, "YouTube 18,000원 승인"),
        Triple(-1, 14, "YouTube 18,000원 승인"),
        Triple(0, 11, "Google Play *ChatGPT 29,000원 승인"),
    )
    return DetectionState(payments = notifications.mapIndexed { index, (offset, hour, message) ->
        val day = today + offset
        val time = LocalDate.ofEpochDay(day).atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant()
        val raw = RawNotification(Platform.ANDROID, "example", time.toEpochMilli(), text = message)
        requireNotNull(PaymentParser.parse(raw, "example-$index", day))
    })
}
