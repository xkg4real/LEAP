package io.github.xkg4real.leap.concept

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.xkg4real.leap.automation.*
import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
    var busy by mutableStateOf(false)
        private set
    private var version = 0

    init {
        scope?.launch {
            DetectionStore.changes.collectLatest { refresh() }
        }
    }

    suspend fun refresh() {
        val context = app ?: return
        val expected = ++version
        try {
            val current = withContext(Dispatchers.IO) {
                DetectionStore.update(context) { it.retained(LocalDate.now().toEpochDay()) }
            }
            if (expected == version) {
                data = current
                failed = false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (expected == version) {
                data = DetectionState()
                failed = true
            }
        }
    }

    private fun edit(transform: ((DetectionState) -> DetectionState)?) {
        val context = app ?: return
        if (busy) return
        busy = true
        scope?.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (transform == null) {
                        DetectionStore.clear(context)
                        PaymentListener.missed.value = false
                    } else DetectionStore.update(context, transform)
                }
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                data = DetectionState()
                failed = true
            } finally {
                busy = false
            }
        }
    }

    fun clear() = edit(null)
    fun retry() { scope?.launch { refresh() } }
    fun enable(value: Boolean) = edit { it.copy(enabled = value && it.sources.isNotEmpty()) }
    fun select(source: String, value: Boolean) = edit {
        require(source in paymentSources)
        val sources = if (value) it.sources + source else it.sources - source
        it.copy(sources = sources, enabled = it.enabled && sources.isNotEmpty())
    }
    fun dismiss(signal: Signal) = edit {
        if (it.payments.none { item -> item.id == signal.payment.id }) it
        else it.copy(dismissed = it.dismissed + signal.id)
    }
    fun restore() = edit { it.copy(dismissed = emptySet()) }
}

internal fun detectedSignals(state: ConceptUiState, journal: DetectionState): List<Signal> =
    PaymentDetector.detect(journal.payments, state.records, state.today).filter { signal ->
        signal.id !in journal.dismissed && when (signal.kind) {
            SignalKind.RECURRING, SignalKind.INCREASE -> state.expenses.none {
                it.id == signal.merchantId && it.amount == signal.payment.amount
            }
            else -> true
        }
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
        Triple(0, 11, "ChatGPT 29,000원 승인"),
    )
    return DetectionState(payments = notifications.mapIndexed { index, (offset, hour, message) ->
        val day = today + offset
        val time = LocalDate.ofEpochDay(day).atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant()
        val raw = RawNotification(Platform.ANDROID, "example", time.toEpochMilli(), text = message)
        requireNotNull(PaymentParser.parse(raw, "example-$index", day))
    })
}
