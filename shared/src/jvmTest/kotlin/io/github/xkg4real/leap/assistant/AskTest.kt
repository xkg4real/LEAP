package io.github.xkg4real.leap.assistant

import kotlin.test.*

/**
 * 짧게 묻거나 오타가 섞인 질문. ask-questions는 구현을 보지 않은 작성자가 쓴 170개이고, ask-more는 고치면서 새로 지어 확인한 말이다.
 * ask-seen은 또 다른 작성자가 쓴 170개다. 뜻 모델을 붙이기 전에는 답해야 하는 144개 가운데 107개를 맞혔다.
 * ask-fresh는 뜻 모델을 붙인 뒤 새로 지은 120개다. 처음 돌린 점수는 docs/assistant.md에 있다.
 * ask-tester는 만들지 않은 시험자가 두 번에 나눠 지은 234개다. 처음 돌린 점수도 같은 문서에 있다.
 * ask-sealed는 다 만들 때까지 열지 않은 200개다. 0.10.0과 같은 문제로 견준 점수가 같은 문서에 있다.
 * ask-last는 0.11.0을 다 만든 뒤 구현을 보지 않은 작성자가 새로 지은 120개다. 처음 돌린 점수는 같은 문서에 있고, 그 뒤에 고쳤다.
 * 모두 결과를 보고 고쳤으므로 지금 점수는 성능이 아니라 나빠지지 않았는지 보는 기준이다.
 */
class AskTest {
    private val full = TalkRecords.full
    private fun title(asked: String, previous: Topic? = null) = full.respond(asked, previous).reply.title

    private class Score(val right: Int, val unsure: List<String>, val wrong: List<String>)

    /** 기대값은 `|`가 하나라도, `&`가 모두이고, `!`는 말하면 안 되는 값이다. `*`는 알아듣기만 하면 된다. */
    private fun fits(expect: String, answer: ConversationReply): Boolean {
        val shown = answer.shown().lowercase()
        return when {
            expect == "*" -> answer.reply.understood
            expect.startsWith("!") -> expect.split("|").none { it.removePrefix("!").lowercase() in shown }
            "&" in expect -> expect.split("&").all { it.lowercase() in shown }
            else -> expect.split("|").any { it.lowercase() in shown }
        }
    }

    private fun score(name: String, said: Int): Score {
        val unsure = mutableListOf<String>()
        val wrong = mutableListOf<String>()
        val topics = mutableMapOf<String, Topic?>()
        val rows = TalkRecords.rows(name)
        for (row in rows) {
            val answer = TalkRecords.user(row[3]).respond(row[said], topics[row[1]].takeUnless { row[1] == "-" })
            topics[row[1]] = answer.topic
            assertTrue(answer.reply.cards.isEmpty(), "묻는 말은 기록하지 않는다: ${row[said]}")
            assertTrue(answer.reply.understood || answer.reply.choices.size <= 3, "되물을 때 고를 말은 세 개까지: ${row[said]}")
            if (fits(row[said + 1], answer) && (answer.reply.understood || row[said + 1].startsWith("!"))) continue
            // 모른다고 한 것과 다른 것을 답한 것은 다르다. 답하면 안 되는 말에 금액을 말해도 틀린 것이다.
            (if (answer.reply.understood || row[said + 1].startsWith("!")) wrong else unsure) += "${row[said]} [${row[said + 1]}] → ${answer.reply.title}"
        }
        return Score(rows.size - unsure.size - wrong.size, unsure, wrong)
    }

    @Test fun questionsAnsweredBeforeAreStillAnswered() {
        val score = score("ask-questions", said = 5)
        assertTrue(score.wrong.size <= WRONG, score.wrong.joinToString("\n"))
        assertTrue(score.right >= QUESTIONS, (score.wrong + score.unsure).joinToString("\n"))
    }

    @Test fun questionsWrittenWhileFixingAreStillAnswered() {
        val score = score("ask-more", said = 4)
        assertTrue(score.wrong.size <= MORE_WRONG, score.wrong.joinToString("\n"))
        assertTrue(score.right >= MORE, (score.wrong + score.unsure).joinToString("\n"))
    }

    @Test fun questionsThatUsedToFailAreStillAnswered() {
        val score = score("ask-seen", said = 5)
        assertTrue(score.unsure.isEmpty(), score.unsure.joinToString("\n"))
        assertTrue(score.wrong.size <= SEEN_WRONG, score.wrong.joinToString("\n"))
        assertTrue(score.right >= SEEN, score.wrong.joinToString("\n"))
    }

    @Test fun questionsFirstAskedAfterTheModelAreStillAnswered() {
        val score = score("ask-fresh", said = 5)
        assertTrue(score.right >= FRESH, (score.wrong + score.unsure).joinToString("\n"))
    }

    @Test fun questionsSealedUntilTheEndAreStillAnswered() {
        val score = score("ask-sealed", said = 5)
        assertTrue(score.wrong.size <= SEALED_WRONG, score.wrong.joinToString("\n"))
        assertTrue(score.right >= SEALED, (score.wrong + score.unsure).joinToString("\n"))
    }

