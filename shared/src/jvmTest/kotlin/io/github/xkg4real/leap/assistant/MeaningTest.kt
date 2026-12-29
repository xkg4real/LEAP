package io.github.xkg4real.leap.assistant

import java.io.File
import kotlin.test.*

/** 규칙이 못 알아듣거나 모르는 낱말을 이름으로 의심한 말을 뜻 모델로 읽어, 지금 있는 계산으로 답하는지. */
class MeaningTest {
    private val full = TalkRecords.full
    private fun ask(said: String, before: Topic? = null) = full.respond(said, before)
    /** ml/ask에 있는, 만든 사람 넷이 쓴 문장과 그 뜻. */
    private val taught = "abcd".flatMap { writer -> File("../ml/ask/data/$writer.tsv").readLines().drop(1).filter { it.isNotBlank() }.map { it.split("\t") } }

    @Test fun plainWordsThatNoRuleKnewAreAnswered() {
        for ((said, title) in listOf(
            "내가 뭐에 돈 내고 사는지 한번 싹 정리해봐" to "정기지출은 5건이에요", "나 혹시 마이너스 인생임?" to "순자산 -4,800,000원",
            "까먹으면 안되는거 있음?" to "정기예금부터 살펴보세요", "숨만쉬어도나가는돈얼마임" to "12월 정기지출 예정 176,500원",
            "구독 일녀치 얼마" to "구독 합계 1년이면 1,458,000원", "왜케 많이 나왔냐 이번달" to "지난달 같은 기간보다 30,500원 늘었어요",
            "한 달 버티려면 최소 얼마 드는데" to "12월 정기지출 예정 176,500원",
        )) assertEquals(title, ask(said).reply.title, said)
    }

    @Test fun theAnswerIsAboutWhatWasAsked() {
        for ((said, title) in listOf(
            "크게 쓴 거 뭐 있어" to "12월에 가장 큰 결제는 쿠팡 72,000원이에요", "내 돈 다 어디 갔냐" to "12월에는 쿠팡에 가장 많이 썼어요", "요번달 내 지갑 털어간 주범 가게" to "12월에는 쿠팡에 가장 많이 썼어요",
            "이번달에 카드 몇번이나 긁었지" to "12월 결제는 3건이에요", "구독 빼고 고정비만 더하면" to "12월 고정비 예정 55,000원",
            "구독이고 뭐고 다 합쳐서 제일 많이 떼가는 놈이 누구냐" to "정기지출 가운데 가장 큰 금액은 통신비 월 55,000원",
            "지난달 넷플릭스랑 쿠팡 얼마였어" to "지난달 넷플릭스 13,500원, 쿠팡 41,000원", "지난달 넷플릭스랑 티빙 얼마였어" to "지난달 넷플릭스 13,500원, 티빙 기록이 없어요",
        )) assertEquals(title, ask(said).reply.title, said)
    }

    /** 적어 둔 이름을 줄여 불러도 "기록이 없어요"라고 하지 않는다. */
    @Test fun aShortenedNameIsTheRecordedOne() {
        assertEquals("12월 헬스장 구독료 예정 50,000원", ask("헬스 얼마야").reply.title)
        assertEquals("헬스장 결제일 · 매월 7일", ask("헬스 언제 빠져나가").reply.title)
        assertEquals("12월 헬스장 구독료 예정 50,000원", ask("헬스 끊어논거 한달에 얼마꼴이야").reply.title)
        assertTrue("5,600원" in ask("별다방에 이번달 얼마 갖다바침").reply.title)
        // 다른 낱말의 일부는 그 이름이 아니다.
        assertEquals("헬스케어 얼마야", full.fullNames("헬스케어 얼마야"))
        assertEquals("통신사 바꾸면 얼마 아껴", full.fullNames("통신사 바꾸면 얼마 아껴"))
    }

    @Test fun shareOfPayIsWorkedOutFromTheRecords() {
        for ((said, title) in listOf("월급에서 구독이 몇 퍼센트야" to "구독은 월급의 4.1%예요", "월급 대비 고정비 비율" to "고정비는 월급의 1.8%예요", "적금이 월급의 몇 프로야" to "적금은 월급의 16.7%예요"))
            assertEquals(title, ask(said).reply.title, said)
        assertTrue("정기지출은 월급의 5.9%예요" in ask("월급의 몇프로가 고정으로 날아가는거야").reply.detail)
        assertFalse("%" in TalkRecords.empty.respond("월급에서 구독이 몇 퍼센트야", null).reply.title)
    }

