package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate

/** 조회 결과 한 행의 원래 금액과 예정일. 31일 결제가 짧은 달에는 28일일 수 있다. */
internal data class ItemValue(
    val amount: Long,
    val currency: Currency = Currency.KRW,
    val dates: List<LocalDate> = emptyList(),
    val day: Int? = null,
)

/** 전체 값 목록만으로는 두 구독의 요금을 맞바꿔도 모두 맞는다. 이번에 실제로 보낸 행만 대조한다. */
internal class ItemChecks {
    private class Item(val value: ItemValue) {
        val dates = mutableSetOf<LocalDate>()
        val days = mutableSetOf<Int>()
    }

    private val items = mutableMapOf<String, Item>()
    private val named = mutableMapOf<String, MutableSet<Item>>()

    fun add(handle: String, name: String, value: ItemValue) {
        if (name.isBlank() || name.contains("····") || name == "이름을 가린 항목") return
        val item = items.getOrPut(handle) { Item(value) }
        item.dates.addAll(value.dates)
        value.day?.let { item.days += it }
        value.dates.forEach { item.days += it.dayOfMonth }
        named.getOrPut(name.flat().lowercase()) { mutableSetOf() } += item
    }

    /** 이름에 바로 이어지는 현재 값만 본다. 합계, 가정, 변경할 금액과 동명 계정은 단정하지 않는다. */
    fun mismatch(text: String, figures: List<Figure>): Boolean {
        if (items.size < 2 || figures.isEmpty()) return false
        // "A는 …원, B는 …원으로 바꿀까요?"처럼 맨 끝의 제안이 두 항목 모두에 걸릴 수 있다.
        val hypothetical = text.sentenceRanges().filter { range ->
            val sentence = text.substring(range).replace(" ", "")
            alternatives.any(sentence::contains)
        }
        for ((name, records) in named) {
            val item = records.singleOrNull() ?: continue
            for (where in text.places(name)) {
                if (where.first > 0 && text[where.first - 1].isLetterOrDigit() || hypothetical.any { where.first in it }) continue
                val prefix = text.substring(maxOf(0, where.first - 12), where.first).trimEnd()
                if (joint.any(prefix::endsWith)) continue
                var from = where.last + 1
                for (figure in figures) {
                    if (figure.at.first < from) continue
                    // 표의 한 행에서는 결제일과 금액이 나란히 올 수 있다.
                    val link = text.substring(from, figure.at.first).trim(' ', ':', '·', '-', '(', ')').replace(" ", "")
                    val word = link.trimStart('은', '는', '의').trimEnd('은', '는', '이', '가')
                    val money = figure is Figure.Money || figure is Figure.Bare
                    if (word.isNotEmpty() && word !in (if (money) amounts else schedules)) break
                    if (hypothetical.any { figure.at.first in it }) break
                    val tail = text.substring(figure.at.last + 1, minOf(text.length, figure.at.last + 20)).trimStart(' ')
                    if (!asserted(tail)) break
                    if (mismatched(item, figure)) return true
                    if (!tail.startsWith("·") && !tail.startsWith("(")) break
                    from = figure.at.last + 1
                }
            }
        }
        return false
    }

    private fun mismatched(item: Item, figure: Figure): Boolean {
        val value = item.value
        return when (figure) {
            is Figure.Money -> {
                if (figure.near != Near.NO || figure.currency != null && figure.currency != value.currency) return false
                val prices = figure.minor(value.currency)
                value.amount !in prices && items.values.any { it.value.currency == value.currency && it.value.amount in prices }
            }
            is Figure.Bare -> value.currency == Currency.KRW && figure.value >= 100 * Reader.ONE &&
                figure.value % Reader.ONE == 0L && figure.value / Reader.ONE != value.amount &&
                items.values.any { it.value.currency == Currency.KRW && it.value.amount == figure.value / Reader.ONE }
            is Figure.Day -> {
                fun matches(date: LocalDate) = (figure.year == null || figure.year == date.year) && figure.month == date.monthValue && figure.day == date.dayOfMonth
                item.dates.isNotEmpty() && item.dates.none(::matches) && items.values.any { it.dates.any(::matches) }
            }
            is Figure.Count -> {
                val day = (figure.value / Reader.ONE).toInt()
                figure.unit == "일" && day in 1..31 && item.days.isNotEmpty() && day !in item.days && items.values.any { day in it.days }
            }
            else -> false
        }
    }

    private fun asserted(tail: String) = tail.isEmpty() || tail.first() in ",.·)\n" || endings.any { tail.startsWith(it) }

    companion object {
        private val joint = listOf("과", "와", "하고", "랑", "및", "+", "이나", "또는", "지난달", "이전", "가정하면")
        private val amounts = setOf("비용", "월", "매월", "매달", "요금", "월요금", "가격", "월구독료", "구독료", "금액", "결제금액", "결제액",
            "월정액", "잔액", "원금", "is", "costs")
        private val schedules = setOf("결제", "결제일", "다음결제일", "다음결제", "예정일", "납부일", "만기일", "만기", "이체일", "입금일", "매월", "매달")
        private val endings = listOf("이에요", "예요", "입니다", "이고", "이며", "씩", "에결제", "에 결제", "에요", "나가요", "결제돼요")
        private val alternatives = listOf("가정하", "가정했", "가정할", "가정해", "나누면", "나눠", "나누어", "분담", "반씩",
            "으로바꾸", "으로바꿔", "으로바꿀", "으로변경", "으로수정", "으로잡으", "으로잡아", "이라면", "아니라")
    }
}
