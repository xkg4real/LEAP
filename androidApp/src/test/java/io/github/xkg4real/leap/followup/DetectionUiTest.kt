package io.github.xkg4real.leap.followup

import android.app.Application
import android.util.AtomicFile
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.DetectionState
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.automation.PaymentIntake
import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import io.github.xkg4real.leap.concept.ConceptModel
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.answer
import io.github.xkg4real.leap.concept.assertRow
import io.github.xkg4real.leap.concept.bottomTab
import io.github.xkg4real.leap.concept.fix
import io.github.xkg4real.leap.concept.saved
import io.github.xkg4real.leap.concept.tapTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DetectionUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val source = "com.kbcard.cxh.appcard"

    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        private fun clearFiles() {
            for (name in listOf("follow-ups.v1", "detection.v1")) {
                AtomicFile(File(context.noBackupFilesDir, name)).delete()
            }
        }

        override fun before() {
            clearFiles()
            TestKeys.register()
        }

        override fun after() {
            try { clearFiles() } finally { TestKeys.unregister() }
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private fun await(matcher: SemanticsMatcher) {
        rule.waitUntil(6_000) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun tap(label: String) {
        val matcher = hasText(label) and hasClickAction()
        await(matcher)
        val node = rule.onAllNodes(matcher).onFirst()
        if (!node.isDisplayed()) node.performScrollTo()
        node.assertIsEnabled().performClick()
        rule.waitForIdle()
    }

    /** 꺼진 감지를 켜는 단추. 켜져 있거나 멈추지 못했을 때는 없다. */
    private val turnOn = hasText("결제 감지 켜기") and hasClickAction()

    // The journal reaches the screen asynchronously. Wait for it instead of assuming it has arrived.
    private fun openComparison() {
        rule.waitUntil(6_000) { runCatching { findInFeed("지난달과 비교") }.isSuccess }
        tap("지난달과 비교")
    }

    private fun findInFeed(label: String) {
        rule.onNodeWithTag("detection-feed").performScrollToNode(hasText(label))
        rule.waitForIdle()
    }

    private fun receipt(at: ZonedDateTime, amount: String) = RawNotification(
        platform = Platform.ANDROID, sourceApp = source, postedAtEpochMillis = at.toInstant().toEpochMilli(),
        text = "넷플릭스 ${amount}원 승인", key = "test-${at.toEpochSecond()}",
    )

    // Use the real intake while the feed is on screen, without granting system notification access.
    private fun receivePriceIncrease() {
        receive()
        await(hasText("정기지출 등록") and hasClickAction())
        assertEquals(2, DetectionStore.read(context).payments.size)
        assertTrue(FollowUpStore.read(context).expenses.isEmpty())
    }

    private fun receive() {
        tap("결제 자동 감지")
        await(hasText("감지 설정") and hasClickAction())
        DetectionStore.update(context) { it.copy(enabled = true, sources = setOf(source)) }
        val latest = ZonedDateTime.now().minusMinutes(1)
        assertTrue(PaymentIntake.accept(context, receipt(latest.minusDays(30), "13,500")))
        assertTrue(PaymentIntake.accept(context, receipt(latest, "15,000")))
        rule.waitForIdle()
    }

    @Test fun aSingleReceiptShowsTheStoreChannelAndReportingAppWithoutRecurrence() {
        tap("결제 자동 감지")
        await(hasText("감지 설정") and hasClickAction())
        DetectionStore.update(context) { it.copy(enabled = true, sources = setOf(source), includeShops = true) }
        val raw = receipt(ZonedDateTime.now().minusMinutes(1), "4,500")
            .copy(text = "네이버페이 4,500원 승인\n가맹점: 새봄카페 강남점")
        assertTrue(PaymentIntake.accept(context, raw))
        await(hasText("최근 결제 알림"))
        findInFeed("새봄카페 강남점")
        rule.onNodeWithText("결제 경로 · 네이버페이   /   알림 · KB Pay").assertExists()
        rule.onNodeWithText("정기결제로 보여요").assertDoesNotExist()
    }

    private fun shops(vararg texts: String) {
        tap("결제 자동 감지")
        await(hasText("감지 설정") and hasClickAction())
        DetectionStore.update(context) { it.copy(enabled = true, sources = setOf(source, "com.shcard.smartpay"), includeShops = true) }
        val now = ZonedDateTime.now()
        texts.forEachIndexed { i, text ->
            val raw = receipt(now.minusMinutes(texts.size - i.toLong()), "1").copy(text = text)
            assertTrue(text, PaymentIntake.accept(context, raw))
        }
        await(hasText("최근 결제 알림"))
    }

    /** 결제 알림은 하나마다 카드가 아니라 카드 한 장의 줄이다. 최근 알림과 찾은 내역이 같은 줄을 쓴다. */
    @Test fun recentReceiptsShareOneCard() {
        shops("가맹점: 새봄카페 4,500원 승인", "가맹점: 새봄마트 30,000원 승인", "넷플릭스 13,500원 승인")
        findInFeed("결제 내역 찾기")
        tap("결제 내역 찾기")
        await(hasText("결제 3건 · 48,000원"))
        rule.onNodeWithTag("receipt-search").performScrollToNode(hasText("새봄카페"))
        val line = SemanticsMatcher("결제 한 줄") { node ->
            node.config.getOrNull(SemanticsProperties.TestTag)?.let { it.startsWith("receipt-") && it != "receipt-search" } == true
        }
        val rows = rule.onAllNodes(hasClickAction() and hasAnyAncestor(line)).fetchSemanticsNodes().map { it.boundsInRoot }.sortedBy { it.top }
        assertEquals(3, rows.size)
        // 줄 사이에 카드가 끊기는 틈이 없다.
        for ((above, below) in rows.zipWithNext()) assertTrue("$above $below", below.top - above.bottom < 4f)
    }

    private fun search(tag: String, text: String) {
        rule.onNodeWithTag("receipt-search").performScrollToNode(hasTestTag(tag))
        rule.onNodeWithTag(tag).performTextReplacement(text)
        rule.waitForIdle()
    }

    @Test fun receiptsAreFoundByNameAndAmountWithRefundsRemoved() {
        shops("가맹점: 새봄카페 4,500원 승인", "가맹점: 새봄마트 30,000원 승인", "가맹점: 새봄마트 5,000원 부분취소", "넷플릭스 13,500원 승인",
            "ChatGPT USD 20.00 승인")
        findInFeed("결제 내역 찾기")
        tap("결제 내역 찾기")
        await(hasText("결제 4건 · 43,000원 + USD 20.00"))
        search("receipt-name", "새봄")
        await(hasText("결제 2건 · 29,500원"))
        search("receipt-min", "10000")
        await(hasText("결제 1건 · 25,000원"))
        rule.onNodeWithText("금액 조건을 넣으면 외화 결제는 나오지 않아요.").assertExists()
        tap("조건 지우기")
        tap("구독")
        await(hasText("결제 2건 · 13,500원 + USD 20.00"))
        search("receipt-name", "없는가게")
        await(hasText("조건에 맞는 결제 알림이 없어요"))
    }

    @Test fun aReceiptOpensItsDetailAndCanBecomeARegularPayment() {
        shops("가맹점: 한빛헬스장 55,000원 승인")
        findInFeed("한빛헬스장")
        tap("한빛헬스장")
        for (text in listOf("받은 시각", "알림을 보낸 앱", "KB Pay", "승인")) rule.onNodeWithText(text).assertExists()
        // 등록한 항목이 없으면 연결할 곳도 없다.
        rule.onNodeWithText("이미 등록한 항목에 연결").assertDoesNotExist()
        tap("KB Pay 열기")
        await(hasText("앱을 열 수 없어요.", substring = true))
        tap("정기지출로 등록")
        rule.assertRow("이름", "한빛헬스장")
        rule.assertRow("금액", "55,000원")
        tap("지출 저장")
        await(hasText("등록한 항목"))
        val saved = FollowUpStore.read(context).expenses.single()
        assertEquals(Triple("한빛헬스장", 55_000L, "한빛헬스장"), Triple(saved.name, saved.amount, saved.merchant))
        rule.onNodeWithText("정기지출로 등록").assertDoesNotExist()
    }

    @Test fun aLinkedShopNameIsCountedAsTheRegisteredItemUntilItIsUnlinked() {
        val model = ViewModelProvider(rule.activity)[ConceptModel::class.java]
        rule.runOnIdle { model.saveExpense(Expense("tving", "티빙", 13_900, 20)) {} }
        rule.saved(model)
        shops("가맹점: 씨제이이엔엠 13,900원 승인", "가맹점: 새봄카페 4,500원 승인")
        findInFeed("씨제이이엔엠")
        tap("씨제이이엔엠")
        tap("이미 등록한 항목에 연결")
        tap("티빙")
        rule.waitUntil(6_000) { FollowUpStore.read(context).expenses.single().aliases == setOf("씨제이이엔엠") }
        await(hasText("알림에 적힌 이름"))
        rule.runOnIdle { assertEquals(listOf("tving", "shop"), model.payments.map { it.merchantId }) }
        tap("티빙")
        rule.onNodeWithText("알림에 이 이름으로 오는 결제를 티빙 결제로 봐요.").assertExists()
        rule.onNodeWithContentDescription("씨제이이엔엠 연결 해제").performScrollTo().performClick()
        tap("수정 저장")
        rule.waitUntil(6_000) { FollowUpStore.read(context).expenses.single().aliases.isEmpty() }
        rule.saved(model)
        rule.runOnIdle { assertEquals(listOf("shop", "shop"), model.payments.map { it.merchantId }) }
    }

    @Test fun aSubscriptionIncludedInAnotherBillIsReportedWhenItIsCharged() {
        val model = ViewModelProvider(rule.activity)[ConceptModel::class.java]
        rule.runOnIdle { model.saveExpense(Expense("netflix", "넷플릭스", 0, 1)) {} }
        rule.saved(model)
        // 파일이 바뀐 뒤에 화면이 바뀐다. 그 사이에 누르면 자리가 옮겨져 빗나간다.
        rule.waitUntil(6_000) { rule.runOnIdle { model.state.expenses.size == 1 } }
        shops("넷플릭스 13,500원 승인")
        await(hasText("따로 결제 의심"))
        tap("등록 금액 검토")
        rule.assertRow("금액", "13,500원")
        tap("수정 저장")
        rule.waitUntil(6_000) { FollowUpStore.read(context).expenses.single().amount == 13_500L }
        rule.onNodeWithText("따로 결제 의심").assertDoesNotExist()
    }

    @Test fun aSmallRiseIsARecurringCandidateWithTheDifference() {
        tap("결제 자동 감지")
        await(hasText("감지 설정") and hasClickAction())
        DetectionStore.update(context) { it.copy(enabled = true, sources = setOf(source)) }
        val latest = ZonedDateTime.now().minusMinutes(1)
        assertTrue(PaymentIntake.accept(context, receipt(latest.minusDays(30), "13,500")))
        assertTrue(PaymentIntake.accept(context, receipt(latest, "13,900")))
        await(hasText("정기결제로 보여요"))
        rule.onNodeWithText("직전 13,500원보다 400원 많아요.", substring = true).assertExists()
        rule.onNodeWithText("가격 인상 의심").assertDoesNotExist()
    }

    @Test fun unreadPaymentsAreShownAsCountsEvenBeforeAnyPaymentIsRead() {
        tap("결제 자동 감지")
        await(hasText("감지 설정") and hasClickAction())
        DetectionStore.update(context) { it.copy(enabled = true, sources = setOf(source)) }
        val raw = receipt(ZonedDateTime.now().minusMinutes(1), "0").copy(text = "ChatGPT USD 20 승인 28,900원")
        assertFalse(PaymentIntake.accept(context, raw))
        await(hasText("이번 달 읽지 못한 결제 알림 1건"))
        rule.onNode(hasText("외화 금액이 불분명") and hasText("1건")).assertExists()
        rule.onNodeWithText("못 읽음 1건").assertDoesNotExist()
        findInFeed("앱별로 보기")
        tap("앱별로 보기")
        rule.onNodeWithText("못 읽음 1건").assertExists()
        rule.onNodeWithText("읽은 결제 0건").assertExists()
        findInFeed("접기")
        tap("접기")
        rule.onNodeWithText("못 읽음 1건").assertDoesNotExist()
    }

    @Test fun aLateApprovalKeepsTheOriginalResultUntilTheUserChecksAgain() {
        tap("결제 자동 감지")
        val checked = ZonedDateTime.now().minusMinutes(10)
        val day = checked.toLocalDate().toEpochDay()
        val record = FollowUp("late", "netflix", BillingChannel.WEB, day - 7, day, false)
            .recordResult(Outcome.NO_CHARGE, day, checked.toInstant().toEpochMilli())
        rule.runOnIdle { assertTrue(ViewModelProvider(rule.activity)[ConceptModel::class.java].save(record)) }
        rule.waitUntil(6_000) { FollowUpStore.load(context) == listOf(record) }
        DetectionStore.update(context) { it.copy(enabled = true, sources = setOf(source)) }
        val late = receipt(checked.plusMinutes(5), "13,500")
        assertTrue(PaymentIntake.accept(context, late))
        await(hasText("해지 기록 확인"))
        rule.onNodeWithContentDescription("뒤로").performClick()
        await(hasText("확인 뒤 13,500원 승인 알림"))
        rule.onNodeWithText("해지 기록 확인을 마쳤어요").assertDoesNotExist()
        tap("대조하기")
        tap("해지 기록 확인")
        await(hasText("확인 후 승인 알림이 왔어요"))
        assertEquals(Ledger(listOf(record), emptyList()), FollowUpStore.read(context))
        tap("다시 확인해도 청구가 없어요")
        await(hasText("명세서 확인을 마쳤어요"))
        val updated = FollowUpStore.load(context).single()
        assertEquals(record.copy(checkedAtMillis = updated.checkedAtMillis, checkedDay = updated.checkedDay), updated)
        assertTrue(requireNotNull(updated.checkedAtMillis) > late.postedAtEpochMillis)
        rule.onNodeWithText("확인 후 승인 알림이 왔어요").assertDoesNotExist()
    }

    @Test fun walkthroughRunsAllFourDetectionsWithoutGrantingAccessOrSaving() {
        tap("결제 자동 감지")
        tap("예시 알림으로 체험하기")
        await(hasText("확인할 결제가 4건 있어요"))
        for (label in listOf("해지 후 재청구 의심", "중복 결제 의심", "가격 인상 의심", "정기결제로 보여요")) {
            findInFeed(label)
            rule.onNodeWithText(label).assertIsDisplayed()
        }
        findInFeed("승인 시각 비교")
        tap("승인 시각 비교")
        rule.onAllNodesWithText("알림 수신").assertCountEquals(2)
        findInFeed("해지 기록 확인")
        tap("해지 기록 확인")
        await(hasText("명세서 확인 필요"))
        rule.onNodeWithContentDescription("뒤로").performClick()
        findInFeed("해지 후 재청구 의심")
        rule.onNodeWithContentDescription("ChatGPT 해지 후 재청구 의심 숨기기").performClick()
        rule.onNodeWithTag("detection-feed").performScrollToIndex(0)
        await(hasText("확인할 결제가 3건 있어요"))
        tap("숨긴 항목 다시 보기")
        await(hasText("확인할 결제가 4건 있어요"))
        findInFeed("정기지출 등록")
        tap("정기지출 등록")
        tap("지출 저장")
        rule.onNodeWithTag("detection-feed").performScrollToIndex(0)
        await(hasText("확인할 결제가 3건 있어요"))
        findInFeed("내 기록으로 돌아가기")
        tap("내 기록으로 돌아가기")
        await(hasText("정기지출 추가"))
        assertEquals(DetectionState(), DetectionStore.read(context))
        assertTrue(FollowUpStore.read(context).expenses.isEmpty())
    }

    @Test fun liveHomeHasFiveTabsAndExampleJoinsTheMatchingApprovalToTheDueReview() {
        await(hasText("정기지출 추가"))
        for (label in listOf("오늘", "공간", "LEAP AI", "목표", "내 정보")) {
            rule.onNode(bottomTab(label)).assertIsDisplayed()
        }
        rule.onNode(bottomTab("오늘")).assertIsSelected()
        rule.onNodeWithText("혜택").assertDoesNotExist()
        rule.tapTab("내 정보")
        tap("혜택")
        await(hasText("혜택 안내를 준비하고 있어요"))
        rule.onNodeWithContentDescription("뒤로").performClick()
        tap("결제 자동 감지")
        tap("예시 알림으로 체험하기")
        await(hasText("확인할 결제가 4건 있어요"))
        rule.onNodeWithContentDescription("뒤로").performClick()
        await(hasText("예시 알림 · 확인할 다른 결제 3건"))
        rule.onNodeWithContentDescription("알림").assert(SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "새 알림 있음"))
        tap("대조하기")
        await(hasText("해지 기록 확인"))
        rule.onNodeWithText("중복 결제 의심").assertDoesNotExist()
        tap("해지 기록 확인")
        await(hasText("명세서 확인 필요"))
    }

    @Test fun sourceOptInCanBeRevokedWithoutGrantingSystemAccess() {
        tap("결제 자동 감지")
        tap("감지 설정")
        tap("KB Pay")
        await(hasText("선택한 앱 1개", substring = true))
        tap("결제 감지 켜기")
        tap("동의하고 계속")
        await(hasText("알림 접근 설정 열기"))
        rule.onNodeWithText("알림 접근을 기다리고 있어요").assertExists()
        rule.onNode(hasText("결제 자동 감지") and isToggleable()).assertDoesNotExist()
        assertTrue(DetectionStore.read(context).enabled)
        tap("KB Pay")
        await(hasText("먼저 아래에서", substring = true))
        assertEquals(DetectionState(), DetectionStore.read(context))
    }

    @Test fun aFailedStopNeverShowsAnOffSwitchAndRetryReallyStopsCollection() {
        tap("결제 자동 감지")
        tap("감지 설정")
        tap("KB Pay")
        await(hasText("선택한 앱 1개", substring = true))
        tap("결제 감지 켜기")
        tap("동의하고 계속")
        await(hasText("감지 요청 취소"))
        val blocked = File(context.noBackupFilesDir, "detection.v1.new")
        val child = File(blocked, "block")
        check(blocked.mkdir() && child.createNewFile())
        try {
            tap("감지 요청 취소")
            await(hasText("중지하지 못했어요", substring = true))
            rule.onNodeWithText("알림 접근 설정 열기").assertExists()
            rule.onNode(hasText("결제 자동 감지") and isToggleable()).assertDoesNotExist()
            rule.onNode(turnOn).assertDoesNotExist()
            assertTrue(DetectionStore.read(context).enabled)
            assertFalse(PaymentIntake.accept(context, source) { error("Unexpected read") })
        } finally {
            check(child.delete() && blocked.delete())
        }
        tap("다시 시도")
        await(turnOn)
        rule.onNode(hasText("결제 자동 감지") and isToggleable()).assertDoesNotExist()
        assertFalse(DetectionStore.read(context).enabled)
    }

    @Test fun detectionStartsOffAndIgnoresReceipts() {
        rule.tapTab("내 정보")
        tap("결제 자동 감지")
        tap("감지 설정")
        // 꺼져 있을 때는 스위치 대신 켜는 단추가 있다. 고른 앱이 없으면 아직 누를 수 없다.
        rule.onNode(hasText("결제 자동 감지") and isToggleable()).assertDoesNotExist()
        rule.onNode(turnOn).assertIsDisplayed().assertIsNotEnabled()
        assertFalse(PaymentIntake.accept(context, receipt(ZonedDateTime.now().minusMinutes(1), "15,000")))
        assertEquals(DetectionState(), DetectionStore.read(context))
    }

    @Test fun assistantExplainsTheIncreaseAndLinksToTheFeedWithoutRegisteringIt() {
        receivePriceIncrease()
        rule.onNodeWithContentDescription("뒤로").performClick()
        await(hasText("정기지출 추가"))
        rule.onNodeWithText("이번 달 정기지출").assertDoesNotExist()
        tap("AI에게 묻기")
        tap("지출을 줄이려면?")
        await(hasText("절약을 위해 먼저 확인할 항목"))
        rule.onNode(hasText("넷플릭스 15,000원", substring = true) and
            hasText("1,500원", substring = true)).assertExists()
        rule.onNodeWithText("이전에 저장한 알림만", substring = true).assertExists()
        tap("넷플릭스 가격 인상 확인하기")
        await(hasText("모든 감지 내역 보기"))
        await(hasText("정기지출 등록") and hasClickAction())
        rule.onNodeWithText("13,500원", substring = true).assertExists()
        tap("숨기기")
        await(hasText("확인할 항목이 변경됐어요"))
        tap("모든 감지 내역 보기")
        await(hasText("숨긴 항목 다시 보기"))
        assertTrue(FollowUpStore.read(context).expenses.isEmpty())
    }

    @Test fun aDollarSubscriptionIsRegisteredInDollars() {
        tap("결제 자동 감지")
        await(hasText("감지 설정") and hasClickAction())
        DetectionStore.update(context) { it.copy(enabled = true, sources = setOf(source)) }
        val latest = ZonedDateTime.now().minusMinutes(1)
        for (at in listOf(latest.minusDays(30), latest)) {
            assertTrue(PaymentIntake.accept(context, receipt(at, "0").copy(text = "[해외승인] OPENAI *CHATGPT USD 20.00")))
        }
        await(hasText("정기지출 등록") and hasClickAction())
        tap("정기지출 등록")
        rule.assertRow("금액", "USD 20.00")
        tap("지출 저장")
        await(hasText("감지 설정") and hasClickAction())
        val saved = FollowUpStore.read(context).expenses.single()
        assertEquals("chatgpt" to Currency.USD, saved.id to saved.currency)
        assertEquals(2_000L, saved.amount)
        rule.onNodeWithText("정기결제로 보여요").assertDoesNotExist()
    }

    @Test fun anUnlistedShopChargedEveryMonthCanBeRegisteredUnderAnotherName() {
        tap("결제 자동 감지")
        await(hasText("감지 설정") and hasClickAction())
        DetectionStore.update(context) { it.copy(enabled = true, sources = setOf(source), includeShops = true) }
        // The same calendar date in three consecutive months, ending today or in the last few days.
        val latest = ZonedDateTime.now().minusMinutes(1).let { if (it.dayOfMonth > 28) it.withDayOfMonth(28) else it }
        fun gym(at: ZonedDateTime) = receipt(at, "0").copy(text = "승인 55,000원\n가맹점: 한빛피트니스")
        for (back in listOf(2L, 1L)) assertTrue(PaymentIntake.accept(context, gym(latest.minusMonths(back))))
        rule.waitForIdle()
        rule.onNodeWithText("정기결제로 보여요").assertDoesNotExist()
        assertTrue(PaymentIntake.accept(context, gym(latest)))
        await(hasText("정기결제로 보여요"))
        rule.onNodeWithText("우연히 반복된 구매일 수도 있으니", substring = true).assertExists()
        tap("정기지출 등록")
        rule.assertRow("이름", "한빛피트니스")
        rule.assertRow("금액", "55,000원")
        rule.fix("이름", "expenseName", "헬스장")
        tap("지출 저장")
        await(hasText("감지 설정") and hasClickAction())
        val saved = FollowUpStore.read(context).expenses.single()
        assertEquals("헬스장" to "한빛피트니스", saved.title to saved.merchant)
        rule.waitUntil(6_000) { rule.onAllNodesWithText("정기결제로 보여요").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun comparisonScreenShowsBothMonthsAndWhatIsMissing() {
        tap("결제 자동 감지")
        await(hasText("감지 설정") and hasClickAction())
        DetectionStore.update(context) { it.copy(enabled = true, sources = setOf(source)) }
        val now = ZonedDateTime.now().minusMinutes(1)
        assertTrue(PaymentIntake.accept(context, receipt(now.minusMonths(1).withDayOfMonth(1), "13,500")))
        assertTrue(PaymentIntake.accept(context, receipt(now, "17,000")))
        assertFalse(PaymentIntake.accept(context, receipt(now, "0").copy(text = "넷플릭스 승인 1만 3,500원", key = "unread")))
        openComparison()
        await(hasText("지난달 같은 기간보다\n3,500원 늘었어요"))
        rule.onNodeWithText("분류별 비교").assertExists()
        rule.onNodeWithText("지난달 13,500원 · 3,500원 늘었어요").assertExists()
        rule.onNodeWithText("일반 결제는 기록하지 않고 있어요.", substring = true).assertExists()
        rule.onNodeWithText("알림이 오지 않은 결제와 읽지 못한 1건은 들어 있지 않아요.", substring = true).assertExists()
        assertTrue(FollowUpStore.read(context).expenses.isEmpty())
    }

    @Test fun anUnreadableJournalIsNotShownAsNoSpending() {
        tap("결제 자동 감지")
        await(hasText("감지 설정") and hasClickAction())
        DetectionStore.update(context) { it.copy(enabled = true, sources = setOf(source)) }
        assertTrue(PaymentIntake.accept(context, receipt(ZonedDateTime.now().minusMinutes(1), "17,000")))
        openComparison()
        await(hasText("지난달 기록이 쌓이면\n비교할 수 있어요"))
        rule.onNodeWithText("알림이 오지 않은 결제는 들어 있지 않아요.", substring = true).assertExists()
        val file = File(context.noBackupFilesDir, "detection.v1")
        file.writeBytes(file.readBytes().also { it[it.lastIndex] = it.last().inc() })
        rule.runOnIdle { ViewModelProvider(rule.activity)[ConceptModel::class.java].detection.reload() }
        await(hasText("감지 기록을 확인하지 못했어요"))
        rule.onNodeWithText("비교할 결제 알림이 없어요").assertDoesNotExist()
    }

    @Test fun aDetectedChargeCanUpdateTheRegisteredAccountOrBecomeAnotherOne() {
        FollowUpStore.write(context, Ledger(emptyList(), listOf(Expense("netflix", "넷플릭스", 9_500, 3))))
        rule.runOnIdle { ViewModelProvider(rule.activity)[ConceptModel::class.java].load() }
        await(hasText("이번 달 정기지출"))
        receive()
        tap("등록 금액 검토")
        rule.onNodeWithText("이렇게 고칠까요?").assertExists()
        rule.onNodeWithText("수정 저장").assertExists()
        tap("다른 계정의 결제예요")
        // 빠진 것은 계정 이름 하나다. 그것만 묻고 확인 화면으로 간다.
        rule.onNodeWithText("어느 계정의 결제인가요?").assertExists()
        rule.assertRow("금액", "15,000원")
        rule.onNode(hasText("다음") and hasClickAction()).assertIsNotEnabled()
        rule.answer("expenseLabel", "부모님")
        rule.onNodeWithText("이대로 저장할까요?").assertExists()
        tap("지출 저장")
        await(hasText("감지 설정") and hasClickAction())
        assertEquals(setOf("넷플릭스" to 9_500L, "넷플릭스 · 부모님" to 15_000L),
            FollowUpStore.read(context).expenses.map { it.title to it.amount }.toSet())
        rule.onNodeWithText("가격 인상 의심").assertDoesNotExist()
    }

    @Test fun onlyConfirmedExpenseCountsAndClearingDetectionKeepsIt() {
        receivePriceIncrease()
        tap("정기지출 등록")
        rule.assertRow("금액", "15,000원")
        assertTrue(FollowUpStore.read(context).expenses.isEmpty())
        tap("지출 저장")
        await(hasText("감지 설정") and hasClickAction())
        val saved = FollowUpStore.read(context)
        assertEquals("netflix", saved.expenses.single().id)
        assertEquals(15_000, saved.expenses.single().amount)
        rule.onNodeWithContentDescription("뒤로").performClick()
        await(hasText("이번 달 정기지출"))
        rule.onNodeWithContentDescription("15,000원").assertExists()

        tap("결제 자동 감지")
        tap("감지 설정")
        tap("감지 내역 삭제")
        tap("삭제")
        rule.waitUntil(6_000) { DetectionStore.read(context) == DetectionState() }
        assertEquals(saved, FollowUpStore.read(context))
    }

    private fun openSettings() {
        tap("결제 자동 감지")
        tap("감지 설정")
        tap("KB Pay")
        await(hasText("선택한 앱 1개", substring = true))
    }

    @Test fun nothingIsReadUntilTheUserAgreesOnASeparateScreen() {
        openSettings()
        for (leave in listOf<() -> Unit>(
            { rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() } },
            { rule.onNodeWithContentDescription("뒤로").performClick() },
            { tap("동의하지 않기") },
        )) {
            tap("결제 감지 켜기")
            await(hasText("결제 알림을\n읽어도 될까요?"))
            rule.onNodeWithText("정기결제, 가격 인상과 중복 결제를 찾기 위해", substring = true).assertExists()
            rule.onNodeWithText("LEAP을 닫아 두어도", substring = true).assertExists()
            rule.onNodeWithText("결제 알림 · KB Pay").assertExists()
            rule.onNodeWithText("저희도 결제 내역을 볼 수 없어요.", substring = true).assertExists()
            // 고르지 않은 정보를 함께 읽는다고 말하지 않는다.
            rule.onNodeWithText("가맹점명", substring = true).assertDoesNotExist()
            rule.onNodeWithText("입출금", substring = true).assertDoesNotExist()
            leave()
            await(turnOn)
            rule.onNode(hasText("결제 자동 감지") and isToggleable()).assertDoesNotExist()
            assertFalse(DetectionStore.read(context).enabled)
            assertFalse(PaymentIntake.accept(context, receipt(ZonedDateTime.now().minusMinutes(1), "15,000")))
        }
        assertNull(shadowOf(rule.activity).nextStartedActivity)
        tap("결제 감지 켜기")
        tap("동의하고 계속")
        await(hasText("감지 요청 취소"))
        assertTrue(DetectionStore.read(context).enabled)
        // 동의한 직후 Android의 알림 접근 화면으로 이어진다.
        assertTrue(shadowOf(rule.activity).nextStartedActivity.action.orEmpty().contains("NOTIFICATION_LISTENER"))
    }

    @Test fun readingANewKindOfDataWhileOnAsksAgain() {
        openSettings()
        tap("결제 감지 켜기")
        tap("동의하고 계속")
        await(hasText("감지 요청 취소"))
        tap("일반 결제처도 기록")
        await(hasText("가맹점명도\n저장할까요?"))
        rule.onNodeWithText("병원처럼", substring = true).assertExists()
        tap("동의하지 않기")
        await(hasText("감지 요청 취소"))
        assertFalse(DetectionStore.read(context).includeShops)
        tap("일반 결제처도 기록")
        tap("동의하고 계속")
        rule.waitUntil(6_000) { DetectionStore.read(context).includeShops }
        // 저장한 뒤 화면이 바뀔 때까지 기다린다. 그 전에 누르면 이전 상태의 스위치를 누르게 된다.
        await(hasText("일반 결제처도 기록") and isToggleable() and isOn())
        // 이미 동의한 종류에 앱만 더하거나 범위를 줄일 때는 묻지 않는다.
        tap("페이북")
        rule.waitUntil(6_000) { DetectionStore.read(context).sources.size == 2 }
        await(hasText("페이북") and isToggleable() and isOn())
        tap("일반 결제처도 기록")
        rule.waitUntil(6_000) { !DetectionStore.read(context).includeShops }
        rule.onNodeWithText("동의하고 계속").assertDoesNotExist()
        await(hasText("은행 입출금 알림"))
        tap("은행 입출금 알림")
        tap("KB스타뱅킹")
        await(hasText("입출금 알림을\n읽어도 될까요?"))
        rule.onNodeWithText("저희도 결제와 입출금 내역을 볼 수 없어요.", substring = true).assertExists()
        assertTrue(DetectionStore.read(context).bankApps.isEmpty())
        tap("동의하고 계속")
        rule.waitUntil(6_000) { DetectionStore.read(context).bankApps == setOf("com.kbstar.kbbank") }
        assertTrue(DetectionStore.read(context).enabled)
    }

    @Test fun shopsChosenBeforeTurningOnArePartOfTheConsent() {
        openSettings()
        tap("일반 결제처도 기록")
        rule.waitUntil(6_000) { DetectionStore.read(context).includeShops }
        await(hasText("일반 결제처도 기록") and isToggleable() and isOn())
        tap("결제 감지 켜기")
        await(hasText("결제 알림을\n읽어도 될까요?"))
        rule.onNodeWithText("목록에 없는 결제처의 가맹점명도 저장해요.", substring = true).assertExists()
    }

    @Test fun thePolicyOpensFromTheConsentScreenAndFromPrivacy() {
        openSettings()
        tap("결제 감지 켜기")
        tap("개인정보 처리방침 보기")
        await(hasText("LEAP 개인정보 처리방침 (Privacy Policy)"))
        rule.onNodeWithText("3. 알림을 읽는 방법").assertExists()
        rule.onNodeWithText("**", substring = true).assertDoesNotExist()
        rule.onNodeWithContentDescription("뒤로").performClick()
        await(hasText("동의하고 계속"))
        assertFalse(DetectionStore.read(context).enabled)
        for (i in 1..3) rule.onNodeWithContentDescription("뒤로").performClick().also { rule.waitForIdle() }
        rule.tapTab("내 정보")
        tap("개인정보 보호")
        tap("개인정보 처리방침")
        await(hasText("LEAP 개인정보 처리방침 (Privacy Policy)"))
    }
}
