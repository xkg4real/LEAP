package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Outcome
import io.github.xkg4real.leap.followup.subscriptionServices
import kotlin.math.abs

/** 기기 안의 승인 내역에서 확인할 후보만 만든다. 해지 여부나 실제 청구를 확정하지 않는다. */
object PaymentDetector {
    private const val MIRROR_MS = 2 * 60_000L
    private const val DAY_MS = 24 * 60 * 60_000L
    private const val SMALL_CHANGE_PERCENT = 5L
    private const val MAX_ACCOUNTS = 3
    private const val NEAR_DAYS = 5
    private const val SAME_DAY = 3
    private val merchants = subscriptionServices.map { it.id }.toSet() + setOf("mobile", "power", "insurance")
    // 전기요금은 사용량에 따라 달마다 달라진다. 늘어난 금액을 요금 인상으로 부르지 않는다.
    private val metered = setOf("power")
    private val CYCLE = 27L..34L
    private val chronological = compareBy<Payment>(Payment::atMillis, Payment::cancelled, Payment::id)

    /** [contracts]는 이미 등록한 결제다. 금액이 같은 정기결제는 다시 권하지 않고, 두 계정의 결제를 중복으로 보지 않는다. */
    fun detect(
        payments: List<Payment>, records: List<FollowUp>, today: Long, contracts: List<Contract> = emptyList(),
    ): List<Signal> {
        val (known, shops) = payments.filter {
            (it.merchantId in merchants || it.merchantId == SHOP && it.shop != null) && it.id.isNotBlank() &&
                it.amount in 1..100_000_000 && it.day in today - 89..today && it.atMillis >= 0
        }.sortedWith(chronological)
            .distinctBy { it.id to it.cancelled }
            .partition { it.merchantId != SHOP }
        val groups = known.groupBy { it.merchantId to it.currency }

        val signals = groups.flatMap { (key, receipts) ->
            val (merchant, currency) = key
            val known = contracts.filter { it.merchantId == merchant }
            val registered = known.filter { it.currency == currency && !it.included }
            val charges = outstanding(receipts)
            val latest = charges.lastOrNull() ?: return@flatMap emptyList()
            val recent = charges.filter { it.day >= today - 13 }
            val reviews = records.filter { it.serviceId == merchant }
            // 이후 회차가 취소됐다면 지난달의 정기 후보를 다시 권하지 않는다.
            val laterCycle = receipts.any { !it.cancelled && it.day - latest.day >= 27 }
            val cycles = if (laterCycle) emptyList() else streams(charges, registered.size)
                .filter { stream -> receipts.none { !it.cancelled && it.amount == stream.last().amount && it.day - stream.last().day >= 27 } }
                .mapNotNull { monthly(it, today) }
            (listOfNotNull(recharge(recent, reviews, registered), duplicate(charges, registered, today),
                separate(latest, known, today), raisedLongCycle(latest, registered, today)) +
                unregistered(cycles, registered)).distinctBy { it.payment.id }
        }
        val found = signals + withoutMirrors(shops).groupBy { shopKey(it.shop.orEmpty()) to it.currency }
            .flatMap { (_, receipts) -> atShop(receipts, contracts, today) }
        return found.sortedWith(compareBy<Signal> { it.kind }.thenByDescending { it.payment.atMillis }.thenBy { it.id })
    }

    /**
     * 목록에 없는 결제처. 등록한 항목이면 구독과 똑같이 살핀다. 등록하지 않았다면 상점에서 두 번 사는 일이 흔하므로
     * 같은 금액이 한 달 간격으로 세 번 이상 이어지고 그 상점의 다른 결제가 없을 때만 정기 후보로 본다.
     */
    private fun atShop(receipts: List<Payment>, contracts: List<Contract>, today: Long): List<Signal> {
        val charges = outstanding(receipts)
        val latest = charges.lastOrNull() ?: return emptyList()
        if (receipts.any { !it.cancelled && it.day - latest.day >= 27 }) return emptyList()
        val known = contracts.filter { it.merchantId == SHOP && sameShop(it.shop.orEmpty(), latest.shop) }
        val registered = known.filter { it.currency == latest.currency && !it.included }
        separate(latest, known, today)?.let { return listOf(it) }
        if (registered.isEmpty()) {
            val steady = charges.size >= 3 && charges.all { it.amount == latest.amount } &&
                charges.zipWithNext().all { (before, after) -> monthApart(before, after) } &&
                // 자동 결제는 휴일에 밀려도 날짜가 거의 같다. 우연히 비슷한 간격으로 들른 상점을 줄인다.
                charges.all { a -> charges.all { b -> dayGap(dayOfMonth(a.day), dayOfMonth(b.day)) <= SAME_DAY } }
            return if (steady) listOfNotNull(monthly(charges, today)) else emptyList()
        }
        return (listOfNotNull(duplicate(charges, registered, today), raisedLongCycle(latest, registered, today)) +
            unregistered(streams(charges, registered.size).mapNotNull { monthly(it, today) }, registered)).distinctBy { it.payment.id }
    }

