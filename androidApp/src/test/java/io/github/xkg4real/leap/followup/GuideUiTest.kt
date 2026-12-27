package io.github.xkg4real.leap.followup

import android.app.Application
import android.content.Context
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.GuideStore
import io.github.xkg4real.leap.concept.Navigation
import io.github.xkg4real.leap.concept.Page
import io.github.xkg4real.leap.concept.tapTab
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
            context.getSharedPreferences("guide", Context.MODE_PRIVATE).edit().clear().commit()
        }
        override fun before() { clear(); TestKeys.register() }
        override fun after() = try { clear() } finally { TestKeys.unregister() }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private val card = hasTestTag("first-guide")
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

    /** 카드에 적은 이름이 실제로 누를 수 있는 단추이고, 카드에 가리지 않고 온전히 보인다. */
    private fun assertPressesAreVisible(tab: GuideTab) {
        val top = rule.onNode(card).fetchSemanticsNode().boundsInRoot.top
        for (press in Guide.step(tab).presses) {
            val target = if (press == Guide.ASK_FIELD) hasTestTag("assistant-input") else hasText(press) and hasClickAction()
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
            Triple(GuideTab.TODAY, "정기지출 추가", "결제 문구 붙여 넣기"), Triple(GuideTab.TODAY, "해지 방법 찾기", "어떤 구독을 해지하나요?"),
            Triple(GuideTab.SPACES, "정기지출", "고정비"), Triple(GuideTab.SPACES, "자산", "첫 자산 적기"),
            Triple(GuideTab.GOALS, "목표 만들기", "목표 이름"), Triple(GuideTab.GOALS, "점검 일정", "예정된 점검"),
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
        tap("선택한 상황 체험하기")
        tap("다시 시작")
        await(hasText("예시", substring = true))
        noCard()
        rule.tapTab("내 정보")
        rule.onNodeWithText("사용법").assertDoesNotExist()
        tap("내 기록으로 돌아가기")
        await(card)
    }

    @Test fun everyLineOfTheManualOpensAScreen() {
        await(card)
        val shown = listOf("항목 선택", "결제 문구", "반복 결제와", "입출금", "첫 자산 적기", "정기지출", "묻거나 기록할 내용", "결제일 알림",
            "어떤 구독을 해지하나요?", "해지 진행", "목표 이름", "백업 파일 만들기")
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
    }

    @Config(fontScale = 2f)
    @Test fun hugeTextScrollsInsideTheCard() = awaitTitleAndButtons()

    private fun awaitTitleAndButtons() {
        await(hasText(Guide.step(GuideTab.TODAY).title))
        val box = rule.onNode(card).fetchSemanticsNode().boundsInRoot
        val screen = rule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("$box / $screen", box.top > 150 * 3 * if (screen.height > 1500) 1f else .5f)
        for (label in listOf("건너뛰기", "다음")) rule.onNodeWithText(label).assertIsDisplayed()
        tap("다음")
        await(hasText(Guide.step(GuideTab.SPACES).title))
    }
}
