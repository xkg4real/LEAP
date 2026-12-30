package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.json.JsonObject
import io.github.xkg4real.leap.json.parseJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SumTest {
    private val known = Known(LocalDate.of(2026, 12, 29)).apply {
        for (value in listOf(17_000L, 9_900, 411_900, 412_000, 3_000_000, 500_000, 100_000_000)) amount(value)
        amount(2_000, Currency.USD)
        amount(999, Currency.USD)
    }

    private fun answer(expression: String, assume: String? = null): Map<String, String> {
        val result = calculate(expression, assume, known)
        assertFalse(result.failed, "$expression: ${result.content}")
        val json = parseJson(result.content) as JsonObject
        return json.keys.filter { it != "note" }.associateWith(json::string)
    }

    private fun reason(expression: String, assume: String? = null): String {
        val result = calculate(expression, assume, known)
        assertTrue(result.failed, "$expression: ${result.content}")
        return result.content
    }

    @Test fun amountsKeepTheirCurrency() {
        assertEquals(mapOf("exact" to "26,900원"), answer("17,000원 + 9,900원"))
        assertEquals(mapOf("exact" to "204,000원"), answer("17000원*12"))
        assertEquals(mapOf("exact" to "-2,800원"), answer("17,000원 - (9,900원 + 9,900원)"))
        assertEquals(mapOf("exact" to "USD 29.99"), answer("USD 20.00 + \$9.99"))
        assertEquals(mapOf("exact" to "USD 240.00"), answer("20달러 × 12"))
        assertEquals(mapOf("exact" to "300,000원"), answer("3,000,000원 * 10%"))
        // 원을 빼고 적었어도 아는 금액이면 금액이다.
        assertEquals(mapOf("exact" to "34,000원"), answer("17,000 * 2"))
        assertEquals(mapOf("exact" to "50,000,000원"), answer("1억 / 2"))
        assertTrue(known.knows(204_000, Currency.KRW) && known.knows(24_000, Currency.USD))
    }

    @Test fun anUnevenDivisionGivesBothSides() {
        assertEquals(mapOf("exact" to "137,333.33원", "down" to "137,333원", "up" to "137,334원"), answer("412,000원 / 3"))
        assertTrue(known.knows(137_333, Currency.KRW) && known.knows(137_334, Currency.KRW))
        assertEquals(mapOf("exact" to "USD 6.6666", "down" to "USD 6.66", "up" to "USD 6.67"), answer("USD 20.00 / 3"))
        assertEquals(mapOf("exact" to "-5,666.66원", "down" to "-5,667원", "up" to "-5,666원"), answer("-17,000원 / 3"))
        // 먼저 나누고 곱해도 값을 잃지 않는다.
        assertEquals(mapOf("exact" to "412,000원"), answer("412,000원 / 3 * 3"))
    }

    @Test fun amountsDividedByAmountsAreShares() {
        assertEquals(mapOf("exact" to "0.1373", "down" to "0", "up" to "1", "percent" to "13.7%"), answer("411,900원 / 3,000,000원"))
        assertEquals(emptyList(), known.check("월급의 13.7%예요. 약 14%예요.", emptyList()).map { it.text })
        assertEquals("86.3%", answer("100% - 411,900원 / 3,000,000원")["percent"])
        assertEquals(mapOf("exact" to "6", "percent" to "600%"), answer("3,000,000원 / 500,000원"))
    }

    /** 수끼리 계산한 값은 답에서 금액이나 비율로 쓸 수 없다. */
    @Test fun plainNumbersStayNumbers() {
        assertEquals(mapOf("exact" to "300000"), answer("500 * 600"))
        assertFalse(known.knows(300_000, Currency.KRW))
        assertEquals(mapOf("exact" to "2.3333", "down" to "2", "up" to "3"), answer("7 / 3"))
        assertEquals(mapOf("exact" to "0.863"), answer("100% - 13.7%").filterKeys { it == "exact" })
        assertTrue(known.check("86.3%예요.", emptyList()).isNotEmpty())
        assertEquals(mapOf("exact" to "300"), answer("(1 + 2) * 10,000 / 100"))
        assertTrue("쓸 수 없어요" in calculate("2 + 3", null, known).content)
        // 만 원짜리 기록이 있어도 곱하거나 나누는 만은 수다.
        known.amount(10_000)
        assertEquals(mapOf("exact" to "41.19원", "down" to "41원", "up" to "42원"), answer("411,900원 / 10,000"))
        assertEquals(mapOf("exact" to "27,000원"), answer("17,000원 + 10,000"))
    }

    @Test fun anUnknownAmountIsNamed() {
        val reason = reason("340,000원 * 12 + 17,000원 - 70,000원")
        assertTrue("‘340,000원’" in reason && "‘70,000원’" in reason && "17,000원" !in reason, reason)
        assertTrue("‘300000’" in reason("300000 / 12"))
        assertTrue("‘USD 21.00’" in reason("USD 21.00 * 2"))
        assertFalse(known.knows(4_080_000, Currency.KRW))
    }

    @Test fun aChosenAmountIsRememberedAsAnAssumption() {
        assertEquals(mapOf("exact" to "4,080,000원"), answer("340,000원 * 12", "340,000원"))
        assertEquals(listOf("340,000원"), known.assumed)
        // 식에 쓰지 않았거나 이미 아는 금액은 가정이 아니다.
        answer("17,000원 + USD 5.00 * 0 / USD 5.00 * 17,000원", "17,000원, USD 5.00, 70,000원")
        assertEquals(listOf("340,000원", "USD 5.00"), known.assumed)
        assertTrue("assume" in reason("17,000원", "모르겠어요"))
        reason("70,000원 + 1", "70,000원")
        assertFalse(known.knows(70_000, Currency.KRW))
    }

    @Test fun mistakesComeBackWithAReason() {
        for ((expression, word) in listOf("17,000원 + USD 20.00" to "통화", "17,000원 / USD 20.00" to "통화", "17,000원 + 20" to "단위", "17,000원 * 9,900원" to "곱할", "12 / 17,000원" to "수를 금액으로",
            "17,000원 / 0" to "0으로", "17,000원 / (5 - 5)" to "0으로", "(17,000원 + 9,900원" to "괄호", "17,000원 +" to "끝나지", "" to "끝나지", "17,000원 5" to "‘5’", "x * 3" to "‘x * 3’", "12개월 * 3" to "‘개월",
            "1000*1000*1000*1000*1000*1000*1000" to "커서", "99999999999999999원 * 2" to "커서", "(".repeat(300) to "길어요")) assertTrue(word in reason(expression), "$expression: ${reason(expression)}")
    }

    @Test fun theSpecIsStrictJson() {
        val schema = parseJson(calculateSpec.schema) as JsonObject
        assertEquals(schema.child("properties").keys.toList(), schema.list("required").strings())
        assertFalse(schema.boolean("additionalProperties"))
        assertEquals("calculate", calculateSpec.name)
    }
}