    // 카드 앱과 지갑 앱이 같은 결제를 따로 알리면 상점 이름이 다를 수 있다. 2분 안에 다른 앱이 보낸 같은 금액은 한 건으로 본다.
    private fun withoutMirrors(receipts: List<Payment>): List<Payment> {
        fun detail(item: Payment) = if (item.merchantId != SHOP) 2 else if (item.shop != null) 1 else 0
        val kept = mutableListOf<Payment>()
        for (item in receipts.sortedWith(chronological)) {
            val index = kept.indexOfLast {
                it.amount == item.amount && it.currency == item.currency && it.cancelled == item.cancelled &&
                    it.source != null && item.source != null && it.source != item.source && item.atMillis - it.atMillis <= MIRROR_MS
            }
            if (index < 0) kept += item
            else if (detail(item) > detail(kept[index])) kept[index] = item
        }
        return kept
    }

    /** 합계를 낼 결제. 여러 앱이 함께 알린 결제는 한 번만 세고, 취소는 원래 승인에서 뺀다. */
    fun settled(payments: List<Payment>): List<Payment> {
        fun key(item: Payment) = Triple(item.merchantId, item.shop?.let(::shopKey), item.currency)
        val charges = mutableListOf<Payment>()
        val lastSeen = mutableMapOf<Pair<Any, Long>, Payment>()
        for (item in withoutMirrors(payments.distinctBy { it.id to it.cancelled })) {
            val prior = lastSeen.put(key(item) to item.amount, item)
            if (prior != null && prior.cancelled == item.cancelled && item.atMillis - prior.atMillis <= MIRROR_MS) continue
            if (!item.cancelled) {
                charges += item
                continue
            }
            if (item.partial) {
                // 돌려받은 만큼만 뺀다. 어느 결제에서 돌려받았는지 모르면 합계를 바꾸지 않는다.
                val part = charges.indexOfLast { (key(it) == key(item) || samePlace(it, item)) && it.amount > item.amount }
                if (part >= 0) charges[part] = charges[part].let { it.copy(amount = it.amount - item.amount) }
                continue
            }
            fun last(match: (Payment) -> Boolean) = charges.indexOfLast { it.amount == item.amount && it.currency == item.currency && match(it) }
            val exact = last { key(it) == key(item) }
            // 취소 알림에 상점 이름이 없으면 금액이 같은 마지막 결제를 취소한 것으로 본다.
            val near = if (exact >= 0) exact else last { samePlace(it, item) }
            val index = if (near >= 0) near else last { it.isUnnamed() || item.isUnnamed() }
            if (index >= 0) charges.removeAt(index)
        }
        return charges
    }

    // 승인에는 지점 이름이 있고 취소에는 없을 수 있다.
    private fun samePlace(a: Payment, b: Payment) =
        a.merchantId == SHOP && b.merchantId == SHOP && a.currency == b.currency && a.shop != null && sameShop(a.shop, b.shop)

    private fun Payment.isUnnamed() = merchantId == SHOP && shop == null

    private fun outstanding(all: List<Payment>): List<Payment> {
        // 일부를 돌려받아도 그 회차의 결제는 있었다.
        val receipts = all.filterNot { it.partial }
        val lastSeen = mutableMapOf<Long, Payment>()
        val charges = mutableListOf<Payment>()
        for (item in receipts) {
            // 같은 상태가 연이어 온 경우만 복제다. 승인 → 취소 → 승인은 2분 안이라도 새 승인이다.
            val prior = lastSeen.put(item.amount, item)
            if (prior != null && prior.cancelled == item.cancelled && item.atMillis - prior.atMillis <= MIRROR_MS) continue
            if (item.cancelled) {
                val index = charges.indexOfLast { it.amount == item.amount }
                if (index >= 0) charges.removeAt(index)
            } else {
                charges.add(item)
            }
        }
        return charges
    }

