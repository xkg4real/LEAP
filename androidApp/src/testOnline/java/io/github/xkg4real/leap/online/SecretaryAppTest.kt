package io.github.xkg4real.leap.online

import android.content.Context
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.agent.Share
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
import io.github.xkg4real.leap.secretary.LAPSED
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
import java.time.LocalDate

/** LEAP 서버를 이 컴퓨터의 서버로 바꿔 끼운 정식 앱. 나머지는 모두 실제 코드다. */
internal class ServedApplication : OnlineApplication() {
    val backend = Backend()
    var companies = "OpenAI"
    @Volatile var warmed = 0
    override fun way() = Way(companies, backend.gateway) { warmed++ }
}

private const val INPUT = "assistant-input"
/** 알림에서 찾은 것도 저장하면 나간다. 비서가 보내는 것을 말하는 화면마다 이 말이 있어야 한다. */
private const val SAVED = "알림에서 찾은 것이라도 확인해서 정기지출, 입출금 일정이나 할 일로 저장했으면 내 기록이라 이름, 금액, 날짜를 보내요."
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
    /** 나이를 고르고 켠다. */
    internal fun agree() {
        switch(terms.adult.first).assertIsOff().performClick()
        rule.press("동의하고 비서 켜기")
    }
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
    @Test fun analysisNeedsTheSecretaryNotJustAnExistingSingleSentenceAgreement() {
        app.router!!.agree()
        rule.tapTab("LEAP AI")
        ask("이번 달 정기지출 얼마야? 분석해 줘")
        rule.await("101,500원")
        assertNull(app.secretary)
        assertTrue(backend.sent.isEmpty())
    }

    @Test fun nothingLeavesUntilTheTermsAreAgreedToAndTheChoicesAreOff() {
        rule.tapTab("LEAP AI")
        rule.press("내 비서 켜기")
        rule.await("내 돈을 챙기는 비서를 켤까요?")
        // 저장하는 글은 화면에 보인 글과 같다.
        for ((title, text) in terms.facts) {
            rule.onNodeWithText(title, substring = true).assertExists()
            rule.onNodeWithText(text, substring = true).assertExists()
        }
        for (extra in terms.extras) for (part in listOf(extra.title, extra.gain, extra.sends, extra.caution)) rule.onNode(hasText(part) and isToggleable()).assertExists()
        rule.onNodeWithText(terms.opening).assertExists()
        rule.onNodeWithText(SHOPS).assertDoesNotExist()
        switch(DAILY).assertIsOff().performClick()
        switch(DAILY).assertIsOn()
        val (yes, no) = listOf("동의하고 비서 켜기", "동의하지 않기").map { rule.onNode(hasText(it) and hasClickAction()).fetchSemanticsNode().size }
        assertEquals("거부하기도 같은 크기다", yes, no)
        // 나이를 고르기 전에는 켤 수 없다. 다시 풀어도 같다.
        val start = rule.onNode(hasText("동의하고 비서 켜기") and hasClickAction())
        val hint = "맨 아래에서 나이를 확인해 주세요."
        start.assertIsNotEnabled()
        assertTrue(says(hint))
        val age = switch(terms.adult.first).assertIsOff().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)).assertHeightIsAtLeast(48.dp)
        rule.onNode(hasText(terms.adult.second) and isToggleable()).assertExists()
        assertTrue("동의의 글에도 있다", "만 19세 이상이에요: 비서는 만 19세 이상만 쓸 수 있어요." in terms.text)
        age.performClick()
        start.assertIsEnabled()
        assertFalse(says(hint))
        age.assertIsOn().performClick()
        start.assertIsNotEnabled()
        age.performClick()
        // 뒤로 가도, 동의하지 않기를 눌러도 아무것도 바뀌지 않는다.
        back()
        rule.press("내 비서 켜기")
        rule.await("내 돈을 챙기는 비서를 켤까요?")
        switch(DAILY).assertIsOff()
        switch(terms.adult.first).assertIsOff()
        rule.press("동의하지 않기")
        rule.await("내 비서 켜기")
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
        agree()
        rule.await("비서가 켜져 있어요")
        assertTrue(consent.exists())
        assertFalse("보내는" in consent.readBytes().decodeToString())
        assertEquals(false to false, app.desk!!.agreed!!.run { shops to daily })
        rule.onNodeWithText("LEAP 서버를 거쳐 OpenAI에 보내요").assertExists()
        rule.onNodeWithText("알림에서 읽은 결제는 보내지 않아요").assertExists()
        assertTrue(says(SAVED))
        // 서버에는 횟수와 처리 기록이 남으므로, 저장하지 않는 것이 무엇인지 말한다.
        assertTrue(says("LEAP 서버는 질문과 기록, 답을 저장하지 않아요."))
        assertFalse(says("전하기만"))
        rule.onNodeWithText(SHOPS).assertDoesNotExist()
        assertEquals(Share(shops = false, notices = false), app.secretary!!.share)
        back()
        rule.await("비서가 찾아본 기록을 LEAP 서버와 OpenAI에 보내요")
        assertTrue(says(SAVED) && says("LEAP 서버는 질문과 기록, 답을 저장하지 않아요. 횟수와 처리 기록처럼 잠시 두는 것은 처리방침에 적었어요."))
        assertFalse(says("전하기만") || says("묻지 않아도 보내요"))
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
        rule.await("내 돈을 챙기는 비서를 켤까요?")
        assertTrue(backend.asked.isEmpty())
    }

    @Test fun lessIsSentAtOnceAndMoreOnlyAfterAskingAgain() {
        // 살펴보기는 켜자마자 시작한다. 오늘은 이미 살펴봤다고 두지 않으면, 끄기 전에 하나가 나갈 때가 있다.
        File(app.noBackupFilesDir, "daily.day").writeText("${LocalDate.now().toEpochDay()}")
        openSecretary()
        agree()
        rule.await("비서가 켜져 있어요")
        val first = app.secretary
        switch(DAILY).assertIsOff().performClick()
        rule.await("비서에게 맡길 것을 바꿀까요?")
        assertFalse("다시 동의하기 전에는 늘어나지 않는다", app.desk!!.agreed!!.daily)
        switch(terms.adult.first).assertIsOn()
        switch(DAILY).assertIsOn()
        back()
        rule.await("비서가 켜져 있어요")
        assertSame("그만두면 그대로다", first, app.secretary)
        switch(DAILY).assertIsOff().performClick()
        rule.press("동의하고 바꾸기")
        until { app.desk?.agreed?.daily == true }
        rule.await("비서가 켜져 있어요")
        switch(DAILY).assertIsOn().performClick()
        until { app.desk?.agreed?.daily == false }
        switch(DAILY).assertIsOff()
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
        rule.await("휴대폰 밖으로 보내지 않아요")
        assertTrue(says("비서를 켜도 알림에서 읽은 것은 외부 AI에 보내지 않아요."))
        assertTrue(says("다만 비서를 켜면, $SAVED"))
        assertFalse(says("AI 키") || says("동의한 만큼") || says("묻지 않아도 보내요"))
        rule.runOnIdle { nav.pop() }
        openSecretary()
        switch(DAILY).performClick()
        agree()
        rule.await("비서가 켜져 있어요")
        rule.runOnIdle { nav.push(Page.CONSENT, "", null) }
        rule.await("비서를 켜도 알림에서 읽은 것은 외부 AI에 보내지 않아요.")
        assertTrue(says("다만 $SAVED ‘매일 먼저 살펴보기’를 켜 두어서 하루 한 번은 묻지 않아도 보내요."))
        assertFalse(says("달마다 더한 금액") || says("OpenAI에도 보내요"))
    }

    /** 처음 깐 사람에게 하지 않은 약속을 바꾼다고 하지 않는다. 보내는 것과 두는 것은 처리방침과 같다. */
    @Test fun theTermsAreTrueForSomeoneNewAndTellEverything() {
        openSecretary()
        rule.await("내 돈을 챙기는 비서를 켤까요?")
        assertFalse(says("전과 달라지는 점") || says("전에는 알림에서"))
        for (told in listOf("알림에서 읽은 것은 보내지 않아요", "합계도 보내지 않아요", SAVED, "처음 온 지 7일이 안 됐는지", "30일 동안 둬요", "되돌릴 수 없게 바꾼 설치 번호", "대화의 무작위 번호")) assertTrue(told, says(told))
        assertFalse(says("금액만 보내요") || says("숫자만 두었다가") || says("시각만 두었다가") || says("이 휴대폰에서만 써요"))
        // 기록을 먼저 받는 LEAP의 문의처도 이 화면에서 바로 볼 수 있다. 고르던 것은 다녀와도 남는다.
        switch(DAILY).performClick()
        switch(terms.adult.first).performClick()
        rule.press("개인정보 처리방침 보기")
        rule.await("외부 AI 기능을 넣는 1.0을 위한 초안입니다.")
        back()
        rule.await("내 돈을 챙기는 비서를 켤까요?")
        switch(DAILY).assertIsOn()
        switch(terms.adult.first).assertIsOn()
        assertNull(app.secretary)
    }

    /** 하나만 끈 사람이 전부 끈 줄 알지 않게 까닭을 말한다. */
    @Test fun turningOneOffThatCannotBeSavedTellsWhyItIsAllOff() {
        openSecretary()
        switch(DAILY).performClick()
        agree()
        rule.await("비서가 켜져 있어요")
        consent.delete()
        File(consent, "inside").apply { parentFile!!.mkdirs() }.writeText("x")
        switch(DAILY).assertIsOn().performClick()
        rule.await("비서가 꺼져 있어요")
        rule.await("고른 것을 저장하지 못해 비서를 껐어요. 다시 켜 주세요.")
        assertNull(app.secretary)
    }

    /** 저장하지 못하면 켜지지 않는다. */
    @Test fun aConsentThatCannotBeWrittenIsNoConsent() {
        File(consent, "inside").apply { parentFile!!.mkdirs() }.writeText("x")
        openSecretary()
        agree()
        rule.await("동의한 내용을 저장하지 못해 비서를 켜지 못했어요")
        assertNull(app.secretary)
        rule.onNodeWithText("내 돈을 챙기는 비서를 켤까요?").assertExists()
    }

    @Test fun theOtherScreensFollowIt() {
        rule.tapTab("내 정보")
        rule.press("데이터 관리")
        rule.press("모든 기록 지우기")
        assertTrue(says("외부 AI에 보낸 내역도 함께 지워요."))
        rule.press("취소")
        back()
        rule.press("비서")
        agree()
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
    @Test fun refusalInTextOverridesAnActiveConsentAndIsExcludedFromTheNextRequest() {
        backend.says("먼저 정기지출을 살펴보세요")
        rule.tapTab("LEAP AI")
        rule.await("내 기록 · 외부 전송 켜짐")
        ask("이번 달 정기지출 얼마야? 분석해 줘. 외부로 보내지 마")
        rule.await("101,500원")
        assertTrue(backend.sent.isEmpty())
        ask(QUESTION)
        rule.await("먼저 정기지출을 살펴보세요")
        assertFalse(backend.bodies.single().has("before"))
    }

    @Test fun simpleQuestionsStayOffTheWireEvenInLaterAnalysis() {
        backend.says("먼저 정기지출을 살펴보세요")
        rule.tapTab("LEAP AI")
        rule.await("내 기록 · 외부 전송 켜짐")
        ask("이번 달 얼마 나가는지 알려 줄래?")
        rule.await("101,500원")
        ask("구독 몇 개야?")
        rule.await("2개")
        assertTrue(backend.sent.isEmpty())
        ask(QUESTION)
        rule.await("먼저 정기지출을 살펴보세요")
        val request = backend.bodies.single()
        assertFalse(request.has("before"))
        assertEquals(QUESTION, request.getString("say"))
    }

    @Test fun clearDraftAndRuleStayOnDeviceWhileTheNextAnalysisUsesOnlyItsQuestion() {
        backend.says("먼저 정기지출을 살펴보세요")
        rule.tapTab("LEAP AI")
        rule.await("내 기록 · 외부 전송 켜짐")
        ask("월 입금 320만 원으로 1년 예측 초안")
        rule.await("기기에서 초안을 준비했어요")
        rule.await("월 입금 3,200,000원")
        assertTrue(backend.sent.isEmpty())
        ask(QUESTION)
        rule.await("먼저 정기지출을 살펴보세요")
        assertFalse(backend.bodies.single().has("before"))
        ask("구독 결제 3일 전에 알려줘")
        rule.await("조건 확인하고 추가")
        assertEquals(1, backend.bodies.size)
        assertEquals(listOf(netflix, gym), FollowUpStore.read(app).expenses)
    }

    @Test fun typedDraftUsesOnlyOneQuestionWithoutAnotherPromptOrSaving() {
        val draft = """{"views":["forecast"],"months":"12","amounts":[{"field":"income","source":"320만 원"}]}"""
        backend.says("먼저 정기지출을 살펴보세요").calls(Triple("d", "draft_budget", draft)).says("예산을 확인해 보세요")
        rule.tapTab("LEAP AI")
        rule.await("내 기록 · 외부 전송 켜짐")
        ask(QUESTION)
        rule.await("먼저 정기지출을 살펴보세요")
        val question = "매달 버는 돈 320만 원으로 1년 예측 초안"
        ask(question)
        rule.await("월 입금 3,200,000원")
        rule.onNodeWithText("조건 정리하기").assertDoesNotExist()
        assertEquals(question, backend.bodies[1].getString("say"))
        assertFalse(backend.bodies[1].has("before"))
        assertEquals(listOf(netflix, gym), FollowUpStore.read(app).expenses)
        ask("지출을 분석해 줘")
        rule.await("예산을 확인해 보세요")
        assertEquals(3, backend.asked.size)
        assertFalse("320만" in backend.asked.last())
        assertFalse("3,200,000" in backend.asked.last())
    }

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
        rule.await("내 기록 · 외부 전송 켜짐")
        rule.onNodeWithText("비서 켜기", substring = true).assertDoesNotExist()
        assertTrue("열기만 해서는 나가지 않는다", backend.sent.isEmpty())
        assertFalse("서버가 알려 주기 전에는 세지 않는다", says("번 더 물을 수 있어요"))
        ask(QUESTION)
        rule.await("넷플릭스부터 정리하는 안이에요")
        rule.onAllNodesWithText("AI가 만든 답").assertCountEquals(2) // 답과 제안 카드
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
        ask("이번 달 정기지출 얼마야? 분석해 줘")
        rule.await("비서가 답하지 못해 앱이 답했어요. 오늘은 비서에게 더 물을 수 없어요. 한국 시각으로 자정이 지나면 다시 물을 수 있어요.")
        assertTrue(says("101,500원"))
        assertFalse("다시 눌러도 소용없는 단추를 두지 않는다", says("다시 시도") || says("비서에게 맡기기"))
        assertEquals(3, backend.asked.size)
    }

    @Test fun aServerThatCannotAnswerLeavesTheAnswerOfThePhone() {
        backend.fails(503, "unavailable")
        rule.tapTab("LEAP AI")
        ask("이번 달 정기지출 얼마야? 분석해 줘")
        rule.await("비서가 답하지 못해 앱이 답했어요. 지금은 비서가 답할 수 없어요.")
        assertTrue(says("101,500원"))
        backend.replies.clear()
        backend.says("이번 달에는 101,500원이 나가요")
        rule.press("다시 시도")
        until { backend.asked.size > 1 }
        rule.waitForIdle()
        assertEquals("chat", backend.bodies[1].getString("kind"))
    }

    /** 휴대폰이 거르지 못한 말을 서버가 돌려보냈다. 뺄 것이 없는 다음 질문까지 막거나 그 말을 다시 보내지 않는다. */
    @Test fun wordsTheServerRefusedAreNotSentAgainWithTheNextQuestion() {
        backend.fails(422, "private").says("넷플릭스부터 살펴보세요")
        rule.tapTab("LEAP AI")
        ask("새로 생긴 비밀 낱말은 abcd1234인데 구독을 줄이려면 뭐부터 하면 좋을까?")
        rule.await("AI 회사에 보내지 않았어요")
        assertFalse("그대로 다시 보내면 또 거절당한다", says("다시 시도"))
        ask(QUESTION)
        rule.await("넷플릭스부터 살펴보세요")
        assertEquals(2, backend.asked.size)
        assertFalse(backend.asked.last(), "abcd1234" in backend.asked.last())
        // 그 뒤로는 앞말이 다시 이어진다.
        ask("그럼 다음 달은 어떨까?")
        until { backend.asked.size == 3 }
        assertEquals(listOf(QUESTION, "넷플릭스부터 살펴보세요"), backend.bodies.last().getJSONArray("before").objects().map { it.getString("text") })
    }

    /** 앞말 때문에 거절당했을 수도 있다. 다시 시도하면 앞말 없이 보낸다. */
    @Test fun aRefusalBecauseOfTheWordsOfBeforeIsRetriedWithoutThem() {
        backend.says("넷플릭스부터 살펴보세요").fails(422, "private").says("한빛피트니스도 살펴보세요")
        rule.tapTab("LEAP AI")
        ask(QUESTION)
        rule.await("넷플릭스부터 살펴보세요")
        ask("또 살펴볼 것이 있을까?")
        rule.await("AI 회사에 보내지 않았어요")
        rule.press("다시 시도")
        rule.await("한빛피트니스도 살펴보세요")
        assertTrue(backend.bodies[1].has("before"))
        assertFalse(backend.bodies[2].has("before"))
        assertEquals("또 살펴볼 것이 있을까?", backend.bodies[2].getString("say"))
        // 까닭이 있던 앞말은 다시 시도해 답을 받은 뒤에도 돌아오지 않는다. 돌아오면 다음 질문이 또 거절당한다.
        ask("그럼 다음 달은 어떨까?")
        until { backend.asked.size == 4 }
        assertEquals(listOf("또 살펴볼 것이 있을까?", "한빛피트니스도 살펴보세요"), backend.bodies[3].getJSONArray("before").objects().map { it.getString("text") })
    }

    @Test fun aPasswordWrittenAnyWayStaysOnThePhone() {
        backend.says("답")
        rule.tapTab("LEAP AI")
        for (said in listOf("넷플릭스 패스워드는 abcd123야 이걸로 뭐 할 수 있어?", "와이파이 암호는 abcd1234인데 통신비를 줄이려면 뭐부터 하면 좋을까?")) {
            ask(said)
            rule.await("입력을 지웠어요")
        }
        assertTrue(backend.sent.isEmpty())
    }

    /** 다음 달까지 같은 답이 올 단추를 두지 않고, 질문도 더 내보내지 않는다. */
    @Test fun aSpentMonthLeavesNoButtonThatDoesNothing() {
        backend.fails(503, "monthly_limit")
        rule.tapTab("LEAP AI")
        ask("이번 달 정기지출 얼마야? 분석해 줘")
        rule.await("이번 달에 LEAP이 준비한 비서의 사용량을 모두 썼어요.")
        assertTrue(says("101,500원"))
        assertFalse(says("다시 시도") || says("비서에게 맡기기") || says("자정"))
        ask(QUESTION)
        rule.await("비서가 답하지 못해 앱이 답했어요")
        assertEquals(1, backend.asked.size)
        rule.press(hasContentDescription("대화 지우기"))
        rule.waitForIdle()
        assertFalse("첫 화면도 맡겠다고 하지 않는다", listOf("맡아", "챙겨", "정리해").any { says("$it 드릴까요?") })
        openSecretary()
        rule.await("다음 달에 다시 물을 수 있어요")
        assertFalse(says("자정"))
    }

    /** 대화의 안내도 LEAP 서버를 거친다고 말한다. */
    @Test fun theGuideOfTheConversationTellsTheRoute() {
        rule.tapTab("LEAP AI")
        rule.press("내 기록 · 외부 전송 켜짐")
        rule.await("비서에게 물으면 질문, 비서를 켠 뒤 나눈 앞의 대화, 비서가 찾은 기록을 LEAP 서버와 OpenAI에 보내요.")
        assertTrue(says("LEAP 서버는 질문과 기록, 답을 저장하지 않아요") && says("내 정보의 ‘비서’에서 동의를 거두면 돼요"))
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
        rule.press("안내가 바뀌었어요. 비서 다시 켜기")
        rule.await("내 돈을 챙기는 비서를 켤까요?")
        assertTrue(says(LAPSED))
        assertTrue(backend.sent.isEmpty())
    }
}

