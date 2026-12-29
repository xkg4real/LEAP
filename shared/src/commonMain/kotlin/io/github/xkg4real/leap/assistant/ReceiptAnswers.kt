package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.date.LocalDate

// Exercise the real classifier and answer path on a synthetic snapshot. Never access the live ledger.
fun localAssistantCheck(): Boolean = try {
    val engine = Assistant(emptyList(), 20_000L, listOf(
        SampleCharge("tving", "티빙", 9900, 2, false, 9900),
        SampleCharge("mobile", "통신비", 20000, 3, true, 20000),
    ), demo = false)
    val reply = engine.respond("이번 달 정기지출 합계", null).reply
    reply.link == AssistantLink.Monthly && won(29900) in reply.title &&
        engine.respond("티빙 구독료 얼마야?", null).reply.title.contains(won(9900))
} catch (_: Exception) {
    false
}

private val receiptAliases = IntentModel.serviceAliases.flatMap { (id, names) -> names.map { it to id } }
private val where = Regex("(최근|오늘|이번달|지난달)?(내가)?(어디서결제했(어|지|나요)|어디에서결제했(어|지|나요)|결제(처|경로|내역)|가맹점)(은|는|알려줘|보여줘)?")

internal fun receiptReply(text: String, payments: List<Payment>, access: DetectionAccess, now: LocalDate): Reply? {
    val alias = receiptAliases
        .firstOrNull { text.startsWith(it.first) && where.matches(text.removePrefix(it.first)) }
    if (alias == null && !where.matches(text)) return null
    if (access == DetectionAccess.LOADING) return Reply("알림을 확인하고 있어요", "잠시 뒤 다시 물어보세요.", usesDetection = true)
    if (access == DetectionAccess.FAILED) return Reply("감지 기록을 읽지 못했어요", "다시 읽어 주세요.", AssistantLink.RetryDetection)
    val period = QueryPeriod.requested(text)
    val matching = payments.filter {
        (alias == null || it.merchantId == alias.second) && when (period) {
            QueryPeriod.TODAY -> it.day == now.toEpochDay()
            QueryPeriod.THIS_MONTH -> it.day in now.withDayOfMonth(1).toEpochDay()..now.toEpochDay()
            QueryPeriod.LAST_MONTH -> it.day in now.withDayOfMonth(1).minusMonths(1).toEpochDay() until now.withDayOfMonth(1).toEpochDay()
            QueryPeriod.DEFAULT -> true
            QueryPeriod.UNSUPPORTED -> false
        }
    }.sortedByDescending { it.atMillis }
    val recent = matching.take(5)
    if (recent.isEmpty()) return access.settingsPrompt() ?: Reply("일치하는 결제 알림이 없어요",
        "선택한 앱에서 도착한 알림만 확인할 수 있어요. 일반 결제처 기록 설정도 확인해 주세요.", AssistantLink.DetectionSettings)
    val lines = recent.joinToString("\n") {
        val kind = if (it.cancelled) "취소" else "승인"
        val channel = it.channel?.label ?: "경로 미확인"
        date(it.day) + " · " + it.displayMerchant + " · " + it.price + " $kind · $channel"
    }
    val title = if (matching.size > recent.size) (if (period == QueryPeriod.THIS_MONTH || period == QueryPeriod.LAST_MONTH) period.label + " " else "") + "결제 알림 " + matching.size + "건 중 최근 5건"
        else (if (period == QueryPeriod.THIS_MONTH || period == QueryPeriod.LAST_MONTH) period.label else "최근") + " 결제 알림 " + recent.size + "건"
    return Reply(title, access.stopped?.let { "$it. 저장된 알림만 보여요.\n" }.orEmpty() +
        lines + "\n승인과 취소를 따로 표시해요. 실제 청구는 명세서에서 확인하세요.", AssistantLink.Insights)
}
