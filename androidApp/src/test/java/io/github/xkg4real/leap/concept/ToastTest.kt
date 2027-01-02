package io.github.xkg4real.leap.concept

import android.app.Application
import android.graphics.Bitmap
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.followup.BillingChannel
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private class Kept : ExternalResource() {
    override fun before() {
        TestKeys.register()
        FollowUpStore.write(RuntimeEnvironment.getApplication(), Ledger(emptyList(),
            listOf(Expense("netflix", "넷플릭스", 13_500, 12), Expense("mobile", "통신비", 55_000, 25, fixed = true))))
    }
    override fun after() {
        try { File(RuntimeEnvironment.getApplication().noBackupFilesDir, "follow-ups.v1").delete() } finally { TestKeys.unregister() }
    }
}

/** 저장하거나 지운 뒤 아래에 떠오르는 알림이 화면을 밀거나 단추를 가리지 않고, 잘된 일에만 체크가 붙는지 본다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToastTest {
    @get:Rule(order = 0) val storage: ExternalResource = Kept()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    private val context get() = RuntimeEnvironment.getApplication()
    private val nav get() = ViewModelProvider(rule.activity)[Navigation::class.java]
    private val model get() = ViewModelProvider(rule.activity)[ConceptModel::class.java]
    private val toast get() = rule.onNodeWithTag("toast")
    private fun box(node: SemanticsNodeInteraction) = node.fetchSemanticsNode().boundsInRoot
    private fun marks() = rule.onAllNodesWithTag("done-mark", useUnmergedTree = true)

    private fun open(page: Page, id: String, channel: BillingChannel? = null) {
        rule.waitUntil(8_000) { rule.runOnIdle { !model.loading } }
        rule.runOnUiThread {
            nav.select(Page.SPACES)
            nav.push(page, id, channel)
        }
        rule.waitForIdle()
    }

    private fun frame() {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    /** 저장은 실제 시간으로 끝나므로 화면이 바뀔 때까지 장면을 넘긴다. */
    private fun leave(label: String) {
        val from = nav.current
        rule.mainClock.autoAdvance = false
        rule.onAllNodes(hasText(label) and hasClickAction()).onLast().performClick()
        val start = System.currentTimeMillis()
        while (nav.current == from && System.currentTimeMillis() - start < 8_000) { frame(); Thread.sleep(5) }
        assertNotEquals(from, nav.current)
    }

    private fun saveMobile() {
        open(Page.EXPENSE, "mobile")
        rule.fix("금액", "expenseAmount", "61000")
        leave("수정 저장")
    }

    @Test fun aSaveRisesOverThePageAndDrawsItsCheck() {
        saveMobile()
        val tops = mutableListOf<Float>()
        repeat(40) {
            frame()
            rule.onAllNodesWithTag("toast").fetchSemanticsNodes().firstOrNull()?.let { tops += it.boundsInRoot.top }
        }
        // 처음 세 장면은 돌아온 화면이 단추를 놓기를 기다리며 보이지 않는다.
        val risen = tops.drop(3)
        assertTrue("아래에서 올라온다 $risen", risen.first() - risen.last() > 40 && risen == risen.sortedDescending())
        toast.assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        toast.assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
        rule.onNodeWithText("통신비 지출을 수정했어요.").assertIsDisplayed()
        marks().assertCountEquals(1)
        val bar = box(rule.onNode(bottomTab("공간"))).top
        assertTrue("아래 메뉴를 가리지 않는다", box(toast).bottom < bar)

        // 알림을 눌러도 그 아래에 있는 것이 눌리지 않는다.
        val under = nav.current
        assertTrue(box(rule.onNode(hasText("새로운 공간 만들기") and hasClickAction())).overlaps(box(toast)))
        toast.performTouchInput { click(centerLeft + Offset(80f, 0f)) }
        rule.mainClock.advanceTimeBy(300)
        assertEquals(under, nav.current)
        toast.assertExists()

        // 알림이 있을 때와 없을 때 내용의 자리와 길이가 같다.
        val scroller = rule.onNode(hasScrollAction() and hasAnyDescendant(hasText("나의 공간")))
        val during = scroller.fetchSemanticsNode().let { it.boundsInRoot to it.config[SemanticsProperties.VerticalScrollAxisRange].maxValue() }
        toast.performSemanticsAction(SemanticsActions.Dismiss)
        rule.mainClock.advanceTimeBy(1_000)
        toast.assertDoesNotExist()
        assertEquals(during, scroller.fetchSemanticsNode().let { it.boundsInRoot to it.config[SemanticsProperties.VerticalScrollAxisRange].maxValue() })
    }

    @Test fun theCheckIsDrawnAfterThePillIsThere() {
        saveMobile()
        /** 체크 자리에서 초록인 점과 흰 점의 수. */
        fun seen(): Pair<Int, Int> {
            val mark = marks().fetchSemanticsNodes().firstOrNull()?.boundsInRoot ?: return 0 to 0
            if (mark.isEmpty) return 0 to 0
            val shot = rule.onRoot().captureToImage().asAndroidBitmap()
            var green = 0; var white = 0
            for (x in mark.left.toInt() until mark.right.toInt()) for (y in mark.top.toInt() until mark.bottom.toInt()) {
                val at = shot.getPixel(x, y)
                val red = at shr 16 and 255
                if (red > 220) white++ else if ((at shr 8 and 255) - red > 100) green++
            }
            return green to white
        }
        // 알약이 또렷해지기 전에는 뒤의 화면이 비친다.
        val counts = List(45) { frame(); seen() }.dropWhile { it.second > 0 }
        val circle = counts.indexOfFirst { it.first > 0 }
        val check = counts.indexOfFirst { it.second > 0 }
        val whole = counts.indexOfFirst { it.second >= counts.last().second * 9 / 10 }
        assertTrue("$counts", circle > 0 && check < whole)
        assertTrue("원이 나온 뒤에 체크가 그려진다 $circle $check", (check - circle) * 16 in 48..128)
        assertTrue("오래 기다리지 않는다 $circle $whole", (whole - circle) * 16 in 96..320)
    }

    @Test fun undoStandsNextToItAndWorks() {
        saveMobile()
        repeat(30) { frame() }
        val undo = rule.onNode(hasText("되돌리기") and hasClickAction())
        assertTrue(box(undo).height >= with(rule.density) { 48.dp.toPx() })
        undo.performClick()
        rule.mainClock.autoAdvance = true
        rule.waitUntil(8_000) { FollowUpStore.read(context).expenses.single { it.id == "mobile" }.amount == 55_000L }
        rule.waitForIdle()
        toast.assertDoesNotExist()
    }

    /** 지운 것은 부탁한 일이어도 축하할 일이 아니고, 못 한 일에는 더더욱 체크가 없다. */
    @Test fun removalsAndFailuresHaveNoCheck() {
        open(Page.EXPENSE, "mobile")
        rule.press("지출 삭제")
        leave("삭제")
        repeat(30) { frame() }
        toast.assertExists()
        rule.onNode(hasText("되돌리기") and hasClickAction()).assertIsDisplayed()
        marks().assertCountEquals(0)

        rule.mainClock.autoAdvance = true
        open(Page.GUIDE, "netflix", BillingChannel.WEB)
        toast.assertDoesNotExist()
        shadowOf(context).checkActivities(true)
        rule.press("넷플릭스 멤버십 관리 열기")
        rule.onNodeWithText("링크를 열 브라우저가 없어요. 위 안내를 참고해 주세요.").assertIsDisplayed()
        marks().assertCountEquals(0)
        val fixed = box(rule.onNode(hasText("해지 신청 기록하기") and hasClickAction()))
        assertTrue("고정된 단추를 가리지 않는다", box(toast).bottom < fixed.top)
    }

    @Test fun itLeavesByItselfOrWhenPulledDown() {
        saveMobile()
        repeat(30) { frame() }
        val resting = box(toast)
        fun lower() = box(toast).top - resting.top
        /** 손가락이 움직인 것으로 치는 거리를 넘겨서 [y]만큼 더 민다. */
        fun drag(y: Float) = rule.onRoot().performTouchInput { down(resting.center); moveBy(Offset(0f, viewConfiguration.touchSlop + y)) }
        /** 튕기지 않고 잠깐 멈췄다가 뗀다. */
        fun lift() = rule.onRoot().performTouchInput { advanceEventTime(200); up() }
        drag(24f)
        frame()
        assertEquals("손가락을 따라 내려온다", 24f, lower(), 1f)
        lift()
        rule.mainClock.advanceTimeBy(600)
        assertEquals("조금 밀면 제자리로 돌아온다", resting, box(toast))

        // 돌아가는 중에 다시 잡으면 손가락과 다투지 않는다.
        drag(36f)
        lift()
        repeat(4) { frame() }
        assertTrue("돌아가는 중 ${lower()}", lower() in 1f..30f)
        drag(2f)
        frame()
        val caught = lower()
        repeat(4) { step ->
            rule.onRoot().performTouchInput { moveBy(Offset(0f, 2f)) }
            frame()
            assertEquals(caught + 2 * (step + 1), lower(), .5f)
        }
        lift()
        rule.mainClock.advanceTimeBy(600)
        assertEquals(resting, box(toast))

        toast.performTouchInput { swipeDown(startY = centerY, endY = centerY + 160f) }
        rule.mainClock.advanceTimeBy(600)
        toast.assertDoesNotExist()
    }

    @Test fun itStaysForFourSeconds() {
        saveMobile()
        rule.mainClock.advanceTimeBy(3_800)
        toast.assertExists()
        rule.mainClock.advanceTimeBy(800)
        toast.assertDoesNotExist()
    }

    /** 화면 읽기나 스위치로 쓰는 사람에게는 휴대폰이 정한 만큼 오래 보인다. */
    @Test fun itStaysAsLongAsThePhoneAsks() {
        val asked = mutableListOf<Pair<Long, Boolean>>()
        val slow = object : AccessibilityManager {
            override fun calculateRecommendedTimeoutMillis(originalTimeoutMillis: Long, containsIcons: Boolean, containsText: Boolean, containsControls: Boolean): Long {
                asked += originalTimeoutMillis to containsControls
                return 12_000
            }
        }
        val host = SnackbarHostState()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            rule.activity.setContent {
                ConceptTheme(DisplayMode.GLASS) { CompositionLocalProvider(LocalAccessibilityManager provides slow) { Toast(host) } }
                LaunchedEffect(Unit) { host.showSnackbar(Told("지출을 저장했어요.", undo = {}, done = true)) }
            }
        }
        rule.mainClock.advanceTimeBy(11_500)
        rule.waitForIdle()
        toast.assertExists()
        assertEquals(listOf(4_000L to true), asked)
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
        toast.assertDoesNotExist()
    }

    @Test @Config(fontScale = 2f) fun undoIsReadableWithLargeText() {
        saveMobile()
        repeat(40) { frame() }
        val undo = rule.onNode(hasText("되돌리기") and hasClickAction()).assertIsDisplayed()
        val message = rule.onNodeWithText("통신비 지출을 수정했어요.").assertIsDisplayed()
        assertTrue(box(undo).height >= with(rule.density) { 48.dp.toPx() })
        assertTrue("말과 겹치지 않는다", box(undo).top >= box(message).bottom - 1)
        assertTrue(box(toast).bottom < box(rule.onNode(bottomTab("공간"))).top)
        // 글자가 단추 안에서 잘리지 않는다.
        val label = rule.onNodeWithText("되돌리기", useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        assertTrue(label.config[SemanticsActions.GetTextLayoutResult].action!!(layouts))
        val word = layouts.single()
        assertTrue("${word.getLineRight(0)} ${word.size}", word.lineCount == 1 && !word.didOverflowHeight && word.getLineRight(0) <= word.size.width)
    }

    /** 고르는 순간에만 선이 그려진다. 처음부터 골라져 있던 것은 다 그려져 있다. */
    @Test fun aCheckDrawsItselfOnlyWhenChosen() {
        var checked by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { rule.activity.setContent { ConceptTheme(DisplayMode.GLASS) { Box(Modifier.testTag("mark")) { CheckMark(checked) } } } }
        fun white() = rule.onNodeWithTag("mark").captureToImage().asAndroidBitmap().let { shot: Bitmap ->
            // 원 밖의 모서리는 빼고 가운데만 센다. 원의 색보다 흰색에 가까운 점이 선이다.
            fun red(x: Int, y: Int) = shot.getPixel(x, y) shr 16 and 255
            val middle = (red(shot.width / 2, 8) + 255) / 2
            var count = 0
            for (x in 12 until shot.width - 12) for (y in 12 until shot.height - 12) if (red(x, y) > middle) count++
            count
        }
        frame()
        val whole = white()
        assertTrue("$whole", whole > 40)
        rule.runOnUiThread { checked = false }
        repeat(20) { frame() }
        rule.runOnUiThread { checked = true }
        frame()
        val drawing = List(16) { frame(); white() }
        assertTrue("$whole $drawing", drawing.first() < whole / 2 && drawing == drawing.sorted())
        assertEquals("150ms쯤 뒤에 다 그려진다", whole, drawing[11])
    }
}