/** 나이를 묻지 않던 0.12.1에서 켠 비서다. 나이를 고르고 다시 동의해야 켜진다. */
class ConsentWithoutAgeTest : ServedTest() {
    override fun prepare() = keep(terms.text.removeSuffix("\n${terms.adult.first}: ${terms.adult.second}").also { check(it != terms.text) })

    @Test fun itIsAskedForAgain() {
        until { app.desk!!.ready }
        assertNull(app.secretary)
        assertTrue(app.lapsed)
        openSecretary()
        rule.await(LAPSED)
        rule.onNode(hasText("동의하고 비서 켜기") and hasClickAction()).assertIsNotEnabled()
        agree()
        rule.await("비서가 켜져 있어요")
        assertNotNull(app.secretary)
        assertFalse(app.lapsed)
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
        rule.onNodeWithText("AI가 만든 답").assertExists()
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
        rule.await("오늘 살펴볼 수 있는 한 번을 이미 썼어요. 내일 앱을 열면 다시 살펴볼게요.")
        assertFalse(says("다시 살펴보기"))
        rule.onNodeWithText("LEAP의 제안").assertExists()
        assertEquals(1, backend.asked.size)
    }
}

/** 살펴보던 도중에 AI 회사가 답하지 못했다. 서버는 오늘의 한 번을 이미 셌다. */
class HaltedLookTest : ServedTest(agreed = true, daily = true) {
    override fun prepare() {
        super.prepare()
        backend.calls(Triple("a", "overview", "{}"), left = 20).fails(503, "unavailable")
    }

