package io.github.xkg4real.leap.cancel

import io.github.xkg4real.leap.assistant.AssistantLink
import io.github.xkg4real.leap.assistant.Assistant
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.DetectionAccess
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.SampleCharge
import io.github.xkg4real.leap.assistant.Topic
import io.github.xkg4real.leap.assistant.respond
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 해지하려는 말에는 묻는 카드가, 방법만 묻는 말에는 지금의 안내가 나온다. */
class CancelTalkTest {
    private val now = LocalDate.of(2026, 12, 29)
    private fun day(month: Int, date: Int) = LocalDate.of(2027, month, date).toEpochDay()
    private val charges = listOf(
        SampleCharge("n", "넷플릭스", 13_500, 5, false, 13_500, service = "netflix", next = day(1, 5)),
        SampleCharge("g1", "ChatGPT", 29_000, 3, false, 29_000, service = "chatgpt", label = "개인", next = day(1, 3)),
        SampleCharge("g2", "ChatGPT", 29_000, 12, false, 29_000, service = "chatgpt", label = "회사", next = day(1, 12)),
        SampleCharge("h", "한빛헬스장", 55_000, 7, false, 55_000, service = CUSTOM_SERVICE, next = day(1, 7)),
        SampleCharge("m", "통신비", 55_000, 25, true, 55_000, service = "mobile", next = day(1, 25)),
    )
    private fun engine(records: List<FollowUp> = emptyList(), access: DetectionAccess = DetectionAccess.READY) =
        Assistant(records, now.toEpochDay(), charges, demo = false, access = access)
    private val engine = engine()
    private fun ask(said: String, before: Topic? = null) = engine.respond(said, before)

    @Test fun wantingToCancelAsksWithACard() {
        for ((said, name) in listOf(
            "넷플릭스 해지해 줘" to "넷플릭스", "넷플 해지해줘" to "넷플릭스", "넷플릭스 해지할래" to "넷플릭스", "넷플릭스 해지하고 싶어" to "넷플릭스",
            "넷플릭스 이제 해지하려고" to "넷플릭스", "넷플릭스 해지 부탁해" to "넷플릭스", "넷플릭스 자동결제 꺼줘" to "넷플릭스", "넷플릭스 그만 볼래" to "넷플릭스",
            "넷플릭스 해지하고 환불받고 싶어" to "넷플릭스", "넷플릭스 해지" to "넷플릭스", "유튜브 끊고 싶어" to "YouTube Premium", "유튜브 프리미엄 해지 신청 부탁합니다" to "YouTube Premium",
            "멜론 좀 끊어주라" to "멜론", "티빙 구독취소 부탁" to "티빙", "쿠팡와우 탈퇴시켜줘" to "쿠팡 와우", "쿠팡 해지해 줘" to "쿠팡 와우", "네이버 멤버십 해지해 줘" to "네이버플러스 멤버십",
            "웨이브 이제 안 볼 거니까 네가 알아서 해지 좀 시켜" to "웨이브", "바빠서 그런데 네가 대신 디즈니플러스 해지 좀 해줄 수 있어?" to "디즈니+",
            "넷플릭스 말고 티빙 해지해 줘" to "티빙", "한빛헬스장 해지해 줘" to "한빛헬스장", "노션 해지해 줘" to "Notion", "스픽 그만 쓸래" to "스픽", "애플 티비 해지할래" to "Apple TV",
            "게임패스 해지해 줘" to "게임패스", "오늘의집 해지해 줘" to "오늘의집",
        )) {
            val answer = ask(said)
            assertEquals(name, answer.reply.cancel?.name, said)
            assertTrue(answer.topic is Topic.Ending && answer.reply.cards.isEmpty() && answer.act == null, said)
        }
    }