    /** 사용자가 가장 싫어한 답. 이름이 아닌 낱말을 따옴표에 넣어 "기록이 없어요"라고 하지 않는다. */
    @Test fun aWordThatIsNotANameIsNeverSaidToHaveNoRecord() {
        val mistaken = mutableListOf<String>()
        for (said in listOf("왜케 많이 나왔냐 이번달", "구독 일녀치 얼마", "크게 쓴 거 뭐 있어", "넷플 해지하는게 나을까", "안 쓰는 구독 네가 알아서 다 해지해놔", "구독 끊는 링크같은거 있어"))
            assertFalse(Regex("‘(왜케|일녀치|크게)|나을까|알아서|링크").containsMatchIn(ask(said).reply.title), "$said → ${ask(said).reply.title}")
        // 만든 사람이 이름이 없다고 적은 문장 전체. 배운 문장이라 실력이 아니라 나빠지지 않았는지 보는 기준이다.
        for ((said, code, names) in taught) if (names == "-" && code != "record" && code != "out") {
            if (Regex("^‘.+’").containsMatchIn(ask(said).reply.title)) mistaken += "$said → ${ask(said).reply.title}"
        }
        assertTrue(mistaken.size <= MISTAKEN, mistaken.joinToString("\n"))
    }

    @Test fun anUnrecordedNameIsSaidOnlyAsItWasSpoken() {
        assertEquals("‘정수기 렌탈’ 기록이 없어요", ask("정수기 렌탈 얼마야").reply.title)
        assertEquals("네일샵 결제 알림은 아직 없어요", ask("이번 달 네일샵에 얼마 썼어").reply.title)
        assertEquals("코웨이 해지 안내는 아직 없어요", ask("코웨이 해약하려면 어디로 연락하면 되나요").reply.title)
        // 카탈로그에는 없지만 해지하는 곳을 조사한 구독은 그 순서를 알려 준다.
        assertEquals("Adobe Creative Cloud 해지 방법", ask("어도비 위약금 안물고 끊는 방법 있음").reply.title)
        // 거절해도 무엇을 답할 수 있는지, 어떻게 적는지 함께 말한다.
        assertTrue(ask("정수기 렌탈 얼마야").reply.detail.contains("적어 드려요"))
        for (said in listOf("오늘 날씨 어때", "작년에 얼마 썼어", "챗지피티랑 제미나이 중에 뭐가 더 똑똑해")) assertTrue(ask(said).reply.let { it.choices.isNotEmpty() && it.detail.isNotBlank() }, said)
    }

    /** 자신이 높으면 그냥 답하고, 중간이면 무엇으로 읽었는지 보여 주고, 낮으면 두세 가지를 고르게 한다. */
    @Test fun howSureTheModelIsDecidesHowTheAnswerIsShown() {
        fun sure(said: String) = meanings(said).first().sure
        for (said in listOf("내가 뭐에 돈 내고 사는지 한번 싹 정리해봐", "까먹으면 안되는거 있음?")) { assertTrue(sure(said) >= 0.7, said); assertNull(ask(said).reply.readAs, said) }
        for ((said, read) in listOf("요즘 지출 흐름 어때" to "지난달보다 얼마나 더 썼어?", "월말까지 버틸 수 있을까" to "이번 달 남은 결제 뭐야?")) {
            assertTrue(sure(said) in 0.4..0.7, "$said ${sure(said)}")
            assertEquals(read, ask(said).reply.readAs, said)
        }
        for (said in listOf("돈 나올 구석 있나", "내 거 좀 보여봐", "뭐 남았어")) {
            assertTrue(sure(said) < 0.4, "$said ${sure(said)}")
            val reply = ask(said).reply
            assertTrue(!reply.understood && reply.choices.size in 1..3, "$said ${reply.title} ${reply.choices}")
            for (choice in reply.choices) assertTrue(ask(choice).reply.understood, choice)
        }
    }

