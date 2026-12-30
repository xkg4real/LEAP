package io.github.xkg4real.leap.concept

import android.graphics.Bitmap
import android.provider.Settings
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.setContent
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.ui.Feel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** 화면이 바뀔 때의 움직임과, 처음 볼 때만 움직이는 카드와 그래프를 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PageMotionTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun left(text: String) = rule.onNodeWithText(text, substring = true).fetchSemanticsNode().boundsInRoot.left

    private fun still() =
        Settings.Global.putFloat(rule.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

    private fun firstFrame() {
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
    }

    @Test fun tabContentComesFromTheSideOfItsTab() {
        rule.tapTab("오늘")
        rule.mainClock.autoAdvance = false
        fun arriving(tab: String, title: String): Pair<Float, Float> {
            rule.onNode(bottomTab(tab)).performClick()
            rule.mainClock.advanceTimeBy(64)
            val early = left(title)
            rule.onNode(bottomTab(tab)).assertIsSelected()
            rule.mainClock.advanceTimeBy(1_000)
            return early to left(title)
        }
        val (fromRight, spaces) = arriving("공간", "나의 공간")
        assertTrue("$fromRight $spaces", fromRight > spaces && fromRight - spaces <= 48)
        arriving("내 정보", "내 정보와 설정")
        val (fromLeft, again) = arriving("공간", "나의 공간")
        assertTrue("$fromLeft $again", fromLeft < again && again - fromLeft <= 48)
        assertEquals(spaces, again)
    }

    /** 머리글의 로고는 메뉴마다 같은 자리에 있다. 내용과 함께 밀리거나 깜빡이지 않는다. */
    @Test fun theLogoStaysStillWhileTabsChange() {
        rule.tapTab("공간")
        rule.waitForIdle()
        val logo = rule.onNodeWithText("LEAP").fetchSemanticsNode().boundsInRoot
        fun pixels() = picture().let { shot ->
            IntArray(logo.right.toInt() * logo.bottom.toInt()).also { shot.getPixels(it, 0, logo.right.toInt(), 0, 0, logo.right.toInt(), logo.bottom.toInt()) }
        }
        val resting = pixels()
        rule.mainClock.autoAdvance = false
        for (tab in listOf("내 정보", "목표", "공간")) {
            rule.onNode(bottomTab(tab)).performClick()
            repeat(24) { frame ->
                rule.mainClock.advanceTimeByFrame()
                rule.waitForIdle()
                for (node in rule.onAllNodesWithText("LEAP").fetchSemanticsNodes()) assertEquals("$tab $frame", logo, node.boundsInRoot)
                // 두 화면이 겹쳐 바뀌는 동안 바탕이 비치는 만큼만 다르다.
                val worst = resting.zip(pixels()) { a, b -> (0..16 step 8).maxOf { abs((a shr it and 255) - (b shr it and 255)) } }.max()
                assertTrue("$tab $frame: $worst", worst <= 16)
            }
        }
    }

    private fun top(text: String) = rule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top

    /** 아래 메뉴로 다시 연 화면은 짧게 떠오르고, 뒤로 온 화면과 돌린 화면은 보던 그대로다. */
    @Test fun aReopenedTabRisesAgainButGoingBackAndRotatingDoNot() {
        rule.tapTab("오늘")
        rule.tapTab("공간")
        val card = top("정기지출")
        rule.tapTab("내 정보")
        rule.mainClock.autoAdvance = false
        rule.onNode(bottomTab("공간")).performClick()
        firstFrame()
        rule.waitForIdle()
        val heights = List(25) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            top("정기지출") - card
        }
        assertTrue("12dp 안에서 떠오른다 $heights", heights.first() in 8f..24f)
        assertEquals("내려가지 않는다", heights.sortedDescending(), heights)
        assertEquals("짧게 끝난다 $heights", 0f, heights[18])

        /** 화면의 글자가 놓인 자리. 떠나는 화면의 글자는 읽히지 않으므로 들어 있지 않다. */
        fun places() = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()
            .map { it.config[SemanticsProperties.Text].toString() to it.boundsInRoot }
        fun still(name: String, resting: List<Pair<String, Rect>>, act: () -> Unit) {
            rule.mainClock.autoAdvance = false
            act()
            // 누른 다음 장면에는 아직 떠나는 화면만 있다.
            val seen = List(25) {
                rule.mainClock.advanceTimeByFrame()
                rule.waitForIdle()
                places()
            }.dropWhile { it.size < resting.size }
            assertTrue("$name ${seen.size}", seen.size > 21)
            seen.forEachIndexed { frame, now -> assertEquals("$name $frame", resting, now) }
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        still("돌린 화면", places()) { rule.activityRule.scenario.recreate() }
        rule.tapTab("오늘")
        val home = places()
        assertTrue("$home", home.size > 8)
        rule.tapTab("공간")
        still("뒤로 온 화면", home) { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() } }
    }

    @Test fun theChosenTabIconGivesASmallNudge() {
        val nudge = TargetBasedAnimation(Feel.medium(), Float.VectorConverter, 1f, 1f, NUDGE)
        val peak = (0..600).maxOf { nudge.getValueFromNanos(it * 1_000_000L) }
        assertTrue("$peak", peak in 1.1f..1.14f)
        assertTrue("작아졌다가 돌아오는 것은 거의 보이지 않는다", (0..600).minOf { nudge.getValueFromNanos(it * 1_000_000L) } > .97f)

        /** 메뉴 칸의 위쪽에서 고른 색으로 그려진 그림의 너비. */
        fun width(tab: String): Int {
            val cell = rule.onNode(bottomTab(tab)).fetchSemanticsNode().boundsInRoot
            val shot = picture()
            val inked = (cell.left.toInt() until cell.right.toInt()).filter { x ->
                (cell.top.toInt() until cell.top.toInt() + 58).any { y -> shot.getPixel(x, y).let { (it and 255) - (it shr 16 and 255) > 130 } }
            }
            return if (inked.isEmpty()) 0 else inked.last() - inked.first()
        }
        rule.tapTab("오늘")
        rule.mainClock.autoAdvance = false
        fun widest(tab: String, act: () -> Unit): Pair<Int, Int> {
            act()
            val seen = List(20) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); width(tab) }
            rule.mainClock.advanceTimeBy(1_000)
            return seen.max() to width(tab)
        }
        val (chosen, resting) = widest("공간") { rule.onNode(bottomTab("공간")).performClick() }
        assertTrue("고른 그림이 커졌다 $chosen $resting", chosen - resting in 3..8)
        val (back, home) = widest("오늘") { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() } }
        assertTrue("뒤로 온 표시는 커지지 않는다 $back $home", back - home <= 1)
    }

    @Test fun changingTabsBeforeTheyArriveEndsOnTheLastOne() {
        rule.tapTab("오늘")
        rule.mainClock.autoAdvance = false
        for (tab in listOf("목표", "공간", "내 정보", "공간")) {
            rule.onNode(bottomTab(tab)).performClick()
            rule.mainClock.advanceTimeBy(48)
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNode(bottomTab("공간")).assertIsSelected()
        rule.onNodeWithText("나의 공간").assertIsDisplayed()
        rule.onNodeWithText("내 정보와 설정").assertDoesNotExist()
    }

    @Test fun detailComesFromTheRightAndTheTabBarLeaves() {
        rule.tapTab("내 정보")
        val row = rule.onNode(hasText("활동 기록") and hasClickAction()).performScrollTo()
        val before = left("내 정보와 설정")
        rule.mainClock.autoAdvance = false
        row.performClick()
        rule.mainClock.advanceTimeBy(80)
        val early = left("아직 활동이 없어요")
        // 아래 메뉴는 보이기만 하고 누르거나 읽을 수 없다.
        rule.onNode(bottomTab("오늘")).assertDoesNotExist()
        rule.mainClock.advanceTimeBy(1_000)
        assertTrue(early > left("아직 활동이 없어요"))
        rule.onNodeWithContentDescription("뒤로").performClick()
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNode(bottomTab("내 정보")).assertIsSelected()
        rule.onNodeWithText("활동 기록").assertIsDisplayed()
        assertEquals(before, left("내 정보와 설정"))
    }

    /** 떠나는 화면의 단추가 아래로 튀거나, 맨 아래까지 내려 본 자리를 잃지 않는다. 막대 위에 처음 안내의 카드가 있어도 같다. */
    @Test fun thePageBehindStaysPutWhenTheTabBarComesAndGoes() {
        rule.tapTab("내 정보")
        rule.onNodeWithTag("first-guide").assertIsDisplayed()
        leaveAndReturn()
        rule.mainClock.autoAdvance = true
        rule.onNodeWithText("건너뛰기").performClick()
        rule.waitUntil(8_000) { rule.onAllNodesWithTag("first-guide").fetchSemanticsNodes().isEmpty() }
        rule.waitUntil(8_000) { rule.onAllNodesWithText("에서 다시 볼 수 있어요", substring = true).fetchSemanticsNodes().isEmpty() }
        leaveAndReturn()
    }

    private fun leaveAndReturn() {
        // 안내 카드를 밀지 않게 그 위에서 민다.
        repeat(8) { rule.onRoot().performTouchInput { swipeUp(startY = height * .5f, endY = height * .1f) } }
        rule.waitForIdle()
        val row = rule.onNode(hasText("오픈소스 라이선스") and hasClickAction())
        val before = row.fetchSemanticsNode().boundsInRoot
        val resting = picture(before.top.toInt())
        rule.mainClock.autoAdvance = false
        row.performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertTrue("누른 장면에서 위의 카드가 그대로다", resting.sameAs(picture(before.top.toInt())))
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithContentDescription("뒤로").performClick()
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(before, row.fetchSemanticsNode().boundsInRoot)
    }

    @Test fun swipingBackFollowsTheFingerAndLettingGoChangesNothing() {
        fun swipe(act: OnBackPressedDispatcher.(BackEventCompat) -> Unit, pulled: Float) = rule.runOnUiThread {
            rule.activity.onBackPressedDispatcher.act(BackEventCompat(10f, 400f, pulled, BackEventCompat.EDGE_LEFT))
        }
        rule.tapTab("내 정보")
        rule.onNode(hasText("활동 기록") and hasClickAction()).performScrollTo()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(1_000)
        // 막대에는 누른 자국이 실제 시간으로 남으므로 그 위까지만 견준다.
        val whole = rule.onRoot().fetchSemanticsNode().size.height
        val list = picture(whole - 200)
        rule.onNode(hasText("활동 기록") and hasClickAction()).performClick()
        rule.mainClock.advanceTimeBy(2_000)
        val detail = picture()
        swipe({ dispatchOnBackStarted(it) }, 0f)
        swipe({ dispatchOnBackProgressed(it) }, .5f)
        rule.mainClock.advanceTimeBy(100)
        assertFalse(detail.sameAs(picture()))
        swipe({ dispatchOnBackCancelled() }, 0f)
        rule.mainClock.advanceTimeBy(1_000)
        assertTrue("손을 되돌리면 그대로다", detail.sameAs(picture()))
        swipe({ dispatchOnBackStarted(it) }, 0f)
        swipe({ dispatchOnBackProgressed(it) }, .5f)
        rule.mainClock.advanceTimeBy(100)
        swipe({ onBackPressed() }, 0f)
        rule.mainClock.advanceTimeBy(1_000)
        assertTrue("끝까지 밀면 보던 목록이다", list.sameAs(picture(whole - 200)))
    }

    /** 자리는 화면마다 비우므로, 대화처럼 따로 놓이는 화면의 입력란도 막대에 가려지지 않는지 본다. */
    @Test fun theTabBarNeverCoversAPage() {
        for (tab in listOf("공간", "LEAP AI", "목표", "내 정보", "오늘")) {
            rule.tapTab(tab)
            val bar = rule.onNode(bottomTab(tab)).fetchSemanticsNode().boundsInRoot.top
            val inside = rule.onAllNodes(hasClickAction() and !SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
                .fetchSemanticsNodes().map { it.boundsInRoot }
            assertTrue(tab, inside.all { it.isEmpty || it.bottom <= bar })
        }
    }

    /** 메뉴가 없던 화면 위로 메뉴가 있는 화면이 올 때, 막대 뒤로 먼저 화면의 글자가 비치지 않는다. */
    @Test fun nothingShowsThroughBehindTheTabBar() {
        fun open(page: Page) = rule.runOnUiThread { ViewModelProvider(rule.activity)[Navigation::class.java].push(page, "", null) }
        fun dock() = picture().let { Bitmap.createBitmap(it, 0, it.height - 120, it.width, 120) }
        rule.tapTab("내 정보")
        rule.runOnUiThread { ViewModelProvider(rule.activity)[ConceptModel::class.java].reset(Scenario.DETECTION) }
        open(Page.MONEY)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        open(Page.SUBS)
        firstFrame()
        rule.mainClock.advanceTimeBy(320)
        rule.onNodeWithText("12월 정기지출", useUnmergedTree = true).assertExists()
        val arriving = dock()
        rule.mainClock.advanceTimeBy(1_000)
        assertTrue(arriving.sameAs(dock()))
    }

    private fun picture() = rule.onRoot().captureToImage().asAndroidBitmap()
    private fun picture(height: Int) = picture().let { Bitmap.createBitmap(it, 0, 0, it.width, height) }

    @Test fun cardsAreNotDrawnTwiceWhenTheyStartToRise() {
        var drawn = 0
        val entrance = Entrance(running = true)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            rule.activity.setContent {
                LaunchedEffect(Unit) { entrance.run(null) }
                CompositionLocalProvider(LocalEntrance provides entrance) {
                    Box(Modifier.rising())
                    SideEffect { drawn++ }
                }
            }
        }
        firstFrame()
        rule.mainClock.advanceTimeBy(1_000)
        assertNull("다 떠올랐다", entrance.claim())
        assertEquals(1, drawn)
    }

    /** 카드가 다 또렷해진 때에도 8dp 넘게 남아 있어야 떠오르는 것이 눈에 보인다. */
    @Test fun aCardIsClearBeforeItArrives() {
        val entrance = Entrance(running = true)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { rule.activity.setContent { LaunchedEffect(Unit) { entrance.run(null) } } }
        firstFrame()
        repeat(4) { entrance.claim() }
        assertEquals(List(4) { 24.dp }, (0..3).map(entrance::below))
        val clear = arrayOfNulls<Dp>(4)
        var frames = 0
        while (entrance.below(3) > 0.dp) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            frames++
            for (order in 0..3) if (clear[order] == null && entrance.shown(order) == 1f) clear[order] = entrance.below(order)
        }
        assertTrue("${clear.toList()}", clear.all { it != null && it >= 8.dp })
        assertTrue("기다리게 하지 않는다 $frames", frames * 16 in 480..620)
        val again = Entrance(running = true, again = true)
        assertEquals("다시 연 화면은 화면과 함께 나타난다", 1f, again.shown(3))
        assertEquals(12.dp, again.below(0))
    }

    /** 카드가 없는 화면은 내용 전체가 한 번 떠오르고, 카드가 있는 화면에서는 겹쳐 움직이지 않는다. */
    @Test fun aPageWithoutCardsRisesAsOne() {
        for (cards in listOf(false, true)) {
            val entrance = Entrance(running = true)
            rule.mainClock.autoAdvance = false
            rule.runOnUiThread {
                rule.activity.setContent {
                    LaunchedEffect(entrance) { entrance.run(null) }
                    CompositionLocalProvider(LocalEntrance provides entrance) {
                        Column(Modifier.risingWhole()) {
                            Box(Modifier.height(20.dp).fillMaxWidth().testTag("line"))
                            if (cards) Box(Modifier.rising().height(20.dp).fillMaxWidth().testTag("card"))
                        }
                    }
                }
            }
            fun top(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top
            firstFrame()
            rule.waitForIdle()
            val line = top("line")
            val card = if (cards) top("card") else 0f
            if (!cards) assertNull("뒤에 생긴 카드는 따로 떠오르지 않는다", entrance.claim())
            rule.mainClock.advanceTimeBy(1_000)
            if (cards) assertTrue("$card", line == top("line") && card - top("card") in 30f..48f)
            else assertTrue("$line", line - top("line") in 30f..48f)
        }
    }

    @Test fun cardsRiseOnlyWhenAPageIsNew() {
        var shown by mutableStateOf(true)
        var plain by mutableStateOf(false)
        var again by mutableStateOf(false)
        var page by mutableStateOf("a")
        lateinit var entrance: Entrance
        rule.runOnUiThread {
            rule.activity.setContent {
                val holder = rememberSaveableStateHolder()
                if (shown) holder.SaveableStateProvider(page) { entrance = rememberEntrance(plain, again) }
            }
        }
        rule.mainClock.autoAdvance = false
        firstFrame()
        val orders = List(6) { entrance.claim() }
        assertEquals("다섯째부터는 함께 나온다", listOf(0, 1, 2, 3, 3, 3), orders)
        rule.mainClock.advanceTimeBy(96)
        val heights = (0..3).map(entrance::shown)
        assertEquals("위에서부터 나온다", heights.sortedDescending(), heights)
        assertTrue("$heights", heights[0] in .01f..0.99f && heights[0] > heights[1] && heights[3] == 0f)
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(List(4) { 1f }, (0..3).map(entrance::shown))
        assertNull("다 나온 뒤에 생긴 카드", entrance.claim())

        fun reopened(change: () -> Unit): Int? {
            rule.runOnUiThread { shown = false; again = false }
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(64)
            rule.runOnUiThread { change(); shown = true }
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(64)
            return entrance.claim()
        }
        assertNull("뒤로 돌아왔다", reopened { })
        assertEquals("아래 메뉴로 다시 열었다", 0, reopened { again = true })
        assertEquals("짧게 떠오른다", 1f, entrance.shown(3))
        assertEquals(0, reopened { page = "b" })
        assertNull("목록의 그림이 이어지는 화면", reopened { page = "c"; plain = true })
        still()
        assertNull("애니메이션 삭제", reopened { page = "d"; plain = false })
        assertNull("애니메이션 삭제", reopened { again = true })
    }

    @Test fun chartsGrowOnceWhenTheyAreFirstSeen() {
        lateinit var near: Growth
        lateinit var far: Growth
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            rule.activity.setContent {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    near = rememberGrowth()
                    Box(near.watched.fillMaxWidth().height(100.dp).testTag("near"))
                    Box(Modifier.height(2_000.dp))
                    far = rememberGrowth()
                    Box(far.watched.fillMaxWidth().height(100.dp).testTag("far"))
                }
            }
        }
        firstFrame()
        assertEquals(0f, near.of())
        rule.mainClock.advanceTimeBy(200)
        assertTrue("${near.of()}", near.of() in .01f..0.99f)
        assertTrue("뒤의 막대가 늦게 자란다", near.of(0, 6) > near.of(5, 6))
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(1f, near.of())
        assertEquals(1f, near.of(5, 6))
        assertEquals("아직 보이지 않았다", 0f, far.of())
        rule.mainClock.autoAdvance = true
        rule.onNodeWithTag("far").performScrollTo()
        rule.waitForIdle()
        assertEquals(1f, far.of())
        rule.onNodeWithTag("near").performScrollTo()
        rule.waitForIdle()
        assertEquals("다시 보아도 그대로다", 1f, near.of())
    }

    @Test fun chartsAreWholeWithoutAnimations() {
        still()
        lateinit var growth: Growth
        rule.runOnUiThread { rule.activity.setContent { growth = rememberGrowth() } }
        rule.waitForIdle()
        assertEquals(1f, growth.of())
        assertEquals(1f, growth.of(5, 6))
    }
}

