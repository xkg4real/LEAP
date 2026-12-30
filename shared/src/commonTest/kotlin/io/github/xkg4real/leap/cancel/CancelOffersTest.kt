package io.github.xkg4real.leap.cancel

import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.IntentModel
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.GUIDE_LABEL
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.LedgerProblem
import io.github.xkg4real.leap.followup.recording
import io.github.xkg4real.leap.followup.subscriptionServices
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 카드에 적는 값과, 고른 결제처에서 여는 화면과, 마친 뒤 남기는 기록. */
class CancelOffersTest {
    private val today = LocalDate.of(2026, 12, 29)
    private val yearly = LocalDate.of(2027, 3, 5).toEpochDay()
    private val ledger = Ledger(emptyList(), listOf(
        Expense("netflix", "넷플릭스", 17_000, 5),
        Expense("disney", "디즈니+", 99_000, 5, every = 12, first = yearly),
        Expense("tving", "티빙", 0, 1),
        Expense("wavve", "웨이브", 10_900, 9, first = LocalDate.of(2027, 1, 9).toEpochDay(), trial = true),
        Expense("gym", "한빛헬스장", 55_000, 31, fixed = true, service = CUSTOM_SERVICE),
        Expense("app", "하루영어", 9_900, 2, service = CUSTOM_SERVICE),
    ))
    private fun offer(name: String, channel: BillingChannel? = null, chargeId: String? = null) = cancelOffer(ledger, today, name, chargeId, channel)
    private fun way(name: String, channel: BillingChannel) = cancelWay(offer(name, channel))

    @Test fun theCardShowsOnlyWhatTheAppCalculates() {
        assertEquals(listOf("금액" to "월 17,000원", "다음 결제일" to "2027년 1월 5일", "1년에 줄어드는 금액" to "204,000원"), offer("넷플릭스").rows)
        assertEquals(listOf("금액" to "1년에 99,000원", "다음 결제일" to "2027년 3월 5일", "1년에 줄어드는 금액" to "99,000원"), offer("디즈니플러스").rows)
        assertEquals(listOf("금액" to "다른 요금에 포함"), offer("티빙").rows)
        assertEquals("체험이 끝나고 처음 결제되는 날" to "2027년 1월 9일", offer("웨이브").rows[1])
        val unknown = offer("왓챠")
        assertTrue(unknown.rows.isEmpty() && unknown.due == null && unknown.chargeId == null && unknown.serviceId == "watcha")
        assertEquals("gym", offer("아무 이름", chargeId = "gym").chargeId)
        assertEquals("넷플릭스를 해지할까요?", offer("넷플릭스").question)
        assertEquals("한빛헬스장을 해지할까요?", offer("한빛헬스장").question)
        assertEquals("Spotify Premium 해지할까요?", offer("Spotify").question)
    }

    @Test fun theBillerIsAskedUnlessItIsKnown() {
        assertNull(offer("넷플릭스").channel)
        assertNull(offer("하루영어").channel)
        assertEquals(BillingChannel.WEB, offer("한빛헬스장").channel, "고정비로 적은 것은 스토어에서 결제하지 않는다")
        assertEquals(BillingChannel.WEB, offer("T우주").channel, "통신사 구독은 파는 곳이 하나다")
        val before = FollowUp("r", "netflix", BillingChannel.APPLE, today.toEpochDay() - 40, today.toEpochDay() - 30, remind = false)
        assertEquals(BillingChannel.APPLE, cancelOffer(ledger.copy(records = listOf(before)), today, "넷플릭스").channel)
        assertEquals(BillingChannel.PARTNER, cancelOffer(ledger.copy(records = listOf(before)), today, "넷플릭스", channel = BillingChannel.PARTNER).channel)
    }

