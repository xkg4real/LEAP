package io.github.xkg4real.leap.automation

import android.content.Context
import io.github.xkg4real.leap.collect.AppRule
import io.github.xkg4real.leap.collect.CollectDecision
import io.github.xkg4real.leap.collect.CollectMode
import io.github.xkg4real.leap.collect.CollectionPolicy
import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Reminders
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId

// Explicit package IDs, never a match on the user-visible app name or a substring.
// Selection does not require listing installed apps or reading unselected messages.
internal val paymentSources = linkedMapOf(
    "com.kbcard.cxh.appcard" to "KB Pay",
    "com.shcard.smartpay" to "신한 SOL페이",
    "com.hyundaicard.appcard" to "현대카드",
    "com.hanaskcard.paycla" to "하나Pay",
    "com.lcacApp" to "디지로카 · 롯데카드",
    "com.wooricard.smartapp" to "우리WON카드",
    "kvp.jjy.MispAndroid320" to "페이북",
    "com.samsung.android.spay" to "삼성 월렛",
    "com.kakaobank.channel" to "카카오뱅크",
)

internal fun isDetectionSource(source: String) = source in paymentSources || source in bankSources

internal fun DetectionState.retained(today: Long): DetectionState {
    val window = (today - 89)..today
    val cards = payments.filter { it.day in window }.sortedBy { it.atMillis }
    val bank = bankEvents.filter { it.day in window }.sortedBy { it.atMillis }
    // Evict the oldest notification regardless of which parser accepted it.
    var cardStart = 0
    var bankStart = 0
    while (cards.size - cardStart + bank.size - bankStart > 500) {
        if (bankStart == bank.size || cardStart < cards.size && cards[cardStart].atMillis <= bank[bankStart].atMillis) {
            cardStart++
        } else bankStart++
    }
    val oldest = YearMonth.from(LocalDate.ofEpochDay(today)).minusMonths(2).toString()
    val current = copy(payments = cards.drop(cardStart), bankEvents = bank.drop(bankStart),
        misses = misses.filter { it.month >= oldest })
    if (dismissed.isEmpty()) return current
    val cardIds = current.payments.mapTo(mutableSetOf()) { it.id }
    val bankIds = current.bankEvents.mapTo(mutableSetOf()) { "bank:" + it.id }
    return current.copy(dismissed = dismissed.filterTo(mutableSetOf()) {
        if (it.startsWith("bank:")) it in bankIds else it.substringAfter(':').substringBefore(':') in cardIds
    })
}

internal fun monthOf(day: Long): String = YearMonth.from(LocalDate.ofEpochDay(day)).toString()

private fun DetectionState.missed(month: String, source: String, reason: MissReason): DetectionState {
    val same = misses.find { it.month == month && it.source == source && it.reason == reason }
        ?: return copy(misses = misses + Miss(month, source, reason, 1))
    return copy(misses = misses - same + same.copy(count = (same.count + 1).coerceAtMost(9_999)))
}

internal object PaymentIntake {
    private val selectedApp = AppRule(CollectMode.ALL)

    // Guarded by the DetectionStore lock. A repost must not count twice, but the hash of an
    // unread message is kept only in memory.
    private val counted = LinkedHashSet<String>()

    private fun countOnce(id: String): Boolean {
        if (!counted.add(id)) return false
        if (counted.size > 64) counted.remove(counted.first())
        return true
    }

    fun accept(context: Context, raw: RawNotification): Boolean =
        accept(context, raw.sourceApp) { raw }

    fun accept(context: Context, source: String, read: () -> RawNotification): Boolean =
        accept(context, source, { true }, read)

    // Run on the listener's IO worker. Check the user's latest selection under the
    // same lock as the write, before even unpacking Android notification extras.
    fun accept(context: Context, source: String, canRead: () -> Boolean, read: () -> RawNotification): Boolean {
        if (!isDetectionSource(source) || DetectionStore.pauseRequested) return false
        var added = false
        var missed = false
        var newPayment: String? = null
        DetectionStore.update(context) { snapshot ->
            val cards = source in paymentSources && source in snapshot.sources
            val bank = source in bankSources && source in snapshot.bankApps
            if (!snapshot.enabled || (!cards && !bank) ||
                DetectionStore.missingPermit(context, snapshot) || !canRead() || DetectionStore.pauseRequested
            ) return@update snapshot
            val raw = read()
            if (DetectionStore.pauseRequested || raw.platform != Platform.ANDROID ||
                raw.sourceApp != source || raw.isGroupSummary ||
                CollectionPolicy.decide(raw, selectedApp) != CollectDecision.RECORD
            ) return@update snapshot
            val zone = ZoneId.systemDefault()
            val now = Instant.now()
            val today = now.atZone(zone).toLocalDate().toEpochDay()
            val day = Instant.ofEpochMilli(raw.postedAtEpochMillis).atZone(zone).toLocalDate().toEpochDay()
            if (day !in (today - 89)..today || raw.postedAtEpochMillis > now.toEpochMilli() + 60_000) {
                return@update snapshot
            }
            val id = fingerprint(raw)
            if (snapshot.payments.any { it.id == id } || snapshot.bankEvents.any { it.id == id }) {
                return@update snapshot.retained(today)
            }
            // A single app can report both. A recognized bill or subscription
            // takes precedence over a generic withdrawal from the same event.
            val payment = if (cards) PaymentParser.parse(raw, id, day, snapshot.includeShops)?.copy(source = paymentSources.getValue(source)) else null
            val updated = if (payment != null) {
                snapshot.copy(payments = snapshot.payments + payment)
            } else {
                val event = if (bank) BankParser.parse(raw, id, day) else null
                if (event != null) snapshot.copy(bankEvents = snapshot.bankEvents + event)
                else {
                    val reason = if (cards) PaymentParser.missed(raw, snapshot.includeShops) else null
                    if (reason == null || !countOnce(id)) return@update snapshot
                    missed = true
                    snapshot.missed(monthOf(day), source, reason)
                }
            }
            val next = updated.retained(today)
            if (DetectionStore.pauseRequested) return@update snapshot
            newPayment = payment?.id?.takeIf { next.payments.any { item -> item.id == id } }
            added = newPayment != null || next.bankEvents.any { it.id == id }
            next
        }
        // 저장 잠금을 놓은 뒤에만 원장을 연다. 분류하지 못한 결제도 이전 제안을 거둘 수 있다.
        if (added || missed) Reminders.onFinancialChange(context, newPayment)
        return added
    }

    // Reposting the same system event is idempotent. Android can reuse a key for later charges.
    private fun fingerprint(raw: RawNotification): String {
        val material = "${raw.sourceApp}\u0000${raw.key.orEmpty()}\u0000${raw.postedAtEpochMillis}"
        val digest = MessageDigest.getInstance("SHA-256").digest(material.encodeToByteArray())
        return digest.toHexString()
    }
}