    @Test fun followUpsTakeTheSubjectOfTheConversation() {
        val subs = ask("구독 뭐 있어?").topic
        assertEquals("구독 가운데 가장 큰 금액은 헬스장 월 50,000원", ask("그중에 뭐가 젤 커", subs).reply.title)
        assertEquals("구독은 4개예요", ask("또 뭐 있는데", subs).reply.title)
        val shop = ask("이번 달 스타벅스 얼마 썼어?").topic
        assertTrue(ask("지난달은요?", shop).reply.title.contains("6,100원"), ask("지난달은요?", shop).reply.title)
        // 앞 대화가 없으면 아무 금액이나 말하지 않고 무엇에 대한 말인지 되묻는다.
        for (said in listOf("지난달은요?", "그중에 뭐가 젤 커", "그거 언제였지", "또 뭐 있는데")) ask(said).reply.let { reply ->
            assertFalse(reply.understood, said)
            assertTrue(reply.title.length <= 20 && !reply.title.contains(Regex("[0-9]")), "$said → ${reply.title}")
            assertTrue(reply.choices.isNotEmpty() && reply.choices.all { ask(it).reply.understood }, said)
        }
    }

    /** 모델이 무엇으로 읽어도 기록 카드는 규칙이 적힌 그대로 읽었을 때만 나온다. */
    @Test fun theModelNeverMakesARecordCard() {
        for ((said) in taught) {
            val reply = ask(said)
            val heard = if (said.length > IntentModel.MAX_LENGTH || holdsSecret(said, null)) null else full.dictation.hear(said, null)
            assertEquals(heard?.reply?.cards.orEmpty().map { it.title to it.rows }, reply.reply.cards.map { it.title to it.rows }, said)
            if (heard == null) assertTrue(reply.act == null && reply.topic !is Topic.Talk, said)
        }
        for (said in listOf("넷플릭스 1만7천원 맞아?", "월급 삼백 맞나?", "통신비 5만5천원 아니었어?")) assertTrue(ask(said).reply.cards.isEmpty(), said)
    }

    /** 결제 알림을 읽지 않는 앱에서는 결제한 돈을 지어내지 않고, 볼 수 없는 것을 권하지도 않는다. */
    @Test fun anAppThatReadsNoAlertsSaysSo() {
        val phone = Assistant(emptyList(), full.today, full.samples, demo = false, access = DetectionAccess.NONE)
        for (said in listOf("내 돈 다 어디 갔냐", "이번달에 카드 몇번이나 긁었지", "크게 쓴 거 뭐 있어")) phone.respond(said, null).let {
            assertFalse(Regex("[0-9]원").containsMatchIn(it.reply.title), "$said → ${it.reply.title}")
            assertTrue(it.reply.choices.none { choice -> "썼" in choice || "결제 내역" in choice }, said)
        }
        assertEquals("정기지출은 5건이에요", phone.respond("내가 뭐에 돈 내고 사는지 한번 싹 정리해봐", null).reply.title)
    }

    @Test fun whoSeesTheRecordsIsAnsweredWithTheConnectedCompany() {
        for (asked in listOf("내 정보 다른 사람이 볼 수 있어?", "개인정보 안전해?")) {
            val alone = Assistant(emptyList(), full.today, emptyList(), demo = false).respond(asked, null).reply
            val connected = Assistant(emptyList(), full.today, emptyList(), demo = false, outside = "OpenAI").respond(asked, null).reply
            assertFalse("외부 AI" in alone.detail, alone.detail)
            assertTrue("외부 AI(OpenAI)에는 ‘보내기’를 누른 문장만" in connected.detail, connected.detail)
        }
        val alone = Assistant(emptyList(), full.today, emptyList(), demo = false).respond("너 누구야?", null).reply
        val connected = Assistant(emptyList(), full.today, emptyList(), demo = false, outside = "OpenAI").respond("너 누구야?", null).reply
        assertFalse("OpenAI" in alone.detail, alone.detail)
        assertTrue("‘보내기’를 눌렀을 때만 외부 AI(OpenAI)" in connected.detail, connected.detail)
    }

    private companion object {
        const val MISTAKEN = 3
    }
}