    @Test fun eachBillerOpensItsOwnPlace() {
        for (name in listOf("디즈니+", "노션", "하루영어", "넷플릭스")) {
            assertEquals("https://play.google.com/store/account/subscriptions", (way(name, BillingChannel.GOOGLE_PLAY) as CancelWay.Open).url, name)
            assertEquals("https://account.apple.com/account/manage/section/subscriptions", (way(name, BillingChannel.APPLE) as CancelWay.Open).url, name)
        }
        for ((name, url) in listOf("넷플릭스" to "https://www.netflix.com/cancelplan", "디즈니+" to "https://www.disneyplus.com/account/cancel-subscription",
            "Microsoft 365" to "https://account.microsoft.com/services/microsoft365", "애플 TV" to "https://tv.apple.com/", "어도비" to "https://account.adobe.com/plans",
            "톡서랍" to "https://my.kakao.com/")) assertEquals(url, (way(name, BillingChannel.WEB) as CancelWay.Open).url, name)
        // 확인한 해지 화면이 없으면 공식 안내를 열고, 그것도 없으면 순서와 문구만 준다.
        assertEquals("공식 해지 안내를 열어요. 안내를 보고 직접 해지해 주세요.", way("티빙", BillingChannel.WEB).promise)
        assertEquals("넷플릭스 멤버십 관리 화면을 열어요. 마지막 버튼은 직접 눌러 주세요.", way("넷플릭스", BillingChannel.WEB).promise)
        assertEquals("디즈니+ 해지 화면을 열어요. 마지막 버튼은 직접 눌러 주세요.", way("디즈니+", BillingChannel.WEB).promise)
        for (name in listOf("네이버플러스 멤버십", "배민클럽", "하루영어")) assertTrue(way(name, BillingChannel.WEB) is CancelWay.Guide, name)
        for (name in listOf("디즈니+", "노션", "하루영어")) assertTrue("T 우주" in (way(name, BillingChannel.PARTNER) as CancelWay.Guide).steps.first(), name)
        assertTrue(way("하루영어", BillingChannel.UNKNOWN) is CancelWay.Guide)
    }

    /** 공식 창구로 확인한 메일이 있는 곳만 메일을 쓴다. */
    @Test fun mailIsOnlyForAConfirmedAddress() {
        assertEquals(listOf("Grammarly"), cancelPlaces.filter { it.mail != null }.map { it.name })
        val mail = way("그래머리", BillingChannel.WEB) as CancelWay.Mail
        assertEquals("care@superhuman.com", mail.to)
        assertEquals("Cancel my Grammarly subscription", mail.subject)
        // 회사로 보내는 글이라 글자 전체를 본다. 금액이나 계정 이름은 적지 않는다.
        assertEquals("Hello. Please cancel my Grammarly subscription and stop all future charges.\nAccount email: ", mail.body)
        val paid = ledger.copy(expenses = listOf(Expense("g", "Grammarly", 19_000, 5, service = CUSTOM_SERVICE, label = "회사")))
        assertEquals("Hello. Please cancel my Grammarly subscription and stop all future charges.\nNext billing date: 2027-01-05\nAccount email: ",
            (cancelWay(cancelOffer(paid, today, "그래머리", "g", BillingChannel.WEB)) as CancelWay.Mail).body)
        assertTrue(way("그래머리", BillingChannel.GOOGLE_PLAY) is CancelWay.Open)
    }

    @Test fun theRequestIsShortAndAsksForNoNumbers() {
        val request = (way("한빛헬스장", BillingChannel.WEB) as CancelWay.Guide).request
        assertEquals("안녕하세요. 한빛헬스장 해지를 신청합니다. 더 결제되지 않게 처리해 주세요.\n다음 결제 예정일: 2026년 12월 31일\n가입한 이메일: ", request)
        assertTrue(listOf("계좌", "카드", "비밀번호").none { it in request })
        assertTrue("다음 결제" !in (way("배민클럽", BillingChannel.WEB) as CancelWay.Guide).request, "모르는 날짜는 적지 않는다")
    }

