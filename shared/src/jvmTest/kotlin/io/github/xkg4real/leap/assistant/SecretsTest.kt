package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.Curtain
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.json.JsonObject
import io.github.xkg4real.leap.json.parseJson
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 서버가 돌려보낼 말은 휴대폰이 먼저 막는다. 서버 시험(backend/test_assistant.py)과 같은 예를 쓴다. */
class SecretsTest {
    private val examples = parseJson(File("../ml/leaks.json").readText()) as JsonObject
    private fun texts(name: String) = examples.list(name).strings()
    private fun curtain(vararg names: String) = Curtain(AgentBook(Ledger(emptyList(), names.mapIndexed { at, name -> Expense("custom:$at", name, 9_900, 5) }), LocalDate.of(2026, 12, 29)))

    @Test
    fun whatTheServerSendsBackNeverLeavesThePhone() {
        for (text in texts("named")) assertTrue(text.tellsSecret(), text)
        for (text in texts("named") + texts("numbers")) {
            assertNull(curtain().question(text), text)
            // 카드번호는 "원"이 없어도 금액으로 읽힐 수 있어 화면의 거름은 지나가지만, 보내기 전에 막힌다.
            assertTrue(holdsSecret(text, null) || text in texts("numbers"), text)
        }
    }

    @Test
    fun ordinaryWordsAreNotTakenForAPassword() {
        for (text in texts("plain")) assertFalse(text.tellsSecret(), text)
        for (text in listOf("암호화폐 얼마나 샀어?", "패스워드 관리 앱 5,000원 매달 3일", "넷플릭스 17,000원 매달 5일")) assertFalse(holdsSecret(text, null), text)
    }

    /** 이름에 비밀번호를 적어 둔 사람이 있다. 그대로 보내면 서버가 그 사람의 질문을 모두 돌려보낸다. */
    @Test
    fun aRecordNamedAfterAPasswordIsCovered() {
        val name = "공유기 암호: abcd1234"
        assertTrue(Expense.validName(name, 24), "저장한 기록은 그대로 열린다")
        assertEquals("이름을 가린 항목", curtain(name).name(name))
        assertEquals("""{"name":"이름을 가린 항목"}""", curtain(name).text("""{"name":"$name"}"""))
        assertEquals("암호화폐", curtain("암호화폐").name("암호화폐"))
    }
}