    @Test fun nothingOffersALookThatIsAlwaysRefused() {
        rule.await("오늘은 살펴보다가 멈췄어요. 내일 앱을 열면 다시 살펴볼게요.")
        assertFalse(says("다시 살펴보기") || says("잠시 뒤에"))
        assertEquals(2, backend.asked.size)
    }
}

/** 이번 달 비용을 다 쓴 뒤에 앱을 열었다. */
class SpentMonthLookTest : ServedTest(agreed = true, daily = true) {
    override fun prepare() {
        super.prepare()
        backend.fails(503, "monthly_limit")
    }

    @Test fun nothingOffersALookThatIsAlwaysRefused() {
        rule.await("이번 달에 LEAP이 준비한 비서의 사용량을 모두 썼어요.")
        assertFalse(says("다시 살펴보기"))
    }
}

/** 낮은 창과 큰 글자에서도 새 답의 제목이 보인다. 남은 횟수는 그 답의 아래로 옮겨 간다. */
abstract class CrampedTalkTest : ServedTest(agreed = true) {
    /** 답 제목이 화면에 보이는 높이와 온전한 높이. */
    private fun seen(text: String) = rule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().last().run { boundsInRoot.height to size.height }
    protected fun check(least: Float) {
        backend.says("넷플릭스부터 살펴보세요", left = 19).says("한빛피트니스도 살펴보세요", left = 5).says("그대로 두셔도 돼요", left = 0)
        rule.tapTab("LEAP AI")
        val shown = mutableListOf<Pair<Float, Int>>()
        for ((question, answer) in listOf(QUESTION to "넷플릭스부터 살펴보세요", "또 살펴볼 것이 있을까?" to "한빛피트니스도 살펴보세요", "그대로 둬도 괜찮을까?" to "그대로 두셔도 돼요", "이번 달 얼마 나가?" to "정기지출 예정 101,500원")) {
            ask(question)
            rule.await(answer)
            rule.waitForIdle()
            shown += seen(answer)
        }
        for ((height, whole) in shown) assertTrue("$shown", height >= whole * least)
        assertTrue("다 썼다는 말과 언제 다시 되는지는 답 아래에 있다", says("오늘은 비서에게 더 물을 수 없어요. 한국 시각으로 자정이 지나면"))
        assertTrue("머리글이 접혀 대화를 밀어내지 않는다", header.lineCount <= 2)
    }
    private val header get() = mutableListOf<androidx.compose.ui.text.TextLayoutResult>().also { lines ->
        rule.onNodeWithText("외부 전송 켜짐", substring = true, useUnmergedTree = true).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(lines) }
    }.single()
}

