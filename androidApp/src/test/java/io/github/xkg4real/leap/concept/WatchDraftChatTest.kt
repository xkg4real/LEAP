package io.github.xkg4real.leap.concept

import android.util.AtomicFile
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.AgentOutcome
import io.github.xkg4real.leap.agent.AgentWatch
import io.github.xkg4real.leap.agent.Said
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.agent.Share
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.TestKeys
import io.github.xkg4real.leap.followup.WatchStore
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = DailyApp::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WatchDraftChatTest {
    private val app = ApplicationProvider.getApplicationContext<DailyApp>()
    private val month = LocalDate.now().let { YearMonth.of(it.year, it.monthValue) }
    private val goal = Goal("trip", "여행", GoalKind.COMBINED, 2_400_000, month, month.plusMonths(2))
    private val ledger = Ledger(emptyList(), emptyList(), goals = listOf(goal))
    private val question = "매달 생활비를 분석해서 여유자금 30만 원은 남기고, 최대 20만 원까지 추가 저축해 줘."
    private val sent = CopyOnWriteArrayList<Pair<String, List<Said>>>()

    @get:Rule(order = 0) val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            FollowUpStore.write(app, ledger)
        }
        override fun after() {
            try {
                app.secretary = null
                WatchStore.clear(app)
                AtomicFile(File(app.noBackupFilesDir, "follow-ups.v1")).delete()
            } finally { TestKeys.unregister() }
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val nav get() = ViewModelProvider(rule.activity)[Navigation::class.java]

    private fun send(text: String) {
        rule.onNodeWithTag("assistant-input").performTextReplacement(text)
        rule.waitUntil(6_000) {
            rule.onAllNodes(hasContentDescription("보내기") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithContentDescription("보내기").performClick()
        rule.waitForIdle()
    }

    @Test fun draftStaysOnDeviceBeforeAndAfterANewQuestionWithAConnectedSecretary() {
        rule.runOnIdle {
            app.secretary = object : Secretary {
                override val provider = "Anthropic · Claude Haiku 5.5"
                override val share = Share()
                override suspend fun ask(question: String, before: List<Said>, book: AgentBook, watch: AgentWatch): AgentOutcome {
                    sent.add(question to before)
                    return AgentOutcome.Failed("시험용 답변")
                }
                override suspend fun review(book: AgentBook, watch: AgentWatch) = error("대화 시험")
            }
        }
        rule.tapTab("LEAP AI")
        send(question)
        rule.waitUntil(8_000) { rule.onAllNodesWithTag("watchReserve").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("대화에서 가져온 조건이에요. 저장하기 전에는 적용되지 않아요.").assertExists()
        rule.onNodeWithTag("watchLimit").assertExists()
        rule.runOnIdle {
            assertEquals(Page.WATCH, nav.current.page)
            assertEquals(300_000L to 200_000L, nav.current.draft.watchDraft)
            assertTrue(sent.isEmpty())
            nav.pop()
        }
        rule.waitForIdle()
        assertFalse(WatchStore.read(app).rules.active)
        assertEquals(ledger, FollowUpStore.read(app))
        assertNull(shadowOf(rule.activity).nextStartedActivity)
        rule.onNodeWithText(question).assertDoesNotExist()
        val followup = "구독을 좀 정리하고 싶어"
        send(followup)
        // 화면 밖에서 돌아온 요청도 가상 메인 루프가 처리한 뒤 확인한다.
        rule.waitUntil(8_000) { rule.waitForIdle(); sent.isNotEmpty() }
        assertEquals(followup, sent.single().first)
        assertTrue(sent.single().second.isEmpty())
    }

    @Test fun flexibleSpendingAndPurchaseRequestsOnlyOpenEditableForms() {
        rule.tapTab("LEAP AI")
        send("저축은 월 25만 원까지만. 생활비는 120만 원 확보하고 40만 원은 남겨 줘.")
        rule.waitUntil(8_000) { rule.onAllNodesWithTag("watchFloor").fetchSemanticsNodes().isNotEmpty() }
        rule.runOnIdle {
            assertEquals(Page.WATCH, nav.current.page)
            val draft = requireNotNull(nav.current.draft.flexibleDraft)
            assertEquals(1_200_000L, draft.living)
            assertEquals(400_000L, draft.reserve)
            assertEquals(250_000L, draft.limit)
            nav.pop()
        }
        rule.waitForIdle()
        send("180만 원짜리 노트북 지금 사도 돼?")
        rule.waitUntil(8_000) { rule.onAllNodesWithTag("purchasePrice").fetchSemanticsNodes().isNotEmpty() }
        rule.runOnIdle {
            assertEquals(Page.PURCHASE, nav.current.page)
            assertEquals(1_800_000L, nav.current.draft.purchaseAmount)
        }
        assertFalse(WatchStore.read(app).rules.active)
        assertEquals(ledger, FollowUpStore.read(app))
        assertNull(shadowOf(rule.activity).nextStartedActivity)
    }

    @Test fun theSameShortcutWorksWithoutASecretaryAndNeverSavesOnOpen() {
        rule.tapTab("LEAP AI")
        send("매달 여유자금 30만 원은 남기고 최대 20만 원까지 추가 저축해 줘")
        rule.waitUntil(8_000) { rule.onAllNodesWithTag("watchLimit").fetchSemanticsNodes().isNotEmpty() }
        rule.runOnIdle { assertEquals(300_000L to 200_000L, nav.current.draft.watchDraft) }
        assertFalse(WatchStore.read(app).rules.active)
        assertEquals(ledger, FollowUpStore.read(app))
        rule.press("점검 설정 저장")
        rule.waitUntil(8_000) { rule.onAllNodesWithText("이번 달 점검 마치기").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(SavingsRule(goal.id, 300_000, 200_000), WatchStore.read(app).rules.savings)
        rule.runOnIdle { assertNull(nav.current.draft.watchDraft) }
        assertEquals(ledger, FollowUpStore.read(app))
        rule.press("자동 점검 끄기")
        rule.waitUntil(8_000) { rule.onAllNodesWithText("매월 추가 저축 계산").fetchSemanticsNodes().isNotEmpty() }
        assertFalse(WatchStore.read(app).rules.active)
        assertNull(shadowOf(rule.activity).nextStartedActivity)
    }
}
