package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.date.LocalDate

/** 입력 화면의 결제일 두 칸. [day]는 매월 내는 날을 적은 글자고, [next]는 몇 달에 한 번 낼 때 고르는 날짜다. 아직 모르면 비어 있다. */
data class PaidDates(val day: String, val next: Long?)

/** 주기를 바꾼 뒤의 결제일 [now]와, 다음에 또 바꿀 때 쓸 [moved]. */
data class MovedPay(val now: PaidDates, val moved: MovedDates)

/**
 * 붙여 넣은 글이 적어 둔 항목의 결제 주기를 바꿨을 때의 결제일.
 * 옛 주기의 결제일은 새 주기에 맞지 않으므로 글의 날짜 [read]를 쓴다. 광고 문구 때문에 주기를 잘못 읽었을 수도 있어서,
 * 사용자가 적어 둔 주기 [every]로 되돌리면 적어 둔 날 [written]으로 돌아온다.
 * [filled]는 앱이 마지막으로 채운 값이다. 지금 값이 이것과 다르면 사용자가 직접 고친 것이라 바꾸지 않는다.
 */
data class MovedDates(val every: Int, val written: PaidDates, val read: PaidDates, val filled: PaidDates = read) {
    fun pay(picked: Int, now: PaidDates): MovedPay {
        val to = if (picked == every) written else read
        val chosen = now.next != filled.next
        val typed = now.day != filled.day
        val next = if (chosen) now.next else to.next
        // 날짜를 직접 골랐으면 매월 내는 날도 그날이다.
        val day = if (typed) now.day else if (picked == 1 && chosen) dayOf(now.next) else to.day
        return MovedPay(PaidDates(day, next), copy(filled = PaidDates(if (typed) filled.day else day, if (chosen) filled.next else next)))
    }

    companion object {
        /**
         * 글에서 읽은 주기 [every]가 [item]에 적어 둔 것과 다를 때만 있다. [day]는 글의 결제일이고, 없으면 비워 두어 묻게 한다.
         * 무료 체험 중인 항목은 적어 둔 첫 결제일을 지키고, 따로 내지 않던 구독에는 되돌릴 결제일이 없다.
         */
        fun of(item: Expense, every: Int?, day: Long?, today: Long): MovedDates? {
            if (every == null || every == item.every || item.included || item.inTrial(today)) return null
            return MovedDates(item.every, PaidDates("${item.day}", ExpenseInput.shownDate(item, today)), PaidDates(dayOf(day), day))
        }

        private fun dayOf(date: Long?) = date?.let { "${LocalDate.ofEpochDay(it).dayOfMonth}" }.orEmpty()
    }
}
