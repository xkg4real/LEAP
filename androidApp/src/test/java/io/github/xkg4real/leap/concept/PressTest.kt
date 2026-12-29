package io.github.xkg4real.leap.concept

import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.children
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.ui.PressIcon
import io.github.xkg4real.leap.assistant.ui.PressPlate
import io.github.xkg4real.leap.assistant.ui.Pressed
import io.github.xkg4real.leap.assistant.ui.pressScale
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private typealias AppRule = AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>

private val RED = Color(0xFFE00000)

private fun AppRule.show(mode: DisplayMode = DisplayMode.LIGHT, content: @Composable () -> Unit) {
    runOnUiThread {
        activity.setContent {
            // 앱의 바탕과 같은 Surface라야 판의 색도 앱과 같다.
            ConceptTheme(mode) { Surface(Modifier.fillMaxSize(), color = backdrop) { content() } }
        }
    }
    waitForIdle()
}

/** 스크롤되는 화면 안에 놓는다. 여기서는 Compose가 누름을 늦게 알리고, 빠른 누름은 뗌과 한 장면에 보낸다. */
@Composable
private fun Scrolling(content: @Composable () -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
    content()
    Box(Modifier.height(2_000.dp))
}

/** 화면 하나. 수백 장면을 재므로 비트맵은 바로 돌려주고 화소만 남긴다. */
private class Picture(private val width: Int, private val pixels: IntArray) {
    operator fun get(x: Number, y: Number) = pixels[y.toInt() * width + x.toInt()]
    /** [y]줄의 [across] 안에서 [ink]에 맞는 첫 화소와 마지막 화소. */
    fun span(y: Number, across: IntRange = 0 until width, ink: (Int) -> Boolean) =
        across.first { ink(get(it, y)) }..across.last { ink(get(it, y)) }
    /** [area] 안에서 짙은 것이 차지한 폭. 글자와 파란 바탕은 짙고, 물결과 회색 판은 옅다. */
    fun width(area: Rect): Int {
        val dark = (area.left.toInt() until area.right.toInt()).filter { x ->
            (area.top.toInt() until area.bottom.toInt()).any { y -> android.graphics.Color.red(get(x, y)) < 130 }
        }
        return dark.last() - dark.first() + 1
    }
    fun sameAs(other: Picture) = pixels.contentEquals(other.pixels)
}

private fun AppRule.picture(): Picture {
    val bitmap = onRoot().captureToImage().asAndroidBitmap()
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    return Picture(bitmap.width, pixels).also { bitmap.recycle() }
}

private fun red(pixel: Int) = android.graphics.Color.red(pixel) > 150 && android.graphics.Color.green(pixel) < 100

/** [tag]의 한가운데 줄에 보이는 빨간 면이 자리의 몇 배인지. */
private fun AppRule.scale(tag: String): Float {
    val node = onNodeWithTag(tag).fetchSemanticsNode()
    val shown = picture().span(node.boundsInRoot.center.y, ink = ::red)
    return (shown.last - shown.first + 1f) / node.size.width
}

/** 물결이 색을 덮지 않게 손가락 없이 고른다. */
private fun AppRule.choose(label: String) {
    onNodeWithText(label).performSemanticsAction(SemanticsActions.OnClick)
    waitForIdle()
    mainClock.advanceTimeByFrame()
}

private fun AppRule.frames(count: Int, look: () -> Unit = {}) = repeat(count) {
    mainClock.advanceTimeByFrame()
    look()
}