    // 한 계정을 해지해도 다른 계정은 계속 결제된다. 남은 계정으로 설명되는 승인은 재청구로 보지 않는다.
    private fun otherAccount(charge: Payment, review: FollowUp, recent: List<Payment>, registered: List<Contract>): Boolean {
        val active = registered.filter { it.active }
        if (active.size < 2) return false
        val cancelled = active.minWith(compareBy({ dayGap(it.day, dayOfMonth(review.dueDay)) }, { it.id }))
        val others = active.count { it !== cancelled && it.amount == charge.amount && near(it, charge) }
        return recent.count { it.amount == charge.amount && abs(it.day - charge.day) <= NEAR_DAYS } <= others
    }

    private fun recharge(recent: List<Payment>, reviews: List<FollowUp>, registered: List<Contract>): Signal? {
        for (charge in recent.asReversed()) {
            val review = reviews.filter {
                charge.day - it.dueDay in -2L..7L && when (it.outcome) {
                    // 신청 시각을 모르는 미확인 기록은 신청 당일 승인을 제외한다.
                    Outcome.WAITING -> charge.day > it.requestedDay
                    // 확인 전 승인은 다시 권하지 않는다. 시각 없는 구버전은 다음 날부터 판정한다.
                    Outcome.NO_CHARGE -> if (it.checkedAtMillis != null) charge.atMillis > it.checkedAtMillis
                        else charge.day > requireNotNull(it.checkedDay)
                    Outcome.CHARGED, Outcome.RESOLVED -> false
                } && !otherAccount(charge, it, recent, registered)
            }.minWithOrNull(compareBy<FollowUp> { abs(charge.day - it.dueDay) }
                .thenByDescending { it.requestedDay }.thenBy { it.id }) ?: continue
            return Signal(SignalKind.RECHARGE, charge, reviewId = review.id)
        }
        return null
    }

    private fun duplicate(charges: List<Payment>, registered: List<Contract>, today: Long): Signal? {
        val previous = mutableMapOf<Long, Payment>()
        var signal: Signal? = null
        for (charge in charges) {
            val prior = previous.put(charge.amount, charge) ?: continue
            // 같은 날 같은 금액을 내는 계정을 둘 등록했다면 승인 두 건은 정상이다. 세 건부터 확인을 권한다.
            val same = charges.count { it.amount == charge.amount && charge.atMillis - it.atMillis in 0..DAY_MS }
            val expected = registered.count { it.active && it.amount == charge.amount && near(it, charge) }
            if (same > expected && charge.day >= today - 13 && charge.atMillis - prior.atMillis in MIRROR_MS + 1..DAY_MS) {
                signal = Signal(SignalKind.DUPLICATE, charge, count = 2, earlierMillis = prior.atMillis)
            }
        }
        return signal
    }

    /** 다른 요금에 포함된 구독만 등록했는데 따로 결제됐다. 제휴가 끝났거나 같은 구독을 두 번 내고 있을 수 있다. */
    private fun separate(latest: Payment, known: List<Contract>, today: Long): Signal? {
        val active = known.filter { it.active }
        val included = active.firstOrNull { it.included } ?: return null
        if (active.any { !it.included } || latest.day < today - 33) return null
        return Signal(SignalKind.SEPARATE, latest, contractId = included.id)
    }

    /** 몇 달에 한 번 내는 결제는 직전 알림이 남아 있지 않다. 등록한 금액보다 올랐는지 비교한다. */
    private fun raisedLongCycle(latest: Payment, registered: List<Contract>, today: Long): Signal? {
        val contract = registered.singleOrNull { it.active } ?: return null
        if (contract.every == 1 || latest.day < today - 33 || latest.merchantId in metered || !near(contract, latest)) return null
        // 한도가 다른 상품이나 추가 구매를 요금 인상으로 부르지 않는다.
        if (!raised(contract.amount, latest.amount, latest.currency) || latest.amount > contract.amount * 2) return null
        return Signal(SignalKind.INCREASE, latest, contract.amount, contractId = contract.id)
    }

    /**
     * 한 서비스의 승인을 계정별 회차로 나눈다. 승인이 한 줄로 이어지면 그대로 한 계정으로 본다.
     * 두 계정의 결제가 섞이면 금액이 똑같은 회차만 잇는다. 짝이 없는 승인이 남거나 금액이 바뀐 회차는
     * 계정을 둘 이상 등록했을 때만 판단한다.
     */
    private fun streams(charges: List<Payment>, registered: Int): List<List<Payment>> {
        if (charges.size < 2 || monthApart(charges[charges.lastIndex - 1], charges.last())) return listOf(charges)
        val left = charges.toMutableList()
        val found = mutableListOf<List<Payment>>()
        fun take(sameAmount: Boolean) {
            for (head in left.asReversed().toList()) {
                if (head !in left) continue
                val stream = mutableListOf(head)
                while (true) {
                    val next = left.filter { monthApart(it, stream.first()) && it !in stream &&
                        (!sameAmount || it.amount == head.amount) }
                    if (next.isEmpty() || !sameAmount && next.size > 1) break
                    stream.add(0, next.minBy { abs(gap(it, stream.first()) - 30) })
                }
                if (stream.size < 2) continue
                left.removeAll(stream)
                found += stream
            }
        }
        take(sameAmount = true)
        if (registered >= 2) take(sameAmount = false) else if (left.isNotEmpty()) return emptyList()
        // 한 달에 여러 번 쓰는 충전이나 단건 구매는 구독 계정으로 보지 않는다.
        return if (found.size > MAX_ACCOUNTS) emptyList() else found
    }

