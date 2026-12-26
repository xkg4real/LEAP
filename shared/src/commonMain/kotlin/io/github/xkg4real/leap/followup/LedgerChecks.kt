package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.concept.MonthSchedule
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.shortDate

enum class CheckKind { RECORD, EXPENSE, ASSET }

/** 사용자가 직접 확인할 일 하나. [id]는 [kind]에 해당하는 기록의 식별자다. */
data class LedgerCheck(val kind: CheckKind, val id: String, val title: String, val detail: String)

/** 오늘 확인할 일. 앱이 은행이나 결제처를 확인한 결과가 아니라 직접 적은 날짜만 본 것이다. */
fun Ledger.checks(today: LocalDate): List<LedgerCheck> {
    val now = today.toEpochDay()
    val reviews = records.forReview(now).mapNotNull { record ->
        when (record.stage(now)) {
            Stage.DUE -> "${shortDate(record.dueDay, now)} 결제 예정이었어요. 명세서를 확인해 주세요."
            Stage.CHARGED -> "해지 신청 뒤 결제된 내역이 있어요. 문의 결과를 남겨 주세요."
            else -> null
        }?.let { LedgerCheck(CheckKind.RECORD, record.id, "${record.service.name} 해지 확인", it) }
    }
    val renewals = MonthSchedule(expenses, today).renewals.map { (item, day) ->
        val what = if (item.inTrial(now)) "무료 체험이 끝나고 ${shortDate(day, now)}부터 ${item.price} 결제돼요."
            else "${shortDate(day, now)}에 ${item.price} 갱신돼요."
        LedgerCheck(CheckKind.EXPENSE, item.id, item.title, "$what 계속 쓸지 확인해 주세요.")
    }
    val assets = holdings.mapNotNull { item ->
        when {
            item.ended(now) -> "만기일이 지났어요. 금액을 확인해 주세요."
            item.endsSoon(now) -> "만기일이 ${shortDate(item.maturity!!, now)}이에요."
            item.stale(now) -> "한 달 넘게 확인하지 않은 금액이에요."
            else -> null
        }?.let { LedgerCheck(CheckKind.ASSET, item.id, item.name, it) }
    }
    return reviews + renewals + assets
}