/** 누르면 어디서나 줄어드는지, 그리고 반드시 제자리로 돌아오는지 본다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PressTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private var taps = 0

    /** 앞에서부터 따로 정하지 않은 것, 회색 판이 있는 줄, 바탕까지 줄어드는 카드. */
    private val kinds = listOf("plain" to Pressed.ROW, "row" to Pressed.ROW, "card" to Pressed.CARD)

    private fun three() {
        rule.show {
            Scrolling {
                Box(Modifier.fillMaxWidth().height(80.dp).testTag("plain").clickable { taps++ }.background(RED))
                Box(Modifier.height(20.dp))
                Box(Modifier.fillMaxWidth().height(80.dp).testTag("row").clickable(null, PressPlate()) { taps++ }.background(RED))
                Box(Modifier.height(20.dp))
                val source = remember { MutableInteractionSource() }
                Box(Modifier.fillMaxWidth().height(80.dp).testTag("card").pressScale(source, Pressed.CARD).background(RED).clickable(source, null) { taps++ })
            }
        }
        rule.mainClock.autoAdvance = false
    }

    /** 스크롤되는 곳에서 100ms보다 짧게 누르면 누름과 뗌이 한 장면에 온다. 그래도 눌린 모습이 보인다. */
    @Test fun aQuickTapInsideAScrollingPageStillShows() {
        three()
        for ((tag, to) in kinds) for (length in listOf(0L, 30L, 90L)) {
            taps = 0
            assertEquals(tag, 1f, rule.scale(tag))
            rule.onNodeWithTag(tag).performTouchInput { down(center); if (length > 0) advanceEventTime(length); up() }
            val seen = mutableListOf<Float>()
            rule.frames(40) { seen += rule.scale(tag) }
            assertTrue("$tag $length $seen", seen.min() <= 1 - (1 - to) * .65f)
            assertTrue("$tag $length $seen", seen.min() >= to - .003f)
            assertEquals("$tag $length 제자리로 돌아온다 $seen", 1f, seen.last())
            assertEquals("$tag $length", 1, taps)
        }
    }

    @Test fun holdingStaysPressedAndLettingGoReturns() {
        three()
        for ((tag, to) in kinds) {
            rule.onNodeWithTag(tag).performTouchInput { down(center) }
            rule.mainClock.advanceTimeBy(400)
            assertEquals(tag, to, rule.scale(tag), .004f)
            rule.mainClock.advanceTimeBy(3_000)
            assertEquals("$tag 계속 누르고 있다", to, rule.scale(tag), .004f)
            rule.onNodeWithTag(tag).performTouchInput { up() }
            rule.mainClock.advanceTimeBy(500)
            assertEquals(tag, 1f, rule.scale(tag))
        }
    }

    @Test fun scrollingAwayLetsGoOfTheRow() {
        three()
        for ((tag, to) in kinds) {
            taps = 0
            rule.onNodeWithTag(tag).performTouchInput { down(center) }
            rule.mainClock.advanceTimeBy(400)
            assertEquals(tag, to, rule.scale(tag), .004f)
            rule.onNodeWithTag(tag).performTouchInput { repeat(4) { moveBy(Offset(0f, -20f)) } }
            rule.mainClock.advanceTimeBy(500)
            assertEquals("$tag 밀기 시작하면 놓은 것이다", 1f, rule.scale(tag))
            rule.onNodeWithTag(tag).performTouchInput { repeat(4) { moveBy(Offset(0f, 20f)) }; up() }
            rule.mainClock.advanceTimeBy(1_000)
            assertEquals(tag, 1f, rule.scale(tag))
            assertEquals(tag, 0, taps)
        }
    }

    /** 움직이는 중에 다시 누르면 지금 크기에서 이어 가고, 몇 번을 눌러도 줄어든 채로 남지 않는다. */
    @Test fun hurriedTapsNeverLeaveItStuck() {
        three()
        for ((tag, to) in kinds) for (gap in listOf(0, 1, 3, 7)) {
            taps = 0
            var last = 1f
            fun steady() {
                val now = rule.scale(tag)
                assertTrue("$tag $gap $last $now", now in to - .003f..1.001f)
                assertTrue("$tag $gap 한 장면에 튀지 않는다 $last $now", kotlin.math.abs(now - last) <= (1 - to) * .55f)
                last = now
            }
            repeat(5) {
                rule.onNodeWithTag(tag).performTouchInput { down(center); advanceEventTime(20); up() }
                // 손가락을 흉내 내는 동안에도 시계가 간다.
                last = rule.scale(tag)
                rule.frames(gap, ::steady)
            }
            rule.frames(40, ::steady)
            assertEquals("$tag $gap", 1f, rule.scale(tag))
            assertEquals("$tag $gap", 5, taps)
        }
    }

    /** 그림만 줄어든다. 자리까지 줄면 가장자리에 댄 손가락이 밖으로 나간 것이 되어 눌리지 않는다. */
    @Test fun theVeryEdgeCanStillBePressed() {
        three()
        for ((tag, _) in kinds) {
            taps = 0
            val place = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            rule.onNodeWithTag(tag).performTouchInput { down(Offset(1f, centerY)) }
            rule.mainClock.advanceTimeBy(400)
            assertEquals(tag, place, rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot)
            rule.onNodeWithTag(tag).performTouchInput { moveBy(Offset(.5f, 0f)); up() }
            rule.mainClock.advanceTimeBy(500)
            assertEquals(tag, 1, taps)
        }
    }

    private fun shrinks(node: SemanticsNodeInteraction, to: Float) {
        val area = node.fetchSemanticsNode().boundsInRoot
        val resting = rule.picture()
        node.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(400)
        val name = "${node.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)} $to"
        val whole = resting.width(area)
        assertEquals(name, whole * to, rule.picture().width(area).toFloat(), 2.5f)
        // 아무것도 고르지 않게 손가락을 거둔다.
        node.performTouchInput { cancel() }
        rule.mainClock.advanceTimeBy(600)
        assertEquals(name, whole, rule.picture().width(area))
    }

    /** 앱에서 쓰는 부품마다 정한 만큼 줄어든다. */
    @Test fun everyPartOfTheAppShrinksByItsOwnAmount() {
        val asking = Asking(enabled = true, answered = false, editing = false, lively = false, field = FocusRequester(), done = {})
        rule.show {
            Column(Modifier.padding(24.dp)) {
                Panel(onClick = {}) { Text("카드 하나를 통째로 눌러요") }
                Primary("큰 단추") { }
                Secondary("바탕이 옅은 큰 단추예요") { }
                TextAction("글자로 된 단추예요") { }
                LineItem("누르면 열리는 줄", value = "12,000원") { }
                Choice("하나를 고르는 줄", chosen = false, "설명이 있어요") { }
                Chips(listOf(Chip("칩에 적힌 글자", "칩") { }), asking)
                PressIcon({}, Modifier.testTag("icon")) { Box(Modifier.size(24.dp).background(RED.copy(red = 0f, blue = 1f))) }
            }
        }
        rule.mainClock.autoAdvance = false
        fun part(text: String) = rule.onNode(hasText(text) and hasClickAction())
        shrinks(part("카드 하나를 통째로 눌러요"), .98f)
        shrinks(part("큰 단추"), .97f)
        shrinks(part("바탕이 옅은 큰 단추예요"), .97f)
        shrinks(part("글자로 된 단추예요"), .94f)
        shrinks(part("누르면 열리는 줄"), .96f)
        shrinks(part("하나를 고르는 줄"), .96f)
        shrinks(part("칩에 적힌 글자"), .96f)
        shrinks(rule.onNodeWithTag("icon"), .9f)
    }

    /** 앱을 연 그대로의 화면에서 아래 메뉴와 머리글의 그림 단추, 달력의 날을 눌러 본다. */
    @Test fun theTabBarTheHeaderAndTheCalendarShrinkToo() {
        rule.tapTab("오늘")
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(2_000)
        shrinks(rule.onNode(bottomTab("공간")), .9f)
        shrinks(rule.onNode(hasText("AI에게 묻기") and hasClickAction()), .94f)
        shrinks(rule.onNodeWithContentDescription("알림"), .9f)
        // 예시 기록이 있어야 달력이 나온다.
        rule.mainClock.autoAdvance = true
        rule.runOnIdle { ViewModelProvider(rule.activity)[ConceptModel::class.java].reset(Scenario.DISCOVERY) }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        shrinks(rule.onNodeWithContentDescription("다음 달 보기"), .9f)
        shrinks(rule.onNode(hasContentDescription("오늘 12월 20일", substring = true)), .9f)
    }

    /** 두 손가락이나 자판으로 겹쳐 누르면 마지막 것을 뗄 때까지 눌려 있다. */
    @Test fun itReturnsWhenTheLastPressIsLetGo() {
        val source = MutableInteractionSource()
        rule.show { Box(Modifier.fillMaxWidth().height(80.dp).testTag("card").pressScale(source).background(RED)) }
        rule.mainClock.autoAdvance = false
        val first = PressInteraction.Press(Offset.Zero)
        val second = PressInteraction.Press(Offset.Zero)
        fun send(vararg all: PressInteraction) = rule.runOnUiThread { all.forEach { assertTrue(source.tryEmit(it)) } }
        send(first, second, PressInteraction.Release(first))
        rule.mainClock.advanceTimeBy(500)
        assertEquals(Pressed.ROW, rule.scale("card"), .004f)
        send(PressInteraction.Cancel(second))
        rule.mainClock.advanceTimeBy(500)
        assertEquals(1f, rule.scale("card"))
    }

    /** 물결과 축소를 한 노드에서 함께 그려도 안의 것은 한 번만 그려진다. */
    @Test fun theRippleDoesNotDrawTheContentTwice() {
        rule.show {
            Column {
                Box(Modifier.fillMaxWidth().height(80.dp).testTag("bare").background(RED.copy(alpha = .5f)))
                Box(Modifier.fillMaxWidth().height(80.dp).testTag("plain").clickable { }.background(RED.copy(alpha = .5f)))
            }
        }
        rule.onNodeWithTag("plain").performClick()
        rule.waitForIdle()
        fun pixel(tag: String) = rule.picture()[8, rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.center.y]
        // 물결은 실제 시간으로 사라져 옅게 남을 수 있다. 한 번 그리면 127, 두 번 그리면 64쯤이다.
        assertEquals(android.graphics.Color.green(pixel("bare")).toFloat(), android.graphics.Color.green(pixel("plain")).toFloat(), 16f)
    }

    /** 자판으로 옮겨 온 초점은 물결이 있는 것에도, 판이 있는 줄과 알약 탭에도 보인다. */
    @Test fun keyboardFocusStaysVisible() {
        lateinit var mode: InputModeManager
        rule.show {
            mode = LocalInputModeManager.current
            Column(Modifier.padding(24.dp)) {
                Box(Modifier.testTag("elsewhere").height(20.dp).fillMaxWidth().focusable())
                Box(Modifier.fillMaxWidth().height(80.dp).testTag("plain").clickable { })
                LineItem("활동 기록") { }
                PillTabs(names.map { it to it }, chosen) { }
            }
        }
        rule.runOnUiThread { assertTrue(mode.requestInputMode(InputMode.Keyboard)) }
        for (node in listOf(rule.onNodeWithTag("plain"), rule.onNodeWithText("활동 기록"), rule.onNodeWithText("둘"))) {
            rule.onNodeWithTag("elsewhere").requestFocus()
            rule.waitForIdle()
            val at = node.fetchSemanticsNode().boundsInRoot
            fun corner() = rule.picture()[at.right - 40, at.top + 12]
            val before = corner()
            node.requestFocus()
            rule.waitForIdle()
            assertNotEquals(before, corner())
            rule.onNodeWithTag("elsewhere").requestFocus()
            rule.waitForIdle()
            assertEquals(before, corner())
        }
    }

    /** 줄을 누르면 둥근 회색 판이 옆으로 조금 넓게 나타나고, 글자의 자리는 옮기지 않는다. 네 화면 모드에서 모두 보인다. */
    @Test fun aPressedRowShowsItsPlateInEveryMode() {
        for (mode in listOf(DisplayMode.LIGHT, DisplayMode.GLASS, DisplayMode.GRAY, DisplayMode.DARK)) {
            rule.mainClock.autoAdvance = true
            rule.show(mode) { Scrolling { LineItem("활동 기록", "최근에 한 일") { } } }
            rule.mainClock.autoAdvance = false
            val row = rule.onNodeWithText("활동 기록")
            val at = row.fetchSemanticsNode().boundsInRoot
            val resting = rule.picture()
            row.performTouchInput { down(center) }
            rule.mainClock.advanceTimeBy(400)
            val pressed = rule.picture()
            fun light(pixel: Int) = Color(pixel).run { .3f * red + .59f * green + .11f * blue }
            val y = at.center.y
            // 글자는 줄의 왼쪽 끝에서 시작한다. 판은 그보다 밖에서 시작하므로 글자 앞에 빈 판이 보인다.
            val before = at.left + 5
            val change = kotlin.math.abs(light(resting[before, y]) - light(pressed[before, y]))
            assertTrue("$mode $change", change in .03f..0.12f)
            assertEquals("$mode 판은 줄의 위아래를 넘지 않는다", resting[at.center.x, at.bottom + 2], pressed[at.center.x, at.bottom + 2])
            row.performTouchInput { up() }
            rule.mainClock.advanceTimeBy(600)
            assertTrue("$mode", resting.sameAs(rule.picture()))
        }
    }

    private var chosen by mutableStateOf("하나")
    private val names = listOf("하나", "둘", "셋")

    /** 회색 길 위의 흰 알약이 놓인 자리. 글자가 없는 위쪽 줄에서 잰다. */
    private fun pill(): IntRange {
        val first = rule.onNodeWithText("하나").fetchSemanticsNode().boundsInRoot
        val last = rule.onNodeWithText("셋").fetchSemanticsNode().boundsInRoot
        // 화면의 바탕도 희므로 길 안쪽만 본다.
        return rule.picture().span(first.top + 20, first.left.toInt() until last.right.toInt()) { it == -1 }
    }

    private fun tabs() {
        rule.show { Box(Modifier.padding(24.dp)) { PillTabs(names.map { it to it }, chosen) { chosen = it } } }
        rule.mainClock.autoAdvance = false
    }

    @Test fun onePillSlidesToTheChosenTab() {
        tabs()
        val home = pill()
        rule.choose("셋")
        rule.onNodeWithText("셋").assertIsSelected().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
        val path = mutableListOf(pill())
        rule.frames(40) { path += pill() }
        val width = home.last - home.first
        assertTrue("고른 장면에서는 있던 자리에서 출발한다 $home $path", path.first().first - home.first in 0..4)
        val far = path.last().first
        assertEquals("셋째 칸", rule.onNodeWithText("셋").fetchSemanticsNode().boundsInRoot.center.x, (path.last().first + path.last().last) / 2f, 1.5f)
        assertTrue("$path", path.count { it.first > home.first + 8 && it.first < far - 8 } >= 5)
        assertTrue("한 덩어리로 옮겨 간다 $path", path.all { kotlin.math.abs(it.last - it.first - width) <= 2 })
        assertTrue("되돌아가지 않는다 $path", path.zipWithNext().all { (a, b) -> b.first >= a.first - 1 })
        assertTrue("다 와서 튀지 않는다 $path", path.zipWithNext { a, b -> b.first - a.first }.last { it != 0 } <= 1)
        // 가는 중에 다른 탭을 누르면 지금 자리에서 이어 간다.
        rule.choose("하나")
        rule.frames(5)
        val midway = pill()
        rule.choose("둘")
        assertTrue("$midway ${pill()}", kotlin.math.abs(pill().first - midway.first) < width / 3)
        rule.frames(40)
        assertEquals(rule.onNodeWithText("둘").fetchSemanticsNode().boundsInRoot.center.x, pill().let { (it.first + it.last) / 2f }, 1.5f)
        for (name in names) rule.onNodeWithText(name).assertHeightIsAtLeast(48.dp)
    }

    /** 화면 읽기는 고른 탭이 무엇이든 "3개 중 2번째"처럼 놓인 차례대로 센다. */
    @Test fun theScreenReaderCountsTabsInTheirOrder() {
        tabs()
        fun compose(view: View): View? = view.takeIf { it is ViewRootForTest }
            ?: (view as? ViewGroup)?.children?.firstNotNullOfOrNull(::compose)
        val reader = compose(rule.activity.window.decorView)!!.accessibilityNodeProvider
        for (pick in names) {
            rule.choose(pick)
            rule.frames(40)
            val places = names.map { name ->
                val item = reader.createAccessibilityNodeInfo(rule.onNodeWithText(name).fetchSemanticsNode().id)!!.collectionItemInfo!!
                assertEquals(name, name == pick, item.isSelected)
                item.columnIndex
            }
            assertEquals("$pick 고름", listOf(0, 1, 2), places)
        }
    }

    /** 미끄러지는 동안에는 그리기만 한다. 장면마다 탭을 다시 짜지 않는다. */
    @Test fun slidingOnlyDraws() {
        var built = 0
        val options = object : AbstractList<Pair<String, String>>() {
            private val all = names.map { it to it }
            override val size get() = all.size
            override fun get(index: Int) = all[index]
            // 탭을 다시 짤 때마다 목록을 처음부터 읽는다.
            override fun iterator() = all.iterator().also { built++ }
        }
        rule.show { Box(Modifier.padding(24.dp)) { PillTabs(options, chosen) { chosen = it } } }
        rule.mainClock.autoAdvance = false
        rule.choose("셋")
        rule.frames(1)
        val before = built
        val start = pill()
        rule.frames(6)
        assertNotEquals(start, pill())
        assertEquals(before, built)
    }

    /** 글자를 두 배로 키워 칸이 두 줄로 나뉘면 알약이 줄을 건너 날아가지 않고 새 자리에 바로 놓인다. */
    @Test @Config(fontScale = 2f, qualifiers = "ko-rKR-w320dp-h780dp-xhdpi")
    fun thePillAppearsInPlaceWhenTheTabsFold() {
        val words = listOf("하나" to "Subscriptions", "둘" to "Payments", "셋" to "Finished")
        rule.show { Box(Modifier.padding(12.dp)) { PillTabs(words, chosen) { chosen = it } } }
        rule.mainClock.autoAdvance = false
        fun at(name: String) = rule.onNodeWithText(words.first { it.first == name }.second).fetchSemanticsNode().boundsInRoot
        assertTrue("두 줄로 나뉜다 ${names.map(::at)}", at("셋").top >= at("하나").bottom)
        fun filled(name: String) = at(name).let { rule.picture()[it.center.x, it.top + 6] == -1 }
        assertEquals(listOf(true, false, false), names.map(::filled))
        rule.choose("Finished")
        rule.frames(25) { assertEquals(listOf(false, false, true), names.map(::filled)) }
        rule.onNodeWithText("Finished").assertIsSelected()
    }

    /** 한 줄에 놓였어도 한 탭의 글자만 접혀 높이가 다르면, 늘어난 알약이 옆 칸을 지나가지 않는다. */
    @Test @Config(fontScale = 2f, qualifiers = "ko-rKR-w360dp-h780dp-xhdpi")
    fun thePillAppearsInPlaceWhenOnlySomeLabelsFold() {
        val words = listOf("하나" to "이용 중", "둘" to "해지 진행", "셋" to "확인 완료")
        rule.show { Box(Modifier.padding(20.dp)) { PillTabs(words, chosen) { chosen = it } } }
        rule.mainClock.autoAdvance = false
        fun at(label: String) = rule.onNodeWithText(label).fetchSemanticsNode().boundsInRoot
        assertTrue(at("이용 중").top == at("해지 진행").top && at("이용 중").height < at("해지 진행").height)
        rule.choose("해지 진행")
        fun edges() = at("해지 진행").let { cell -> rule.picture().span(cell.top + cell.height / 2, at("이용 중").left.toInt() until at("확인 완료").right.toInt()) { it == -1 } }
        rule.frames(25) {
            val pill = edges()
            assertEquals(at("해지 진행").left, pill.first.toFloat(), 2f)
            assertEquals(at("해지 진행").right, pill.last.toFloat(), 2f)
        }
    }
}

