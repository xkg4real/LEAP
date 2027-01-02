package io.github.xkg4real.leap.concept

import android.app.Application
import android.util.AtomicFile
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.TestKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.xmlpull.v1.XmlPullParser
import java.io.File

/** 색과 글자가 실제로 구별되는지 계산으로 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LegibilityUiTest {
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

    @Test fun everyChartColourStandsOutFromItsCard() {
        val weak = mutableListOf<String>()
        rule.runOnUiThread {
            rule.activity.setContent {
                for (mode in DisplayMode.entries) ConceptTheme(mode) {
                    val card = if (mode == DisplayMode.GLASS) glassCard else paper
                    val colours = AssetKind.entries.map { it.label to it.color } +
                        listOf("파랑" to chartBlue, "초록" to chartMint, "주황" to chartOrange, "지난달" to lastMonth, "고른 달" to blue)
                    for ((name, colour) in colours) contrast(colour, card).let { if (it < 3f) weak += "$mode $name %.2f".format(it) }
                }
            }
        }
        rule.waitForIdle()
        assertEquals(emptyList<String>(), weak.distinct())
    }

    /** 글자는 놓이는 면마다 4.5:1을 지킨다. 유리 단추는 가장 짙은 아래쪽, 큰 단추는 가장 밝은 위쪽에서 잰다. */
    @Test fun everyWordStandsOutFromWhatItLiesOn() {
        val weak = mutableListOf<String>()
        rule.runOnUiThread {
            rule.activity.setContent {
                for (mode in DisplayMode.entries) ConceptTheme(mode) {
                    val card = if (mode == DisplayMode.GLASS) glassCard else paper
                    val soft = if (mode == DisplayMode.GLASS) glassTint.last().compositeOver(card) else sky
                    val pairs = listOf(card, backdrop, wash).flatMap { listOf(ink to it, muted to it) } +
                        listOf(blue, mint, amber, danger).flatMap { listOf(it to card, it to backdrop) } +
                        listOf(blue to soft, danger to wash,
                            MaterialTheme.colorScheme.onPrimary to lerp(blue, Color.White, .06f))
                    // 옅은 면을 깐 단추와 띠
                    val tiles = listOf(blue, mint, danger, muted).map { softly(it) }.map { (tile, word) -> word to tile }
                    (pairs + tiles).forEachIndexed { order, (word, under) -> contrast(word, under).let { if (it < 4.5f) weak += "$mode ${order}번째 %.2f".format(it) } }
                }
            }
        }
        rule.waitForIdle()
        assertEquals(emptyList<String>(), weak.distinct())
    }

    /** 화이트 글래스의 카드는 뒤가 비쳐서 가장 어두운 자리가 이 색이다. 화면을 그려 읽은 값이다. */
    private val glassCard = Color(0xFFF7F9FC)

    /** 흰 바탕의 화면에 놓은 흰 카드도 보인다. 꺼진 둘째 단추는 켜진 것과 다르게 보인다. */
    @Test fun cardsAndDisabledButtonsCanBeToldApart() {
        var mode by mutableStateOf(DisplayMode.LIGHT)
        rule.runOnUiThread {
            rule.activity.setContent { ConceptTheme(mode) { CompositionLocalProvider(LocalGround provides paper) {
                Column(Modifier.background(paper).padding(20.dp)) {
                    Box(Modifier.testTag("card")) { Panel { Gap(40) } }
                    Box(Modifier.testTag("on")) { Secondary("켜짐") { } }
                    Box(Modifier.testTag("off")) { Secondary("꺼짐", enabled = false) { } }
                }
            } } }
        }
        for (each in DisplayMode.entries.filter { it != DisplayMode.SYSTEM }) {
            mode = each
            rule.waitForIdle()
            fun face(tag: String) = rule.onNodeWithTag(tag).captureToImage().asAndroidBitmap().let { it.getPixel(it.width / 2, it.height / 5) }
            fun page() = rule.onNodeWithTag("card").captureToImage().asAndroidBitmap().getPixel(0, 0)
            fun apart(a: Int, b: Int) = listOf(16, 8, 0).maxOf { kotlin.math.abs((a shr it and 255) - (b shr it and 255)) }
            if (each != DisplayMode.GLASS) assertTrue("$each 카드", apart(face("card"), page()) >= 8)
            assertTrue("$each 꺼진 단추", apart(face("on"), face("off")) >= 8)
        }
    }

    private fun contrast(colour: Color, card: Color): Float {
        val (dark, light) = listOf(colour.compositeOver(card).luminance(), card.luminance()).sorted()
        return (light + .05f) / (dark + .05f)
    }

    /** 작은 그림은 모양보다 바탕색이 먼저 보인다. 한 목록에 함께 나오는 종류는 바탕색도 달라야 한다. */
    @Test fun kindsInTheSameListHaveDifferentTiles() {
        val lists = mapOf("자산" to AssetKind.entries.map { it.icon }, "수입·이체" to BankKind.entries.map { it.icon },
            "목표" to GoalKind.entries.map { it.icon }, "공간" to Space.entries.map { it.picture })
        for ((list, icons) in lists) {
            val same = icons.groupBy(::tile).values.filter { it.size > 1 }
            assertEquals("$list 목록에서 바탕색이 같은 그림", emptyList<List<String>>(), same)
        }
    }

    private fun tile(icon: String): String = context.resources.getXml(picture(icon)).use { xml ->
        while (xml.next() != XmlPullParser.START_TAG || xml.name != "path") Unit
        xml.getAttributeValue("http://schemas.android.com/apk/res/android", "fillColor")
    }

    @Test @Config(fontScale = 2f) fun monthsUnderTheBarsStayApartWithLargeText() {
        rule.waitUntil(6_000) { rule.runOnIdle { !model.loading } }
        // 예시의 오늘은 12월 20일이라 두 자리 달이 셋 나란히 놓인다.
        val history = (0L..5L).associate { YearMonth.of(2026, 12).minusMonths(it) to 3_000_000L - it * 200_000L }
        rule.runOnIdle {
            model.reset(Scenario.NORMAL)
            model.saveHolding(Holding("d", AssetKind.DEPOSIT, "든든 예금", history, Examples.today)) {}
        }
        rule.tapTab("공간")
        rule.onNode(hasText("자산") and hasClickAction()).performScrollTo().performClick()
        val bar = hasClickAction() and hasContentDescription("2026년 ", substring = true)
        rule.waitUntil(6_000) { rule.onAllNodes(bar).fetchSemanticsNodes().size == 6 }
        val labels = rule.onAllNodes(hasAnyAncestor(bar) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
            useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(6, labels.size)
        for (label in labels) {
            val layouts = mutableListOf<TextLayoutResult>()
            label.config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
            val width = layouts.single().multiParagraph.maxIntrinsicWidth
            val column = checkNotNull(label.parent).size.width
            assertTrue("${layouts.single().layoutInput.text}: $width > $column", width <= column)
        }
    }
}
