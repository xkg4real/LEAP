package io.github.xkg4real.leap.online

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Navigation
import io.github.xkg4real.leap.concept.Page
import io.github.xkg4real.leap.concept.press
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.TestKeys
import io.github.xkg4real.leap.secretary.AiConsent
import io.github.xkg4real.leap.secretary.DAILY
import io.github.xkg4real.leap.secretary.KeptConsent
import io.github.xkg4real.leap.secretary.SHOPS
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** LEAP 서버를 이 컴퓨터의 서버로 바꿔 끼운 정식 앱. 나머지는 모두 실제 코드다. */
internal class ServedApplication : OnlineApplication() {
    val backend = Backend()
    var companies = "OpenAI"
    @Volatile var warmed = 0
    override fun way() = Way(companies, backend.gateway) { warmed++ }
}

private const val INPUT = "assistant-input"
private const val QUESTION = "구독을 정리하고 싶은데 뭐부터 하면 좋을까?"
private val files = listOf("ai-consent.v1", "daily.v1", "daily.day", "sent.v1", "follow-ups.v1")

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = ServedApplication::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class ServedTest(private val agreed: Boolean = false, private val daily: Boolean = false, private val shops: Boolean = false) {
    internal val app = ApplicationProvider.getApplicationContext<ServedApplication>()
    internal val backend get() = app.backend
    internal val gym = Expense("custom:gym", "한빛피트니스", 88_000, 17)
    internal val netflix = Expense("netflix", "넷플릭스", 13_500, 12)
    internal val terms = GateTerms("OpenAI")
    internal val consent = File(app.noBackupFilesDir, "ai-consent.v1")
    internal fun keep(text: String = terms.text) = KeptConsent(app) { text }.write(AiConsent("OpenAI", text, shops = shops, daily = daily))
    /** 화면이 열리기 전에 할 일. */
    internal open fun prepare() { if (agreed) keep() }

    @get:Rule(order = 0) val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            FollowUpStore.write(app, Ledger(emptyList(), listOf(netflix, gym)))
            prepare()
        }
        override fun after() {
            backend.close()
            for (name in files) File(app.noBackupFilesDir, name).deleteRecursively()
            app.getSharedPreferences("outside", Context.MODE_PRIVATE).edit().clear().commit()
            TestKeys.unregister()
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    internal fun says(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    internal fun ComposeTestRule.await(text: String) = waitUntil(12_000) { waitForIdle(); says(text) }
    internal fun until(met: () -> Boolean) = rule.waitUntil(8_000) { rule.waitForIdle(); met() }
    internal fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
    internal fun switch(title: String) = rule.onNode(hasText(title) and isToggleable()).performScrollTo()
    internal fun ask(question: String) {
        rule.onNodeWithTag(INPUT).performTextReplacement(question)
        rule.waitUntil(8_000) { rule.onAllNodes(hasContentDescription("보내기") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("보내기").performClick()
        rule.waitForIdle()
    }
    internal fun openSecretary() {
        rule.tapTab("내 정보")
        rule.press("비서")
    }
}

/** 동의하기 전부터 거둔 뒤까지. */
class SecretaryConsentTest : ServedTest() {
    @Test fun nothingLeavesUntilTheTermsAreAgreedToAndTheChoicesAreOff() {
        rule.tapTab("LEAP AI")
        rule.press("기록을 보고 답하는 비서 켜기")
        rule.await("기록을 보고 답하는 비서를 켤까요?")
        // 저장하는 글은 화면에 보인 글과 같다.
        for ((title, text) in terms.facts) {
            rule.onNodeWithText(title, substring = true).assertExists()
            rule.onNodeWithText(text, substring = true).assertExists()
        }
        rule.onNodeWithText(terms.opening).assertExists()
        switch(SHOPS).assertIsOff()
        switch(DAILY).assertIsOff().performClick()
        switch(DAILY).assertIsOn()
        val (yes, no) = listOf("동의하고 비서 켜기", "동의하지 않기").map { rule.onNode(hasText(it) and hasClickAction()).fetchSemanticsNode().size }
        assertEquals("거부하기도 같은 크기다", yes, no)
        // 뒤로 가도, 동의하지 않기를 눌러도 아무것도 바뀌지 않는다.
        back()
        rule.press("기록을 보고 답하는 비서 켜기")
        rule.await("기록을 보고 답하는 비서를 켤까요?")
        switch(DAILY).assertIsOff()
        rule.press("동의하지 않기")
        rule.await("기록을 보고 답하는 비서 켜기")
        ask("이번 달 얼마 나가?")
        rule.await("101,500원")
        assertNull(app.secretary)
        assertFalse(consent.exists())
        assertTrue(backend.sent.isEmpty())
        assertEquals("정상 앱 확인도 동의한 뒤에 준비한다", 0, app.warmed)
    }

    @Test fun thePrivacyScreenTurnsItOnAndOffAndTellsTheTruthInBoth() {
        rule.tapTab("내 정보")
        rule.press("개인정보 보호")
        rule.await("외부 AI에는 직접 보낸 문장만 전달해요")
        rule.press("비서")
        rule.press("동의하고 비서 켜기")
        rule.await("비서가 켜져 있어요")
        assertTrue(consent.exists())
        assertFalse("보내는" in consent.readBytes().decodeToString())
        assertEquals(false to false, app.desk!!.agreed!!.run { shops to daily })
        rule.onNodeWithText("LEAP 서버를 거쳐 OpenAI에 보내요").assertExists()
        rule.onNodeWithText("결제한 곳의 이름은 보내지 않아요").assertExists()
        back()
        rule.await("비서가 찾아본 기록을 LEAP 서버와 OpenAI에 보내요")
        // 키를 쓰는 앱의 말이나 바로 보낸다는 말이 섞이지 않는다.
        for (wrong in listOf("바로 보내", "API 키", "실제 AI 연결", "직접 보낸 문장만", "이 기기에서만 사용해요")) assertFalse(wrong, says(wrong))
        rule.press("비서")
        rule.press("비서 동의 거두기")
        rule.await("비서가 꺼져 있어요")
        assertNull(app.secretary)
        assertFalse(consent.exists())
        back()
        rule.await("외부 AI에는 직접 보낸 문장만 전달해요")
        // 다시 켜려면 다시 동의한다.
        rule.press("비서")
        rule.await("기록을 보고 답하는 비서를 켤까요?")
        assertTrue(backend.asked.isEmpty())
    }

    @Test fun lessIsSentAtOnceAndMoreOnlyAfterAskingAgain() {
        openSecretary()
        rule.press("동의하고 비서 켜기")
        rule.await("비서가 켜져 있어요")
        val first = app.secretary
        switch(SHOPS).assertIsOff().performClick()
        rule.await("비서에게 맡길 것을 바꿀까요?")
        assertFalse("다시 동의하기 전에는 늘어나지 않는다", app.secretary!!.share.shops)
        switch(SHOPS).assertIsOn()
        back()
        rule.await("비서가 켜져 있어요")
        assertSame("그만두면 그대로다", first, app.secretary)
        switch(SHOPS).assertIsOff().performClick()
        rule.press("동의하고 바꾸기")
        rule.await("결제한 곳의 이름도 나가요")
        assertTrue(app.secretary!!.share.shops)
        switch(SHOPS).assertIsOn().performClick()
        until { app.secretary?.share?.shops == false }
        rule.await("결제한 곳의 이름은 보내지 않아요")
        rule.press("동의한 내용 보기")
        rule.await("비서에게 맡길 것을 바꿀까요?")
        rule.press("바꾸지 않기")
        rule.press("외부 AI에 보낸 내역")
        rule.await("아직 보낸 것이 없어요.")
    }

    /** 알림 읽기에 동의할 때도 읽은 것이 어디까지 가는지 지금 상태대로 말한다. */
    @Test fun theNotificationConsentTellsWhereTheReadingGoes() {
        val nav = ViewModelProvider(rule.activity)[Navigation::class.java]
        rule.runOnIdle { nav.push(Page.CONSENT, "", null) }
        rule.await("지금은 휴대폰 밖으로 보내지 않아요")
        assertTrue(says("비서에 동의하면 알림에서 읽은 것도 동의한 만큼 LEAP 서버를 거쳐 외부 AI에 보내요."))
        assertFalse(says("AI 키") || says("외부 AI에도 보내지 않아요"))
        rule.runOnIdle { nav.pop() }
        openSecretary()
        rule.press("동의하고 비서 켜기")
        rule.await("비서가 켜져 있어요")
        rule.runOnIdle { nav.push(Page.CONSENT, "", null) }
        rule.await("비서가 켜져 있어 LEAP 서버와 OpenAI에도 보내요")
        assertTrue(says("달마다 더한 금액만") && !says("밖으로 보내지 않아요"))
    }

    /** 저장하지 못하면 켜지지 않는다. */
    @Test fun aConsentThatCannotBeWrittenIsNoConsent() {
        File(consent, "inside").apply { parentFile!!.mkdirs() }.writeText("x")
        openSecretary()
        rule.press("동의하고 비서 켜기")
        rule.await("동의한 내용을 저장하지 못해 비서를 켜지 못했어요")
        assertNull(app.secretary)
        rule.onNodeWithText("기록을 보고 답하는 비서를 켤까요?").assertExists()
    }

    @Test fun theOtherScreensFollowIt() {
        rule.tapTab("내 정보")
        rule.press("데이터 관리")
        rule.press("모든 기록 지우기")
        assertTrue(says("외부 AI에 보낸 내역도 함께 지워요."))
        rule.press("취소")
        back()
        rule.press("비서")
        rule.press("동의하고 비서 켜기")
        rule.await("비서가 켜져 있어요")
        back()
        rule.press("데이터 관리")
        assertTrue(says("비서가 찾아본 기록은 LEAP 서버와 OpenAI에 보내요."))
        rule.press("모든 기록 지우기")
        assertTrue(says("외부 AI에 보낸 내역과 비서 동의도 함께 지워요."))
        // 앱이 닫히기 전에 동의부터 지운다.
        app.erase()
        rule.waitForIdle()
        assertNull(app.secretary)
        assertFalse(consent.exists())
    }
}

/** 동의한 사람의 대화. 질문부터 저장, 거두기까지 실제 코드로 잇는다. 서버의 답만 정해 두었다. */
class SecretaryTalkTest : ServedTest(agreed = true) {
    private fun change(vararg values: Pair<String, Any>) = JSONObject().apply {
        for (name in listOf("action", "id", "key", "name", "label", "kind", "amount", "currency", "day", "every", "date", "month", "trial", "included", "channel", "plan_ids", "monthly"))
            put(name, values.toMap()[name] ?: JSONObject.NULL)
    }
    private val changes = JSONObject().put("changes", JSONArray(listOf(change("action" to "remove_charge", "id" to "c1")))).toString()

    @Test fun aQuestionBecomesAProposalThatIsSavedAndWithdrawingStopsTheNext() {
        backend.calls(Triple("a", "overview", "{}"), Triple("b", "list_charges", """{"month":null,"query":null,"kind":"all"}"""))
            .calls(Triple("c", "propose_changes", changes)).says("넷플릭스부터 정리하는 안이에요. 카드에서 확인하면 저장돼요.", left = 18)
        backend.hold = 3
        rule.tapTab("LEAP AI")
        rule.await("내 기록 · LEAP 서버와 OpenAI에 보내요")
        rule.onNodeWithText("비서 켜기", substring = true).assertDoesNotExist()
        assertTrue("열기만 해서는 나가지 않는다", backend.sent.isEmpty())
        assertFalse("서버가 알려 주기 전에는 세지 않는다", says("번 더 물을 수 있어요"))
        ask(QUESTION)
        rule.await("넷플릭스부터 정리하는 안이에요")
        rule.onAllNodesWithText("AI가 만든 답 · LEAP 서버와 OpenAI").assertCountEquals(2) // 답과 제안 카드
        rule.onNodeWithText("오늘 18번 더 물을 수 있어요").assertExists()
        assertEquals(listOf("chat", "", ""), backend.bodies.map { it.optString("kind") })
        assertEquals(1, backend.sent.count { it.first == "/v1/session" })
        for (body in backend.asked) assertFalse("앱 안의 식별자는 나가지 않는다", "custom:gym" in body)
        assertEquals("누르기 전에는 바뀌지 않는다", listOf(netflix, gym), FollowUpStore.read(app).expenses)
        rule.press(hasText("지우기") and !hasContentDescription("대화 지우기"))
        rule.await("지웠어요")
        assertEquals(listOf(gym), FollowUpStore.read(app).expenses)

        // 답을 기다리는 사이에 다른 화면에서 동의를 거두면 요청이 끊기고 물은 말만 남는다.
        ask("그럼 다음 달은 어떨까?")
        until { backend.asked.size == 4 }
        val before = backend.bodies.last().getJSONArray("before").objects()
        assertEquals("저장함" to "넷플릭스 삭제", before.last().run { getString("state") to getJSONArray("cards").getJSONObject(0).getString("title") })
        openSecretary()
        rule.press("비서 동의 거두기")
        until { app.secretary == null }
        backend.open()
        back()
        rule.tapTab("LEAP AI")
        rule.await("내 기록 · 외부 AI에 보냈어요")
        rule.onNodeWithTag(INPUT).assertTextEquals("그럼 다음 달은 어떨까?")
        rule.onNodeWithText("비서가 답하지 못해", substring = true).assertDoesNotExist()
        assertEquals(4, backend.asked.size)
        val log = app.sent.read(System.currentTimeMillis())
        assertEquals(listOf(QUESTION to 3, "그럼 다음 달은 어떨까?" to 1), log.map { it.text to it.requests })
        assertTrue(log.all { it.provider == "LEAP 서버를 거쳐 OpenAI" })
        // 거둔 뒤에 묻는 말은 기기가 답한다.
        rule.onNodeWithTag(INPUT).performTextReplacement("")
        ask("구독 몇 개야?")
        rule.await("1개")
        assertEquals(4, backend.asked.size)
    }

    @Test fun fewLeftStandsOutAndNoneLeftIsAnsweredByThePhone() {
        backend.says("넷플릭스부터 살펴보세요", left = 6).says("한빛피트니스도 살펴보세요", left = 5).says("그대로 두셔도 돼요", left = 0)
        rule.tapTab("LEAP AI")
        ask(QUESTION)
        rule.await("오늘 6번 더 물을 수 있어요")
        ask("또 살펴볼 것이 있을까?")
        rule.await("오늘은 5번만 더 물을 수 있어요")
        ask("그대로 둬도 괜찮을까?")
        rule.await("오늘은 비서에게 더 물을 수 없어요. 앱이 대신 답하고, 한국 시각으로 자정이 지나면 다시 물을 수 있어요.")
        assertEquals(3, backend.asked.size)
        ask("이번 달 얼마 나가는지 알려 줄래?")
        rule.await("비서가 답하지 못해 앱이 답했어요. 오늘은 비서에게 더 물을 수 없어요. 한국 시각으로 자정이 지나면 다시 물을 수 있어요.")
        assertTrue(says("101,500원"))
        assertFalse("다시 눌러도 소용없는 단추를 두지 않는다", says("다시 시도") || says("비서에게 맡기기"))
        assertEquals(3, backend.asked.size)
    }

    @Test fun aServerThatCannotAnswerLeavesTheAnswerOfThePhone() {
        backend.fails(503, "unavailable")
        rule.tapTab("LEAP AI")
        ask("이번 달 얼마 나가는지 알려 줄래?")
        rule.await("비서가 답하지 못해 앱이 답했어요. 지금은 비서가 답할 수 없어요.")
        assertTrue(says("101,500원"))
        backend.replies.clear()
        backend.says("이번 달에는 101,500원이 나가요")
        rule.press("다시 시도")
        until { backend.asked.size > 1 }
        rule.waitForIdle()
        assertEquals("chat", backend.bodies[1].getString("kind"))
    }

    /** 대화의 안내도 LEAP 서버를 거친다고 말한다. */
    @Test fun theGuideOfTheConversationTellsTheRoute() {
        rule.tapTab("LEAP AI")
        rule.press("내 기록 · LEAP 서버와 OpenAI에 보내요")
        rule.await("비서에게 물으면 질문, 앞에서 비서와 나눈 말, 비서가 찾은 기록을 LEAP 서버와 OpenAI에 보내요.")
        assertTrue(says("LEAP 서버는 저장하지 않아요") && says("내 정보의 ‘비서’에서 동의를 거두면 돼요"))
        assertFalse(says("실제 AI 연결"))
    }
}

/** 앱을 새로 고치며 동의의 글이 바뀌었다. */
class ChangedConsentTest : ServedTest(daily = true) {
    override fun prepare() {
        keep(terms.text.replace("서울", "부산"))
        File(app.noBackupFilesDir, "daily.v1").writeText("전에 살펴본 글")
    }

    @Test fun theOldConsentNoLongerCounts() {
        until { app.desk!!.ready }
        assertNull(app.secretary)
        assertNull(app.daily)
        assertFalse(File(app.noBackupFilesDir, "daily.v1").exists())
        rule.tapTab("LEAP AI")
        rule.press("기록을 보고 답하는 비서 켜기")
        rule.await("기록을 보고 답하는 비서를 켤까요?")
        assertTrue(backend.sent.isEmpty())
    }
}

/** 하루 한 번 먼저 살펴보기를 켠 사람이 그날 처음 앱을 열었다. */
class DailyLookTest : ServedTest(agreed = true, daily = true) {
    override fun prepare() {
        super.prepare()
        backend.calls(Triple("r", "report_today", """{"items":[{"title":"구독료 확인하기","reason":"이번 달 정기지출을 한 번 보세요","open":"charges","idea":null}]}"""), left = 20)
    }
    private val file = File(app.noBackupFilesDir, "daily.v1")

    @Test fun itLooksOnceAndTurningItOffTakesTheWordsAway() {
        rule.await("오늘 먼저 살펴봤어요")
        rule.onNodeWithText("AI가 만든 답 · LEAP 서버와 OpenAI").assertExists()
        rule.activityRule.scenario.recreate()
        rule.await("구독료 확인하기")
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
        val body = backend.bodies.single()
        assertEquals(listOf("daily", "오늘 할 일을 살펴봐 주세요."), listOf(body.getString("kind"), body.getString("say")))
        assertEquals("오늘 먼저 살펴보기" to 1, app.sent.read(System.currentTimeMillis()).single().run { text to requests })
        until { file.exists() }
        assertFalse("구독료" in file.readBytes().decodeToString())
        openSecretary()
        switch(DAILY).assertIsOn().performClick()
        until { app.desk!!.agreed?.daily == false && !file.exists() }
        assertNotNull("비서는 남는다", app.secretary)
        back()
        rule.tapTab("오늘")
        rule.onNodeWithText("오늘 먼저 살펴봤어요").assertDoesNotExist()
        assertEquals(1, backend.asked.size)
    }

    @Test fun withdrawingErasesTheWordsOfToday() {
        rule.await("오늘 먼저 살펴봤어요")
        until { file.exists() }
        openSecretary()
        rule.press("비서 동의 거두기")
        until { !file.exists() && !consent.exists() }
        back()
        rule.tapTab("오늘")
        rule.onNodeWithText("오늘 먼저 살펴봤어요").assertDoesNotExist()
        assertEquals(1, backend.asked.size)
    }
}

/** 서버가 오늘은 이미 살펴봤다고 했다. */
class DailyDoneTest : ServedTest(agreed = true, daily = true) {
    override fun prepare() {
        super.prepare()
        backend.fails(429, "daily_done")
        val soon = java.time.LocalDate.now().plusDays(3)
        FollowUpStore.write(app, Ledger(emptyList(), listOf(Expense("tving", "티빙", 129_000, soon.dayOfMonth, service = "tving", every = 12, first = soon.toEpochDay()))))
    }

    @Test fun theRulesOfThePhoneStayAndThereIsNoButtonThatDoesNothing() {
        rule.await("오늘은 이미 한 번 살펴봤어요. 내일 앱을 열면 다시 살펴볼게요.")
        assertFalse(says("다시 살펴보기"))
        rule.onNodeWithText("LEAP의 제안").assertExists()
        assertEquals(1, backend.asked.size)
    }
}

/** 서버가 두 회사를 함께 쓴다. */
class TwoCompaniesTest : ServedTest() {
    override fun prepare() { app.companies = "OpenAI, Anthropic" }

    @Test fun bothAreNamedBeforeAndAfterAgreeing() {
        openSecretary()
        rule.await("LEAP 서버(서울)가 받아 OpenAI, Anthropic(미국)에 넘겨요.")
        assertTrue(says("privacy@openai.com(OpenAI)") && says("privacy@anthropic.com(Anthropic)"))
        rule.press("동의하고 비서 켜기")
        rule.await("LEAP 서버를 거쳐 OpenAI, Anthropic에 보내요")
        rule.press("내 기록으로 대화하기")
        rule.await("내 기록 · LEAP 서버와 OpenAI, Anthropic에 보내요")
    }
}