/** 애니메이션을 지운 휴대폰에서는 알림과 체크가 다 그려진 채로 바로 놓인다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StillToastTest {
    @get:Rule(order = 0) val storage: ExternalResource = Kept()
    @get:Rule(order = 1) val setting = object : ExternalResource() {
        override fun before() {
            Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
    }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>(object : MotionDurationScale {
        override val scaleFactor = 0f
    })

    @Test fun itIsThereAtOnceAndLeavesAtOnce() {
        rule.waitUntil(8_000) { !ViewModelProvider(rule.activity)[ConceptModel::class.java].loading }
        rule.tapTab("공간")
        rule.press("편집")
        rule.mainClock.autoAdvance = false
        rule.onAllNodes(isToggleable()).onFirst().performScrollTo().performClick()
        repeat(2) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() }
        fun pill() = rule.onNodeWithTag("toast").fetchSemanticsNode().boundsInRoot.let { at ->
            Bitmap.createBitmap(rule.onRoot().captureToImage().asAndroidBitmap(), at.left.toInt(), at.top.toInt(), at.width.toInt(), at.height.toInt())
        }
        val first = pill()
        rule.onNodeWithTag("done-mark", useUnmergedTree = true).assertExists()
        rule.mainClock.advanceTimeBy(1_000)
        assertTrue("처음부터 다 그려져 있다", first.sameAs(pill()))
        rule.onNodeWithTag("toast").performSemanticsAction(SemanticsActions.Dismiss)
        repeat(3) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() }
        rule.onNodeWithTag("toast").assertDoesNotExist()
    }
}
