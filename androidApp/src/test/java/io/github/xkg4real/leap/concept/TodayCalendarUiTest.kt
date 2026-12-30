package io.github.xkg4real.leap.concept

import android.app.Application
import android.graphics.Bitmap
import android.util.AtomicFile
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.TestKeys
import io.github.xkg4real.leap.followup.subscriptionServices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TodayCalendarUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val model get() = ViewModelProvider(rule.activity)[ConceptModel::class.java]

    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        override fun before() = TestKeys.register()
        override fun after() {
            try { AtomicFile(File(context.noBackupFilesDir, "follow-ups.v1")).delete() } finally { TestKeys.unregister() }
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private fun example(scenario: Scenario) {
        rule.waitUntil(6_000) { rule.runOnIdle { !model.loading } }
        rule.runOnIdle { model.reset(scenario) }
        rule.waitForIdle()
    }

    private fun live(ledger: Ledger) {
        rule.waitUntil(6_000) { rule.runOnIdle { !model.loading } }
        FollowUpStore.write(context, ledger)
        rule.runOnIdle { model.load() }
        rule.waitUntil(6_000) { rule.runOnIdle { !model.loading } }
        rule.waitForIdle()
    }

    private fun click(matcher: SemanticsMatcher) {
        val node = rule.onNode(matcher and hasClickAction()).performScrollTo()
        rule.uncover(node)
        node.assertIsDisplayed().assertIsEnabled().performClick()
        rule.waitForIdle()
    }

    private fun day(spoken: String) = hasContentDescription(spoken)
    private fun exists(text: String) = rule.onNodeWithText(text).assertExists()
    private fun top(text: String) = rule.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y
    private fun inOrder(vararg texts: String) {
        val tops = texts.map(::top)
        assertEquals(texts.toList(), texts.indices.sortedBy { tops[it] }.map { texts[it] })
    }

    private fun expense(id: String, name: String, amount: Long, day: Int, currency: Currency = Currency.KRW) =
        Expense(id, name, amount, day, service = CUSTOM_SERVICE, currency = currency)

    @Test fun theMonthOpensOnTodayWithItsDotsExplained() {
        example(Scenario.DISCOVERY)
        rule.onNode(day("오늘 12월 20일, 일정 없음")).assertIsSelected()
        assertEquals(1, rule.onAllNodes(isSelected() and hasContentDescription("월", substring = true)).fetchSemanticsNodes().size)
        assertEquals(31, rule.onAllNodes(hasClickAction() and hasContentDescription("12월 ", substring = true)).fetchSemanticsNodes().size)
        rule.onNode(hasText("12월") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
        exists("오늘은 나갈 돈이 없어요")
        exists("결제 57,000원 · 예정 39,000원")
        // 이 달에 있는 종류만 설명한다.
        exists("결제")
        rule.onNodeWithText("들어올 돈").assertDoesNotExist()
        rule.onNodeWithContentDescription("이전 달 보기").assertIsNotEnabled()
        rule.onNodeWithContentDescription("오늘로 돌아가기").assertDoesNotExist()
    }

    @Test fun leavingEverythingOutOfTheTotalIsNotCalledAFinishedCheck() {
        live(Ledger(emptyList(), listOf(Expense("disney", "디즈니+", 9_900, 3, excludedFrom = YearMonth.parse("${LocalDate.now()}".take(7))))))
        exists("이번 달에 나갈\n정기지출이 없어요")
        exists("합계에서 뺀 항목은 정기지출 추가에서 다시 넣을 수 있어요.")
        rule.onNodeWithText("해지 기록 확인을 마쳤어요").assertDoesNotExist()
    }

    @Test fun tappingADateShowsItsPaymentsAndTheirDetails() {
        example(Scenario.DISCOVERY)
        click(day("12월 25일, 결제 1건, 9,000원"))
        rule.onNode(day("12월 25일, 결제 1건, 9,000원")).assertIsSelected()
        rule.onNode(day("오늘 12월 20일, 일정 없음")).assertIsNotSelected()
        exists("12월 25일 결제가 1건 있어요")
        rule.onNodeWithText("오늘은 나갈 돈이 없어요").assertDoesNotExist()
        click(hasText("구독료 · 예정"))
        rule.onNodeWithContentDescription("뒤로").assertExists().performClick()
        rule.waitForIdle()
        rule.onNode(day("12월 25일, 결제 1건, 9,000원")).assertIsSelected()
        // 결제가 없는 날도 고를 수 있다.
        click(day("12월 26일, 일정 없음"))
        exists("12월 26일은 나갈 돈이 없어요")
        click(hasContentDescription("오늘로 돌아가기"))
        exists("오늘은 나갈 돈이 없어요")
        // 다음 결제를 누르면 달력이 그날로 간다.
        click(hasText("다음 결제", substring = true))
        rule.onNode(day("12월 22일, 결제 1건, 30,000원")).assertIsSelected()
        exists("12월 22일 결제가 1건 있어요")
    }

    /** 날을 바꾸면 고른 표시와 그날의 일정이 이어서 바뀐다. 떠나는 일정은 바로 읽을 수 없게 된다. */
    @Test fun anotherDaySwapsItsPlansWithoutReadingBoth() {
        example(Scenario.DISCOVERY)
        click(day("12월 25일, 결제 1건, 9,000원"))
        rule.onNode(day("12월 25일, 결제 1건, 9,000원")).performScrollTo()
        rule.waitForIdle()
        val rows = hasText("구독료 · 예정") or hasText("고정비 · 예정") or hasText("다음 결제", substring = true)
        fun picture() = rule.onNode(day("12월 26일, 일정 없음")).captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        val plain = picture()
        rule.mainClock.autoAdvance = false
        rule.onNode(day("12월 26일, 일정 없음")).performClick()
        val frames = List(30) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            assertEquals("일정 목록은 하나만 읽힌다", 0, rule.onAllNodes(rows).fetchSemanticsNodes().size)
            assertEquals(1, rule.onAllNodesWithText("12월 26일은 나갈 돈이 없어요").fetchSemanticsNodes().size)
            rule.onNode(day("12월 26일, 일정 없음")).assertIsSelected()
            top("LEAP의 제안")
        }
        assertTrue("카드가 한 번에 줄지 않는다 $frames", frames.distinct().size > 3)
        assertEquals("줄어드는 동안 튕기지 않는다", frames.sortedDescending(), frames)
        rule.mainClock.advanceTimeBy(2_000)
        assertFalse(plain.sameAs(picture()))
    }

    /** 고른 날의 제목은 새 말로 바뀌는 동안 한 장면도 비지 않는다. 읽히는 말은 처음부터 새 말 하나다. */
    @Test fun theDayTitleNeverBlinksOut() {
        example(Scenario.DISCOVERY)
        click(day("12월 25일, 결제 1건, 9,000원"))
        rule.onNodeWithText("12월 25일 결제가 1건 있어요").performScrollTo()
        rule.waitForIdle()
        fun ink(title: String): Int {
            val shot = rule.onNodeWithText(title).captureToImage().asAndroidBitmap()
            // 카드의 밝기와 견준다. 흐린 글자도 카드보다 어두우면 보이는 글자다.
            val card = android.graphics.Color.red(shot.getPixel(0, 0)) - 8
            return (0 until shot.height).sumOf { y -> (0 until shot.width / 2).sumOf { x -> (card - android.graphics.Color.red(shot.getPixel(x, y))).coerceAtLeast(0) } }
        }
        val before = ink("12월 25일 결제가 1건 있어요")
        rule.mainClock.autoAdvance = false
        rule.onNode(day("12월 26일, 일정 없음")).performClick()
        val inks = List(16) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            ink("12월 26일은 나갈 돈이 없어요")
        }
        assertTrue("$before $inks", inks.all { it > before * .4 })
    }

    /** 떠나는 일정은 눌리지 않지만, 그 위에서 시작한 밀기는 화면이 바로 받는다. */
    @Test fun thePageScrollsFromWhereOldPlansAreLeaving() {
        example(Scenario.DISCOVERY)
        click(day("12월 25일, 결제 1건, 9,000원"))
        val row = rule.onNode(hasText("구독료 · 예정") and hasClickAction()).performScrollTo()
        rule.waitForIdle()
        val at = row.fetchSemanticsNode().boundsInRoot.center
        rule.mainClock.autoAdvance = false
        rule.onNode(day("12월 26일, 일정 없음")).performClick()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(48)
        rule.waitForIdle()
        val before = top("12월 26일은 나갈 돈이 없어요")
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { swipe(at, at - Offset(0f, 120.dp.toPx()), 100) }
        rule.waitForIdle()
        val after = top("12월 26일은 나갈 돈이 없어요")
        assertTrue("$before $after", before - after > 100)
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { click(at) }
        rule.mainClock.advanceTimeBy(2_000)
        rule.onNodeWithContentDescription("뒤로").assertDoesNotExist()
    }

    /** 다음 달은 오른쪽에서, 이전 달은 왼쪽에서 온다. */
    @Test fun monthsComeFromTheSideTheyAreOn() {
        example(Scenario.TRIP)
        rule.mainClock.autoAdvance = false
        fun left(matcher: SemanticsMatcher) = rule.onNode(matcher).fetchSemanticsNode().boundsInRoot.left
        fun turn(arrow: String, cell: SemanticsMatcher, name: String): Pair<Float, Float> {
            rule.onNodeWithContentDescription(arrow).performClick()
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(64)
            // 떠나는 달의 날짜는 읽히지 않는다.
            assertEquals(31, cells().size)
            val early = left(cell) to left(hasText(name))
            rule.mainClock.advanceTimeBy(1_000)
            return (early.first - left(cell)) to (early.second - left(hasText(name)))
        }
        val (nextGrid, nextName) = turn("다음 달 보기", day("1월 5일, 결제 1건, 24,000원"), "2027년 1월")
        assertTrue("$nextGrid $nextName", nextGrid > 0 && nextName > 0)
        val (backGrid, backName) = turn("이전 달 보기", day("12월 14일, 결제 1건, 15,000원, 저축·이체 1건, 500,000원"), "12월")
        assertTrue("$backGrid $backName", backGrid < 0 && backName < 0)
    }

    @Test fun swipingTheCalendarTurnsTheMonth() {
        example(Scenario.TRIP)
        fun grid(gesture: TouchInjectionScope.() -> Unit) {
            rule.onAllNodes(hasContentDescription("15일", substring = true) and hasClickAction()).onFirst().performTouchInput(gesture)
            rule.waitForIdle()
        }
        grid { swipe(center, center + Offset(-120.dp.toPx(), 0f), 300) }
        exists("2027년 1월")
        rule.onNode(day("1월 5일, 결제 1건, 24,000원")).assertIsSelected()
        // 조금만 밀다 멈추면 그대로고, 누른 날이 골라지지도 않는다.
        grid { down(center); moveBy(Offset(-30.dp.toPx(), 0f)); repeat(5) { move(100) }; up() }
        exists("2027년 1월")
        rule.onNode(day("1월 5일, 결제 1건, 24,000원")).assertIsSelected()
        // 밀다가 마음을 바꿔 반대로 튕기면 그대로다. 반대쪽 달로 넘어가지 않는다.
        grid { down(center); repeat(5) { moveBy(Offset(-24.dp.toPx(), 0f)) }; repeat(4) { moveBy(Offset(20.dp.toPx(), 0f)) }; up() }
        exists("2027년 1월")
        grid { swipe(center, center + Offset(120.dp.toPx(), 0f), 300) }
        exists("12월")
        // 이번 달보다 앞으로는 가지 않는다.
        grid { swipe(center, center + Offset(120.dp.toPx(), 0f), 300) }
        rule.onNode(day("오늘 12월 20일, 일정 없음")).assertIsSelected()
    }

    @Test fun theNextMonthsShowTheirOwnTotalAndStopAfterAYear() {
        example(Scenario.TRIP)
        click(hasContentDescription("다음 달 보기"))
        rule.onNode(hasText("2027년 1월") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
        exists("1월 정기지출")
        exists("결제 5건 예정")
        rule.onNodeWithText("이번 달 정기지출").assertDoesNotExist()
        rule.onNode(day("1월 5일, 결제 1건, 24,000원")).assertIsSelected()
        click(day("1월 15일, 만기 1건, 5,000,000원"))
        exists("1월 15일 일정이 1건 있어요")
        exists("예금 만기")
        repeat(11) { click(hasContentDescription("다음 달 보기")) }
        exists("2027년 12월")
        rule.onNodeWithContentDescription("다음 달 보기").assertIsNotEnabled()
        click(hasContentDescription("이전 달 보기"))
        exists("2027년 11월")
        click(hasContentDescription("오늘로 돌아가기"))
        rule.onNode(day("오늘 12월 20일, 일정 없음")).assertIsSelected()
        // 이번 달 합계는 정기지출 화면을 연다.
        click(hasText("이번 달 정기지출"))
        exists("지출 구성")
    }

    @Test fun incomeAndSavingsOpenTheirOwnScreens() {
        example(Scenario.TRIP)
        exists("들어올 돈")
        exists("저축·이체·만기")
        click(day("12월 14일, 결제 1건, 15,000원, 저축·이체 1건, 500,000원"))
        exists("12월 14일 결제가 1건 있었어요")
        exists("보험료")
        exists("여행 적금")
        click(day("12월 10일, 들어올 돈 1건, 3,000,000원"))
        exists("12월 10일 일정이 1건 있었어요")
        click(hasText("+3,000,000원"))
        rule.assertRow("금액", "3,000,000원")
    }

    @Test fun everythingElseFollowsTheCalendarInOrder() {
        example(Scenario.DISCOVERY)
        inOrder("이번 달 정기지출", "오늘은 나갈 돈이 없어요", "해지한 구독 2개,\n정말 결제가 멈췄나요?", "LEAP의 제안", "새로 발견한 정기결제", "앞으로 나갈 돈")
        example(Scenario.TRIP)
        inOrder("이번 달 정기지출", "오늘은 나갈 돈이 없어요", "LEAP의 제안", "가족 여행", "월급과 정기이체", "앞으로 나갈 돈")
        example(Scenario.DETECTION)
        inOrder("오늘은 나갈 돈이 없어요", "해지한 구독 1개,\n정말 결제가 멈췄나요?", "LEAP의 제안", "결제 자동 감지", "앞으로 나갈 돈")
    }

    @Test fun todaysPaymentsAreListedWithoutAddingCurrencies() {
        val today = LocalDate.now()
        live(Ledger(emptyList(), List(5) { expense("e$it", "구독 $it", 1_000L * (it + 1), today.dayOfMonth) } +
            expense("usd", "외국 서비스", 2_000, today.dayOfMonth, Currency.USD)))
        rule.onNode(day("오늘 ${today.monthValue}월 ${today.dayOfMonth}일, 결제 6건, 15,000원 + USD 20.00")).assertIsSelected()
        exists("오늘 결제가 6건 있어요")
        exists("합계 15,000원 + USD 20.00")
        exists("지난 일정 0원 · 오늘부터 15,000원")
        // 바로 위에서 보여 준 오늘 결제를 아래 목록에 한 번 더 적지 않는다.
        rule.onNodeWithText("남은 결제 일정").assertDoesNotExist()
        for (name in listOf("구독 0", "구독 4", "외국 서비스")) rule.onAllNodesWithText(name).assertCountEquals(1)
        exists("직접 등록한 일정이에요. 실제 결제 여부는 명세서에서 확인해 주세요.")
    }

    /** 달력에서 고른 날에 등록하면 며칠인지 다시 묻지 않는다. 오늘이면 그대로 묻는다. */
    @Test fun addingFromAPickedDateKeepsThatDate() {
        val now = LocalDate.now()
        val other = if (now.dayOfMonth == 14) 15 else 14
        live(Ledger(emptyList(), listOf(expense("a", "구독", 1_000, other))))
        click(day("${now.monthValue}월 ${other}일, 결제 1건, 1,000원"))
        click(hasContentDescription("정기지출 추가"))
        rule.press("디즈니+")
        rule.answer("expenseAmount", "9900")
        rule.press("매월")
        exists("더 챙길 게 있나요?")
        rule.press("건너뛰기")
        rule.assertRow("결제일", "${other}일")
        rule.save("지출 저장")
        assertEquals(other, FollowUpStore.read(context).expenses.single { it.id != "a" }.day)
        click(hasContentDescription("오늘로 돌아가기"))
        click(hasContentDescription("정기지출 추가"))
        rule.press("왓챠")
        rule.answer("expenseAmount", "7900")
        rule.press("매월")
        exists("매월 며칠에 나가나요?")
    }
    @Test fun aYearlyPaymentWaitsInItsOwnMonth() {
        val due = LocalDate.now().withDayOfMonth(1).plusMonths(2)
        live(Ledger(emptyList(), listOf(expense("year", "연간 구독", 120_000, 1).copy(every = 12, first = due.toEpochDay()))))
        rule.onNodeWithContentDescription("0원").assertExists()
        exists("예정된 결제가 없어요")
        exists("이번 달에 나갈 정기지출이 없어요")
        click(hasContentDescription("다음 달 보기"))
        exists("예정된 결제가 없어요")
        click(hasContentDescription("다음 달 보기"))
        rule.onNodeWithContentDescription("120,000원").assertExists()
        exists("결제 1건 예정")
        exists("${due.monthValue}월 1일 결제가 1건 있어요")
    }

    @Test fun aSalaryOrMaturityAloneStillShowsTheCalendar() {
        val day = if (LocalDate.now().dayOfMonth == 7) 8 else 7
        live(Ledger(emptyList(), emptyList(), listOf(BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, day))))
        rule.onNodeWithContentDescription("다음 달 보기").assertExists()
        rule.onNodeWithText("이번 달 정기지출").assertDoesNotExist()
        exists("오늘은 나갈 돈이 없어요")
        inOrder("오늘은 나갈 돈이 없어요", "구독과 고정비를\n한곳에서 관리해요", "구독 해지 안내")
        val now = LocalDate.now()
        live(Ledger(emptyList(), emptyList(), holdings = listOf(Holding("dep", AssetKind.DEPOSIT, "정기예금",
            mapOf(YearMonth.of(now.year, now.monthValue) to 1_000_000L), now.toEpochDay(), now.toEpochDay()))))
        exists("오늘 일정이 1건 있어요")
        click(hasText("예금 만기"))
        rule.onNodeWithText("구독 해지 안내").assertDoesNotExist()
    }

    @Test fun nothingRegisteredKeepsTheFirstGuide() {
        live(Ledger(emptyList(), emptyList()))
        rule.onNodeWithContentDescription("다음 달 보기").assertDoesNotExist()
        exists("구독과 고정비를\n한곳에서 관리해요")
        // 해지 주소를 아는 서비스가 늘어도 첫 화면에는 몇 곳만 권한다.
        assertEquals(5, subscriptionServices.count { rule.onAllNodes(hasText(it.name) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() })
        example(Scenario.FIRST)
        rule.onNodeWithContentDescription("다음 달 보기").assertDoesNotExist()
        exists("어떤 구독을\n해지하고 싶나요?")
    }

    @Test fun thePickedDateSurvivesRotationAndResetsWithTheDay() {
        live(Ledger(emptyList(), listOf(expense("a", "구독", 1_000, 10))))
        val now = LocalDate.now()
        val next = now.withDayOfMonth(1).plusMonths(1)
        click(hasContentDescription("다음 달 보기"))
        val picked = day("${next.monthValue}월 12일, 일정 없음")
        click(picked)
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        rule.onNode(picked).assertIsSelected()
        // 어제 고른 날은 오늘까지 남지 않는다.
        rule.runOnIdle {
            ConceptModel::class.java.getDeclaredMethod("setState", ConceptUiState::class.java)
                .apply { isAccessible = true }(model, model.state.copy(today = model.state.today - 1))
        }
        rule.waitForIdle()
        val yesterday = now.minusDays(1)
        rule.onNode(hasContentDescription("오늘 ${yesterday.monthValue}월 ${yesterday.dayOfMonth}일", substring = true)).assertIsSelected()
        click(hasContentDescription("다음 달 보기"))
        rule.runOnIdle { model.refreshDay() }
        rule.waitForIdle()
        rule.onNode(hasContentDescription("오늘 ${now.monthValue}월 ${now.dayOfMonth}일", substring = true)).assertIsSelected()
    }

    private fun cells() = rule.onAllNodes(hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected) and
        hasContentDescription("월 ", substring = true)).fetchSemanticsNodes()

    private fun checkCells() {
        val target = with(rule.density) { 48.dp.toPx() } - 1
        val cells = cells()
        assertEquals(31, cells.size)
        val screen = rule.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().size.width
        for (cell in cells) {
            assertTrue("${cell.config} ${cell.size}", cell.size.width >= target && cell.size.height >= target)
            assertTrue(cell.positionInRoot.x >= 0 && cell.positionInRoot.x + cell.size.width <= screen)
        }
        // 한 주의 칸은 높이가 같아 줄이 어긋나지 않는다.
        assertEquals(1, cells.map { it.size.height }.distinct().size)
    }

    private fun checkText(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(text).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
        val layout = layouts.single()
        assertFalse("$text is cut", layout.didOverflowHeight || (0 until layout.lineCount).any { layout.getLineRight(it) > layout.size.width })
    }

    @Test fun everyDateIsLargeEnoughToTap() {
        example(Scenario.DISCOVERY)
        checkCells()
        // 카드 가장자리까지 넓힌 일요일과 토요일 칸도 눌린다.
        for (label in listOf("12월 27일, 일정 없음", "12월 26일, 일정 없음")) {
            click(day(label))
            rule.onNode(day(label)).assertIsSelected()
        }
    }

    @Test @Config(fontScale = 2f) fun largeTextFitsTheCalendar() {
        example(Scenario.TRIP)
        checkCells()
        checkText("오늘은 나갈 돈이 없어요")
        click(hasContentDescription("다음 달 보기"))
        checkCells()
        listOf("2027년 1월", "1월 정기지출", "결제 5건 예정", "저축·이체·만기").forEach(::checkText)
    }
}