/** 휴대폰에서 애니메이션을 지우면 크기는 그대로 두고 판과 물결만 보인다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StillPressTest {
    @get:Rule(order = 0) val setting = object : ExternalResource() {
        override fun before() {
            Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>(object : MotionDurationScale {
        override val scaleFactor = 0f
    })

    @Test fun nothingShrinksButThePlateStillShows() {
        rule.show {
            Scrolling {
                Box(Modifier.fillMaxWidth().height(80.dp).testTag("plain").clickable { }.background(RED))
                Box(Modifier.fillMaxWidth().height(80.dp).testTag("row").clickable(null, PressPlate()) { }.background(RED))
                LineItem("활동 기록") { }
            }
        }
        rule.mainClock.autoAdvance = false
        for (tag in listOf("plain", "row")) {
            rule.onNodeWithTag(tag).performTouchInput { down(center) }
            rule.frames(30) { assertEquals(tag, 1f, rule.scale(tag)) }
            rule.onNodeWithTag(tag).performTouchInput { up() }
            rule.frames(30) { assertEquals(tag, 1f, rule.scale(tag)) }
        }
        val row = rule.onNodeWithText("활동 기록")
        val at = row.fetchSemanticsNode().boundsInRoot
        fun beside() = rule.picture()[at.left - 4, at.center.y]
        val resting = beside()
        row.performTouchInput { down(center); advanceEventTime(30); up() }
        var shown = 0
        rule.frames(20) { if (beside() != resting) shown++ }
        assertTrue("짧게 눌러도 판이 80ms쯤 보인다 $shown", shown in 4..8)
        assertEquals(resting, beside())
    }

    @Test fun thePillIsAlreadyThere() {
        var chosen by mutableStateOf(false)
        rule.show { Box(Modifier.padding(24.dp)) { PillTabs(listOf(false to "앞", true to "뒤"), chosen) { chosen = it } } }
        rule.mainClock.autoAdvance = false
        rule.choose("뒤")
        rule.frames(1)
        val first = rule.picture()
        rule.mainClock.advanceTimeBy(1_000)
        assertTrue(first.sameAs(rule.picture()))
    }
}