@Config(qualifiers = "ko-rKR-w780dp-h360dp-land-xxhdpi")
class LowTalkTest : CrampedTalkTest() {
    @Test fun theAnswerIsSeen() = check(.5f)
}

@Config(qualifiers = "ko-rKR-w360dp-h780dp-xxhdpi", fontScale = 2f)
class LargeTalkTest : CrampedTalkTest() {
    @Test fun theAnswerIsSeen() = check(1f)
}

@Config(qualifiers = "ko-rKR-w320dp-h568dp-xxhdpi", fontScale = 1.6f)
class SmallTalkTest : CrampedTalkTest() {
    @Test fun theAnswerIsSeen() = check(1f)
}

/** 서버가 두 회사를 함께 쓴다. */
class TwoCompaniesTest : ServedTest() {
    override fun prepare() { app.companies = "OpenAI, Anthropic" }

    @Test fun bothAreNamedInConsentAndDetailsButNotInTheChat() {
        openSecretary()
        rule.await("LEAP 서버(서울)가 받아 OpenAI, Anthropic(미국)에 넘겨요.")
        assertTrue(says("privacy@openai.com(OpenAI)") && says("privacy@anthropic.com(Anthropic)"))
        agree()
        rule.await("LEAP 서버를 거쳐 OpenAI, Anthropic에 보내요")
        rule.press("내 비서 사용하기")
        rule.await("내 기록 · 외부 전송 켜짐")
        assertFalse(says("OpenAI") || says("Anthropic"))
        rule.press("내 기록 · 외부 전송 켜짐")
        rule.await("비서가 찾은 기록을 LEAP 서버와 OpenAI, Anthropic에 보내요.")
    }
}
