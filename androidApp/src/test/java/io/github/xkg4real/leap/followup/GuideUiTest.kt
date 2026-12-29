package io.github.xkg4real.leap.followup

import android.app.Application
import android.content.Context
import android.graphics.Insets
import android.view.WindowInsets
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.ConceptModel
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.Idea
import io.github.xkg4real.leap.concept.IdeaPage
import io.github.xkg4real.leap.concept.GuideStore
import io.github.xkg4real.leap.concept.Navigation
import io.github.xkg4real.leap.concept.Page
import io.github.xkg4real.leap.concept.Priority
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.guide.Guide
import io.github.xkg4real.leap.guide.GuideTab
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 앱을 처음 연 사람이 보는 안내와 사용법. 카드가 말하는 이름과 실제 화면이 어긋나면 실패한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w360dp-h780dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GuideUiTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        private fun clear() {
            listOf("follow-ups.v1", "detection.v1").forEach { File(context.noBackupFilesDir, it).delete() }
            listOf("guide", "spaces").forEach { context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
        }
        override fun before() { clear(); TestKeys.register() }
        override fun after() = try { clear() } finally { TestKeys.unregister() }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private val card = hasTestTag("first-guide")
    private val field = hasTestTag("assistant-input")
    private val pages get() = ViewModelProvider(rule.activity)[Navigation::class.java]
    private fun await(matcher: SemanticsMatcher) {
        rule.waitUntil(8_000) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }
    private fun tap(label: String) {
        await(hasText(label) and hasClickAction())
        val node = rule.onAllNodes(hasText(label) and hasClickAction()).onFirst()
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
        rule.waitForIdle()
    }
    private fun awaitCard(tab: GuideTab, seen: Int) {
        await(hasText(Guide.step(tab).title))
        await(hasText("$seen/5"))
    }
    private fun noCard() {
        rule.waitForIdle()
        rule.onNode(card).assertDoesNotExist()
    }
    private fun saved() = GuideStore.saved(context)

    /** 좁은 화면에서도 카드가 가장 먼저 말하는 단추는 잘리지 않고 보인다. */
    private fun assertFirstPressIsVisible(tab: GuideTab) {
        val target = hasText(Guide.step(tab).tips.first().press) and hasClickAction()
        rule.waitUntil("$tab 첫 단추가 보일 때까지", 5_000) {
            val node = rule.onAllNodes(target).fetchSemanticsNodes().firstOrNull() ?: return@waitUntil false
            node.boundsInRoot.height >= node.size.height - 2 && node.boundsInRoot.bottom <= rule.onNode(card).fetchSemanticsNode().boundsInRoot.top + 1
        }
    }

    /** 카드에 적은 이름이 실제로 누를 수 있는 단추이고, 카드에 가리지 않고 온전히 보인다. */
    private fun assertPressesAreVisible(tab: GuideTab) {
        val top = rule.onNode(card).fetchSemanticsNode().boundsInRoot.top
        for (press in Guide.step(tab).presses) {
            val target = if (press == Guide.ASK_FIELD) field else hasText(press) and hasClickAction() and !field
            val node = rule.onNode(target)
            node.assertIsDisplayed()
            val box: Rect = node.fetchSemanticsNode().boundsInRoot
            assertTrue("$press 위치 $box, 카드 $top", box.height > 0 && box.bottom <= top + 1)
        }
    }

    @Test fun fiveCardsPointAtButtonsOnTheScreenAndNeverComeBack() {
        for ((index, tab) in GuideTab.entries.withIndex()) {
            awaitCard(tab, index + 1)
            assertPressesAreVisible(tab)
            if (index < 4) {
                rule.onNodeWithText("건너뛰기").assertIsDisplayed()
                tap("다음")
            }
        }
        rule.onNodeWithText("건너뛰기").assertDoesNotExist()
        tap("시작하기")
        noCard()
        assertEquals(Page.HOME, pages.current.page)
        assertEquals("DONE", saved())
        rule.activityRule.scenario.recreate()
        await(hasText("정기지출 추가"))
        noCard()
    }

    @Test fun whatTheCardSaysIsWhatHappens() {
        awaitCard(GuideTab.TODAY, 1)
        val opened = listOf(
            Triple(GuideTab.TODAY, "정기지출 추가", "결제 문구 붙여 넣기"),
            Triple(GuideTab.SPACES, "정기지출", "고정비"), Triple(GuideTab.SPACES, "자산", "첫 자산 적기"),
            Triple(GuideTab.GOALS, "목표 만들기", "어떤 목표를 세울까요?"), Triple(GuideTab.GOALS, "점검 일정", "예정된 점검"),
            Triple(GuideTab.MORE, "사용법", "무엇을 하고 싶으세요?"), Triple(GuideTab.MORE, "체험 시나리오", "선택한 상황 체험하기"),
        )
        for ((tab, press, shown) in opened) {
            rule.tapTab(listOf("오늘", "공간", "LEAP AI", "목표", "내 정보")[tab.ordinal])
            await(card)
            tap(press)
            await(hasText(shown, substring = true))
            // 하위 화면에서는 가리지 않는다.
            noCard()
            rule.onNodeWithContentDescription("뒤로").performClick()
            await(card)
        }
        // 서비스와 결제한 곳을 차례로 고르면 해지 순서가 나온다.
        rule.tapTab("오늘")
        await(card)
        tap("해지 방법 찾기")
        tap("넷플릭스")
        await(hasText("어디에서 결제했나요?"))
        tap("서비스 직접 결제")
        await(hasText("해지 순서"))
        rule.runOnUiThread { pages.select(Page.HOME) }
        rule.tapTab("LEAP AI")
        await(card)
        val example = Guide.step(GuideTab.ASSISTANT).tips.first().press
        rule.onNode(hasText(example) and hasClickAction()).performClick()
        rule.onNodeWithTag("assistant-input").assertTextContains(example)
    }

    @Test fun skippingEndsItAndTheManualStartsItAgain() {
        awaitCard(GuideTab.TODAY, 1)
        tap("건너뛰기")
        noCard()
        assertEquals("DONE", saved())
        await(hasText("‘내 정보 → 사용법’에서 다시 볼 수 있어요"))
        rule.tapTab("내 정보")
        tap("사용법")
        tap("처음 안내 다시 보기")
        awaitCard(GuideTab.TODAY, 1)
        assertEquals("TODAY", saved())
    }

    @Test fun aConversationDoesNotLeaveTheGuideUnfinished() {
        awaitCard(GuideTab.TODAY, 1)
        rule.tapTab("LEAP AI")
        awaitCard(GuideTab.ASSISTANT, 2)
        tap("건너뛰기")
        await(hasText("‘내 정보 → 사용법’에서 다시 볼 수 있어요"))
        // 알림은 처음 할 말과 입력란을 가리지 않는다.
        val toast = rule.onNodeWithTag("toast").fetchSemanticsNode().boundsInRoot
        val openers = rule.onNodeWithTag("openers").fetchSemanticsNode().boundsInRoot
        assertTrue("$toast / $openers", toast.height > 0 && toast.bottom <= openers.top)
        rule.onNodeWithTag("assistant-input").performTextInput("이번 달 정기지출 얼마야?")
        rule.onNodeWithTag("assistant-input").performImeAction()
        rule.waitUntil(8_000) { pages.assistant.started }
        rule.runOnUiThread { pages.select(Page.MORE); pages.push(Page.HELP, "", null) }
        tap("처음 안내 다시 보기")
        // 대화가 있는 LEAP AI에는 카드가 나오지 않으므로 이미 본 것으로 세고 건너간다.
        for ((index, tab) in (GuideTab.entries - GuideTab.ASSISTANT).withIndex()) {
            awaitCard(tab, index + 2)
            if (index < 3) tap("다음")
        }
        // 끝내지 않고 도중에 다시 시작해도 같다.
        rule.runOnUiThread { pages.select(Page.MORE); pages.push(Page.HELP, "", null) }
        tap("처음 안내 다시 보기")
        awaitCard(GuideTab.TODAY, 2)
        rule.runOnUiThread { pages.select(Page.GOALS) }
        awaitCard(GuideTab.GOALS, 3)
        tap("다음")
        awaitCard(GuideTab.SPACES, 4)
        tap("다음")
        awaitCard(GuideTab.MORE, 5)
        tap("시작하기")
        assertEquals("DONE", saved())
    }

    /** 순서를 바꾸는 동안에는 누르면 열리는 카드가 없고, 숨긴 공간은 화면에 없다. */
    @Test fun aSpaceThatIsNotOnTheScreenIsNotNamed() {
        rule.tapTab(Page.SPACES.label)
        awaitCard(GuideTab.SPACES, 2)
        tap("편집")
        noCard()
        rule.onNode(hasText("자산") and isToggleable()).performScrollTo().performClick()
        rule.onNodeWithText("완료").performScrollTo()
        tap("완료")
        awaitCard(GuideTab.SPACES, 2)
        val (shown, hidden) = Guide.step(GuideTab.SPACES).tips
        rule.onNodeWithText(shown.sentence).assertExists()
        rule.onNodeWithText(hidden.sentence).assertDoesNotExist()
        // 순서를 바꾸다 말고 안내를 다시 시작해도 카드가 나온다.
        tap("편집")
        rule.runOnUiThread { pages.push(Page.HELP, "", null) }
        tap("처음 안내 다시 보기")
        awaitCard(GuideTab.TODAY, 1)
        tap("다음")
        awaitCard(GuideTab.SPACES, 2)
    }

    @Test fun aTabOpenedForOneRecordHasNoCard() {
        awaitCard(GuideTab.TODAY, 1)
        rule.runOnUiThread { pages.push(Page.GOALS, "trip", null) }
        noCard()
        assertEquals("보지 않은 탭을 본 것으로 세지 않는다", "TODAY", saved())
    }

    @Test fun writingTheFirstExpenseDoesNotEndIt() {
        awaitCard(GuideTab.TODAY, 1)
        tap("다음")
        awaitCard(GuideTab.SPACES, 2)
        rule.runOnUiThread { FollowUpStore.write(context, Ledger(emptyList(), listOf(Expense("rent", "월세", 550_000, 1, fixed = true)))) }
        rule.activityRule.scenario.recreate()
        rule.tapTab("오늘")
        awaitCard(GuideTab.TODAY, 2)
        assertEquals("TODAY,SPACES", saved())
        // 이미 본 탭으로 돌아와도 다음은 아직 보지 않은 탭이다.
        tap("다음")
        awaitCard(GuideTab.ASSISTANT, 3)
    }

    @Test fun itStaysOutOfTheExamples() {
        awaitCard(GuideTab.TODAY, 1)
        rule.tapTab("내 정보")
        tap("체험 시나리오")
        tap("일반 사용")
        tap("선택한 상황 체험하기")
        tap("둘러보기")
        await(hasText("예시", substring = true))
        noCard()
        rule.tapTab("내 정보")
        rule.onNodeWithText("사용법").assertDoesNotExist()
        rule.tapTab("LEAP AI")
        await(hasTestTag("assistant-input"))
        rule.onNodeWithTag("assistant-input").performTextInput("이번 달 정기지출 얼마야?")
        rule.onNodeWithTag("assistant-input").performImeAction()
        rule.waitUntil(8_000) { pages.assistant.started }
        rule.runOnUiThread { pages.select(Page.MORE) }
        tap("내 기록으로 돌아가기")
        await(card)
        assertFalse("예시에서 나눈 대화로 LEAP AI를 본 것으로 세지 않는다", "ASSISTANT" in saved().orEmpty())
        rule.tapTab("LEAP AI")
        await(hasText(Guide.step(GuideTab.ASSISTANT).title))
    }

    /** 물은 말을 보내면 답을 기다리는 동안에도 카드가 다시 나오지 않는다. */
    @Test fun askingPutsTheCardAwayAtOnce() {
        awaitCard(GuideTab.TODAY, 1)
        rule.tapTab("LEAP AI")
        awaitCard(GuideTab.ASSISTANT, 2)
        rule.onNodeWithTag("assistant-input").performTextInput("이번 달 정기지출 얼마야?")
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("assistant-input").performImeAction()
        rule.mainClock.advanceTimeByFrame()
        var waited = 0
        val start = System.currentTimeMillis()
        while (!pages.assistant.started && System.currentTimeMillis() - start < 8_000) {
            rule.waitForIdle()
            if (!pages.assistant.started) {
                rule.onNode(card).assertDoesNotExist()
                waited++
            }
            rule.mainClock.advanceTimeByFrame()
            Thread.sleep(2)
        }
        assertTrue("답을 기다리는 장면을 보았다: $waited", waited > 10)
        rule.mainClock.autoAdvance = true
        noCard()
    }

    /** 정기지출이 없어도 적은 내용이 맨 위에 와서 카드가 말하던 단추를 민다. 보이지 않는 단추를 누르라고 하지 않는다. */
    private fun shortensTheCard(write: ConceptModel.() -> Unit) {
        awaitCard(GuideTab.TODAY, 1)
        rule.runOnUiThread { ViewModelProvider(rule.activity)[ConceptModel::class.java].write() }
        await(hasText(Guide.step(GuideTab.TODAY, recorded = true).title))
        rule.onNodeWithText(Guide.step(GuideTab.TODAY).title).assertDoesNotExist()
        rule.onNodeWithText("정기지출 추가", useUnmergedTree = true).assertExists()
    }
    @Test fun aSalaryAloneShortensTheCardOnToday() =
        shortensTheCard { saveBankPlan(BankPlan("salary", BankKind.SALARY, "월급", 3_000_000, 25)) {} }
    @Test fun aGoalAloneShortensTheCardOnToday() =
        shortensTheCard { saveGoal(Goal("trip", "여행", GoalKind.SAVINGS, 1_000_000, state.currentMonth, state.currentMonth.plusMonths(12))) {} }
    /** 만기가 없는 자산은 오늘 화면에 없지만, 한 달 넘게 확인하지 않으면 제안이 맨 위에 온다. */
    @Test fun anOldBalanceAloneShortensTheCardOnToday() = shortensTheCard {
        val day = state.today - 40
        saveHolding(Holding("old", AssetKind.DEPOSIT, "예금", mapOf(YearMonth.from(LocalDate.ofEpochDay(day)) to 1_000_000L), day)) {}
    }
    /** 결제 알림에서 나온 제안은 직접 적은 것이 아니라서, 숨겨도 처음 카드가 그대로다. */
    @Test fun hidingAnIdeaFromAnAlertKeepsTheFirstCard() {
        awaitCard(GuideTab.TODAY, 1)
        val model = ViewModelProvider(rule.activity)[ConceptModel::class.java]
        val idea = Idea(Priority.REVIEW, "급여로 추정되는 입금", "알림", "일정 대조", "income", IdeaPage.BANK_FORM, "event:1")
        rule.runOnUiThread { model.pauseIdea(idea.key) {} }
        rule.waitUntil(8_000) {
            rule.waitForIdle()
            model.state.ideaPauses.isNotEmpty()
        }
        rule.waitForIdle()
        rule.onNodeWithText(Guide.step(GuideTab.TODAY).title).assertExists()
    }
    @Test fun aCheckAloneShortensTheCardOnToday() =
        shortensTheCard { saveTask(CheckTask("check", "월말 확인", state.today + 11)) {} }

    @Test fun everyLineOfTheManualOpensAScreen() {
        await(card)
        val shown = listOf("무엇을 내고 있나요?", "결제 문구", "반복 결제와", "입출금", "첫 자산 적기", "정기지출", "묻거나 기록할 내용", "등록한 정기지출이 없어요",
            "어떤 구독을 해지하나요?", "해지 진행", "어떤 목표를 세울까요?", "백업 파일 만들기")
        val items = Guide.manual(automatic = true).flatMap { it.items }
        assertEquals(shown.size, items.size)
        for ((item, text) in items.zip(shown)) {
            rule.runOnUiThread { pages.select(Page.MORE); pages.push(Page.HELP, "", null) }
            rule.waitForIdle()
            tap(item.title)
            assertNotEquals(item.title, Page.HELP, pages.current.page)
            await(hasText(text, substring = true))
        }
    }

    // 가로 화면이나 아주 큰 글자에서도 단추를 누를 수 있고 설명하는 화면이 남는다.
    @Config(qualifiers = "ko-rKR-w780dp-h360dp-land-xxhdpi")
    @Test fun aShortScreenKeepsOneLine() {
        awaitTitleAndButtons()
        assertTrue(rule.onNode(card).fetchSemanticsNode().boundsInRoot.height < 100 * 3)
        // 글을 줄여도 화면 읽기에서는 누를 곳과 결과를 들을 수 있다.
        rule.onNode(hasContentDescription(Guide.step(GuideTab.SPACES).tips.first().sentence, substring = true)).assertExists()
    }

    @Config(fontScale = 2f)
    @Test fun hugeTextScrollsInsideTheCard() = awaitTitleAndButtons()

    /** 위아래에 시스템 막대가 있는 휴대폰. */
    private fun bars() = rule.runOnUiThread {
        val edge = (24 * context.resources.displayMetrics.density).toInt()
        rule.activity.window.decorView.dispatchApplyWindowInsets(WindowInsets.Builder()
            .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, edge, 0, 0)).setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, edge)).build())
    }

    // 자리가 좁아도 카드가 누르라고 하는 입력란은 눌려 납작해지지 않는다.
    @Config(qualifiers = "ko-rKR-w780dp-h360dp-land-xxhdpi")
    @Test fun theQuestionFieldKeepsItsHeightOnAShortScreen() = theQuestionFieldKeepsItsHeight()

    @Config(qualifiers = "ko-rKR-w360dp-h640dp-xxhdpi", fontScale = 2f)
    @Test fun theQuestionFieldKeepsItsHeightInHugeText() = theQuestionFieldKeepsItsHeight()

    private fun theQuestionFieldKeepsItsHeight() {
        bars()
        await(hasText(Guide.step(GuideTab.TODAY).title))
        rule.tapTab("LEAP AI")
        await(hasText(Guide.step(GuideTab.ASSISTANT).title))
        val beside = rule.onNode(field).fetchSemanticsNode().boundsInRoot
        val top = rule.onNode(card).fetchSemanticsNode().boundsInRoot.top
        assertTrue("$beside / $top", beside.bottom <= top + 1)
        assertFirstPressIsVisible(GuideTab.ASSISTANT)
        for (label in listOf("건너뛰기", "다음")) rule.onNodeWithText(label).assertIsDisplayed()
        tap("건너뛰기")
        noCard()
        assertEquals(rule.onNode(field).fetchSemanticsNode().boundsInRoot.height, beside.height, 1f)
    }

    @Test fun theExampleIsStillThereWhenTheCardComesBackToADraft() {
        val example = Guide.step(GuideTab.ASSISTANT).tips.first().press
        awaitCard(GuideTab.TODAY, 1)
        rule.tapTab("LEAP AI")
        awaitCard(GuideTab.ASSISTANT, 2)
        rule.onNodeWithTag("assistant-input").performTextInput("커피")
        rule.waitForIdle()
        assertPressesAreVisible(GuideTab.ASSISTANT)
        tap(example)
        rule.onNodeWithTag("assistant-input").assertTextContains(example)
        assertPressesAreVisible(GuideTab.ASSISTANT)
    }

    private fun awaitTitleAndButtons() {
        await(hasText(Guide.step(GuideTab.TODAY).title))
        val box = rule.onNode(card).fetchSemanticsNode().boundsInRoot
        val screen = rule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("$box / $screen", box.top > 150 * 3 * if (screen.height > 1500) 1f else .5f)
        for (label in listOf("건너뛰기", "다음")) rule.onNodeWithText(label).assertIsDisplayed()
        assertFirstPressIsVisible(GuideTab.TODAY)
        tap("다음")
        await(hasText(Guide.step(GuideTab.SPACES).title))
        assertFirstPressIsVisible(GuideTab.SPACES)
        for (tab in listOf(GuideTab.ASSISTANT, GuideTab.GOALS, GuideTab.MORE)) {
            rule.tapTab(listOf("오늘", "공간", "LEAP AI", "목표", "내 정보")[tab.ordinal])
            await(hasText(Guide.step(tab).title))
            assertFirstPressIsVisible(tab)
        }
        rule.runOnUiThread { pages.select(Page.SPACES) }
        await(hasText(Guide.step(GuideTab.SPACES).title))
    }
}