/** 휴대폰에서 애니메이션을 지우면 화면이 바로 제자리에 있다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StillPageTest {
    @get:Rule(order = 0) val setting = object : ExternalResource() {
        override fun before() {
            Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
    }
    // 시험의 시계는 휴대폰의 설정을 읽지 않아서 같은 값을 따로 넣는다.
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>(object : MotionDurationScale {
        override val scaleFactor = 0f
    })

    private fun picture() = rule.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)

    /** 누른 자국은 설정과 상관없이 잠깐 남으므로 아래 메뉴를 뺀 부분만 견준다. */
    private fun inPlace(name: String, press: () -> Unit) {
        press()
        rule.mainClock.advanceTimeBy(64)
        val first = picture()
        rule.mainClock.advanceTimeBy(2_000)
        val settled = picture()
        val top = first.height * 4 / 5
        fun pixels(from: Bitmap) = IntArray(from.width * top).also { from.getPixels(it, 0, from.width, 0, 0, from.width, top) }
        assertArrayEquals(name, pixels(settled), pixels(first))
    }

    @Test fun pagesDoNotMove() {
        rule.tapTab("오늘")
        rule.mainClock.autoAdvance = false
        inPlace("처음 여는 메뉴") { rule.onNode(bottomTab("공간")).performClick() }
        inPlace("돌아온 메뉴") { rule.onNode(bottomTab("오늘")).performClick() }
        inPlace("다시 연 메뉴") { rule.onNode(bottomTab("공간")).performClick() }
        inPlace("내 정보") { rule.onNode(bottomTab("내 정보")).performClick() }
        inPlace("상세") { rule.onNode(hasText("활동 기록") and hasClickAction()).performClick() }
        inPlace("뒤로") { rule.onNodeWithContentDescription("뒤로").performClick() }
    }

    /** 고른 날과 넘긴 달이 바로 끝 모습이다. */
    @Test fun theCalendarDoesNotMove() {
        val model = ViewModelProvider(rule.activity)[ConceptModel::class.java]
        rule.waitUntil(6_000) { rule.runOnIdle { !model.loading } }
        rule.runOnUiThread { model.reset(Scenario.DISCOVERY) }
        rule.tapTab("오늘")
        rule.mainClock.autoAdvance = false
        // 누른 자국이 남지 않게 화면 읽기의 누르기로 바꾼다.
        fun press(label: String) {
            rule.onNode(hasContentDescription(label) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
            rule.waitForIdle()
        }
        inPlace("고른 날") { press("12월 25일, 결제 1건, 9,000원") }
        inPlace("다음 달") { press("다음 달 보기") }
        inPlace("이전 달") { press("이전 달 보기") }
        inPlace("다시 고른 날") { press("12월 25일, 결제 1건, 9,000원") }
        inPlace("오늘로") { press("오늘로 돌아가기") }
        rule.onNode(hasContentDescription("오늘 12월 20일, 일정 없음")).assertIsSelected()
    }
}
