package io.github.xkg4real.leap.automation

import android.content.Context
import io.github.xkg4real.leap.collect.AppRule
import io.github.xkg4real.leap.collect.CollectDecision
import io.github.xkg4real.leap.collect.CollectMode
import io.github.xkg4real.leap.collect.CollectionPolicy
import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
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

internal fun DetectionState.retained(today: Long): DetectionState {
    val keep = payments.filter { it.day >= today - 89 }.sortedBy { it.atMillis }.takeLast(500)
    if (dismissed.isEmpty()) return copy(payments = keep)
    val ids = keep.mapTo(mutableSetOf()) { it.id }
    return copy(payments = keep, dismissed = dismissed.filterTo(mutableSetOf()) {
        it.substringAfter(':').substringBefore(':') in ids
    })
}

internal object PaymentIntake {
    private val selectedCard = AppRule(CollectMode.ALL)

    fun accept(context: Context, raw: RawNotification): Boolean =
        accept(context, raw.sourceApp) { raw }

    // Run on the listener's IO worker. Check the user's latest selection under the
    // same lock as the write, before even unpacking Android notification extras.
    fun accept(context: Context, source: String, read: () -> RawNotification): Boolean {
        if (source !in paymentSources) return false
        var added = false
        DetectionStore.update(context) { snapshot ->
            if (!snapshot.enabled || source !in snapshot.sources) return@update snapshot
            val raw = read()
            if (raw.platform != Platform.ANDROID || raw.sourceApp != source || raw.isGroupSummary ||
                CollectionPolicy.decide(raw, selectedCard) != CollectDecision.RECORD
            ) return@update snapshot
            val zone = ZoneId.systemDefault()
            val now = Instant.now()
            val today = now.atZone(zone).toLocalDate().toEpochDay()
            val day = Instant.ofEpochMilli(raw.postedAtEpochMillis).atZone(zone).toLocalDate().toEpochDay()
            if (day !in (today - 89)..today || raw.postedAtEpochMillis > now.toEpochMilli() + 60_000) {
                return@update snapshot
            }
            val payment = PaymentParser.parse(raw, fingerprint(raw), day) ?: return@update snapshot
            val current = snapshot.retained(today)
            if (current.payments.any { it.id == payment.id }) return@update current
            val next = current.copy(payments = current.payments + payment).retained(today)
            added = payment in next.payments
            next
        }
        return added
    }

    // Reposting the same system event is idempotent. Android can reuse a key for later charges.
    private fun fingerprint(raw: RawNotification): String {
        val material = "${raw.sourceApp}\u0000${raw.key.orEmpty()}\u0000${raw.postedAtEpochMillis}"
        val digest = MessageDigest.getInstance("SHA-256").digest(material.encodeToByteArray())
        return digest.toHexString()
    }
}
