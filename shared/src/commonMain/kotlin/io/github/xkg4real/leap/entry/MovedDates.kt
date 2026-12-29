package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.date.LocalDate

/** 입력 화면의 결제일 두 칸. [day]는 매월 내는 날을 적은 글자고, [next]는 몇 달에 한 번 낼 때 고르는 날짜다. 아직 모르면 비어 있다. */
data class PaidDates(val day: String, val next: Long?)

/** 주기를 바꾼 뒤의 결제일 [now]와, 다음에 또 바꿀 때 쓸 [moved]. */
data class MovedPay(val now: PaidDates, val moved: MovedDates)

/**
 * 붙여 넣은 글로 채운 결제일이 결제 주기를 바꿀 때 어떻게 달라지는지.
 * 글의 주기가 적어 둔 것과 다르면 옛 주기의 결제일이 맞지 않으므로 글의 날짜 [read]를 쓴다. 광고 문구 때문에 주기를 잘못 읽었을 수도 있어서,
 * 사용자가 적어 둔 주기 [every]로 되돌리면 적어 둔 날 [written]으로 돌아온다.
 * [filled]는 앱이 마지막으로 채운 값이다. 지금 값이 이것과 다르면 사용자가 직접 고친 것이고, 그날은 어느 주기에서나 그대로 쓴다.
 * 무료 체험의 첫 결제일은 여기에 넣지 않는다. 주기가 아니라 체험 때문에 고른 날이다.
 */
data class MovedDates(val every: Int, val written: PaidDates, val read: PaidDates, val filled: PaidDates = read) {
    fun pay(picked: Int, now: PaidDates): MovedPay {
        val chosen = now.next != filled.next
        val typed = now.day != filled.day
        // 날짜를 직접 골랐으면 매월 내는 날도 그날이다.
        fun kept(dates: PaidDates) = PaidDates(
            if (typed) now.day else if (chosen) dayOf(now.next) else dates.day, if (chosen) now.next else dates.next)
        val (written, read) = kept(written) to kept(read)
        val shown = if (picked == every) written else read
        return MovedPay(shown, MovedDates(every, written, read, shown))
    }

    companion object {
        /** 새로 적는 항목. 되돌릴 결제일이 없어 글의 날짜만 쓴다. [day]가 없으면 비워 두어 묻게 한다. */
        fun fresh(every: Int?, day: Long?) = PaidDates(dayOf(day), day).let { MovedDates(every ?: 1, it, it) }

        /**
         * 적어 둔 [item]을 글로 고칠 때. 글에서 읽은 주기 [every]가 적어 둔 것과 다를 때만 있다.
         * 무료 체험 중인 항목은 적어 둔 첫 결제일을 지키고, 따로 내지 않던 구독은 새로 적는 것과 같다.
         */
        fun of(item: Expense, every: Int?, day: Long?, today: Long): MovedDates? {
            if (item.included) return fresh(every, day)
            if (every == null || every == item.every || item.inTrial(today)) return null
            return MovedDates(item.every, PaidDates("${item.day}", ExpenseInput.shownDate(item, today)), PaidDates(dayOf(day), day))
        }

        private fun dayOf(date: Long?) = date?.let { "${LocalDate.ofEpochDay(it).dayOfMonth}" }.orEmpty()
    }
}