    @Test fun questionsWrittenAfterTheWorkWasDoneAreStillAnswered() {
        val score = score("ask-last", said = 5)
        assertTrue(score.wrong.size <= LAST_WRONG, score.wrong.joinToString("\n"))
        assertTrue(score.right >= LAST, (score.wrong + score.unsure).joinToString("\n"))
    }

    /** `must`는 `;`로 나눈 말이 모두 들어가야 하고 `|`는 그중 하나다. `?`이면 모른다고 해야 한다. `never`는 말하면 안 되는 값이다. */
    @Test fun questionsAnIndependentTesterAskedAreStillAnswered() {
        val topics = mutableMapOf<String, Topic?>()
        val wrong = mutableListOf<String>()
        for (row in TalkRecords.rows("ask-tester")) {
            val (dialog, user, said, must, never) = row.drop(1)
            val answer = TalkRecords.user(user).respond(said, topics[dialog].takeUnless { dialog == "-" })
            topics[dialog] = answer.topic
            val shown = answer.shown()
            val right = if (must == "?") !answer.reply.understood && !Regex("[0-9]원").containsMatchIn(shown)
            else answer.reply.understood && must.split(";").all { all -> all.split("|").any { it in shown } } && never.split(";").none { it.isNotBlank() && it in shown }
            if (!right || answer.reply.cards.isEmpty() == (row[6] == "기록 카드")) wrong += "$said [$must !$never] → ${answer.reply.title}"
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    /** 실제 휴대폰에서 세 번 고쳐 물었는데 모두 되물었던 말이다. 오타가 있어도 개수로 답한다. */
    @Test fun askingHowManySubscriptionsYouKnowIsAnsweredWithTheNumber() {
        for (asked in listOf("지금 너가 파아관 구독은 몇개야:", "지금 너가 파악한 구독은 몇개 닜어:", "지금 너가 파악한 구독은 몇개 있어?")) {
            val reply = full.respond(asked, null).reply
            assertTrue(reply.understood, asked)
            assertEquals("구독은 4개예요", reply.title, asked)
            assertTrue(listOf("넷플릭스", "ChatGPT", "헬스장").all { it in reply.detail }, reply.detail)
            assertEquals("적어 둔 구독은 아직 없어요", TalkRecords.empty.respond(asked, null).reply.title, asked)
        }
    }

    @Test fun shortFollowUpsUseWhatWasJustCounted() {
        val counted = full.respond("구독 몇 개야", null)
        assertEquals("12월 구독료 예정 121,500원", title("금액", counted.topic))
        val dearest = full.respond("그중 제일 비싼 건?", counted.topic)
        assertEquals("구독 가운데 가장 큰 금액은 헬스장 월 50,000원", dearest.reply.title)
        assertTrue("7일" in title("언제 나가", dearest.topic))
    }

    /** "저번에"는 지난달이 아니라 가장 최근에 낸 돈이다. 앞으로 나갈 예정 금액으로 답하지 않는다. */
    @Test fun lastTimeMeansTheLatestPayment() {
        assertEquals("넷플릭스는 12월 5일에 13,500원 결제됐어요", title("넷플 저번에 얼마 냈더라"))
        assertEquals("쿠팡은 12월 22일에 72,000원 결제됐어요", title("지난번 결제 언제야"))
    }

    /** 모르는 이름의 금액을 전체 금액으로 답하지 않는다. 같은 낱말도 금액을 물은 자리가 아니면 답을 막지 않는다. */
    @Test fun unknownNamesStopOnlyTheAmountTheyWereAskedAbout() {
        for (asked in listOf("정수기 얼마야", "꽃값 이번 달 얼마", "이번 달에 술값으로 나간 돈")) assertFalse(Regex("[0-9]원").containsMatchIn(title(asked)), title(asked))
        assertEquals("구독은 4개예요", title("새벽에 정수기 닦다가 생각났는데 내 구독 몇 개지"))
    }

    @Test fun neverAsksBackWithTheSameWords() {
        var topic: Topic? = null
        val titles = List(3) { full.respond("뿌잉 라따뚜이", topic).also { topic = it.topic; assertFalse(it.reply.understood) }.reply.title }
        assertEquals(3, titles.toSet().size, titles.toString())
    }

    private companion object {
        const val QUESTIONS = 170
        const val WRONG = 0
        const val MORE = 533
        const val MORE_WRONG = 1
        const val SEEN = 169
        /** s148은 "‘정수기 렌탈비’ 기록이 없어요"라고 맞게 답하지만, 적는 법을 알려 주는 보기 "매달 5일"이 말하면 안 되는 날짜에 걸린다. */
        const val SEEN_WRONG = 1
        const val FRESH = 115
        const val SEALED = 192
        /** 없는 기록을 있다고 한 것이 아니라 없다고 하거나 비슷한 이름을 고르게 한 것이다. */
        const val SEALED_WRONG = 4
        const val LAST = 118
        const val LAST_WRONG = 1
    }
}
