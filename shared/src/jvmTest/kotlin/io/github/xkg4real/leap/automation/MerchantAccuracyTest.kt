package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import io.github.xkg4real.leap.followup.subscriptionServices
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Synthetic card notifications written without looking at the parser. A wrong record is worse than a missing one,
 * so the two are counted apart. The result per line is saved next to the data and must be updated on purpose.
 */
class MerchantAccuracyTest {
    private enum class Result { OK, WRONG, NAMELESS, MISSED }

    private class Case(line: String) {
        private val cells = line.split("\t")
        val id = cells[0]
        val group = cells[1]
        val raw = RawNotification(Platform.ANDROID, "synthetic.card", 1_797_000_000_000L,
            title = cells[2].ifEmpty { null }, text = cells[3].replace("\\n", "\n"))
        val expect = cells[4]
        val name = cells[5]
        val amount = cells[6].toLongOrNull()
        val currency = cells[7]
        val status = cells[8]
    }

    private val services = subscriptionServices.associate { it.name to it.id } +
        mapOf("전기요금" to "power", "통신비" to "mobile", "보험료" to "insurance")

    private fun grade(case: Case, payment: Payment?): Result {
        if (payment == null) return if (case.expect == "none") Result.OK else Result.MISSED
        val status = if (payment.partial) "partial" else if (payment.cancelled) "cancelled" else "approved"
        if (case.expect == "none" || payment.amount != case.amount || payment.currency.name != case.currency || status != case.status) {
            return Result.WRONG
        }
        // A service that is not in the catalogue is an ordinary shop with that name.
        val merchant = if (case.expect == "service") services[case.name] ?: SHOP else SHOP
        val named = case.expect == "shop" || case.expect == "service" && merchant == SHOP
        val shop = payment.shop
        return when {
            payment.merchantId != merchant -> if (merchant != SHOP && payment.merchantId == SHOP && shop == null) Result.NAMELESS else Result.WRONG
            named && shop == null -> Result.NAMELESS
            named -> if (shopKey(shop!!) == shopKey(case.name)) Result.OK else Result.WRONG
            shop != null -> Result.WRONG
            else -> Result.OK
        }
    }

    private fun measure(set: String) {
        val cases = File("src/jvmTest/data/$set.tsv").readLines().drop(1).map(::Case)
        val lines = mutableListOf("id\tresult\tmerchant\tshop\tamount\tcurrency\tstatus")
        val results = cases.map { case ->
            val payment = PaymentParser.parse(case.raw, case.id, 20_000, includeShops = true)
            val result = grade(case, payment)
            val status = payment?.let { if (it.partial) "partial" else if (it.cancelled) "cancelled" else "approved" }
            lines += listOf(case.id, result, payment?.merchantId, payment?.shop, payment?.amount, payment?.currency, status)
                .joinToString("\t") { it?.toString().orEmpty() }
            case to result
        }
        fun row(name: String, part: List<Pair<Case, Result>>): String {
            fun count(result: Result) = part.count { it.second == result }
            val paid = part.count { it.first.expect != "none" }
            val recorded = part.size - count(Result.MISSED) - part.count { it.first.expect == "none" && it.second == Result.OK }
            return "%-10s n=%3d ok=%3d wrong=%2d/%3d recorded nameless=%2d missed=%2d/%3d payments"
                .format(name, part.size, count(Result.OK), count(Result.WRONG), recorded, count(Result.NAMELESS), count(Result.MISSED), paid)
        }
        println(row(set, results))
        results.groupBy { it.first.group }.forEach { (group, part) -> println(row(group, part)) }
        val fresh = File("build/$set-result.tsv").apply { parentFile.mkdirs(); writeText(lines.joinToString("\n", postfix = "\n")) }
        val saved = File("src/jvmTest/data/$set-result.tsv").takeIf { it.isFile }?.readText()?.replace("\r\n", "\n")
        assertEquals(cases.size, cases.distinctBy { it.id }.size)
        assertTrue(saved == fresh.readText(), "결과가 바뀌었습니다. 확인한 뒤 ${fresh.path}를 src/jvmTest/data/$set-result.tsv로 복사하세요.")
    }

    /** The parser was rewritten while looking at this set, so its score is no longer independent. */
    @Test fun firstSet() = measure("merchants-096")
    /** Written by someone who saw neither the parser nor the first set. */
    @Test fun secondSet() = measure("merchants-097")
    /** Written the same way after the parser was reworked on the second set. */
    @Test fun thirdSet() = measure("merchants-098")
    @Test fun fourthSet() = measure("merchants-099")
}
