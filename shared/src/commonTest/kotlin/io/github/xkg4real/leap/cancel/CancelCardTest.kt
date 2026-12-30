package io.github.xkg4real.leap.cancel

import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.Ledger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 카드가 어디까지 왔는지에 따라 띠와 본문에 적는 말. */
class CancelCardTest {
    private val today = LocalDate.of(2026, 12, 29)
    private val ledger = Ledger(emptyList(), listOf(
        Expense("netflix", "넷플릭스", 17_000, 5),
        Expense("app", "하루영어", 9_900, 2, service = CUSTOM_SERVICE),
    ))
    private fun offer(name: String, channel: BillingChannel? = null) = cancelOffer(ledger, today, name, channel = channel)
    private val page = offer("넷플릭스", BillingChannel.WEB)
    private val mail = offer("그래머리", BillingChannel.WEB)
    private val guide = offer("하루영어", BillingChannel.WEB)

    @Test fun theBandSaysHowFarTheCancellationHasCome() {
        assertEquals(
            listOf("넷플릭스를 해지할까요?", "화면을 열었어요", "LEAP이 해지하고 있어요", "해지를 마쳤나요?", "기록하고 있어요", "해지 기록을 남겼어요", "그대로 두었어요"),
            CancelStage.entries.map { page.statusLabel(it, failed = false, entry = page.record(today)) },
        )
        fun opened(offer: CancelOffer) = listOf(false, true).map { offer.statusLabel(CancelStage.OPENED, failed = it, entry = null) }
        assertEquals(listOf("화면을 열었어요", "화면을 열 수 없어요"), opened(page))
        assertEquals(listOf("메일 앱에 써 뒀어요", "메일 앱을 열 수 없어요"), opened(mail))
        assertEquals("이 순서로 신청해 주세요", opened(guide).first())
        assertEquals("확인할 일로 남겼어요", guide.statusLabel(CancelStage.RECORDED, failed = false, entry = guide.record(today)))
    }

    @Test fun onlyTheBillersThatSellItCanBeChosen() {
        assertEquals(listOf(BillingChannel.WEB, BillingChannel.APPLE, BillingChannel.PARTNER, BillingChannel.UNKNOWN), offer("넷플릭스").channels)
        assertEquals(BillingChannel.entries.toList(), offer("하루영어").channels)
        // 고른 것만 바뀌고 카드의 값은 그대로다.
        assertEquals(offer("하루영어").copy(channel = BillingChannel.WEB, site = "example.com"), offer("하루영어").chosen(BillingChannel.WEB, "example.com"))
        assertEquals(offer("넷플릭스"), page.chosen(null, null))
    }

    /** 열지 못하면 순서와 문구가 할 수 있는 전부다. */
    @Test fun failingToOpenLeavesTheStepsAndTheRequest() {
        val ways = listOf(page, mail, guide).map(::cancelWay)
        assertEquals(listOf("인터넷 앱에서 www.netflix.com/cancelplan를 열어 주세요.", "care@superhuman.com로 아래 문구를 보내 주세요.", null), ways.map { it.openProblem })
        assertEquals(listOf(false, false, true), ways.map { it.opensSteps(failed = false) })
        assertTrue(ways.all { it.opensSteps(failed = true) })
        val request = (ways[2] as CancelWay.Guide).request
        assertEquals(listOf(null, null, request), ways.map { it.requestText(failed = false) })
        assertEquals(listOf(null, (ways[1] as CancelWay.Mail).body, request), ways.map { it.requestText(failed = true) })
    }

    @Test fun whatIsLeftSaysWhenToCheck() {
        val check = "그날이 지나면 또 결제됐는지 확인해 주세요."
        val stop = page.record(today)
        assertEquals("2027년 1월 5일" to check, stop?.checkDate to page.afterRecord(stop))
        val task = guide.record(today)
        assertEquals("2027년 1월 2일" to "$check 정기지출에서 빼려면 ‘하루영어 지워줘’라고 말해 주세요.", task?.checkDate to guide.afterRecord(task))
        // 등록하지 않은 구독은 뺄 것이 없다.
        assertEquals(check, mail.afterRecord(mail.record(today)))
        assertNull(Entry.Check("p").checkDate)
    }

    @Test fun theSiteFieldAndTheStepsSayWhatHappens() {
        assertEquals(listOf("적으면 그 사이트를 바로 열어 드려요.", "사이트 주소로 읽을 수 없어요. example.com처럼 적어 주세요."), listOf(false, true).map(CancelText::siteNote))
        assertEquals(listOf("순서 보기", "순서 접기"), listOf(false, true).map(CancelText::stepsLabel))
    }
}
