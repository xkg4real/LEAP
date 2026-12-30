package io.github.xkg4real.leap.concept

import android.app.Application
import android.graphics.Insets
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.TestKeys
import io.github.xkg4real.leap.guide.GuideProgress
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.LocalDate
import kotlin.math.abs

/** 저장하거나 지우거나 뒤로 가서 화면이 떠나는 짧은 동안 무엇이 보이고 무엇이 눌리는지 본다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LeavingUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val today = LocalDate.now()
    private val month = YearMonth.of(today.year, today.monthValue)
    private fun ledger() = FollowUpStore.read(context)

    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            FollowUpStore.write(context, Ledger(emptyList(),
                listOf(Expense("netflix", "넷플릭스", 13_500, 12), Expense("mobile", "통신비", 55_000, 25, fixed = true)),
                bankPlans = listOf(BankPlan("saving", BankKind.SAVINGS, "휴가 적금", 300_000, 5), BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 25)),
                spaces = (1..8).map { CustomSpace("s$it", "모임 $it") },
                holdings = (1..12).map { Holding("h$it", AssetKind.DEPOSIT, "예금 $it", mapOf(month to 1_000_000L * it), today.toEpochDay()) }))
        }
        override fun after() {
            try { File(context.noBackupFilesDir, "follow-ups.v1").delete() } finally { TestKeys.unregister() }
        }
    }

    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    private val nav get() = ViewModelProvider(rule.activity)[Navigation::class.java]
    private val model get() = ViewModelProvider(rule.activity)[ConceptModel::class.java]
    private val dialog get() = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }

    private fun open(page: Page, id: String = "") {
        rule.waitUntil(8_000) { rule.runOnIdle { !model.loading } }
        rule.runOnUiThread {
            nav.select(Page.SPACES)
            nav.push(page, id, null)
        }
        rule.waitForIdle()
    }

    private fun frame() {
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    private fun texts(matcher: SemanticsMatcher) = rule.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes()
        .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }

    /** [label]을 누르고 화면이 다 떠날 때까지 장면마다 [look]을 부른다. 저장은 실제 시간으로 끝난다. */
    private fun leave(label: String, look: () -> Unit) {
        val from = nav.current
        rule.mainClock.autoAdvance = false
        rule.onAllNodes(hasText(label) and hasClickAction()).onLast().performClick()
        val start = System.currentTimeMillis()
        while (nav.current == from && System.currentTimeMillis() - start < 8_000) {
            frame()
            Thread.sleep(5)
        }
        assertNotEquals("$label 뒤에 화면이 바뀐다", from, nav.current)
        repeat(30) {
            frame()
            look()
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    /** 방금 저장한 것을 두고 "같은 이름의 자산이 있어요"라고 묻는 창이 솟지 않는다. */
    @Test fun savingANewRecordAsksNothingWhileThePageLeaves() {
        fun watch(label: String) = leave(label) {
            assertNull(label, dialog)
            assertEquals(label, emptyList<String>(), texts(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).filter { it == "적어 주세요" || "이미" in it || "같은 이름" in it })
        }
        open(Page.ASSET_FORM)
        rule.press("투자"); rule.answer("assetAmount", "5000000"); rule.press("건너뛰기")
        watch("자산 저장")
        open(Page.EXPENSE)
        rule.press("디즈니+"); rule.answer("expenseAmount", "9900"); rule.press("매월"); rule.pickDay(21); rule.press("건너뛰기")
        watch("지출 저장")
        open(Page.SPACE_FORM)
        rule.answer("spaceTitle", "가족 여행"); rule.press("다음")
        watch("공간 만들기")
        assertEquals(listOf(13, 3, 9), ledger().run { listOf(holdings.size, expenses.size, spaces.size) })
    }

    /** 저장하거나 지우면 무엇이 바뀌었는지 말하고, 그 자리에서 되돌릴 수 있다. 떠나는 화면에는 "삭제됐어요"가 비치지 않는다. */
    @Test fun everySaveAndDeleteIsToldAndCanBeTakenBack() {
        fun check(page: Page, id: String, change: () -> Unit, confirm: String, said: String) {
            open(page, id)
            val before = ledger()
            change()
            leave(confirm) {
                val odd = texts(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).filter { "삭제됐" in it || "변경됐" in it || "찾을 수 없" in it }
                assertEquals(said, emptyList<String>(), odd)
            }
            assertNotEquals(said, before, ledger())
            rule.onNodeWithText(said).assertIsDisplayed()
            rule.press("되돌리기")
            rule.waitUntil(8_000) { ledger() == before }
            rule.saved(model)
        }
        val delete: (String) -> () -> Unit = { label -> { rule.press(label) } }
        check(Page.ASSET_FORM, "h1", delete("자산 삭제"), "삭제", "예금 1 자산을 삭제했어요.")
        check(Page.BANK_FORM, "plan:pay", delete("일정 삭제"), "삭제", "월급 일정을 삭제했어요.")
        check(Page.EXPENSE, "netflix", delete("지출 삭제"), "삭제", "넷플릭스 지출을 삭제했어요.")
        check(Page.ASSET_FORM, "h2", { rule.fix("잔액", "assetAmount", "7777777") }, "오늘 금액으로 저장", "예금 2 금액을 저장했어요.")
        check(Page.BANK_FORM, "plan:saving", { rule.fix("금액", "bankAmount", "400000") }, "수정 저장", "휴가 적금 일정을 수정했어요.")
        check(Page.EXPENSE, "mobile", { rule.fix("금액", "expenseAmount", "61000") }, "수정 저장", "통신비 지출을 수정했어요.")
    }

    /** 첫 번째를 뗀 뒤 [gap]장면 뒤에 같은 자리를 다시 누른다. */
    private fun twice(label: String, gap: Int) {
        rule.waitForIdle()
        val at = rule.onAllNodes(hasText(label) and hasClickAction()).onLast().fetchSemanticsNode().boundsInRoot.center
        rule.mainClock.autoAdvance = false
        fun tap() {
            rule.onRoot().performTouchInput { down(at) }
            repeat(3) { frame(); Thread.sleep(16) }
            rule.onRoot().performTouchInput { up() }
        }
        tap()
        repeat(gap) { frame(); Thread.sleep(16) }
        tap()
        repeat(6) { frame() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    /** 단추를 급하게 두 번 누르면 두 번째는 막 바뀐 화면의 같은 자리에 닿는다. 그것으로 다른 화면이 열리거나 답이 골라지지 않는다. */
    @Test fun aHurriedSecondTapDoesNotReachTheNextPage() {
        for (gap in listOf(5, 9, 13)) {
            open(Page.SPACE_DETAIL, Space.ASSET.key)
            rule.onNode(hasText("예금 4") and hasClickAction()).performScrollTo()
            twice("예금 4", gap)
            assertEquals("$gap", Page.ASSET_FORM, nav.current.page)
            assertNull("$gap", dialog)
            rule.onNode(hasText("예금 4") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()

            open(Page.BANK_FORM)
            rule.press("월급"); rule.answer("bankAmount", "3000000"); rule.pickDay(25); rule.press("건너뛰기"); rule.press("건너뛰기")
            twice("일정 저장", gap)
            rule.waitUntil(8_000) { nav.current.page != Page.BANK_FORM }
            rule.waitForIdle()
            assertEquals("$gap", Page.SPACES, nav.current.page)
        }
        // 기다렸다가 누르면 같은 자리도 눌린다.
        open(Page.SPACE_DETAIL, Space.ASSET.key)
        rule.onNode(hasText("예금 4") and hasClickAction()).performScrollTo()
        twice("예금 4", 40)
        assertEquals(Page.ASSET_FORM, nav.current.page)
    }

    /** 글자판의 높이를 창에 알린다. */
    private fun ime(px: Int) = rule.runOnUiThread {
        rule.activity.window.decorView.dispatchApplyWindowInsets(WindowInsets.Builder()
            .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, 48, 0, 0)).setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 48))
            .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, px)).setVisible(WindowInsets.Type.ime(), px > 0).build())
    }

    /** 앱이 청한 뒤 조금 있다가 약 270ms 동안 오르내리는 글자판. */
    private inner class Keyboard {
        val wanted get() = shadowOf(rule.activity.getSystemService(InputMethodManager::class.java)).isSoftInputVisible
        private var height = 0
        private var wait = 0
        private var last = false
        fun run(frames: Int, look: (Int) -> Unit = {}) = repeat(frames) { index ->
            rule.waitForIdle()
            if (wanted != last) { wait = 3; last = wanted }
            if (wait > 0) wait-- else (if (wanted) minOf(600, height + 38) else maxOf(0, height - 38)).let { if (it != height) { height = it; ime(it) } }
            frame()
            look(index)
        }
    }

    @Test fun theKeyboardLeavesWithThePageAndTheListBehindStaysPut() = theListBehindStaysPut()

    /** 처음 안내의 카드가 있는 화면은 글자판이 떠 있는 동안에도 카드의 자리를 비워 둔다. */
    @Test fun theListBehindTheGuideStaysPutUnderTheKeyboardToo() {
        rule.waitUntil(8_000) { rule.runOnIdle { !model.loading } }
        rule.runOnUiThread { model.updateGuide(GuideProgress.started) }
        rule.waitForIdle()
        theListBehindStaysPut { rule.onNodeWithTag("first-guide").assertIsDisplayed() }
    }

    /** 글자판이 다 올라올 높이를 먼저 알리고 그 높이까지 올린다. 실제 휴대폰은 이렇게 알린다. */
    private fun raise(px: Int, look: () -> Unit) {
        val view = rule.activity.window.decorView
        fun insets(ime: Int) = WindowInsets.Builder()
            .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, 48, 0, 0)).setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 48))
            .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, ime)).setVisible(WindowInsets.Type.ime(), true).build()
        val animation = WindowInsetsAnimation(WindowInsets.Type.ime(), null, 280)
        rule.runOnUiThread {
            view.dispatchWindowInsetsAnimationPrepare(animation)
            view.dispatchApplyWindowInsets(insets(px))
            view.dispatchWindowInsetsAnimationStart(animation, WindowInsetsAnimation.Bounds(Insets.NONE, Insets.of(0, 0, 0, px)))
        }
        for (step in 1..18) {
            rule.runOnUiThread { view.dispatchWindowInsetsAnimationProgress(insets(px * step / 18), listOf(animation)) }
            frame()
            look()
        }
        rule.runOnUiThread { view.dispatchWindowInsetsAnimationEnd(animation) }
        repeat(40) { frame(); look() }
    }

    /** 글자판이 오르기 시작할 때 카드가 한꺼번에 사라져도, 캐릭터가 내려오다 말고 돌아가지 않는다. */
    @Config(qualifiers = "ko-rKR-w360dp-h640dp-xhdpi")
    @Test fun theCharacterDoesNotDipWhenTheKeyboardReplacesTheGuide() {
        rule.waitUntil(8_000) { rule.runOnIdle { !model.loading } }
        rule.runOnUiThread { model.updateGuide(GuideProgress.started) }
        ime(0)
        rule.tapTab("LEAP AI")
        rule.onNodeWithTag("first-guide").assertIsDisplayed()
        fun character() = rule.onNodeWithTag("character").fetchSemanticsNode().boundsInRoot.top
        fun field() = rule.onNodeWithTag("assistant-input").fetchSemanticsNode().boundsInRoot.bottom
        rule.mainClock.autoAdvance = false
        val characters = mutableListOf(character())
        val fields = mutableListOf(field())
        raise(640) {
            characters += character()
            fields += field()
        }
        rule.onNodeWithTag("first-guide").assertDoesNotExist()
        for (places in listOf(characters, fields)) {
            val steps = places.zipWithNext { a, b -> b - a }.filter { abs(it) > 1 }
            assertTrue("한쪽으로만 움직인다: $places", steps.all { it > 0 } || steps.all { it < 0 })
        }
        rule.mainClock.autoAdvance = true
    }

    private fun theListBehindStaysPut(check: () -> Unit = {}) {
        rule.waitUntil(8_000) { rule.runOnIdle { !model.loading } }
        rule.tapTab("공간")
        ime(0)
        check()
        repeat(12) { rule.onRoot().performTouchInput { swipeUp(startY = height * .5f, endY = height * .1f) } }
        rule.waitForIdle()
        val row = rule.onNode(hasText("새로운 공간 만들기") and hasClickAction())
        val before = row.fetchSemanticsNode().boundsInRoot
        rule.mainClock.autoAdvance = false
        val keyboard = Keyboard()
        row.performClick()
        keyboard.run(45)
        assertTrue(keyboard.wanted)
        rule.onNodeWithContentDescription("뒤로").performClick()
        keyboard.run(70) { index -> if (index == 2) assertFalse("화면이 떠나기 시작하면 글자판도 내려간다", keyboard.wanted) }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(before, row.fetchSemanticsNode().boundsInRoot)
        rule.onNode(bottomTab("공간")).assertIsDisplayed()
        check()
    }

    /** 고치던 창은 알림으로 연 화면 위에 남지 않고, 돌아오면 다시 있다. */
    @Test fun aPageOnTopPutsTheSheetAwayUntilYouComeBack() {
        open(Page.ASSET_FORM, "h1")
        rule.press("잔액")
        rule.onNodeWithTag("assetAmount").performTextReplacement("1234567")
        rule.waitForIdle()
        assertNotNull(dialog)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { nav.push(Page.ACTIVITY, "", null) }
        repeat(30) { index ->
            frame()
            if (index > 1) assertNull("${index + 1}번째 장면", dialog)
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(8_000) { dialog != null }
        rule.waitForIdle()
        assertEquals("1234567", rule.onNodeWithTag("assetAmount").fetchSemanticsNode().config[SemanticsProperties.InputText].text)
    }

    /** 화면을 듣는 사람은 화면이 바뀐 것을 이름으로 안다. 묻는 화면은 초점이 질문으로 가서 질문부터 듣는다. */
    @Test fun aNewPageIsAnnouncedByItsName() {
        fun panes() = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle)).fetchSemanticsNodes()
            .map { it.config[SemanticsProperties.PaneTitle] }
        open(Page.LOG)
        assertEquals(listOf("활동 기록"), panes())
        open(Page.GOALS)
        assertEquals(listOf("목표"), panes())
        open(Page.TASK_FORM)
        assertEquals(emptyList<String>(), panes())
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
    }

    private fun saveFromTheCard() {
        rule.tapTab("LEAP AI")
        rule.onNodeWithTag("assistant-input").performTextInput("디즈니플러스 매달 5일 9900원 추가해줘")
        rule.onNodeWithContentDescription("보내기").performClick()
        rule.press("화면에서 고치기")
        rule.fix("금액", "expenseAmount", "13900")
        rule.press("지출 저장")
        rule.waitUntil(8_000) { nav.current.page == Page.ASSISTANT }
        rule.waitForIdle()
    }

    /** 글자를 두 배로 키워도 돌아온 대화에서 되돌리기가 바로 보인다. */
    @Test @Config(fontScale = 2f) fun takingBackIsInSightEvenInLargeText() {
        rule.waitUntil(8_000) { rule.runOnIdle { !model.loading } }
        saveFromTheCard()
        val undo = rule.onNode(hasText("되돌리기") and hasClickAction()).assertIsDisplayed().fetchSemanticsNode()
        assertEquals("가려지지 않고 다 보인다", undo.size.height.toFloat(), undo.boundsInRoot.height, 1f)
    }

    /** 대화의 카드에서 연 입력 화면에서 금액을 고쳐 저장하면, 카드에도 그 금액이 저장된 것으로 남고 거기서 되돌린다. */
    @Test fun aChatCardFollowsWhatWasSavedOnTheScreen() {
        rule.waitUntil(8_000) { rule.runOnIdle { !model.loading } }
        val before = ledger()
        saveFromTheCard()
        assertEquals(13_900L, ledger().expenses.single { it.id !in setOf("netflix", "mobile") }.amount)
        val card = hasAnyAncestor(hasTestTag("record-card"))
        rule.onNode(hasText("13,900원", substring = true) and card, useUnmergedTree = true).assertExists()
        rule.onNode(hasText("9,900원") and card, useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("화면에서 기록했어요").assertExists()
        for (label in listOf("기록하기", "다시 읽기", "화면에서 고치기")) rule.onNodeWithText(label).assertDoesNotExist()
        rule.press("되돌리기")
        rule.waitUntil(8_000) { ledger() == before }
        rule.waitUntil(8_000) { rule.onAllNodesWithText("되돌렸어요").fetchSemanticsNodes().isNotEmpty() }
    }
}
