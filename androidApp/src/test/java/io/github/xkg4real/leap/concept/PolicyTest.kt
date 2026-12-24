package io.github.xkg4real.leap.concept

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PolicyTest {
    private val policy = File("../docs/privacy-policy.md").readText()
    private val blocks = policyBlocks(policy)

    @Test fun everyLineOfThePolicyIsShownWithoutMarkup() {
        val shown = blocks.flatMap { block ->
            when (block) {
                is PolicyBlock.Heading -> listOf(block.text)
                is PolicyBlock.Notice -> listOf(block.text)
                is PolicyBlock.Body -> listOf(block.text)
                is PolicyBlock.Item -> listOf(block.text)
                is PolicyBlock.Entry -> {
                    // 칸이 모자라면 zip이 조용히 버린다.
                    assertTrue(block.title, block.fields.isNotEmpty() && block.fields.all { it.first.isNotEmpty() && it.second.isNotEmpty() })
                    listOf(block.title) + block.fields.map { it.second }
                }
            }
        }.map { policyText(it).text }
        for (text in shown) assertFalse(text, listOf("**", "](", "|", "##").any { it in text })
        assertEquals(1, blocks.count { it is PolicyBlock.Heading && it.main })
        assertEquals((1..14).toList(), blocks.filterIsInstance<PolicyBlock.Heading>().filterNot { it.main }.map { it.text.substringBefore(".").toInt() })
        val rows = policy.lines().filter { it.startsWith("|") }
        val tables = policy.lines().count { it.startsWith("|---") }
        assertEquals(rows.size - tables * 2, blocks.count { it is PolicyBlock.Entry })
    }

    @Test fun thePolicyNamesTheLimitsTheAppEnforces() {
        assertTrue("90일" in policy && "500건" in policy && "석 달" in policy)
    }

    // 초안 표시만 지우고 빈칸을 남긴 채 공개하는 실수를 막는다.
    @Test fun aPolicyWithBlanksIsMarkedAsADraft() {
        val draft = blocks.any { it is PolicyBlock.Notice && "초안" in it.text }
        assertEquals("빈칸과 초안 표시는 함께 있어야 합니다.", "【" in policy, draft)
    }

    @Test fun tablesBecomeRowsWithTheirColumnNames() {
        assertEquals(
            listOf(PolicyBlock.Entry("가", listOf("둘" to "나", "셋" to "다")), PolicyBlock.Body("끝")),
            policyBlocks("| 하나 | 둘 | 셋 |\n|---|:-:|---|\n| 가 | 나 | 다 |\n\n끝"),
        )
        assertEquals("방침(https://example.com)과 문서", policyText("[방침](https://example.com)과 [문서](a.md)").text)
    }
}