    @Test fun finishingLeavesARecordOrATask() {
        val due = LocalDate.of(2027, 1, 5).toEpochDay()
        assertEquals(Entry.Stop("netflix", BillingChannel.WEB, today.toEpochDay(), due), offer("넷플릭스", BillingChannel.WEB).record(today))
        assertNull(offer("왓챠", BillingChannel.WEB).record(today), "다음 결제일을 모르면 물어본다")
        // 해지 기록에 담을 수 없는 것은 확인할 일로 남긴다. 결제일을 모르면 한 달 뒤다.
        assertEquals(Entry.Task(null, "하루영어 결제가 멈췄는지 확인", LocalDate.of(2027, 1, 2).toEpochDay(), monthly = false), offer("하루영어", BillingChannel.GOOGLE_PLAY).record(today))
        assertEquals(LocalDate.of(2027, 1, 29).toEpochDay(), (offer("노션", BillingChannel.WEB).record(today) as Entry.Task).due)
        assertTrue(offer("넷플릭스", BillingChannel.GOOGLE_PLAY).record(today) is Entry.Task, "넷플릭스는 Google Play로 팔지 않는다")
        assertTrue(offer("넷플릭스", BillingChannel.UNKNOWN).record(today) is Entry.Task)
        val long = offer("이름이 서른 자에 가까운 아주 긴 이름의 구독 서비스입니다", BillingChannel.WEB).record(today) as Entry.Task
        assertTrue(assertNotNull(long.title).length <= 32)
    }

    @Test fun theRecordIsSavedAndTheSameOneIsNotSavedTwice() {
        var number = 0
        fun Ledger.save(entry: Entry?) = recording(listOf(assertNotNull(entry)), today.toEpochDay(), remind = true) { "id${number++}" }
        val stop = offer("넷플릭스", BillingChannel.WEB).record(today)
        val saved = ledger.save(stop)
        assertEquals("netflix", saved.records.single().serviceId)
        assertEquals("같은 서비스와 결제처에 같은 날짜로 남긴 해지 기록이 있어요.", assertFailsWith<LedgerProblem> { saved.save(stop) }.message)
        assertNull(cancelAsk(saved, today, "넷플릭스").cancel, "다시 묻지 않고 남긴 기록을 보여 준다")
        val tasks = ledger.save(offer("하루영어", BillingChannel.APPLE).record(today)).tasks
        assertEquals("하루영어 결제가 멈췄는지 확인", tasks.single().title)
    }

    /** 비서는 카드를 띄우기만 한다. */
    @Test fun theSecretaryCanOnlyShowTheCard() {
        assertEquals("netflix", assertNotNull(cancelAsk(ledger, today, "넷플릭스").cancel).chargeId)
        assertEquals("app", assertNotNull(cancelAsk(ledger, today, "", chargeId = "app").cancel).chargeId)
        assertEquals("wow", assertNotNull(cancelAsk(ledger, today, "쿠팡").cancel).serviceId)
        // 계정이 둘이면 다른 계정에서 남긴 기록을 이 계정의 것으로 보지 않는다.
        val two = Ledger(listOf(FollowUp("r", "netflix", BillingChannel.WEB, today.toEpochDay(), LocalDate.of(2027, 1, 5).toEpochDay(), remind = false)),
            ledger.expenses + Expense("family", "넷플릭스", 17_000, 20, service = "netflix", label = "가족"))
        assertEquals("family", cancelAsk(two, today, "넷플릭스", chargeId = "family").cancel?.chargeId)
        assertNull(cancelAsk(two, today, "넷플릭스", chargeId = "netflix").cancel, "이 계정은 이미 신청했다")
        val fixed = ledger.copy(expenses = listOf(Expense("notion", "노션", 12_000, 3, service = CUSTOM_SERVICE), Expense("insurance", "보험료", 90_000, 10, fixed = true),
            Expense("power", "전기요금", 40_000, 20, fixed = true)))
        assertEquals("notion", cancelAsk(fixed, today, "Notion").cancel?.chargeId)
        for (id in listOf("insurance", "power")) assertNull(cancelAsk(fixed, today, "", chargeId = id).cancel, id)
        assertNull(cancelAsk(ledger, today, " ", chargeId = "없는 번호").cancel, "이름이 없는 카드는 그릴 수 없다")
        val ended = cancelAsk(ledger, today, "바이브")
        assertTrue(ended.cancel == null && "끝나요" in ended.title)
    }

