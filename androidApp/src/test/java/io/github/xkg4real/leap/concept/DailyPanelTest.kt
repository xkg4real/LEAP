package io.github.xkg4real.leap.concept

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.AgentOutcome
import io.github.xkg4real.leap.agent.AgentWatch
import io.github.xkg4real.leap.agent.Said
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.agent.Share
import io.github.xkg4real.leap.agent.TodayItem
import io.github.xkg4real.leap.assistant.AssistantLink
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.Reminders
import io.github.xkg4real.leap.followup.TestKeys
import io.github.xkg4real.leap.guide.GuideProgress
import io.github.xkg4real.leap.outside.DailyReview
import io.github.xkg4real.leap.outside.KeyLinks
import io.github.xkg4real.leap.outside.OwnKeyAi
import io.github.xkg4real.leap.outside.SentLog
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

/** 비서가 살펴본 결과를 정해 두고 화면만 본다. 밖으로 보내는 것은 없다. */
internal class DailyApp : Application(), OwnKeyAi {
    override val router = null
    override val sent by lazy { SentLog(this) }
    override var secretary by mutableStateOf<Secretary?>(null)
    var review by mutableStateOf<Looked?>(null)
    override val daily get() = review
    @Composable override fun ConnectScreen(links: KeyLinks) = Unit
    override fun eraseKey() = Unit

    class Looked : DailyReview {
        override val provider = "Anthropic · Claude Haiku 5.5"
        override var today by mutableStateOf<AgentOutcome.Reviewed?>(null)
        override var doing by mutableStateOf<String?>(null)
        override var problem by mutableStateOf<String?>(null)
        val opened = mutableListOf<AgentBook>()
        var again = 0
        override suspend fun open(book: AgentBook) { opened += book }
        override suspend fun again(book: AgentBook) { again++ }
        override fun forget() { today = null }
    }

