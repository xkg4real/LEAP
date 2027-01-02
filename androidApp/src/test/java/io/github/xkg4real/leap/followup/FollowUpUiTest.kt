package io.github.xkg4real.leap.followup

import android.Manifest
import androidx.lifecycle.Lifecycle
import io.github.xkg4real.leap.automation.Currency
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.util.AtomicFile
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.xkg4real.leap.BuildConfig
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.concept.ConceptModel
import io.github.xkg4real.leap.concept.DisplayMode
import io.github.xkg4real.leap.concept.answer
import io.github.xkg4real.leap.concept.assertRow
import io.github.xkg4real.leap.concept.bottomTab
import io.github.xkg4real.leap.concept.fix
import io.github.xkg4real.leap.concept.pickDate
import io.github.xkg4real.leap.concept.pickDay
import io.github.xkg4real.leap.concept.save
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.concept.uncover
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.fullDate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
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
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FollowUpUiTest {
    // The Compose rule launches the activity before @Before. Install the test provider first,
    // and scope the encrypted file to the same lifetime as its key in the Robolectric sandbox.
    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        private fun clearTestFile() {
            val context = RuntimeEnvironment.getApplication()
            AtomicFile(File(context.noBackupFilesDir, "follow-ups.v1")).delete()
        }

        override fun before() {
            clearTestFile()
            TestKeys.register()
        }

        override fun after() {
            try { clearTestFile() } finally { TestKeys.unregister() }
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    @Before fun waitForEmptyHome() {
        await("정기지출 추가")
        rule.onNodeWithText("ChatGPT").assertExists()
        rule.onNodeWithContentDescription("96,000원").assertDoesNotExist()
        rule.onNodeWithText("새로 발견한 정기결제").assertDoesNotExist()
        rule.onNodeWithText("12.20 · 예시").assertDoesNotExist()
    }

    private fun tap(label: String) {
        val node = rule.onNode(hasText(label) and hasClickAction())
        if (!node.isDisplayed()) node.performScrollTo()
        rule.uncover(node)
        node.assertIsEnabled().performClick()
        rule.waitForIdle()
    }

    private fun back() {
        rule.onNodeWithContentDescription("뒤로").performClick()
        rule.waitForIdle()
    }

    private fun await(label: String) {
        rule.waitUntil(6_000) {
            rule.onAllNodesWithText(label, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
    }

    private fun ledger() = FollowUpStore.read(RuntimeEnvironment.getApplication())

    private fun saveDueToday(remind: Boolean = false) {
        tap("ChatGPT")
        tap("Google Play")
        tap("해지 신청 기록하기")
        tap("다음")
        rule.pickDate(LocalDate.now())
        tap(if (remind) "알림 받기" else "건너뛰기")
        tap("기록 저장")
        await("명세서 확인 필요")
    }

    private fun ask(question: String) {
        rule.onNodeWithTag("assistant-input").performTextInput(question)
        rule.onNodeWithContentDescription("보내기").performClick()
    }

    @Test
    @Config(application = Application::class)
    fun assistantOpensCancellationGuideWithoutCreatingARecord() {
        tap("AI에게 묻기")
        rule.onNodeWithText("내 기록 · 기기에서만 처리").assertExists()
        rule.onNodeWithText("해지했는데 또 결제됐어").assertExists()
        rule.onNodeWithText("다음 결제는 언제야?").assertDoesNotExist()
        rule.onNodeWithText("지출을 줄이려면?").assertDoesNotExist()
        rule.onNodeWithText("이번 달 정기지출 얼마야?").assertDoesNotExist()
        rule.onNodeWithTag("greeting").assertIsDisplayed()
        ask("이번 달 정기지출 얼마야?")
        await("등록한 정기지출이 없어요")
        rule.onNodeWithText("96,000원", substring = true).assertDoesNotExist()
        rule.onNodeWithContentDescription("대화 지우기").performClick()
        rule.onNodeWithText("등록한 정기지출이 없어요").assertDoesNotExist()
        ask("이번 달 정기지출 얼마야?")
        await("정기지출 추가하기")
        tap("정기지출 추가하기")
        await("무엇을 내고 있나요?")
        back()
        await("등록한 정기지출이 없어요")

        ask("넷플릭스 해지 방법 알려줘")
        await("해지 방법 보기")
        tap("해지 방법 보기")
        rule.onNodeWithText("넷플릭스 영수증", substring = true).assertExists()
        tap("잘 모르겠어요")
        rule.onNodeWithText("결제처 찾기").assertExists()
        rule.onNodeWithText("해지 신청 기록하기").assertDoesNotExist()
        assertTrue(ledger().records.isEmpty())
    }

    @Test fun inquiryScheduleCanBeDismissedOrRestartedWithoutResolving() {
        saveDueToday()
        tap("결제 내역이 있어요")
        await("점검 일정 지우기")
        val charged = ledger().records.single()
        assertEquals(requireNotNull(charged.checkedDay) + 3, charged.inquiryDueDay)
        rule.onNodeWithText("메일 초안 검토").assertDoesNotExist()
        tap("점검 일정 지우기")
        await("3일 뒤 다시 확인")
        assertEquals(charged.copy(inquiryDueDay = null), ledger().records.single())
        tap("3일 뒤 다시 확인")
        await("점검 일정 지우기")
        assertEquals(charged, ledger().records.single())
        tap("문의가 해결됐어요")
        await("문의 해결")
        assertEquals(null, ledger().records.single().inquiryDueDay)
    }

    @Test fun refundNeedsExplicitCumulativeConfirmationEvenWithoutDetection() {
        saveDueToday()
        tap("결제 내역이 있어요")
        await("환불 약속 기록하기")
        tap("환불 약속 기록하기")
        val due = LocalDate.now().plusDays(5)
        rule.onNodeWithTag("refund-expected").performScrollTo().performTextReplacement("10000")
        rule.onNodeWithTag("refund-expected").assertTextContains("10000")
        // 아래쪽에 살짝 걸쳐 보이는 달력은 토스트와 겹칠 수 있다. 달력 전체를 먼저 올린다.
        rule.onNodeWithTag("refund-due").performScrollTo()
        rule.waitForIdle()
        rule.pickDate(due)
        rule.onNodeWithContentDescription(fullDate(due.toEpochDay())).assertIsSelected()
        tap("환불 약속 저장")
        await("환불 누계 직접 입력")
        val waiting = ledger().records.single()
        assertEquals(due.toEpochDay(), waiting.inquiryDueDay)
        assertEquals(10_000L, waiting.refund?.remaining)
        rule.onNodeWithText("문의가 해결됐어요").assertDoesNotExist()
        tap("환불 누계 직접 입력")
        rule.onNodeWithTag("refund-total").performTextReplacement("3000")
        assertEquals(waiting, ledger().records.single())
        tap("명세서 확인 완료")
        await("확인한 환불 누계를 기록했어요.")
        val partial = ledger().records.single()
        assertEquals(7_000L, partial.refund?.remaining)
        assertEquals(Outcome.CHARGED, partial.outcome)
        if (System.getenv("LEAP_ACTION_SHOTS") == "1") {
            rule.onNodeWithText("추가 결제 확인").performScrollTo()
            rule.onAllNodesWithTag("toast").fetchSemanticsNodes().singleOrNull()?.let {
                rule.onNodeWithTag("toast").performTouchInput { swipeDown() }
            }
            rule.waitForIdle()
            val image = rule.onRoot().captureToImage().asAndroidBitmap()
            val folder = File("build/action-shots").apply { mkdirs() }
            assertTrue(File(folder, "refund.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) })
        }
        tap("환불 누계 직접 입력")
        rule.onNodeWithTag("refund-total").performTextReplacement("3000")
        rule.onNodeWithText("명세서 확인 완료").assertIsNotEnabled()
        rule.onNodeWithTag("refund-total").performTextReplacement("10000")
        tap("명세서 확인 완료")
        await("약속한 환불액을 모두 확인했어요")
        val resolved = ledger().records.single()
        assertEquals(Outcome.RESOLVED, resolved.outcome)
        assertEquals(0L, resolved.refund?.remaining)
        assertEquals(null, resolved.inquiryDueDay)
    }

    @Test fun assistantUsesSavedRecordAndReturnsToOriginatingTab() {
        saveDueToday()
        tap("결제 내역이 있어요")
        await("문의 초안")
        back()
        rule.tapTab("공간")
        tap("구독")
        tap("해지 진행")
        tap("AI에게 묻기")
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNode(bottomTab("공간")).assertIsSelected()
        rule.onNodeWithText("해지 진행").assertIsSelected()

        tap("AI에게 묻기")
        ask("재결제 문의 문구 써줘")
        await("ChatGPT 문의 초안")
        rule.onNodeWithText("ChatGPT 구독 해지를 신청했습니다", substring = true).assertExists()
        tap("기록 확인하기")
        rule.onNodeWithText("추가 결제 확인").assertExists()
        rule.onNodeWithText("문의 초안").assertExists()
        assertEquals(Outcome.CHARGED, ledger().records.single().outcome)
    }

    @Test fun savedRecordLoadsAfterFreshLaunchAndReminderOpensPendingRecords() {
        saveDueToday()
        val saved = ledger().records.single()
        assertEquals("chatgpt", saved.serviceId)
        assertEquals(BillingChannel.GOOGLE_PLAY, saved.channel)
        // A configuration change retains the ViewModel. Close the activity to force a disk read.
        rule.activityRule.scenario.close()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await("해지한 구독 1개,\n정말 결제가 멈췄나요?")
            rule.onNodeWithText("ChatGPT").assertExists()
            rule.onNodeWithText("넷플릭스").assertDoesNotExist()
            scenario.onActivity { activity ->
                val intent = Intent(activity, MainActivity::class.java).setAction(Reminders.SHOW_FOLLOW_UPS)
                InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(activity, intent)
            }
            await("해지 진행")
            rule.onNode(bottomTab("공간")).assertIsSelected()
            rule.onNodeWithText("해지 진행").assertIsSelected()
            tap("ChatGPT")
            rule.onNodeWithText("명세서 확인 필요").assertExists()
            rule.onNodeWithText("Google Play").assertExists()
            assertEquals(saved, ledger().records.single())
        }
    }

    /** 오늘 화면이 확인하라고 한 기록을 알림 화면이 없다고 하지 않는다. */
    @Test fun theBellScreenListsWhatTodayAsksAbout() {
        saveDueToday(remind = false)
        back()
        await("해지한 구독 1개,\n정말 결제가 멈췄나요?")
        rule.onNodeWithContentDescription("알림").performClick()
        rule.waitForIdle()
        rule.onNode(hasText("ChatGPT") and hasClickAction()).assertExists()
        rule.onNodeWithText("없어요", substring = true).assertDoesNotExist()
    }

    /** 내 구독의 파란 단추는 등록 하나다. 해지 방법은 목록 아래의 회색 단추로 찾는다. */
    @Test fun mySubscriptionsOffersOneMainAction() {
        tap("정기지출 추가")
        tap("티빙")
        rule.answer("expenseAmount", "9900")
        tap("매월")
        rule.pickDay(21)
        tap("건너뛰기")
        rule.save("지출 저장")
        rule.tapTab("공간")
        tap("구독")
        // 목록을 내리지 않아도 아래에 보인다.
        val add = rule.onNode(hasText("정기지출 추가") and hasClickAction()).assertIsDisplayed().getUnclippedBoundsInRoot()
        val find = rule.onNode(hasText("해지 방법 찾기") and hasClickAction()).getUnclippedBoundsInRoot()
        assertTrue("$find $add", find.bottom <= add.top)
        tap("해지 방법 찾기")
        rule.onNodeWithText("해지 안내").assertExists()
    }

    /** 내 기록을 쓰는 중에는 본 적 없는 예시를 골라 둔 것처럼 보이지 않는다. */
    @Test fun noExampleIsChosenBeforeYouPickOne() {
        rule.tapTab("내 정보")
        tap("체험 시나리오")
        rule.onAllNodes(isSelected() and hasText("탐지", substring = true)).assertCountEquals(0)
        rule.onNodeWithText("선택한 상황 체험하기").assertIsNotEnabled()
        tap("일반 사용")
        tap("선택한 상황 체험하기")
        // 아직 시작한 적이 없으니 다시 시작하자고 하지 않는다.
        rule.onNodeWithText("다시 시작할까요?").assertDoesNotExist()
        rule.onNodeWithText("예시로 둘러볼까요?").assertExists()
        tap("취소")
        assertTrue(ledger().expenses.isEmpty())
    }

    private fun enterDemo() {
        rule.tapTab("내 정보")
        tap("체험 시나리오")
        tap("자동 탐지 후보")
        tap("선택한 상황 체험하기")
        tap("둘러보기")
        await("새로 발견한 정기결제")
    }

    private fun openNotification(action: String, recordId: String? = null) {
        rule.runOnIdle {
            val activity = rule.activity
            val intent = Intent(activity, MainActivity::class.java).setAction(action)
            if (recordId != null) intent.putExtra(Reminders.EXTRA_RECORD_ID, recordId)
            InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(activity, intent)
        }
    }

    @Test fun demoEditsNeverChangeRealRecordsAndRealAiDoesNotSeeExamples() {
        saveDueToday()
        val file = File(RuntimeEnvironment.getApplication().noBackupFilesDir, "follow-ups.v1")
        val before = file.readBytes()
        back()
        enterDemo()
        tap("Spotify Premium")
        tap("추적하기")
        rule.tapTab("내 정보")
        tap("내 기록으로 돌아가기")
        await("해지한 구독 1개,\n정말 결제가 멈췄나요?")
        rule.onNodeWithText("새로 발견한 정기결제").assertDoesNotExist()
        rule.onNodeWithText("넷플릭스").assertDoesNotExist()
        assertArrayEquals(before, file.readBytes())
        tap("AI에게 묻기")
        tap("이번 달 정기지출 얼마야?")
        await("등록한 정기지출이 없어요")
        ask("오늘 확인할 구독은?")
        await("명세서를 확인할 구독 1건")
        tap("기록 확인하기")
        await("명세서 확인 필요")
    }

    @Test fun singleFollowUpNotificationExitsDemoAndOpensStoredReview() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        saveDueToday(remind = true)
        val saved = ledger().records.single()
        assertTrue(saved.remind)
        back()
        enterDemo()
        openNotification(Reminders.SHOW_FOLLOW_UPS, saved.id)
        await("명세서 확인 필요")
        rule.onNodeWithText("ChatGPT").assertExists()
        rule.onNodeWithText("예시").assertDoesNotExist()
        assertEquals(saved, ledger().records.single())
    }

    @Test fun searchAliasAndSaveNewService() {
        tap("정기지출 추가")
        rule.onNodeWithTag("service-search").performTextInput("tving")
        tap("티빙")
        rule.answer("expenseAmount", "9900")
        tap("매월")
        rule.pickDay(21)
        tap("건너뛰기")
        tap("지출 저장")
        await("이번 달 정기지출")
        assertEquals("tving", ledger().expenses.single().id)
    }

    @Test fun anUnlistedSubscriptionInDollarsIsKeptApartFromTheWonTotal() {
        tap("정기지출 추가")
        rule.onNodeWithTag("service-search").performTextInput("노션")
        tap("‘노션’ 직접 입력")
        rule.onNodeWithTag("expenseName").assertTextContains("노션")
        tap("다음")
        // 목록에 없는 이름은 구독인지 고정비인지 물어본다.
        rule.onNodeWithText("구독인가요, 고정비인가요?").assertExists()
        tap("구독")
        tap("통화")
        tap("미국 달러")
        rule.answer("expenseAmount", "10.5")
        tap("매월")
        rule.pickDay(21)
        tap("건너뛰기")
        rule.onNodeWithText("매월 21일 · USD 10.50").assertExists()
        tap("지출 저장")
        await("이번 달 정기지출")
        val saved = ledger().expenses.single()
        assertEquals(Triple("노션", 1_050L, Currency.USD), Triple(saved.title, saved.amount, saved.currency))
        assertTrue(saved.custom && !saved.fixed)
        rule.onNodeWithContentDescription("0원").assertExists()
        rule.onNodeWithText("+ USD 10.50").assertExists()
        rule.onNodeWithText("외화는 환산하지 않고 따로 합산해요.").assertExists()
    }

    @Test fun aYearlyChargeIsShownWithItsNextDateAndLeavesTheMonthlyTotal() {
        val paid = LocalDate.now().minusMonths(2)
        tap("정기지출 추가")
        rule.onNodeWithTag("service-search").performTextInput("tving")
        tap("티빙")
        rule.answer("expenseAmount", "95000")
        tap("매년")
        // 매년 내는 돈은 며칠이 아니라 날짜를 묻는다. 고르기 전에는 넘어갈 단추가 없다.
        rule.onNodeWithTag("expenseDay").assertDoesNotExist()
        rule.onNodeWithTag("expenseDate").assertExists()
        rule.onNodeWithText("다음").assertDoesNotExist()
        rule.pickDate(paid)
        tap("건너뛰기")
        rule.onNodeWithText("매년 ${paid.monthValue}월 ${paid.dayOfMonth}일 · 95,000원 · 월평균 7,917원").assertExists()
        tap("지출 저장")
        await("이번 달에 나갈")
        val saved = ledger().expenses.single()
        assertEquals(Triple(12, paid.toEpochDay(), paid.dayOfMonth), Triple(saved.every, saved.first, saved.day))
        rule.onNodeWithContentDescription("0원").assertExists()
        rule.onNodeWithText("매년 · 다음 결제", substring = true).assertExists()
        // 날짜를 건드리지 않고 저장하면 처음 고른 결제일이 그대로 남는다.
        tap("티빙")
        rule.fix("한 번에 내는 금액", "expenseAmount", "119000")
        tap("수정 저장")
        await("이번 달에 나갈")
        assertEquals(saved.copy(amount = 119_000, previous = 119_000), ledger().expenses.single())
    }

    @Test fun aFreeTrialNeedsAFutureFirstChargeAndAnIncludedOneNeedsNoAmount() {
        tap("정기지출 추가")
        rule.onNodeWithTag("service-search").performTextInput("spotify")
        tap("Spotify Premium")
        rule.answer("expenseAmount", "10900")
        tap("매월")
        rule.pickDay(5)
        tap("무료 체험 중")
        tap("다음")
        // 체험 중이면 첫 결제일을 이어서 묻고, 내일 이후여야 넘어간다.
        rule.onNodeWithText("처음 결제되는 날이 언제인가요?").assertExists()
        rule.pickDate(LocalDate.now())
        rule.onNodeWithText("체험이 끝나고 처음 결제되는 날은 내일 이후여야 해요.").assertExists()
        rule.onNodeWithText("지출 저장").assertDoesNotExist()
        val start = LocalDate.now().plusDays(1)
        rule.pickDate(start)
        tap("지출 저장")
        await("LEAP의 제안")
        val saved = ledger().expenses.single()
        assertEquals(true to start.toEpochDay(), saved.trial to saved.first)
        rule.onNodeWithText("무료 체험이 끝나고", substring = true).assertExists()

        tap("정기지출 추가")
        rule.onNodeWithTag("service-search").performTextInput("wavve")
        tap("웨이브")
        tap("따로 내지 않아요")
        rule.onNodeWithText("이대로 저장할까요?").assertExists()
        rule.assertRow("결제 주기", "따로 내지 않음")
        rule.onNodeWithText("금액").assertDoesNotExist()
        tap("지출 저장")
        rule.waitUntil(6_000) { ledger().expenses.size == 2 }
        assertTrue(ledger().expenses.single { it.id == "wavve" }.included)
    }

    @Test fun aSecondAccountNeedsItsOwnNameAndBothCanBeEdited() {
        fun add(amount: String, label: String?) {
            tap("정기지출 추가")
            rule.onNodeWithTag("service-search").performTextInput("netflix")
            tap("넷플릭스")
            rule.answer("expenseAmount", amount)
            tap("매월")
            rule.pickDay(LocalDate.now().dayOfMonth)
            if (label != null) {
                rule.onNodeWithText("이미 등록한 서비스예요. 구분할 이름을 붙여 주세요.").assertExists()
                rule.onNode(hasText("다음") and hasClickAction()).assertIsNotEnabled()
                rule.answer("expenseLabel", label)
            } else rule.onNodeWithTag("expenseLabel").assertDoesNotExist()
            tap("건너뛰기")
            tap("지출 저장")
            await("이번 달 정기지출")
        }
        add("13500", null)
        add("17000", "부모님")
        val saved = ledger().expenses
        assertEquals(setOf("넷플릭스", "넷플릭스 · 부모님"), saved.map { it.title }.toSet())
        assertEquals(1, saved.count { it.id == "netflix" })
        assertTrue(saved.all { it.service == "netflix" })
        rule.onNodeWithContentDescription("30,500원").assertExists()
        // 오늘 나갈 결제는 달력 아래에 한 번만 나온다. 날짜가 없는 줄이라 계정 이름은 아래 줄에 적는다.
        rule.onAllNodes(hasText("넷플릭스", substring = true) and hasText("부모님", substring = true) and hasClickAction())
            .assertCountEquals(1).onFirst().performScrollTo().performClick()
        rule.waitForIdle()
        rule.fix("금액", "expenseAmount", "18000")
        tap("수정 저장")
        await("이번 달 정기지출")
        assertEquals(setOf(13_500L, 18_000L), ledger().expenses.map { it.amount }.toSet())
    }

    @Test fun remindersAreShownAsOnOnlyWhenThePhoneAllowsThem() {
        fun row() = rule.onNode(hasText("결제 알림") and hasClickAction()).performScrollTo()
        rule.tapTab("내 정보")
        row().assertTextContains("끔").assertTextContains("휴대폰에서 LEAP 알림이 꺼져 있어요")
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        // 휴대폰 설정에 다녀온 것과 같다.
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
        row().assertTextContains("켬")
        rule.onNodeWithText("휴대폰에서 LEAP 알림이 꺼져 있어요").assertDoesNotExist()
    }

    @Test fun displayModeIsKeptAfterTheAppIsClosed() {
        val app = RuntimeEnvironment.getApplication()
        assertEquals(DisplayMode.GLASS, ConceptModel(app).state.mode)
        rule.tapTab("내 정보")
        tap("다크")
        assertEquals(DisplayMode.DARK, ConceptModel(app).state.mode)
        // 체험을 시작하거나 끝내도 고른 모드는 그대로다.
        enterDemo()
        assertEquals(DisplayMode.DARK, ConceptModel(app).state.mode)
    }

    @Test fun expenseNotificationOpensTodaysActualSchedule() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        tap("정기지출 추가")
        tap("전기요금")
        rule.answer("expenseAmount", "54000")
        tap("매월")
        rule.pickDay(LocalDate.now().dayOfMonth)
        tap("매월 결제일 알림")
        tap("다음")
        tap("지출 저장")
        await("이번 달 정기지출")
        assertTrue(ledger().expenses.single().remind)
        openNotification(Reminders.SHOW_ACTIVITY)
        await("오늘의 정기지출")
        tap("전기요금")
        rule.onNodeWithText("매월 결제일 알림").assertIsOn()
        tap("매월 결제일 알림")
        tap("수정 저장")
        await("오늘의 정기지출")
        assertTrue(!ledger().expenses.single().remind)
    }

    @Test fun manualCancellationReviewAndDeletion() {
        val today = LocalDate.now()
        tap("ChatGPT")
        tap("잘 모르겠어요")
        rule.onNodeWithText("해지 신청 기록하기").assertDoesNotExist()
        tap("결제처 다시 선택")
        tap("Google Play")
        tap("해지 신청 기록하기")
        rule.onNodeWithText("기록 저장").assertDoesNotExist()
        rule.pickDate(today.plusDays(1))
        rule.onNodeWithText("신청일은 오늘까지 선택할 수 있어요.").assertExists()
        rule.onNodeWithText("다음").assertIsNotEnabled()
        rule.pickDate(today.minusDays(5))
        rule.onNodeWithText("다음 결제 예정일이 언제인가요?").assertExists()
        rule.pickDate(today.minusDays(2))
        tap("건너뛰기")
        tap("기록 저장")
        await("명세서 확인 필요")
        /** 알림에 잘됐다는 초록 체크가 붙었는지. */
        fun told(message: String, check: Boolean) {
            rule.onNode(hasText(message) and hasAnyAncestor(hasTestTag("toast"))).assertExists()
            rule.onAllNodesWithTag("done-mark", useUnmergedTree = true).assertCountEquals(if (check) 1 else 0)
        }
        tap("결제 내역이 있어요")
        await("문의 초안")
        told("추가 결제를 기록했어요.", check = false)
        tap("문의가 해결됐어요")
        await("문의 해결")
        told("문의를 해결했다고 기록했어요.", check = true)
        tap("확인 전으로 되돌리기")
        await("명세서 확인 필요")
        told("확인 전으로 되돌렸어요.", check = false)
        tap("결제 내역이 없어요")
        await("확인 시점까지 청구 없음")
        told("지금까지 청구가 없다고 기록했어요.", check = true)
        assertTrue(ledger().records.single().checkedAtMillis != null)
        tap("추가 결제가 있었어요")
        await("문의 초안")
        tap("확인 전으로 되돌리기")
        await("명세서 확인 필요")
        assertEquals(null, ledger().records.single().checkedAtMillis)
        tap("날짜 및 알림 수정")
        tap("다음 결제 예정일")
        rule.pickDate(today.plusDays(7))
        tap("수정 저장")
        await("확인 예정")
        rule.onNodeWithText("결제 내역이 없어요").assertDoesNotExist()
        assertEquals(today.plusDays(7).toEpochDay(), ledger().records.single().dueDay)
        tap("기록 삭제")
        tap("취소")
        rule.onNodeWithText("확인 예정").assertExists()
        tap("기록 삭제")
        tap("삭제")
        await("구독 해지 안내")
        assertTrue(ledger().records.isEmpty())
        rule.tapTab("공간")
        tap("구독")
        tap("해지 진행")
        rule.onNodeWithText("지금 확인할 해지 기록이 없어요.").assertExists()
        rule.onNodeWithText("ChatGPT").assertDoesNotExist()
    }

    @Test fun noChargeKeepsMatchingScheduleUnlessExplicitlyExcludedAndCanRestoreIt() {
        saveDueToday()
        back()
        tap("정기지출 추가")
        tap("ChatGPT")
        rule.answer("expenseAmount", "20000")
        tap("매월")
        rule.pickDay(31)
        tap("건너뛰기")
        tap("지출 저장")
        await("이번 달 정기지출")
        val original = ledger().expenses.single()
        rule.tapTab("공간")
        tap("구독")
        tap("해지 진행")
        tap("ChatGPT")
        tap("결제 내역이 없어요")
        await("다음 달부터 제외")
        assertEquals(original, ledger().expenses.single())
        tap("유지")
        assertEquals(original, ledger().expenses.single())
        tap("다시 선택")
        tap("다음 달부터 제외")
        await("일정 다시 포함")
        assertEquals(original.copy(excludedFrom = YearMonth.parse("${java.time.YearMonth.now()}").plusMonths(1)), ledger().expenses.single())
        tap("일정 다시 포함")
        await("다음 달부터 제외")
        assertEquals(original, ledger().expenses.single())
        assertEquals(Outcome.NO_CHARGE, ledger().records.single().outcome)
    }

    @Test fun manualExpenseIsValidatedIncludedInAiAndEditableFromSubscriptions() {
        tap("정기지출 추가")
        tap("ChatGPT")
        rule.onNodeWithTag("expenseAmount").performTextInput("100000001")
        rule.onNodeWithText("1원부터 1억 원까지 숫자로 입력해 주세요.").assertExists()
        rule.onNodeWithText("다음").assertIsNotEnabled()
        rule.answer("expenseAmount", "12345")
        tap("매월")
        // 없는 날은 고를 수 없다.
        rule.onNodeWithContentDescription("31일").assertExists()
        rule.onNodeWithContentDescription("32일").assertDoesNotExist()
        rule.pickDay(15)
        tap("건너뛰기")
        tap("지출 저장")
        await("이번 달 정기지출")
        val expense = ledger().expenses.single()
        assertEquals("chatgpt", expense.id)
        assertEquals(12_345, expense.amount)
        assertEquals(15, expense.day)
        tap("AI에게 묻기")
        ask("이번 달 정기지출 얼마야?")
        await("정기지출 예정 12,345원")
        back()

        rule.tapTab("공간")
        tap("구독")
        tap("이용 중")
        tap("ChatGPT")
        rule.fix("금액", "expenseAmount", "23456")
        tap("수정 저장")
        await("이번 달 구독료")
        rule.onNodeWithText("23,456원").assertExists()
        assertEquals(23_456, ledger().expenses.single().amount)
        tap("ChatGPT")
        tap("지출 삭제")
        tap("삭제")
        await("등록한 구독료가 없어요.")
        rule.onNodeWithText("ChatGPT").assertDoesNotExist()
        assertTrue(ledger().expenses.isEmpty())
        tap("AI에게 묻기")
        ask("이번 달 정기지출 얼마야?")
        await("등록한 정기지출이 없어요")
    }

    @Test
    @Config(qualifiers = "ko-rKR-w320dp-h640dp-xhdpi")
    fun debugApplicationOffersCollectionOnlyInMyInfo() {
        rule.onNode(bottomTab("LEAP AI")).assertIsDisplayed()
        rule.onNodeWithText("수집 시험").assertDoesNotExist()
        rule.onNodeWithContentDescription("알림").performClick()
        await("결제 알림")
        back()
        rule.tapTab("내 정보")
        if (BuildConfig.BUILD_TYPE == "debug") {
            tap("수집 시험")
            rule.onNodeWithText("LEAP 수집 시험").assertExists()
        } else {
            rule.onNode(bottomTab("내 정보")).assertIsSelected()
            rule.onNodeWithText("수집 시험").assertDoesNotExist()
            rule.onNodeWithText("LEAP 수집 시험").assertDoesNotExist()
        }
    }

    @Test
    @Config(application = Application::class)
    fun standardApplicationHasNoCollection() {
        rule.onNodeWithText("수집 시험").assertDoesNotExist()
        rule.tapTab("내 정보")
        rule.onNode(bottomTab("내 정보")).assertIsSelected()
        rule.onNodeWithText("수집 시험").assertDoesNotExist()
    }
}
