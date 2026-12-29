package io.github.xkg4real.leap.concept

import android.graphics.Bitmap
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xkg4real.leap.MainActivity
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import kotlin.math.abs

/** 금액이 마지막으로 본 값에서 구르는지, 막대와 펼친 내용이 이어서 움직이는지 장면마다 본다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RollingTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private var amount by mutableLongStateOf(57_000L)
    private var of by mutableStateOf<Any>("내 기록")

    private fun show(content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { rule.activity.setContent { ConceptTheme(DisplayMode.LIGHT) { Box(Modifier.background(Color.White)) { content() } } } }
        settle()
    }

    private fun settle() {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
    }

    private fun change(block: () -> Unit) {
        rule.runOnUiThread(block)
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun picture(tag: String = "hero") = rule.onNodeWithTag(tag).captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)

    /** [left]부터 [right]까지의 너비에 있는 글자의 맨 위와 맨 아래 줄. */
    private fun Bitmap.inked(left: Float, right: Float): IntRange? {
        val rows = (0 until height).filter { y -> ((width * left).toInt() until (width * right).toInt()).any { x -> android.graphics.Color.red(getPixel(x, y)) < 160 } }
        return if (rows.isEmpty()) null else rows.first()..rows.last()
    }

    private fun hero() = show { Box(Modifier.testTag("hero")) { HeroAmount(amount, of) } }

    /** 첫 숫자만 바뀌는 금액이 구르는 동안 그 칸에서 새 숫자가 어느 쪽에 있는지 본다. */
    @Test fun biggerAmountsRiseAndSmallerAmountsFall() {
        // 1은 가늘어서 위아래 어디에 있는지 획으로 드러난다.
        amount = 10_000
        hero()
        val one = picture()
        change { amount = 70_000 }
        rule.mainClock.advanceTimeBy(80)
        val rising = picture()
        assertFalse("구르는 중이다", one.sameAs(rising))
        settle()
        val seven = picture()
        assertFalse(rising.sameAs(seven))
        // 새 숫자가 아래에서 오면 먼저 있던 숫자는 위로 밀려 아래쪽이 빈다.
        val rest = one.inked(0f, .12f)!!
        assertTrue("먼저 있던 1은 위로 간다", rising.top(rest) > rising.bottom(rest))
        change { amount = 10_000 }
        rule.mainClock.advanceTimeBy(80)
        val falling = picture()
        assertTrue("먼저 있던 7은 아래로 간다", falling.bottom(rest) > falling.top(rest))
        settle()
        assertTrue("끝나면 처음과 같은 그림이다", one.sameAs(picture()))
    }

    private fun Bitmap.dark(rows: IntRange) = rows.sumOf { y -> (0 until width / 8).sumOf { x -> 255 - android.graphics.Color.red(getPixel(x, y)) } }
    private fun Bitmap.top(rest: IntRange) = dark(0 until rest.first)
    private fun Bitmap.bottom(rest: IntRange) = dark(rest.last + 1 until height)

    /** 늘면 왼쪽 자리부터, 줄면 오른쪽 자리부터 움직이고, 모두 200ms 안에 움직이기 시작한다. */
    @Test fun theFirstDigitMovesFirstWhenGrowingAndLastWhenShrinking() {
        amount = 11_111
        hero()
        /** 첫 자리와 일의 자리가 처음 움직인 장면. */
        fun starts(next: Long): Pair<Int, Int> {
            val before = picture()
            fun Bitmap.moved(left: Int, right: Int) = (0 until height).any { y -> (left until right).any { x -> getPixel(x, y) != before.getPixel(x, y) } }
            // 마지막 글자 '원'의 너비를 빼면 일의 자리가 있다.
            val digit = before.width / 9
            change { amount = next }
            val frames = List(24) { rule.mainClock.advanceTimeByFrame(); picture() }
            settle()
            return frames.indexOfFirst { it.moved(0, digit) } to frames.indexOfFirst { it.moved(before.width - digit * 5 / 2, before.width - digit * 2) }
        }
        val (firstUp, lastUp) = starts(77_777)
        assertTrue("$firstUp $lastUp", firstUp in 0 until lastUp)
        val (firstDown, lastDown) = starts(11_111)
        assertTrue("$firstDown $lastDown", lastDown in 0 until firstDown)
        assertTrue("$firstUp $lastUp $firstDown $lastDown", lastUp - firstUp <= 12 && firstDown - lastDown <= 12)
    }

    @Test fun talkBackHearsTheNewAmountFromTheFirstFrame() {
        hero()
        change { amount = 96_000 }
        rule.onNodeWithContentDescription("96,000원").assertExists()
        rule.onNodeWithContentDescription("57,000원").assertDoesNotExist()
        rule.mainClock.advanceTimeBy(96)
        assertEquals("금액은 한 번만 읽는다", 1, rule.onAllNodes(hasContentDescription("원", substring = true) or hasText("원", substring = true), useUnmergedTree = true)
            .fetchSemanticsNodes().size)
    }

    @Test fun addedDigitsWidenTheAmountWithoutAJump() {
        amount = 9_900
        hero()
        fun width() = rule.onNodeWithTag("hero").fetchSemanticsNode().size.width
        val narrow = width()
        change { amount = 129_900 }
        val widths = List(40) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); width() }
        settle()
        val wide = width()
        assertTrue("$narrow $wide", wide > narrow)
        assertEquals("줄어들었다 늘지 않는다", widths.sorted(), widths)
        assertTrue("$widths", widths.any { it in narrow + 4 until wide - 4 })
        assertTrue("한 장면에 튀지 않는다 $widths", (listOf(narrow) + widths).zipWithNext().all { (a, b) -> b - a < (wide - narrow) / 3 })
    }

    /** 자릿수가 달라져도 새로 생기거나 없어지는 숫자가 남는 숫자 위를 지나가지 않는다. */
    @Test fun addedAndRemovedDigitsNeverCrossTheOnesThatStay() {
        amount = 9_900
        hero()
        val rest = picture().width
        fun Bitmap.ink() = (0 until height).sumOf { y -> (width - rest until width).sumOf { x -> 255 - android.graphics.Color.red(getPixel(x, y)) } }
        val stays = picture().ink()
        for (next in listOf(129_900L, 9_900L)) {
            change { amount = next }
            val inks = List(30) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); picture().ink() }
            assertTrue("$next $stays $inks", inks.all { abs(it - stays) < stays / 500 })
            settle()
        }
    }

    @Test fun anotherChangeWhileRollingStillEndsOnTheLastAmount() {
        hero()
        for (next in listOf(57_300L, 1_250_000L, 8_000L, 96_000L)) {
            change { amount = next }
            rule.mainClock.advanceTimeBy(64)
        }
        settle()
        val rolled = picture()
        change { of = "다시 연 기록" }
        settle()
        assertTrue("구르고 난 그림이 처음부터 그린 그림과 같다", rolled.sameAs(picture()))
    }

    /** 예시로 바꾸거나 다른 항목을 보면 상관없는 금액에서 구르지 않는다. */
    @Test fun anotherMeaningDoesNotRoll() {
        hero()
        change { amount = 96_000; of = "예시" }
        val first = picture()
        settle()
        assertTrue(first.sameAs(picture()))
    }

    /** 멈춰 있는 금액은 보통의 글과 모양이 같다. */
    @Test fun aRestingAmountLooksLikePlainText() {
        show {
            Column {
                Box(Modifier.testTag("hero")) { HeroAmount(1_234_567, "a") }
                Box(Modifier.testTag("plain")) { Text("1,234,567원", color = ink, style = MaterialTheme.typography.headlineLarge.copy(letterSpacing = 0.sp)) }
            }
        }
        assertTrue(picture().sameAs(picture("plain")))
    }

    /** 저장하고 돌아오면 화면은 새로 만들어진다. 화면이 도착한 뒤에 떠날 때 보던 값에서 움직인다. */
    @Test fun comingBackRollsFromTheAmountSeenBefore() {
        var page by mutableStateOf("list")
        show {
            val holder = rememberSaveableStateHolder()
            SharedTransitionLayout {
                AnimatedContent(page, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(snap()) }) { name ->
                    CompositionLocalProvider(LocalMotion provides Continuity(this@SharedTransitionLayout, this)) {
                        holder.SaveableStateProvider(name) {
                            if (name == "list") Column(Modifier.padding(4.dp)) {
                                Box(Modifier.testTag("hero")) { HeroAmount(amount, of) }
                                val length = rememberLength(amount / 100_000f, of)
                                Box(Modifier.testTag("bar").reached(amount / 100_000f)) { Watch(length) }
                            }
                        }
                    }
                }
            }
        }
        val old = picture()
        assertEquals(.57f, bar, .001f)
        change { page = "form" }
        settle()
        change { amount = 96_000; page = "list" }
        rule.onNodeWithContentDescription("96,000원").assertExists()
        rule.onNodeWithTag("bar").assertRangeInfoEquals(ProgressBarRangeInfo(.96f, 0f..1f))
        // 화면이 오는 200ms와 쉬는 80ms 동안은 보던 값 그대로다.
        rule.mainClock.advanceTimeBy(240)
        assertEquals(.57f, bar, .001f)
        rule.mainClock.advanceTimeBy(160)
        assertTrue("$bar", bar in .6f..0.95f)
        val between = picture()
        settle()
        assertEquals(.96f, bar, .001f)
        val new = picture()
        assertFalse(between.sameAs(old))
        assertFalse(between.sameAs(new))
        // 바뀐 것 없이 다시 오면 움직이지 않는다.
        change { page = "form" }
        settle()
        change { page = "list" }
        rule.mainClock.advanceTimeBy(400)
        assertTrue(new.sameAs(picture()))
    }

    private var bar = 0f
    @Composable private fun Watch(length: State<Float>) { bar = length.value }

    /** 시스템이 보관하는 화면 상태에는 금액이 적히지 않는다. */
    @Test fun theLastSeenAmountIsNeverWrittenOut() {
        val seen = Seen().apply { keep("내 기록", "57,000원") }
        val bytes = ByteArrayOutputStream().also { ObjectOutputStream(it).writeObject(seen) }.toByteArray()
        assertFalse("57,000" in String(bytes, Charsets.UTF_8))
        assertNull((ObjectInputStream(ByteArrayInputStream(bytes)).readObject() as Seen).last("내 기록"))
        assertEquals("57,000원", seen.last("내 기록"))
        assertNull(seen.last("예시"))
    }

    /** 접히는 내용은 보이기만 한다. 읽히거나 눌리지 않는다. */
    @Test fun foldingContentIsNeitherReadNorTapped() {
        var open by mutableStateOf(false)
        var taps = 0
        show { Column { Unfold(open) { TextAction("삭제") { taps++ } }; Text("아래", Modifier.testTag("below")) } }
        val closed = rule.onNodeWithTag("below").fetchSemanticsNode().positionInRoot.y
        change { open = true }
        rule.mainClock.advanceTimeBy(96)
        rule.onNodeWithText("삭제").assertExists()
        val opening = rule.onNodeWithTag("below").fetchSemanticsNode().positionInRoot.y
        settle()
        val whole = rule.onNodeWithTag("below").fetchSemanticsNode().positionInRoot.y
        assertTrue("$closed $opening $whole", opening > closed && opening < whole)
        rule.onNodeWithText("삭제").performClick()
        settle()
        assertEquals(1, taps)
        val at = rule.onNodeWithText("삭제").fetchSemanticsNode().boundsInRoot.center
        change { open = false }
        rule.onNodeWithText("삭제").assertDoesNotExist()
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { click(at) }
        rule.mainClock.advanceTimeBy(48)
        assertTrue("접는 중이다", rule.onNodeWithTag("below").fetchSemanticsNode().positionInRoot.y > closed)
        settle()
        assertEquals(1, taps)
        assertEquals(closed, rule.onNodeWithTag("below").fetchSemanticsNode().positionInRoot.y)
    }

    @Test fun nothingMovesWithoutAnimations() {
        Settings.Global.putFloat(rule.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        var open by mutableStateOf(false)
        show {
            Column(Modifier.testTag("hero")) {
                HeroAmount(amount, of)
                Watch(rememberLength(amount / 100_000f, of))
                Swap(open) { Text(if (it) "펼친 내용\n둘째 줄" else "접은 내용") }
                Unfold(open) { Text("더 있는 내용") }
            }
        }
        val before = picture()
        change { amount = 96_000; open = true }
        rule.mainClock.advanceTimeByFrame()
        val first = picture()
        assertFalse(before.sameAs(first))
        assertEquals(.96f, bar, .001f)
        settle()
        assertTrue(first.sameAs(picture()))
    }
}