    class Quiet(shops: Boolean) : Secretary {
        override val provider = "Anthropic · Claude Haiku 5.5"
        override val share = Share(shops)
        override suspend fun ask(question: String, before: List<Said>, book: AgentBook, watch: AgentWatch) = AgentOutcome.Failed("")
        override suspend fun review(book: AgentBook, watch: AgentWatch) = AgentOutcome.Failed("")
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = DailyApp::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DailyPanelTest {
    private val app = ApplicationProvider.getApplicationContext<DailyApp>()
    private val today = LocalDate.now()
    /** 사흘 뒤에 한 해치가 나가 제안에 나온다. */
    private val yearly = today.plusDays(3).let { Expense("tving", "티빙", 129_000, it.dayOfMonth, service = "tving", every = 12, first = it.toEpochDay()) }
    private val ledger = Ledger(emptyList(), listOf(yearly))
    private val key = ledger.ideas(today.toEpochDay()).single().key

    @get:Rule(order = 0) val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            FollowUpStore.write(app, ledger)
        }
        override fun after() {
            for (name in listOf("follow-ups.v1", "detection.v1", "sent.v1")) File(app.noBackupFilesDir, name).delete()
            TestKeys.unregister()
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val nav get() = ViewModelProvider(rule.activity)[Navigation::class.java]
    private val model get() = ViewModelProvider(rule.activity)[ConceptModel::class.java]

    private fun look(set: DailyApp.Looked.() -> Unit) = DailyApp.Looked().apply(set).also {
        rule.runOnIdle { app.review = it }
        rule.waitForIdle()
    }
    private fun tap(text: String) {
        val node = rule.onNode(hasText(text) and hasClickAction())
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
        rule.waitForIdle()
    }
    private fun top(text: String) = rule.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y

    @Test fun theCardSitsAboveTheIdeasAndItsLinesOpenScreens() {
        rule.onNodeWithText("LEAP의 제안").assertExists()
        look { today = AgentOutcome.Reviewed(listOf(TodayItem("이번 달 결제 보기", "이번 주에 결제가 있어요", AssistantLink.Monthly, null), TodayItem("쉬어 가기", "급한 일은 없어요", null, null)), emptyList(), emptyList()) }
        assertTrue(top("오늘 먼저 살펴봤어요") < top("LEAP의 제안"))
        rule.onNodeWithText("AI가 만든 답").assertExists()
        rule.onNodeWithText("정리할 것 보기").assertDoesNotExist()
        rule.onNode(hasText("쉬어 가기") and hasClickAction()).assertDoesNotExist()
        tap("이번 달 결제 보기")
        assertEquals(Page.MONEY, nav.current.page)
    }

    @Test fun anIdeaTheSecretaryTookIsNotShownTwice() {
        rule.onNodeWithText("LEAP의 제안").assertExists()
        look { today = AgentOutcome.Reviewed(listOf(TodayItem("티빙을 계속 볼지 정하기", "사흘 뒤에 한 해치가 나가요", null, key)), emptyList(), emptyList()) }
        rule.onNodeWithText("LEAP의 제안").assertDoesNotExist()
        // 아래에서 뺀 제안은 위의 카드에서 그 화면을 연다.
        tap("티빙을 계속 볼지 정하기")
        assertEquals(Page.EXPENSE to "tving", nav.current.run { page to id })
        rule.runOnIdle { nav.pop() }
        rule.runOnIdle { app.review = null }
        rule.waitForIdle()
        rule.onNodeWithText("LEAP의 제안").assertExists()
    }

    @Test fun aDailyIdeaOpensOneReviewDraftThenReusesTheSavedTask() {
        val item = TodayItem("비서가 붙인 이름", "사흘 뒤 결제 예정이에요", null, key)
        look { today = AgentOutcome.Reviewed(listOf(item, item.copy(title = "같은 제안을 한 번 더")), emptyList(), emptyList()) }
        val idea = ledger.ideas(today.toEpochDay()).single()
        rule.onAllNodesWithText("점검 예약").assertCountEquals(1)
        rule.onNodeWithContentDescription("${idea.title} 점검 예약").assertExists()
        tap("점검 예약")
        assertEquals(Page.TASK_FORM to idea.taskRoute, nav.current.run { page to id })
        assertTrue(FollowUpStore.read(app).tasks.isEmpty())
        tap("점검 저장")
        rule.waitUntil(8_000) { rule.onAllNodesWithText("예약 보기").fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        val saved = FollowUpStore.read(app)
        val task = saved.tasks.single()
        assertEquals(idea.taskTitle, task.title)
        assertEquals(key, task.ideaKey)
        assertEquals(today.plusDays(1).toEpochDay(), task.dueDay)
        assertFalse(task.remind || task.monthly || task.done)
        rule.onNodeWithText("점검 예약").assertDoesNotExist()
        // 저장 안내가 사라진 다음, 돌아온 화면의 단추 전체를 보이게 하고 다시 누른다.
        assertEquals(Page.HOME, nav.current.page)
        rule.mainClock.advanceTimeBy(5_000)
        rule.onNodeWithContentDescription("${idea.title} 예약 보기")
            .performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        rule.waitForIdle()
        assertEquals(Page.TASKS to task.id, nav.current.run { page to id })
        assertEquals(saved, FollowUpStore.read(app))
    }

    @Test fun aDailyTasksLinkOpensTheListWithoutStartingANewDraft() {
        val item = TodayItem("점검 목록 확인하기", "예정된 점검을 살펴보세요", AssistantLink.Tasks, null)
        look { today = AgentOutcome.Reviewed(listOf(item), emptyList(), emptyList()) }
        tap(item.title)
        assertEquals(Page.TASKS to "", nav.current.run { page to id })
        assertNull(nav.current.draft.task)
        rule.onNodeWithText("예정된 점검이 없어요").assertExists()
        assertTrue(FollowUpStore.read(app).tasks.isEmpty())
    }

    @Test fun aMissingOrPausedIdeaCannotScheduleAReviewFromTheDailyReport() {
        val missing = TodayItem("지난 제안", "더 이상 없는 제안", null, "missing")
        look { today = AgentOutcome.Reviewed(listOf(missing, missing.copy(title = "결제 확인", ideaKey = key)), emptyList(), emptyList()) }
        rule.onAllNodesWithText("점검 예약").assertCountEquals(1)
        rule.onNode(hasText("지난 제안") and hasClickAction()).assertDoesNotExist()
        rule.runOnIdle { model.pauseIdea(key) {} }
        rule.waitUntil(8_000) { rule.onAllNodesWithText("오늘 숨긴 제안 다시 보기").fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        rule.onNodeWithText("점검 예약").assertDoesNotExist()
        rule.onNodeWithText("예약 보기").assertDoesNotExist()
        assertTrue(FollowUpStore.read(app).tasks.isEmpty())
    }

    @Test fun lookingFailingAndHavingNothingToDoEachSayOneThing() {
        val daily = look { doing = "정기지출을 확인하고 있어요" }
        rule.onNodeWithText("오늘 할 일을 먼저 살펴보고 있어요").assertExists()
        rule.onNodeWithText("정기지출을 확인하고 있어요").assertExists()
        rule.onNodeWithText("LEAP의 제안").assertExists()
        rule.runOnIdle { daily.doing = null; daily.problem = "연결한 AI에서 답을 받지 못했어요" }
        rule.onNodeWithText("연결한 AI에서 답을 받지 못했어요").assertExists()
        rule.onNodeWithText("LEAP의 제안").assertExists()
        tap("다시 살펴보기")
        assertEquals(1, daily.again)
        rule.runOnIdle { daily.problem = null; daily.today = AgentOutcome.Reviewed(emptyList(), emptyList(), emptyList()) }
        rule.onNodeWithText("오늘 급한 일은 없어요").assertExists()
        rule.onNodeWithText("다시 살펴보기").assertDoesNotExist()
        rule.runOnIdle { daily.today = null }
        rule.onNodeWithText("살펴", substring = true).assertDoesNotExist()
    }

    @Test fun suggestedCardsGoToTheConversation() {
        look { today = AgentOutcome.Reviewed(emptyList(), listOf(Card(Entry.Check("plan"), "월급 확인", emptyList())), emptyList()) }
        tap("정리할 것 보기")
        assertEquals(Page.ASSISTANT to OPEN_REVIEW, nav.current.run { page to id })
    }

    @Test fun itLooksOnlyAtMyRecordsAfterTheFirstGuide() {
        rule.runOnIdle { model.updateGuide(GuideProgress.started) }
        val daily = look { }
        assertTrue("처음 안내를 마치기 전에는 부르지 않는다", daily.opened.isEmpty())
        rule.runOnIdle { model.updateGuide(GuideProgress.done) }
        rule.waitForIdle()
        val book = daily.opened.last()
        assertEquals(listOf("티빙"), book.ledger.expenses.map { it.name })
        assertEquals(today.toEpochDay(), book.today.toEpochDay())
        assertFalse(book.demo || book.share.shops)
        val before = daily.opened.size
        rule.runOnIdle { model.reset(Scenario.DISCOVERY) }
        rule.waitForIdle()
        assertEquals("예시 내역은 보내지 않는다", before, daily.opened.size)
        rule.onNodeWithText("오늘 먼저 살펴봤어요").assertDoesNotExist()
        assertTrue(daily.opened.none { it.demo })
    }

    private fun openPrivacy() {
        rule.tapTab("내 정보")
        tap("개인정보 보호")
    }
    private fun says(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private val onlySentences = listOf("외부 AI에는 직접 보낸 문장만 전달해요", "저장한 기록, 앞의 대화는 보내지 않아요", "저장한 내역은 이 기기에서만 사용해요", "보낸 문장은 다시 볼 수 있게", "외부 AI에 보낸 문장만 따로 적어 둬요")

    @Test fun thePrivacyScreenFollowsTheSecretary() {
        openPrivacy()
        for (text in onlySentences) assertTrue(text, says(text))
        rule.runOnIdle { app.secretary = DailyApp.Quiet(shops = false) }
        rule.waitForIdle()
        for (text in onlySentences) assertFalse(text, says(text))
        assertTrue(says("비서가 찾아본 기록을 Anthropic에 보내요"))
        assertTrue(says("달마다 더한 금액과 건수") && says("찾은 신호의 종류와 건수") && !says("가게 이름과 금액, 날짜까지") && !says("묻지 않아도 보내요"))
        rule.runOnIdle { app.secretary = DailyApp.Quiet(shops = true); app.review = DailyApp.Looked() }
        rule.waitForIdle()
        assertTrue(says("가게 이름과 금액, 날짜까지") && !says("달마다 더한 금액") && says("묻지 않아도 보내요"))
    }

    @Test fun theNotificationConsentFollowsTheSecretaryToo() {
        rule.runOnIdle { nav.push(Page.CONSENT, "", null) }
        rule.waitForIdle()
        // 동의한 채 키만 끊겼을 수도 있어, 지금만 보내지 않는다고 적는다.
        assertTrue(says("지금은 휴대폰 밖으로 보내지 않아요") && says("키만 다시 넣어도 보내요"))
        assertFalse(says("외부 AI에도 보내지 않아요"))
        for (shops in listOf(false, true)) {
            rule.runOnIdle { app.secretary = DailyApp.Quiet(shops) }
            rule.waitForIdle()
            assertFalse(says("밖으로 보내지 않아요") || says("외부 AI에도 보내지 않아요"))
            assertTrue(says("비서가 켜져 있어 Anthropic에도 보내요"))
            assertEquals(shops, says("가게 이름과 금액, 날짜까지 보내요"))
            assertEquals(!shops, says("달마다 더한 금액과 건수"))
            assertTrue(says("알림 원문, 카드번호와 계좌번호는 저장하지 않아요"))
        }
    }

    @Test fun erasingEverythingNamesWhatIsErased() {
        rule.tapTab("내 정보")
        tap("데이터 관리")
        tap("모든 기록 지우기")
        assertTrue(says("외부 AI에 보낸 내역과 보관한 키도 함께 지워요."))
        rule.runOnIdle { app.secretary = DailyApp.Quiet(shops = false) }
        rule.waitForIdle()
        assertTrue(says("외부 AI에 보낸 내역과 보관한 키, 비서 동의도 함께 지워요.") && says("비서가 찾아본 기록은 Anthropic에 보내요."))
    }

    /** 알림을 읽느라 앱이 살아 있으면 밤새 날이 바뀐다. 그때 할 일을 본 것으로 적으면 아침 알림이 울리지 않는다. */
    @Test fun aDayThatChangesWhileTheAppIsHiddenWaitsForTheUser() {
        fun yesterday() = rule.runOnUiThread {
            ConceptModel::class.java.getDeclaredMethod("setState", ConceptUiState::class.java).apply { isAccessible = true }(model, model.state.copy(today = today.toEpochDay() - 1))
        }
        yesterday()
        rule.mainClock.advanceTimeBy(61_000)
        rule.waitForIdle()
        assertEquals("보고 있으면 바로 바뀐다", today.toEpochDay(), model.state.today)
        val held = model
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        yesterday()
        rule.mainClock.advanceTimeBy(61_000)
        assertEquals(today.toEpochDay() - 1, held.state.today)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
        assertEquals(today.toEpochDay(), held.state.today)
    }

    /** 켜고 끄는 자리와, 알림을 눌렀을 때 열리는 화면. 비서가 없어도 쓴다. */
    @Test fun theMorningNoticeIsSwitchedOnInTheSettingsAndOpensToday() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        rule.tapTab("내 정보")
        tap("결제 알림")
        rule.onNode(hasText("아침 살펴보기") and isToggleable()).assertIsOff().performClick()
        rule.waitUntil(6_000) { rule.onAllNodes(hasText("아침 살펴보기") and isOn()).fetchSemanticsNodes().isNotEmpty() && alarms.scheduledAlarms.isNotEmpty() }
        assertTrue(Reminders.morning(app))
        assertTrue("일정 알림은 그대로다", Reminders.enabled(app))
        rule.runOnIdle { nav.pop() }
        rule.onNodeWithText("아침 살펴보기를 켰어요").assertExists()
        rule.runOnIdle {
            InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(rule.activity, Intent(rule.activity, MainActivity::class.java).setAction(Reminders.SHOW_TODAY))
        }
        rule.waitForIdle()
        assertEquals(Page.HOME, nav.current.page)
        // 적던 글은 뒤로 가면 남아 있다.
        rule.runOnIdle { nav.push(Page.EXPENSE, "", null) }
        rule.runOnIdle {
            InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(rule.activity, Intent(rule.activity, MainActivity::class.java).setAction(Reminders.SHOW_TODAY))
        }
        rule.waitForIdle()
        assertEquals(listOf(Page.HOME, Page.EXPENSE), nav.run { listOf(current.page, previous!!.page) })
    }
}
