package io.github.xkg4real.leap.concept

import android.app.Application
import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.TestKeys
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.LocalDate

/** 한 번에 하나만 묻는 입력 화면. 차례, 뒤로 가기, 건너뛰기, 하나만 고치기, 적던 것의 보존을 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StepFlowUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val today = LocalDate.now()
    private val month = YearMonth.parse("$today".take(7))
    private fun ledger() = FollowUpStore.read(context)

    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            FollowUpStore.write(context, Ledger(emptyList(), listOf(Expense("netflix", "넷플릭스", 13_500, 12)),
                bankPlans = listOf(BankPlan("saving", BankKind.SAVINGS, "휴가 적금", 300_000, 5)),
                holdings = listOf(Holding("old", AssetKind.DEPOSIT, "정기 예금", mapOf(month to 3_000_000L), today.toEpochDay(),
                    maturity = today.plusMonths(3).toEpochDay(), remind = true))))
        }
        override fun after() {
            try { File(context.noBackupFilesDir, "follow-ups.v1").delete() } finally { TestKeys.unregister() }
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private val nav get() = ViewModelProvider(rule.activity)[Navigation::class.java]

    private fun open(page: Page, id: String = "", fill: FormDraft.() -> Unit = {}) {
        rule.waitUntil(8_000) { rule.onAllNodesWithText("이번 달 정기지출").fetchSemanticsNodes().isNotEmpty() }
        rule.runOnUiThread { nav.push(page, id, null, fill) }
        rule.waitForIdle()
    }

    private fun systemBack() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    private fun asks(question: String) =
        rule.onNode(hasText(question) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertIsDisplayed()

    @Test fun oneQuestionAtATimeInOrderAndTheAnswersSettleBelow() {
        open(Page.ASSET_FORM)
        asks("무엇을 적을까요?").assertIsFocused()
        rule.onNodeWithTag("assetAmount").assertDoesNotExist()
        rule.press("예금")
        asks("얼마가 들어 있나요?")
        // 적는 질문에서는 바로 적을 수 있다.
        rule.onNodeWithTag("assetAmount").assertIsFocused().performTextInput("3000000")
        rule.onNodeWithText("300만 원").assertExists()
        rule.assertRow("종류", "예금")
        rule.onNodeWithTag("assetAmount").performImeAction()
        asks("어떤 이름으로 부를까요?")
        rule.onNodeWithTag("assetAmount").assertDoesNotExist()
        // 마지막에 답한 것이 질문에 더 가깝다.
        assertTrue(rule.onNodeWithText("잔액").getBoundsInRoot().top < rule.onNodeWithText("종류").getBoundsInRoot().top)
        rule.press("건너뛰기")
        asks("만기가 언제인가요?").assertIsFocused()
        rule.press(hasContentDescription("6개월 뒤로"))
        rule.press("다음")
        asks("이대로 저장할까요?")
        rule.assertRow("이름", "예금")
        rule.assertRow("만기일", fullDate(today.plusMonths(6).toEpochDay()))
        assertEquals("저장을 누르기 전에는 기록하지 않는다", 1, ledger().holdings.size)
        rule.press("자산 저장")
        rule.waitUntil(6_000) { ledger().holdings.size == 2 }
        val saved = ledger().holdings.single { it.id != "old" }
        assertEquals(listOf(AssetKind.DEPOSIT, "예금", 3_000_000L, today.plusMonths(6).toEpochDay()),
            listOf(saved.kind, saved.name, saved.amount, saved.maturity))
    }

    /** 예전 화면은 가장 짧게 세 번이었다. 종류, 금액란, 저장. 처음부터 골라져 있던 예금만 두 번이었다. */
    @Test fun addingAnAssetTakesNoMoreTapsThanBefore() {
        open(Page.ASSET_FORM)
        var taps = 0
        fun press(label: String) { rule.press(label); taps++ }
        press("투자")
        rule.onNodeWithTag("assetAmount").assertIsFocused().performTextInput("5000000")
        press("바로 저장")
        rule.waitUntil(6_000) { ledger().holdings.size == 2 }
        assertEquals(5_000_000L, ledger().holdings.single { it.kind == AssetKind.INVEST }.amount)
        assertEquals(2, taps)
    }

    @Test fun backReturnsToTheEarlierQuestionAndLeavesOnlyFromTheFirst() {
        open(Page.ASSET_FORM)
        rule.press("적금")
        rule.answer("assetAmount", "700000")
        asks("어떤 이름으로 부를까요?")
        systemBack()
        asks("얼마가 들어 있나요?")
        rule.onNodeWithTag("assetAmount").assertTextContains("700,000원")
        systemBack()
        asks("무엇을 적을까요?")
        rule.onNode(hasText("적금") and hasClickAction()).assertIsSelected()
        systemBack()
        rule.onNodeWithText("무엇을 적을까요?").assertDoesNotExist()
        rule.runOnIdle { assertEquals(Page.HOME, nav.current.page) }
        assertEquals(1, ledger().holdings.size)
    }

    @Test fun changingTheKindClearsOnlyTheMaturity() {
        open(Page.ASSET_FORM)
        rule.press("예금")
        rule.answer("assetAmount", "3000000")
        rule.answer("assetName", "여행 예금")
        rule.press(hasContentDescription("1년 뒤로"))
        rule.press("다음")
        rule.press("종류")
        rule.press("입출금·현금")
        rule.onNodeWithText("만기일").assertDoesNotExist()
        rule.assertRow("잔액", "3,000,000원")
        rule.assertRow("이름", "여행 예금")
        rule.press("종류")
        rule.press("예금")
        // 되돌려도 지운 날짜가 살아나지 않는다.
        rule.assertRow("만기일", "없음")
    }

    @Test fun oneItemOpensInASheetAndClosingItKeepsTheOldAnswer() {
        open(Page.ASSET_FORM, "old")
        asks("무엇을 고칠까요?")
        rule.onNodeWithTag("assetAmount").assertDoesNotExist()
        rule.press("잔액")
        rule.onNodeWithTag("assetAmount").performTextReplacement("9000000")
        rule.onNodeWithTag("assetName").assertDoesNotExist()
        // 고르다 만 것은 버린다.
        rule.onNode(isDialog()).assertExists()
        @Suppress("DEPRECATION")
        rule.runOnUiThread { ShadowDialog.getLatestDialog().onBackPressed() }
        rule.waitForIdle()
        rule.assertRow("잔액", "3,000,000원")
        rule.fix("잔액", "assetAmount", "4000000")
        rule.onNodeWithTag("assetAmount").assertDoesNotExist()
        rule.assertRow("잔액", "4,000,000원")
        rule.press("오늘 금액으로 저장")
        rule.waitUntil(6_000) { ledger().holdings.single().amount == 4_000_000L }
        val saved = ledger().holdings.single()
        assertEquals(today.plusMonths(3).toEpochDay() to true, saved.maturity to saved.remind)
    }

    @Test fun anInvalidAmountStaysOnTheQuestionAndSaysWhy() {
        open(Page.BANK_FORM)
        rule.press("적금")
        rule.onNode(hasText("다음") and hasClickAction()).assertIsNotEnabled()
        rule.onNodeWithTag("bankAmount").performTextInput("0")
        rule.onNode(hasText("다음") and hasClickAction()).assertIsNotEnabled()
        rule.onNodeWithTag("bankAmount").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        val reason = rule.onNodeWithTag("bankAmount").fetchSemanticsNode().config[SemanticsProperties.Error]
        rule.onNodeWithText(reason).assertIsDisplayed()
        rule.onNodeWithTag("bankAmount").performImeAction()
        asks("얼마를 넣나요?")
        // 빠른 더하기는 잘못 적은 글자를 숫자로 바꾼다.
        rule.press(hasContentDescription("10만 원 더하기"))
        rule.onNodeWithTag("bankAmount").assertTextContains("100,000원")
        rule.press("다음")
        asks("매월 며칠인가요?")
    }

    @Test fun theLastDaysOfAMonthAreExplainedWhereTheyArePicked() {
        open(Page.BANK_FORM)
        rule.press("월급")
        rule.answer("bankAmount", "3000000")
        rule.onNodeWithText("29~31일이 없는 달에는 그달 마지막 날로 봐요.").assertExists()
        rule.pickDay(31)
        rule.press("건너뛰기")
        rule.press("건너뛰기")
        rule.assertRow("날짜", "매월 31일")
        rule.onNodeWithText("해당 날짜가 없는 달에는 그달 마지막 날로 표시해요.").assertExists()
        rule.press("날짜")
        rule.pickDay(25)
        rule.assertRow("날짜", "매월 25일")
        rule.onNodeWithText("해당 날짜가 없는 달에는 그달 마지막 날로 표시해요.").assertDoesNotExist()
        rule.press("일정 저장")
        rule.waitUntil(6_000) { ledger().bankPlans.size == 2 }
        val saved = ledger().bankPlans.single { it.id != "saving" }
        assertEquals(listOf(BankKind.SALARY, "월급", 3_000_000L, 25, false), listOf(saved.kind, saved.label, saved.amount, saved.day, saved.remind))
    }

    @Test fun aGoalInCountsDoesNotKeepAnAmountInWon() {
        open(Page.GOAL_FORM)
        rule.press("통합 저축")
        rule.answer("goalAmount", "5000000")
        rule.press("다음")
        rule.press("휴가 적금")
        rule.press("다음")
        rule.press("여행 자금")
        rule.press("다음")
        rule.assertRow("연결할 일정", "휴가 적금")
        rule.press("종류")
        rule.press("구독 개수 상한")
        // 금액만 맞지 않는다. 그 질문이 이어서 열리고 이름은 남는다.
        rule.onNodeWithTag("goalAmount").assert(hasText(""))
        rule.answer("goalAmount", "5", "바꾸기")
        rule.assertRow("매월 상한", "5개")
        rule.assertRow("이름", "여행 자금")
        rule.onNodeWithText("기간").assertDoesNotExist()
        rule.press("목표 저장")
        rule.waitUntil(6_000) { ledger().goals.size == 1 }
        val saved = ledger().goals.single()
        assertEquals(Triple(GoalKind.SUBSCRIPTION_CAP, 5L, emptySet<String>()), Triple(saved.kind, saved.target, saved.planIds))
    }

    @Test fun aSentenceFromTheChatOpensTheSummaryAndAsksOnlyWhatIsMissing() {
        // 결제일을 말하지 않은 문장이다.
        open(Page.EXPENSE) {
            expense = ExpenseDraft("", null, null, today.toEpochDay(), handed = true).apply {
                service.value = "tving"
                amount.value = "9900"
            }
        }
        asks("매월 며칠에 나가나요?")
        rule.assertRow("항목", "티빙")
        rule.assertRow("금액", "9,900원")
        rule.pickDay(21)
        asks("이대로 저장할까요?")
        rule.press("지출 저장")
        rule.waitUntil(6_000) { ledger().expenses.size == 2 }
        assertEquals(9_900L to 21, ledger().expenses.single { it.id == "tving" }.let { it.amount to it.day })
    }

    @Test fun aCompleteSentenceIsReviewedOnOnePage() {
        open(Page.ASSISTANT)
        rule.onNodeWithTag("assistant-input").performTextInput("디즈니플러스 매달 5일 9900원 추가해줘")
        rule.onNodeWithContentDescription("보내기").performClick()
        rule.press("화면에서 고치기")
        asks("이대로 저장할까요?")
        rule.assertRow("금액", "9,900원")
        rule.assertRow("결제일", "5일")
        rule.fix("금액", "expenseAmount", "13900")
        rule.press("지출 저장")
        rule.waitUntil(6_000) { ledger().expenses.size == 2 }
        assertEquals(setOf(13_500L, 13_900L), ledger().expenses.map { it.amount }.toSet())
    }

    @Test fun theDraftSurvivesAnotherPageAndRecreationButNotLeaving() {
        open(Page.ASSET_FORM)
        rule.press("투자")
        rule.answer("assetAmount", "1234567")
        rule.onNodeWithTag("assetName").performTextInput("연습 투자")
        rule.runOnUiThread { nav.push(Page.ASSISTANT, "", null) }
        rule.waitForIdle()
        rule.runOnUiThread { nav.pop() }
        asks("어떤 이름으로 부를까요?")
        rule.onNodeWithTag("assetName").assertTextContains("연습 투자")
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        asks("어떤 이름으로 부를까요?")
        rule.onNodeWithTag("assetName").assertTextContains("연습 투자")
        rule.assertRow("평가액", "1,234,567원")
        repeat(3) { systemBack() }
        open(Page.ASSET_FORM)
        asks("무엇을 적을까요?")
        rule.onNodeWithText("평가액").assertDoesNotExist()
    }

    @Test fun nothingWaitsForTheMovement() {
        open(Page.ASSET_FORM)
        rule.mainClock.autoAdvance = false
        fun frames(count: Int) = repeat(count) { rule.mainClock.advanceTimeByFrame() }
        rule.onNode(hasText("예금") and hasClickAction()).performClick()
        frames(3)
        // 260ms의 움직임이 끝나기 전에 적고 넘어간다.
        rule.onNodeWithTag("assetAmount").performTextInput("70000")
        frames(3)
        rule.onNode(hasText("다음") and hasClickAction()).assertIsEnabled().performClick()
        frames(3)
        rule.onNodeWithTag("assetName").assertExists()
        rule.mainClock.autoAdvance = true
    }

    @Test fun withAnimationsOffTheNextQuestionIsSimplyThere() {
        fun pictures(still: Boolean): Pair<Bitmap, Bitmap> {
            Settings.Global.putFloat(rule.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, if (still) 0f else 1f)
            open(Page.BANK_FORM)
            rule.press("적금")
            rule.onNodeWithTag("bankAmount").performTextInput("50000")
            rule.waitForIdle()
            rule.mainClock.autoAdvance = false
            rule.onNode(hasText("다음") and hasClickAction()).performClick()
            // 새 질문이 놓인 바로 다음 장면을 본다.
            while (rule.onAllNodesWithTag("bankDay").fetchSemanticsNodes().isEmpty()) rule.mainClock.advanceTimeByFrame()
            rule.mainClock.advanceTimeByFrame()
            fun picture() = rule.onRoot().captureToImage().asAndroidBitmap()
            val first = picture()
            rule.mainClock.advanceTimeBy(1_000)
            val settled = picture()
            rule.mainClock.autoAdvance = true
            rule.runOnUiThread { nav.pop() }
            return first to settled
        }
        val (at, after) = pictures(still = true)
        assertTrue("처음부터 제자리에 있다", at.sameAs(after))
        val (moving, done) = pictures(still = false)
        assertFalse("켜 두면 움직인다", moving.sameAs(done))
    }
}
