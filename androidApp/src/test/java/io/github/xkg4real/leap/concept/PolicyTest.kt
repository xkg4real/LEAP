package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.outside.SentLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PolicyTest {
    private val policy = File("../docs/privacy-policy.md").readText()
    /** 체험판에만 해당하는 마지막 번호. 스토어용 앱과 한 문서를 함께 쓴다. */
    private val trial = policy.substringAfter("## 15. LEAP 체험판에만 있는 ")
    /** 1.0의 online 빌드가 쓰는 초안. */
    private val next = File("../docs/privacy-policy-1.0.md").readText()

    @Test fun everyLineOfThePolicyIsShownWithoutMarkup() = listOf(policy to 15, next to 14).forEach { (policy, last) ->
        val blocks = policyBlocks(policy)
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
        assertEquals((1..last).toList(), blocks.filterIsInstance<PolicyBlock.Heading>().filterNot { it.main }.map { it.text.substringBefore(".").toInt() })
        val rows = policy.lines().filter { it.startsWith("|") }
        val tables = policy.lines().count { it.startsWith("|---") }
        assertEquals(rows.size - tables * 2, blocks.count { it is PolicyBlock.Entry })
    }

    @Test fun thePolicyNamesTheLimitsTheAppEnforces() {
        for (text in listOf(policy, next)) assertTrue("90일" in text && "500건" in text && "석 달" in text)
        for (text in listOf(trial, next)) assertTrue("최근 ${SentLog.MAX_COUNT}건, 최대 ${SentLog.MAX_DAYS}일" in text)
    }

    @Test fun thePolicyNamesWhatTheAppKeepsAndSends() {
        // 여는 장면을 하루에 한 번만 길게 보여 주려고 적는 날짜도 저장하는 정보다.
        for (text in listOf(policy, next)) assertEquals(2, text.split("앱을 마지막으로 연 날").size - 1)
        // 알아듣고 답한 말도 이용자가 고르면 나간다.
        for (text in listOf(trial, next)) assertTrue("잘못 읽었다고 고른" in text)
    }

    // 앱 정보의 버전이 설명서와 다르면 새로 설치한 것이 맞는지 알 수 없다.
    @Test fun theAppCarriesTheVersionItsGuideDescribes() {
        val version = Regex("versionName = \"(.+?)\"").find(File("build.gradle.kts").readText())!!.groupValues[1]
        val guide = File("../README.md").readLines()
        assertEquals("# LEAP $version", guide.first())
        assertTrue("## ${version}에서 달라진 점" in guide)
    }

    // 인터넷을 쓰지 않는다는 약속과 쓰는 기능이 한 문서에 섞이면 안 된다.
    @Test fun eachPolicyMatchesWhatItsAppCanSend() {
        assertTrue("인터넷에 연결하는 권한도 없습니다" in policy && "외부 AI 서비스를 쓰지 않으며" in policy)
        assertFalse("인터넷에 연결하는 권한도 없습니다" in next || "외부 AI 서비스를 쓰지 않으며" in next || "인터넷 권한을 넣지 않으며" in next)
        val common = policy.removeSuffix(trial)
        assertFalse("이 문장 보내기" in common || "OpenAI" in common || "Anthropic" in common)
        assertTrue("스토어용 LEAP에는 이 기능도, 인터넷 권한도 없습니다" in trial && "이 문장 보내기" in trial)
        // 체험판에서는 사실이 아닌 문장마다 15번을 보라고 적혀 있어야 한다.
        for (promise in listOf("인터넷 권한을 넣지 않으며", "외부 AI 서비스를 쓰지 않으며", "국외로 이전하지 않습니다"))
            assertTrue(promise, common.lines().single { promise in it }.contains("15번"))
        assertTrue("LEAP 체험판" in common.substringBefore("## 1.") && "15번" in common.substringBefore("## 1."))
    }

    // 비서를 켠 사람에게 거짓이 되는 약속이 한 줄이라도 남으면 안 된다. 요약과 장마다 비서를 켰을 때를 함께 말해야 한다.
    @Test fun theNextPolicyTellsTheSameAboutTheSecretaryInEveryPart() {
        for (old in listOf("결제한 곳까지 보내기", "신호의 종류와 건수", "맡기지 않으며, 국외로", "결제 내역을 볼 수 없습니다", "포함되지 않습니다", "보내지 않습니다. 금액과", "문장 말고 다른 항목", "외부 AI에 보낸 문장의 목록")) assertFalse(old, old in next)
        val parts = next.split(Regex("(?m)^(?=## )"))
        for (at in listOf(0, 2, 5, 6, 8, 9, 10, 11)) assertTrue("${at}번", "비서" in parts[at])
        assertTrue("이름, 금액, 날짜를 운영자의 서버를 거쳐 미국의 AI 회사로 이전합니다" in parts[0])
        for (part in listOf("이름, 금액, 날짜, 주기", "알림에서 읽은 결제와 입출금은 합계도 보내지 않아", "**만 19세 이상**", "**매일 먼저 살펴보기**", "저장하지 않음")) assertTrue(part, part in parts[5])
        for (part in listOf("미국", "따로 동의를 받습니다", "처음에 꺼져 있고", "내 정보 → 비서")) assertTrue(part, part in parts[6])
        // 앱과 웹의 해석기는 셋째 단계 제목을 모른다.
        for (text in listOf(policy, next)) assertFalse("###" in text)
    }

    // 초안 표시만 지우고 빈칸을 남긴 채 공개하는 실수를 막는다.
    @Test fun aPolicyWithBlanksIsMarkedAsADraft() = listOf(policy, next).forEach { policy ->
        val draft = policyBlocks(policy).any { it is PolicyBlock.Notice && "초안" in it.text }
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

class LicenseTest {
    private val files = File("src/main/assets").listFiles { file -> file.name.endsWith("-LICENSE.txt") }!!.associate { it.name.removeSuffix("-LICENSE.txt") to it.readText() }

    @Test fun everyBundledLicenseIsShownInFull() {
        assertEquals(files.keys, licenses.map { it.first }.toSet())
        for ((name, text) in files) {
            val shown = paragraphs(text)
            assertTrue(name, shown.isNotEmpty() && shown.none { it.isBlank() || "\n" in it })
            assertEquals(name, text.filterNot(Char::isWhitespace), shown.joinToString("").filterNot(Char::isWhitespace))
        }
        assertTrue("SIL OPEN FONT LICENSE" in files.getValue("Pretendard") && "END OF TERMS" in files.getValue("Apache"))
    }
}
