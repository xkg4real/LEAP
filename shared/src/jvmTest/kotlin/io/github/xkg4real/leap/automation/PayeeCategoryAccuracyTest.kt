package io.github.xkg4real.leap.automation

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** 규칙을 고치면 지어낸 문구의 가맹점명 535개로 다른 이름이 함께 바뀌지 않았는지 본다. */
class PayeeCategoryAccuracyTest {
    @Test fun knownNamesKeepTheirCategory() {
        val rows = File("src/jvmTest/data/payee-categories.tsv").readLines().filterNot { it.isBlank() || it.startsWith("# ") }.map { it.split("\t") }
        val wrong = rows.filter { (name, want) -> payeeCategory(name) != PayeeCategory.valueOf(want.uppercase()) }.map { (name) -> name }
        assertEquals(535, rows.size)
        // 이름만으로는 업종을 알기 어려워 영수증 그림으로 둔다.
        assertEquals(listOf("바삭한김집", "빈스 2호점"), wrong)
        assertEquals(setOf(PayeeCategory.OTHER), wrong.map(::payeeCategory).toSet())
    }

    @Test fun noWordIsListedTwice() {
        for ((table, rules) in mapOf("exact" to exactRules, "brand" to brandRules, "end" to endRules, "word" to wordRules)) {
            val words = rules.values.flatMap { it.split(' ') }
            assertEquals(emptySet(), words.groupBy { it }.filterValues { it.size > 1 }.keys, table)
            // 이름은 붙여 쓰고 대문자로 바꾼 뒤 견주므로, 다르게 적은 말은 아무 이름에도 걸리지 않는다.
            assertEquals(emptyList(), words.filter { it.isEmpty() || it != it.uppercase() || '·' in it || '_' in it }, table)
        }
    }
}
