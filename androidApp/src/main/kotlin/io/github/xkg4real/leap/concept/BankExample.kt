package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.*
import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import java.time.ZoneId

/** 입출금 체험에 쓰는 합성 알림. */
internal fun bankExample(today: Long): DetectionState {
    val bank = "com.hanabank.oqf"
    val brokerage = "com.miraeasset.trade"
    fun sample(offset: Long, minute: Long, source: String, message: String): BankEvent {
        val day = today + offset
        val millis = java.time.LocalDate.ofEpochDay(day).atTime(9, 0).plusMinutes(minute)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val raw = RawNotification(Platform.ANDROID, source, millis, text = message)
        return requireNotNull(BankParser.parse(raw, "example-bank-$millis", day))
    }
    return DetectionState(bankEvents = listOf(
        sample(-35, 0, bank, "급여 3,150,000원 입금"),
        sample(-34, 0, bank, "적금 자동이체 500,000원"),
        sample(-33, 0, brokerage, "CMA 입금 300,000원"),
        sample(-5, 0, bank, "월급 입금 3,210,000원"),
        sample(-4, 0, bank, "적금 자동이체 500,000원"),
        sample(-3, 0, bank, "자동이체 300,000원 출금"),
        sample(-3, 1, brokerage, "CMA 입금 300,000원"),
    ))
}
