package io.github.xkg4real.leap.concept

import android.app.Application
import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.Outcome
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

    /** 파일에 적은 기록을 앱이 다 읽을 때까지 기다린다. 먼저 화면을 열면 아직 없는 기록이라 새로 적는 화면이 열린다. */
    private fun reload() {
        val vm = ViewModelProvider(rule.activity)[ConceptModel::class.java]
        // 쉬게 해야 읽은 뒤의 일이 이어진다.
        fun read() = rule.waitUntil(8_000) { rule.waitForIdle(); !vm.loading }
        read() // 앱을 열며 읽는 중에는 다시 읽지 않는다.
        rule.runOnUiThread { vm.load() }
        read()
    }

    private fun systemBack() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    private fun asks(question: String) =
        rule.onNode(hasText(question) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertIsDisplayed()

    @Test fun anIncludedSubscriptionHasNoPaymentDayUntilTheUserSetsIt() {
        val included = Expense("netflix", "넷플릭스", 0, 1)
        fun draft(item: Expense) = ExpenseDraft(item.service, item, null, today.toEpochDay())
        assertEquals("", draft(included).day.value)
        assertEquals("1", draft(included.copy(amount = 9_900)).day.value)
    }

    /** 월세를 구독이라고 적지 않는다. 타일로 고르면 묻지 않고, 직접 적으면 고정비를 먼저 골라 둔 채 묻는다. */
    @Test fun rentIsAFixedCostWhetherPickedOrTyped() {
        fun finish() {
            rule.answer("expenseAmount", "500000")
            rule.press("매월")
            rule.pickDay(25)
            rule.press("건너뛰기")
            rule.assertRow("구분", "고정비")
            rule.save("지출 저장")
        }
        open(Page.EXPENSE)
        rule.press("월세")
        asks("얼마를 내나요?")
        rule.onNodeWithText("직접 입력").assertDoesNotExist()
        finish()
        open(Page.EXPENSE)
        rule.onNodeWithTag("service-search").performTextInput("우리집 월세")
        rule.press("‘우리집 월세’ 직접 입력")
        rule.press("다음")
        asks("구독인가요, 고정비인가요?")
        val sort = { label: String -> rule.onNode(hasText(label) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)) }
        sort("고정비").assertIsSelected()
        sort("구독").assertIsNotSelected()
        rule.press("고정비")
        finish()
        assertEquals(mapOf("월세" to true, "우리집 월세" to true), ledger().expenses.filter { it.id != "netflix" }.associate { it.title to it.fixed })
        // 이름만으로 알 수 없으면 아무것도 골라 두지 않는다. 확인 화면에서 구분을 바꿀 수 있다.
        open(Page.EXPENSE)
        rule.press("직접 입력")
        rule.answer("expenseName", "동네 모임")
        sort("고정비").assertIsNotSelected()
        sort("구독").assertIsNotSelected()
        rule.press("구독")
        finishAsSubscription()
        assertFalse(ledger().expenses.single { it.title == "동네 모임" }.fixed)
    }

    private fun finishAsSubscription() {
        rule.answer("expenseAmount", "10000")
        rule.press("매월")
        rule.pickDay(25)
        rule.press("건너뛰기")
        rule.assertRow("구분", "구독")
        rule.save("지출 저장")
    }

    /** 여럿을 고르는 목록은 켜고 끄는 설정이 아니라 고르는 줄이다. */
    @Test fun itemsToGatherArePickedFromCheckRows() {
        open(Page.SPACE_FORM)
        rule.answer("spaceTitle", "가족 여행")
        val row = hasText("휴가 적금") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)
        rule.waitUntil(6_000) { rule.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(row).assertIsOff()
        rule.press(row)
        rule.onNode(row).assertIsOn()
        rule.press("다음")
        rule.press("공간 만들기")
        rule.waitUntil(6_000) { ledger().spaces.isNotEmpty() }
        assertEquals(setOf("saving"), ledger().spaces.single().planIds)
    }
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

    private fun keep(change: Ledger.() -> Ledger) {
        val model = ViewModelProvider(rule.activity)[ConceptModel::class.java]
        rule.waitUntil(8_000) { rule.runOnIdle { !model.loading } }
        FollowUpStore.write(context, ledger().change())
        rule.runOnIdle { model.load() }
        rule.waitUntil(8_000) { rule.runOnIdle { !model.loading } }
    }

    @Test fun aNameNobodyChoseFollowsTheKind() {
        keep { copy(bankPlans = bankPlans + BankPlan("pay", BankKind.SALARY, "월급", 500_000, 25)) }
        open(Page.BANK_FORM, "plan:pay")
        rule.assertRow("이름", "월급")
        rule.press("종류")
        rule.press("적금")
        rule.assertRow("이름", "적금")
        rule.press("수정 저장")
        rule.waitUntil(6_000) { ledger().bankPlans.single { it.id == "pay" }.kind == BankKind.SAVINGS }
        assertEquals("적금", ledger().bankPlans.single { it.id == "pay" }.label)
        // 직접 지은 이름은 종류를 고쳐도 그대로다.
        open(Page.BANK_FORM, "plan:saving")
        rule.press("종류")
        rule.press("월급")
        rule.assertRow("이름", "휴가 적금")
    }

    @Test fun anAssetNameNobodyChoseFollowsTheKind() {
        keep { copy(holdings = holdings + Holding("new", AssetKind.DEPOSIT, "예금", mapOf(month to 1_000_000L), today.toEpochDay())) }
        open(Page.ASSET_FORM, "new")
        rule.press("종류")
        rule.press("투자")
        rule.assertRow("이름", "투자")
        rule.press("오늘 금액으로 저장")
        rule.waitUntil(6_000) { ledger().holdings.single { it.id == "new" }.kind == AssetKind.INVEST }
        assertEquals("투자", ledger().holdings.single { it.id == "new" }.name)
    }

    @Test fun aSavedItemBecomesABillFromTheSummary() {
        keep { copy(expenses = expenses + Expense("room", "작업실", 200_000, 28, service = CUSTOM_SERVICE)) }
        open(Page.EXPENSE, "room")
        asks("무엇을 고칠까요?")
        // 이름을 고치러 들어가지 않아도 분류가 보인다.
        rule.assertRow("구분", "구독")
        rule.press("구분")
        rule.press("고정비")
        rule.assertRow("구분", "고정비")
        rule.onNodeWithText("무료 체험 중").assertDoesNotExist()
        rule.press("수정 저장")
        rule.waitUntil(6_000) { ledger().expenses.single { it.id == "room" }.fixed }
        // 목록에 있는 서비스는 분류가 정해져 있다.
        open(Page.EXPENSE, "netflix")
        rule.onNodeWithText("구분").assertDoesNotExist()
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

    /** 급하게 여러 번 누른 것. 첫 번째로 화면이 바뀐 뒤 같은 자리에 나머지가 닿는다. */
    private fun hurriedTap(label: String, times: Int = 2) {
        val at = rule.onAllNodes(hasText(label) and hasClickAction()).onLast().fetchSemanticsNode().boundsInRoot.center
        rule.mainClock.autoAdvance = false
        repeat(times) {
            rule.onRoot().performTouchInput { down(at); advanceEventTime(40); up() }
            rule.mainClock.advanceTimeBy(120)
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    @Test fun aHurriedDoubleTapAnswersOnlyOneQuestion() {
        open(Page.EXPENSE)
        rule.press("디즈니+")
        rule.onNodeWithTag("expenseAmount").performTextInput("9900")
        hurriedTap("다음")
        asks("얼마나 자주 내나요?")
        // 두 번째가 새로 놓인 날짜 칸을 누르면 고르지 않은 결제일이 적힌다.
        hurriedTap("매월")
        asks("매월 며칠에 나가나요?")
        rule.pickDay(21)
        asks("더 챙길 게 있나요?")
    }

    @Test fun aHurriedDoubleTapDoesNotSaveAnUnseenSummary() {
        open(Page.ASSET_FORM)
        rule.press("투자")
        rule.onNodeWithTag("assetAmount").performTextInput("70000")
        // 멈추지 않고 네 번 눌러도 이름을 묻는 자리에 선다.
        hurriedTap("다음", times = 4)
        asks("어떤 이름으로 부를까요?")
        rule.onNodeWithTag("assetName").performTextInput("연습 투자")
        // 이름을 치는 동안 흐른 시간.
        rule.mainClock.advanceTimeBy(500)
        hurriedTap("다음")
        asks("이대로 저장할까요?")
        assertEquals(1, ledger().holdings.size)
        rule.press("자산 저장")
        rule.waitUntil(6_000) { ledger().holdings.size == 2 }
    }

    @Test fun aHurriedDoubleTapOnARowStillOpensItsSheet() {
        open(Page.ASSET_FORM, "old")
        val at = rule.onNode(hasText("잔액") and hasClickAction()).fetchSemanticsNode().boundsInRoot.center
        rule.mainClock.autoAdvance = false
        fun tap(root: SemanticsNodeInteraction) = root.performTouchInput { down(at); advanceEventTime(40); up() }
        tap(rule.onRoot())
        repeat(7) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }
        // 두 번째는 올라오는 창의 바깥에 닿는다.
        tap(rule.onAllNodes(isRoot()).assertCountEquals(2).onLast())
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onNode(isDialog()).assertExists()
        rule.answer("assetAmount", "4000000", "바꾸기")
        rule.assertRow("잔액", "4,000,000원")
    }

    /** 결과를 적으면 같은 자리에 반대되는 결과의 단추가 놓인다. */
    @Test fun aHurriedDoubleTapDoesNotTurnAReviewAround() {
        val model = ViewModelProvider(rule.activity)[ConceptModel::class.java]
        rule.waitUntil(8_000) { rule.runOnIdle { !model.loading } }
        val stopped = FollowUp("stopped", "netflix", BillingChannel.WEB, today.minusDays(9).toEpochDay(), today.minusDays(1).toEpochDay(), false)
        rule.runOnIdle { model.save(stopped) {} }
        rule.saved(model)
        open(Page.REVIEW, "stopped")
        val at = rule.onNode(hasText("결제 내역이 없어요") and hasClickAction()).fetchSemanticsNode().boundsInRoot.center
        rule.mainClock.autoAdvance = false
        repeat(2) {
            rule.onRoot().performTouchInput { down(at); advanceEventTime(40); up() }
            // 휴대폰에서는 두 번째 손가락이 닿기 전에 저장이 끝난다.
            rule.saved(model)
            rule.mainClock.advanceTimeBy(100)
        }
        rule.mainClock.autoAdvance = true
        rule.saved(model)
        rule.onNodeWithText("추가 결제가 있었어요").assertExists()
        assertEquals(Outcome.NO_CHARGE, ledger().records.single().outcome)
        // 잠시 뒤에는 바꿔 적을 수 있다.
        rule.mainClock.advanceTimeBy(500)
        rule.press("추가 결제가 있었어요")
        rule.saved(model)
        assertEquals(Outcome.CHARGED, ledger().records.single().outcome)
    }

    /** 고치는 창은 아래에 붙어 있다. 달마다 높이가 다르면 화살표를 이어 누른 손가락이 날짜에 닿아 엉뚱한 날로 바뀐다. */
    @Test fun turningTheMonthKeepsTheSheetInPlace() {
        open(Page.ASSET_FORM, "old")
        rule.press("만기일")
        fun height() = rule.onNodeWithTag("assetMaturity").fetchSemanticsNode().size.height
        val first = height()
        repeat(12) {
            rule.press(hasContentDescription("다음 달"))
            assertEquals(first, height())
        }
    }

    @Test fun twoTapsBeforeTheScreenChangesLeaveOneStepToGoBack() {
        open(Page.ASSET_FORM)
        val at = rule.onNode(hasText("투자") and hasClickAction()).fetchSemanticsNode().boundsInRoot.center
        rule.mainClock.autoAdvance = false
        rule.onRoot().performTouchInput { repeat(2) { down(at); up() } }
        rule.mainClock.autoAdvance = true
        asks("지금 얼마가 됐나요?")
        systemBack()
        asks("무엇을 적을까요?")
    }

    @Test fun theArrowAtTheTopGoesToTheEarlierQuestionToo() {
        open(Page.ASSET_FORM)
        rule.press("적금")
        rule.answer("assetAmount", "700000")
        rule.press(hasContentDescription("뒤로"))
        asks("얼마가 들어 있나요?")
        rule.onNodeWithTag("assetAmount").assertTextContains("700,000원")
        repeat(2) { rule.press(hasContentDescription("뒤로")) }
        rule.runOnIdle { assertEquals(Page.HOME, nav.current.page) }
    }

    @Test fun backWhileTheSheetGoesDownKeepsTheConfirmedAnswer() {
        open(Page.ASSET_FORM, "old")
        rule.press("잔액")
        rule.onNodeWithTag("assetAmount").performTextReplacement("4000000")
        rule.mainClock.autoAdvance = false
        rule.onNode(hasText("바꾸기") and hasClickAction()).performClick()
        rule.mainClock.advanceTimeBy(80)
        @Suppress("DEPRECATION")
        rule.runOnUiThread { ShadowDialog.getLatestDialog().onBackPressed() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.assertRow("잔액", "4,000,000원")
    }

    @Test fun aGoalPastItsDeadlineOpensTheSummaryAndCanBeDeleted() {
        FollowUpStore.write(context, ledger().copy(goals =
            listOf(Goal("past", "지난 여행", GoalKind.COMBINED, 1_000_000, month.minusMonths(5), month.minusMonths(1), setOf("saving")))))
        reload()
        open(Page.GOAL_FORM, "past")
        asks("무엇을 고칠까요?")
        rule.assertRow("기간", "적어 주세요")
        rule.onNode(hasText("수정 저장") and hasClickAction()).assertIsNotEnabled()
        rule.press("목표 삭제")
        rule.press("삭제")
        rule.waitUntil(6_000) { ledger().goals.isEmpty() }
    }

    @Test fun anExcludedExpenseSaysFirstWhyItCannotBeSaved() {
        FollowUpStore.write(context, ledger().run { copy(expenses = expenses.map { it.copy(excludedFrom = month) } + Expense("tving", "티빙", 9_900, 5)) })
        reload()
        open(Page.EXPENSE, "netflix")
        rule.onNode(hasText("수정 저장") and hasClickAction()).assertIsNotEnabled()
        val resume = rule.onNode(hasText("일정 다시 포함") and hasClickAction()).assertIsDisplayed()
        assertTrue(resume.getBoundsInRoot().bottom < rule.onNodeWithText("금액").getBoundsInRoot().top)
        resume.performClick()
        rule.save("수정 저장")
        assertNull(ledger().expenses.single { it.id == "netflix" }.excludedFrom)
    }

    @Test fun aPastedAmountIsReadWithItsSpacesAndUnits() {
        open(Page.ASSET_FORM)
        rule.press("예금")
        val field = rule.onNodeWithTag("assetAmount")
        for (pasted in listOf("3,000,000 원", " ₩3,000,000", "3 000 000원")) {
            field.performTextReplacement(pasted)
            field.assertTextContains("3,000,000원")
            rule.onNode(hasText("다음") and hasClickAction()).assertIsEnabled()
        }
        // 숫자로 읽을 수 없는 말은 고치지 않고 알린다.
        field.performTextReplacement("300만원")
        rule.onNode(hasText("다음") and hasClickAction()).assertIsNotEnabled()
    }

    @Test fun backDuringTheExitOfASavedFormActsOnThePageUnderIt() {
        open(Page.SPACES)
        rule.runOnUiThread { nav.push(Page.ASSET_FORM, "", null) }
        rule.press("투자")
        rule.answer("assetAmount", "70000")
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { nav.pop() }
        repeat(3) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }
        // 나가는 화면이 아직 보인다.
        rule.onNodeWithTag("assetName", useUnmergedTree = true).assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.mainClock.autoAdvance = true
        rule.runOnIdle { assertEquals(Page.HOME, nav.current.page) }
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
