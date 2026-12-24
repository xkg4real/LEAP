package io.github.xkg4real.leap.followup

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.automation.Payment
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
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w320dp-h640dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class JournalScaleTest {
    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        override fun before() {
            RuntimeEnvironment.setFontScale(1.5f)
            TestKeys.register()
        }

        override fun after() {
            try {
                DetectionStore.clear(RuntimeEnvironment.getApplication())
            } finally {
                TestKeys.unregister()
                RuntimeEnvironment.setFontScale(1f)
            }
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    @Test fun fullJournalScrollsToOldestReceiptAndBackWithoutRenderingAllRows() {
        val start = ZonedDateTime.now().minusMinutes(500)
        DetectionStore.update(RuntimeEnvironment.getApplication()) { state ->
            state.copy(payments = List(500) { i ->
                val at = start.plusMinutes(i.toLong())
                Payment("$i", "netflix", 10_000L + i, at.toLocalDate().toEpochDay(), at.toInstant().toEpochMilli())
            })
        }
        val open = hasText("결제 자동 감지") and hasClickAction()
        rule.waitUntil(6_000) { rule.onAllNodes(open).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(open).performScrollTo().performClick()
        rule.waitUntil(6_000) { rule.onAllNodesWithText("새로 확인할 항목이 없어요").fetchSemanticsNodes().isNotEmpty() }

        val feed = rule.onNodeWithTag("detection-feed")
        feed.performScrollToNode(hasText("최근 결제 알림"))
        val index = feed.fetchSemanticsNode().config[SemanticsProperties.IndexForKey]
        rule.runOnIdle {
            val first = index("receipt-499")
            assertTrue(first >= 0)
            for (i in 0..499) assertEquals(first + 499 - i, index("receipt-$i"))
        }
        feed.performScrollToKey("receipt-0")
        rule.onNodeWithTag("receipt-0").assertIsDisplayed()
        rule.onNodeWithText("10,000원").assertIsDisplayed()
        rule.onNodeWithTag("receipt-499").assertDoesNotExist()
        val receipt = SemanticsMatcher("receipt row") {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("receipt-") == true
        }
        // Allow a few extra rows for prefetch without pinning an exact viewport size.
        assertTrue(rule.onAllNodes(receipt).fetchSemanticsNodes().size in 1..20)

        feed.performScrollToIndex(0)
        rule.onNodeWithText("감지 설정").assertIsDisplayed().performClick()
        rule.onNodeWithText("읽을 알림을 직접 선택해요").assertIsDisplayed()
        rule.onNodeWithContentDescription("뒤로").performClick()
        feed.performScrollToKey("receipt-499")
        rule.onNodeWithText("10,499원").assertIsDisplayed()
        rule.onNodeWithTag("receipt-0").assertDoesNotExist()
    }
}