    @Test fun askingHowKeepsTheGuideAndLeadsToTheCard() {
        for (said in listOf("넷플릭스 해지 방법 알려줘", "넷플릭스 어떻게 해지해?", "넷플릭스 해지하려면 어디로 가야 돼", "넷플릭스 끊고 싶은데 방법을 모르겠어", "넷플릭스 해지 버튼이 안 보이는데 어디 있어",
            "넷플 이제 그만 볼 건데 뭘 눌러야 결제가 멈춰", "넷플릭스 해지할까")) {
            val reply = ask(said).reply
            assertNull(reply.cancel, said)
            assertEquals("넷플릭스 해지 방법", reply.title, said)
            assertEquals("netflix", ask(reply.choices.last()).reply.cancel?.serviceId, said)
        }
        // 말한 결제처는 카드에서 다시 고르지 않는다.
        for ((paid, channel) in listOf("구글 플레이로 결제한" to BillingChannel.GOOGLE_PLAY, "앱스토어로 결제한" to BillingChannel.APPLE, "직접 결제한" to BillingChannel.WEB, "통신사로 결제한" to BillingChannel.PARTNER)) {
            val reply = ask("$paid 유튜브 프리미엄 어떻게 해지해?").reply
            assertEquals(channel, ask(reply.choices.single()).reply.cancel?.channel, paid)
        }
        val own = ask("한빛헬스장 해지 방법 알려줘").reply
        assertEquals("한빛헬스장", ask(own.choices.single()).reply.cancel?.name)
        // 앱이 모르는 이름도 카드로 갈 수 있을 때만 그 말을 둔다.
        assertEquals("게임패스", ask(ask("게임패스 해지하려면 어디로 연락해?").reply.choices.last()).reply.cancel?.name)
        assertTrue(ask("보험 해지하는 방법 알려줘").reply.choices.none { "보험" in it })
        assertEquals("Notion 해지 방법", ask("노션 어떻게 해지해?").reply.title)
    }

    /** 이미 했다는 말, 그만두지 않겠다는 말, 결제를 물리는 말, 구독이 아닌 것에는 카드가 나오지 않는다. */
    @Test fun otherWordsNeverBecomeACard() {
        for (said in listOf("넷플릭스 해지했어", "넷플릭스 어제 끊었어", "티빙 해지 신청했어", "노션 해지했어", "넷플릭스 해지했나?", "내 해지 기록 보여줘", "해지했는데 또 결제됐어",
            "넷플릭스 해지하지 마", "넷플릭스 해지 안 할래", "친구가 넷플릭스 해지하고 싶대", "넷플릭스 해지하면 얼마 아껴?", "넷플릭스 언제 해지해야 해?",
            "어제 쿠팡 결제 취소됐어", "쿠팡 결제 취소해 줘", "주문 취소해 줘", "예약 취소하고 싶어", "넷플릭스 환불해 줘", "방금 기록 취소해 줘",
            "담배 끊고 싶어", "한빛헬스장 3개월 끊을래", "적금 해지해 줘", "신용카드 해지해 줘", "암보험 해지해 주세요", "통신비 해지해 줘", "회원 탈퇴할래", "취소", "알림 꺼줘")) assertNull(ask(said).reply.cancel, said)
        val done = ask("넷플릭스 해지했어").reply
        assertTrue(done.cards.single().entry is Entry.Stop, done.title)
    }

    @Test fun theCardFollowsWhatWasJustSaid() {
        for (first in listOf("넷플릭스 얼마야?", "넷플릭스 해지 방법 알려줘")) for (said in listOf("그거 해지할래", "그거 해지해 줘", "그냥 끊어 줘", "해지할래"))
            assertEquals("n", ask(said, ask(first).topic).reply.cancel?.chargeId, "$first → $said")
        assertEquals("h", ask("그거 해지해 줘", ask("한빛헬스장 얼마야?").topic).reply.cancel?.chargeId)
        // 앞에 말한 것이 없거나 이름을 빼고 말하면 아무 구독이나 고르지 않는다.
        for (said in listOf("해지해 줘", "그거 해지할래", "안 쓰는 구독 네가 알아서 다 해지해", "정기결제 취소해 줘")) {
            val reply = ask(said).reply
            assertEquals("어떤 구독을 해지할까요?", reply.title, said)
            assertEquals(listOf("넷플릭스", "ChatGPT", "한빛헬스장"), reply.choices.map { ask(it).reply.cancel?.name }, said)
        }
        assertEquals("한빛헬스장", ask("제일 비싼 구독 해지해줘").reply.cancel?.name)
        val both = ask("넷플릭스랑 한빛헬스장 해지해 줘").reply
        assertEquals(listOf("넷플릭스", "한빛헬스장"), both.choices.map { ask(it).reply.cancel?.name })
    }