    @Test fun placesUseFixedHttpsAddressesAndCallThemselvesCorrectly() {
        assertEquals(cancelPlaces.size, cancelPlaces.map { it.name }.distinct().size)
        val names = cancelPlaces.flatMap { listOf(it.name) + it.aliases }.map { IntentModel.compactQuery(it) }
        assertEquals(names.size, names.distinct().size, "두 곳을 같은 말로 부르지 않는다")
        val catalog = IntentModel.serviceAliases.values.flatten()
        assertTrue(names.none { it in catalog }, "카탈로그의 서비스와 겹치지 않는다")
        for (place in cancelPlaces) {
            assertTrue(place.steps.isNotEmpty() && place.steps.none { "→" in it || "—" in it }, place.name)
            place.url?.let { url -> assertTrue(url.startsWith("https://") && url.none { it.isWhitespace() || it == '@' }, url) }
            assertEquals(place, cancelPlace(place.name))
        }
        // 단추의 말로 해지 화면과 안내를 가른다.
        val labels = cancelPlaces.filter { it.url != null }.map { it.label } + subscriptionServices.flatMap { it.routes }.filter { it.url != null }.map { it.linkLabel }
        assertTrue(labels.all { it.endsWith(" 열기") || it.endsWith(GUIDE_LABEL) }, labels.toString())
    }

    @Test fun aTypedAddressIsReadDownToTheSiteOnly() {
        for ((typed, site) in listOf("example.com" to "example.com", " https://www.Example.com/plans?id=1#a " to "www.example.com", "http://shop.example.co.kr/" to "shop.example.co.kr",
            "예시.한국" to "예시.한국", "example.com." to "example.com")) assertEquals(site, siteIn(typed), typed)
        for (typed in listOf("", "넷플릭스", "example", "a b.com", "user@example.com", "example.com:8080", "192.168.0.1", "javascript:alert(1)", "https://", "-a.com", "..com", "intent://x#Intent;end", "${"a".repeat(64)}.com"))
            assertNull(siteIn(typed), typed)
    }

    @Test fun onlyAnUnknownSubscriptionPaidDirectlyAsksForItsSite() {
        val unknown = CancelOffer("한빛웹툰", null, null, BillingChannel.WEB, emptyList(), null)
        assertTrue(unknown.lacksSite)
        val told = unknown.copy(site = "example.com")
        assertTrue(told.lacksSite)
        assertEquals("https://example.com/", (cancelWay(told) as CancelWay.Open).url)
        assertEquals("example.com 화면을 열어요. 마지막 버튼은 직접 눌러 주세요.", cancelWay(told).promise)
        for (channel in listOf(BillingChannel.GOOGLE_PLAY, BillingChannel.APPLE, BillingChannel.PARTNER, BillingChannel.UNKNOWN, null)) {
            assertFalse(told.copy(channel = channel).lacksSite, "$channel")
            assertFalse((cancelWay(told.copy(channel = channel)) as? CancelWay.Open)?.url == "https://example.com/", "$channel")
        }
        // 카탈로그에 있어도 해지 화면을 모르면 적은 사이트를 연다. 결제처를 바꾸면 그 결제처의 길로 간다.
        val naver = CancelOffer("네이버플러스 멤버십", "naverplus", null, BillingChannel.WEB, emptyList(), null)
        assertTrue(naver.lacksSite)
        assertEquals("https://naver.com/", (cancelWay(naver.copy(site = "naver.com")) as CancelWay.Open).url)
        assertTrue(naver.copy(site = "naver.com").lacksSite, "사이트를 바꿀 수 있다")
        for (channel in listOf(BillingChannel.GOOGLE_PLAY, BillingChannel.APPLE, BillingChannel.UNKNOWN))
            assertEquals(cancelWay(naver.copy(channel = channel)), cancelWay(naver.copy(channel = channel, site = "naver.com")), "$channel")
        // 앱이 아는 곳은 사용자가 적은 주소보다 확인한 주소를 연다.
        assertFalse(CancelOffer("넷플릭스", "netflix", null, BillingChannel.WEB, emptyList(), null).lacksSite)
    }
}