    private fun gap(before: Payment, after: Payment) = after.day - before.day

    // 2월 결제가 휴일로 밀리면 3월 결제까지 25~26일이다. 날짜가 거의 같을 때만 한 달로 본다.
    private fun monthApart(before: Payment, after: Payment) = gap(before, after).let {
        it in CYCLE || it in 25L..26L && dayGap(dayOfMonth(before.day), dayOfMonth(after.day)) <= SAME_DAY
    }

    /** 정기 후보를 등록한 결제와 하나씩 짝짓는다. 금액까지 같으면 이미 관리하는 결제이므로 권하지 않는다. */
    private fun unregistered(cycles: List<Signal>, registered: List<Contract>): List<Signal> {
        fun rank(signal: Signal, contract: Contract): Int? = when {
            signal.payment.amount == contract.amount -> if (near(contract, signal.payment)) 0 else 1
            signal.previousAmount == contract.amount -> 2
            near(contract, signal.payment) -> 3
            cycles.size == 1 && registered.size == 1 -> 4
            else -> null
        }
        val pairs = cycles.flatMap { signal -> registered.mapNotNull { contract ->
            rank(signal, contract)?.let { Triple(it + if (contract.active) 0 else 5, signal, contract) }
        } }.sortedBy { it.first }
        val matched = mutableMapOf<Signal, Contract>()
        for ((_, signal, contract) in pairs) {
            if (signal !in matched && contract !in matched.values) matched[signal] = contract
        }
        return cycles.mapNotNull { signal ->
            val contract = matched[signal]
            if (contract != null && contract.active && contract.amount == signal.payment.amount) null
            else signal.copy(contractId = contract?.id)
        }
    }

    private fun near(contract: Contract, charge: Payment) = dayGap(contract.day, dayOfMonth(charge.day)) <= NEAR_DAYS

    // 31일과 1일은 하루 차이다.
    private fun dayGap(a: Int, b: Int): Int = abs(a - b).let { minOf(it, 31 - it) }

    /** 1970-01-01부터의 일수에서 날짜만 구한다. 공용 코어에는 달력 라이브러리가 없다. */
    private fun dayOfMonth(epochDay: Long): Int {
        val days = epochDay + 719_468
        val era = (if (days >= 0) days else days - 146_096) / 146_097
        val dayOfEra = days - era * 146_097
        val yearOfEra = (dayOfEra - dayOfEra / 1_460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365
        val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
        val month = (5 * dayOfYear + 2) / 153
        return (dayOfYear - (153 * month + 2) / 5 + 1).toInt()
    }

    private fun monthly(charges: List<Payment>, today: Long): Signal? {
        if (charges.size < 2 || charges.last().day < today - 33) return null
        // 최신 승인부터 연속한 간격만 센다. 월말과 2월은 날짜 숫자가 달라질 수 있다.
        var first = charges.lastIndex
        while (first > 0 && monthApart(charges[first - 1], charges[first])) first--
        val count = charges.size - first
        if (count < 2) return null
        val latest = charges.last()
        val previous = charges[charges.lastIndex - 1]
        if (latest.amount <= previous.amount) return Signal(SignalKind.RECURRING, latest, count = count)
        if (latest.merchantId !in metered && raised(previous.amount, latest.amount, latest.currency)) {
            return Signal(SignalKind.INCREASE, latest, previous.amount, count, earlierMillis = previous.atMillis)
        }
        // 차이를 숨기지 않는다. 정기결제 후보에 직전 금액을 함께 남긴다.
        return Signal(SignalKind.RECURRING, latest, previous.amount, count, earlierMillis = previous.atMillis)
    }

    // 원화로 환산한 해외 결제는 요금이 그대로여도 환율에 따라 조금씩 달라진다. 외화로 적힌 금액은 환율과 무관하다.
    private fun raised(before: Long, after: Long, currency: Currency) =
        currency != Currency.KRW || (after - before) * 100L > before * SMALL_CHANGE_PERCENT
}