    /** 해지는 되돌리기 어려워 "응"으로는 시작하지 않는다. */
    @Test fun yesIsNotEnoughAndTheConversationGoesOn() {
        val card = ask("넷플릭스 해지해 줘").topic
        val yes = ask("응", card)
        assertTrue(yes.act == null && yes.reply.cancel == null && yes.reply.cards.isEmpty() && yes.topic == card, yes.reply.title)
        for (no in listOf("아니", "됐어", "해지 안 할래")) assertEquals("그대로 둘게요", ask(no, card).reply.title, no)
        for ((said, channel) in listOf("구글 플레이에서 결제했어" to BillingChannel.GOOGLE_PLAY, "애플" to BillingChannel.APPLE, "직접 결제" to BillingChannel.WEB, "통신사" to BillingChannel.PARTNER))
            assertEquals("n" to channel, ask(said, card).reply.cancel?.let { it.chargeId to it.channel }, said)
        assertEquals("넷플릭스 해지 방법", ask("해지 방법은?", card).reply.title)
        assertTrue("13,500원" in ask("얼마야?", card).reply.title)
        assertTrue(ask("되돌려줘", card).let { it.act == null && "되돌리기" in it.reply.detail }, "카드의 기록은 카드에서만 되돌린다")
        assertEquals("티빙", ask("티빙도 해지해 줘", card).reply.cancel?.name)
        for (said in listOf("해지했어", "다 했어")) assertTrue(ask(said, card).reply.cards.single().entry is Entry.Stop, said)
    }

    @Test fun anExistingRecordIsShownInsteadOfAskingAgain() {
        val waiting = FollowUp("r", "netflix", BillingChannel.WEB, now.toEpochDay() - 3, day(1, 5), remind = false)
        val answer = engine(listOf(waiting)).respond("넷플릭스 해지해 줘", null).reply
        assertNull(answer.cancel)
        assertEquals(AssistantLink.Review("r"), answer.link)
        assertTrue("2026년 12월 26일" in answer.detail && "2027년 1월 5일" in answer.detail)
        // 끝까지 확인한 뒤에 다시 구독했을 수 있다.
        val over = waiting.copy(requestedDay = now.toEpochDay() - 90, dueDay = now.toEpochDay() - 60).recordResult(Outcome.NO_CHARGE, now.toEpochDay() - 60)
        assertEquals(BillingChannel.WEB, assertNotNull(engine(listOf(over)).respond("넷플릭스 해지해 줘", null).reply.cancel).channel)
        // 두 계정 가운데 하나만 신청했으면 나머지를 물을 수 있다.
        val one = FollowUp("g", "chatgpt", BillingChannel.WEB, now.toEpochDay(), day(1, 3), remind = false)
        assertNotNull(engine(listOf(one)).respond("ChatGPT 해지해 줘", null).reply.cancel)
        assertNull(engine(listOf(one, one.copy(id = "g3", dueDay = day(1, 12)))).respond("ChatGPT 해지해 줘", null).reply.cancel)
    }

    @Test fun endedProductsAreSaidToBeOver() {
        for ((said, title) in listOf("바이브 해지해 줘" to "네이버 바이브는 2026년 12월 31일에 끝나요", "신세계 유니버스 클럽 해지해줘" to "신세계 유니버스 클럽은 2026년 12월 31일에 끝나요",
            "쏘카패스 해지해 줘" to "쏘카패스는 2025년 4월 15일에 끝났어요", "쏘카패스 해지 방법 알려줘" to "쏘카패스는 2025년 4월 15일에 끝났어요"))
            ask(said).reply.let { assertEquals(title to null, it.title to it.cancel, said) }
        val mine = Assistant(emptyList(), now.toEpochDay(), listOf(SampleCharge("v", "바이브", 8_500, 5, false, 8_500, service = CUSTOM_SERVICE, next = day(1, 5))), demo = false)
        assertTrue("‘바이브 지워줘’" in mine.respond("바이브 해지해 줘", null).reply.detail)
        // 이름이 비슷한 다른 상품까지 끝났다고 하지 않는다.
        assertEquals("쏘카패스포트", ask("쏘카패스포트 해지해 줘").reply.cancel?.name)
    }

    /** 카드가 없는 아이폰 앱은 지금처럼 순서를 글로 알려 준다. */
    @Test fun theAppWithoutTheCardStillExplains() {
        val phone = engine(access = DetectionAccess.NONE)
        val reply = phone.respond("넷플릭스 해지해 줘", null).reply
        assertNull(reply.cancel)
        assertEquals(AssistantLink.Guide("netflix"), reply.link)
        assertTrue("대신 해지할 수는 없어요" in reply.detail && reply.choices.none { "해지해 줘" in it })
        assertEquals("해지는 대신 해 드릴 수 없어요", phone.respond("구독 해지해 줘", null).reply.title)
    }
}
