package io.github.xkg4real.leap.ownkey

import android.app.Activity
import android.app.assist.AssistStructure
import android.content.ClipData
import android.content.ClipboardManager
import android.view.WindowManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.Assistant
import io.github.xkg4real.leap.concept.bottomTab
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.followup.TestKeys
import io.github.xkg4real.leap.outside.SentLog
import io.github.xkg4real.leap.outside.SentResult
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

internal fun ComposeTestRule.await(text: String) {
    waitUntil(12_000) { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    waitForIdle()
}
internal fun ComposeTestRule.tap(text: String) {
    await(text)
    val node = onNode(hasText(text) and hasClickAction())
    if (!node.isDisplayed()) node.performScrollTo()
    node.performClick()
    waitForIdle()
}
internal fun ComposeTestRule.openConnect() {
    tapTab("내 정보")
    tap("실제 AI 연결")
}
/** 무엇이 나가는지 읽고 AI를 골라 키를 넣는 자리까지 간다. */
internal fun ComposeTestRule.toKey(model: String = "GPT-6 Luna") {
    tap("AI 고르기")
    tap(model)
}
internal fun ComposeTestRule.enterKey(key: String, model: String = "GPT-6 Luna") {
    openConnect()
    toKey(model)
    onNodeWithTag("vendor-key").performScrollTo().performTextReplacement(key)
    tap("연결하기")
}
/** 연결하면 비서를 켤지 이어서 묻는다. 문장을 하나씩 보내는 시험은 켜지 않고 간다. */
internal fun ComposeTestRule.connect(key: String, model: String = "GPT-6 Luna") {
    enterKey(key, model)
    tap("동의하지 않기")
}
/** 체험 시나리오에서 결제 감지 예시를 골라 대화를 연다. */
internal fun ComposeTestRule.openExample() {
    // 연결 화면과 감지 결과 화면에는 아래 메뉴가 없다.
    fun toTab(label: String) {
        if (onAllNodes(bottomTab(label)).fetchSemanticsNodes().isEmpty()) { onNodeWithContentDescription("뒤로").performClick(); waitForIdle() }
        tapTab(label)
    }
    toTab("내 정보")
    tap("체험 시나리오")
    tap("결제 감지 체험")
    tap("선택한 상황 체험하기")
    tap("둘러보기")
    toTab("LEAP AI")
}
internal fun ComposeTestRule.ask(question: String) {
    onNodeWithTag("assistant-input").performTextInput(question)
    // 앞의 답이 오기 전에는 보내기가 꺼져 있다. 사람처럼 켜진 뒤에 누른다.
    waitUntil(6_000) { onAllNodes(hasContentDescription("보내기") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
    onNodeWithContentDescription("보내기").performClick()
    waitUntil(6_000) { onAllNodesWithContentDescription("답을 준비하고 있어요").fetchSemanticsNodes().isEmpty() }
    waitForIdle()
}

internal const val REREAD = "잘못 읽었나요? 외부 AI로 읽기"
/**
 * 물은 뒤에 보낼 문장을 편다. 휴대폰이 알아들은 말에는 링크가 먼저 있고 못 알아들은 말에는 바로 나온다.
 * 이 시험들이 지키는 것은 나가는 문장이므로, 질문을 얼마나 알아듣는지가 바뀌어도 같은 것을 시험해야 한다.
 */
internal fun ComposeTestRule.offer(said: String) {
    ask(said)
    waitUntil(12_000) { listOf(REREAD, "이 문장 보내기").any { onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() } }
    if (onAllNodesWithText("이 문장 보내기").fetchSemanticsNodes().isEmpty()) tap(REREAD)
    await("이 문장 보내기")
}
/** 보낼 길이 하나도 없다. */
internal fun ComposeTestRule.assertNothingToSend() {
    onNodeWithText("이 문장 보내기").assertDoesNotExist()
    onNodeWithText("외부 AI로 읽기", substring = true).assertDoesNotExist()
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = OwnKeyApplication::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConnectScreenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<OwnKeyApplication>()
    private val vendor = Vendor()

    @Before fun setUp() {
        TestKeys.register()
        app.fake = https(vendor)
    }
    @After fun tearDown() = TestKeys.unregister()

    private fun await(text: String) = rule.await(text)
    private fun tap(text: String) = rule.tap(text)
    private fun keep() = rule.onNode(hasText("이 휴대폰에 키 보관") and isToggleable())
    private fun paste() { rule.onNodeWithContentDescription("복사한 키 붙여넣기").performScrollTo().performClick(); rule.waitForIdle() }
    /** 키를 넣던 자리에서 AI 고르기, 안내를 거쳐 화면을 나간다. */
    private fun leave() = repeat(3) { rule.onNodeWithContentDescription("뒤로").performClick(); rule.waitForIdle() }
    private fun secure() = rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    @Test fun theScreenTellsWhatLeavesAndWhatStaysBeforeAKeyIsEntered() {
        rule.openConnect()
        for (promise in listOf("보내기를 누른 문장 하나만 나가요", "결제 알림과 저장한 기록은 보내지 않아요", "앞의 대화도 보내지 않아요",
            "OpenAI나 Anthropic 중 고른 곳에 바로 보내요", "미국 회사예요. LEAP 서버는 거치지 않아요")) await(promise)
        // 화면의 예는 실제로 가리는 규칙의 결과와 같다.
        await(EXAMPLE)
        await(EXAMPLE_MASKED)
        assertEquals(EXAMPLE_MASKED, Assistant(emptyList(), 0, emptyList(), demo = false).mask(EXAMPLE)?.text)
        // 화면 캡처는 키를 넣는 자리에서만 막는다.
        assertFalse(secure())
        // 다 읽고 AI를 고르기 전에는 키를 받지 않는다.
        rule.onNodeWithTag("vendor-key").assertDoesNotExist()
        rule.toKey()
        assertTrue(secure())
        rule.onNodeWithText("연결하기").assertIsNotEnabled()
        assertTrue(vendor.sent.isEmpty())
        leave()
        assertFalse(secure())
    }

    /** 비서를 켜지 않고 문장만 보내도 요금이 더 든다. 키를 넣기 전에 말한다. */
    @Test fun theHigherPriceOfAnthropicIsToldBeforeTheKeyIsEntered() {
        val told = "Anthropic은 미국에서만 처리하게 해서 요금이 10% 더 들어요."
        rule.openConnect()
        rule.toKey("Claude Haiku 5.5")
        rule.onNodeWithText(told, substring = true).assertExists()
        rule.onNodeWithContentDescription("뒤로").performClick()
        rule.waitForIdle()
        tap("GPT-6 Luna")
        await("OpenAI API 키를 넣어 주세요")
        rule.onNodeWithText(told, substring = true).assertDoesNotExist()
    }

    @Test fun theUserConnectsAKeyAndSendsOneSentenceFromTheExampleConversation() {
        rule.connect(KEYS.getValue("luna").repeat(2))
        await("GPT-6 Luna 연결됨")
        // 아래쪽에서 키를 넣었어도 연결됐다는 말이 바로 보인다.
        rule.onNodeWithText("GPT-6 Luna 연결됨").assertIsDisplayed()
        await("“지난달 넷플릭스 얼마였지?”")
        await("약 \$0.0001")
        assertFalse(secure())
        rule.openExample()
        await("외부 AI에 보낸 문장만 이 휴대폰에")
        rule.onNodeWithText("예시 내역 · 외부 AI는 보내기를 누를 때만").assertExists()
        rule.offer("넷플에 저번에 얼마나 뜯긴 거려나")
        await("본인 API 키로 OpenAI에 바로 보내요")
        rule.onNodeWithText("LEAP 서버를 거쳐", substring = true).assertDoesNotExist()
        assertEquals(1, vendor.sent.size)
        tap("받는 곳과 보관 기간 보기")
        await("OpenAI(미국), GPT-6 Luna")
        tap("이 문장 보내기")
        await("외부 AI(OpenAI)가 ‘지난달 넷플릭스 얼마였지?’로 해석했어요.")
        await("11월 넷플릭스 13,500원")
        rule.onNodeWithText("예시 내역 · 보낸 문장만 외부에서 해석").assertExists()
        assertEquals("넷플에 저번에 얼마나 뜯긴 거려나", vendor.sent.last().question)
        assertEquals(2, vendor.sent.size)
        // 보낸 문장은 개인정보 보호에서 다시 볼 수 있다. 연결 확인 문장은 앱이 정한 문장이라 넣지 않는다.
        val entry = app.sent.read(System.currentTimeMillis()).single()
        assertEquals("넷플에 저번에 얼마나 뜯긴 거려나" to SentResult.READ, entry.text to entry.result)
    }

    @Test fun aSpokenRecordIsMaskedSentAndFilledInOnThePhone() {
        vendor.text = { if ("왓챠" in it) WATCHA else NETFLIX }
        rule.connect(KEYS.getValue("luna"))
        rule.openExample()
        rule.offer("왓챠를 요새 본다고 매달 3일에 9900원")
        await("왓챠를 요새 본다고 매달 [날짜1]에 [금액1]")
        await("새로 말한 이름은 가려지지 않으니")
        assertEquals(1, vendor.sent.size)
        tap("이 문장 보내기")
        await("금액과 날짜는 이 휴대폰에서 채웠어요.")
        assertEquals("왓챠를 요새 본다고 매달 [날짜1]에 [금액1]", vendor.sent.last().question)
        rule.onNodeWithText("9,900원", substring = true).assertExists()
        // 전송 기록에도 가린 문장만 남는다.
        assertEquals("왓챠를 요새 본다고 매달 [날짜1]에 [금액1]" to SentResult.READ, app.sent.read(System.currentTimeMillis()).single().let { it.text to it.result })
        // 카드를 눌러야 저장한다.
        rule.onNodeWithText("기록했어요").assertDoesNotExist()
        tap("기록하기")
        await("기록했어요")
    }

    @Test fun aRecordKeptByAWordCannotBeSentAway() {
        rule.tapTab("LEAP AI")
        val kept = "외부 AI에 보낸 문장만 이 휴대폰에 ${SentLog.MAX_DAYS}일까지 적어 둬요."
        rule.onNodeWithText(kept, substring = true).assertDoesNotExist()
        rule.connect(KEYS.getValue("luna"))
        rule.openExample()
        // 대화는 남기지 않지만 보낸 문장은 남는다. 두 가지를 한자리에서 말한다.
        await(kept)
        rule.ask("왓챠 9900원 매달 3일")
        await(REREAD)
        // 카드에 답한 말은 읽을 문장이 아니다. 맡기면 기록했다는 답이 사라지고 되돌릴 수도 없다.
        rule.ask("응")
        await("기록했어요")
        rule.assertNothingToSend()
        rule.ask("되돌려줘")
        await("되돌렸어요")
        rule.assertNothingToSend()
        rule.ask("왓챠 9900원 매달 3일")
        rule.ask("아니")
        rule.assertNothingToSend()
        rule.ask("전기요금 지워줘")
        await("이 기록을 지울까요?")
        rule.assertNothingToSend()
        assertEquals(1, vendor.sent.size)
    }

    @Test fun aWrongKeyIsExplainedAndIsNeverSentWhenItCannotBeRight() {
        rule.enterKey("sk-ant-local-synthetic-token-2")
        assertTrue(secure())
        await("Anthropic 키예요.")
        assertTrue(vendor.sent.isEmpty())
        vendor.status = 401
        rule.onNodeWithTag("vendor-key").performScrollTo().performTextReplacement(KEYS.getValue("luna"))
        tap("연결하기")
        await("키가 맞지 않아요.")
        assertNull(app.router)
        assertEquals(1, vendor.sent.size)
    }

    @Test fun aCopiedKeyIsPastedWithOneTap() {
        val clipboard = app.getSystemService(ClipboardManager::class.java)
        rule.openConnect()
        rule.toKey()
        paste()
        await("복사한 글이 없어요.")
        clipboard.setPrimaryClip(ClipData.newPlainText("", " ${KEYS.getValue("luna")}\n"))
        paste()
        rule.onNodeWithText("복사한 글이 없어요", substring = true).assertDoesNotExist()
        // 붙여 넣은 키는 점으로만 보이고, 화면 읽기에는 비밀번호로 알린다.
        rule.onNodeWithTag("vendor-key").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
            .assert(SemanticsMatcher("점으로 가린 글자") { node -> node.config[SemanticsProperties.EditableText].text.all { it == '\u2022' } })
        tap("연결하기")
        tap("동의하지 않기")
        await("GPT-6 Luna 연결됨")
        assertEquals("Bearer ${KEYS.getValue("luna")}", vendor.sent.single().getRequestProperty("Authorization"))
    }

    @Test fun oneThingIsAskedAtATimeAndBackReturnsToTheQuestionBefore() {
        val back = { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
        rule.openConnect()
        rule.onNodeWithText("Claude Haiku 5.5").assertDoesNotExist()
        rule.toKey("Claude Haiku 5.5")
        await("Anthropic API 키를 넣어 주세요")
        rule.onNodeWithTag("vendor-key").performScrollTo().performTextReplacement("sk-ant-half")
        // 키를 만들러 간다. 정해 둔 주소만 열고, 돌아오면 고른 AI와 적던 키가 그대로 있다.
        tap("Anthropic 키 만드는 곳 열기")
        val page = shadowOf(rule.activity).nextStartedActivity
        assertEquals("https://platform.claude.com/settings/keys", page.dataString)
        assertNull(page.extras)
        rule.activityRule.scenario.recreate()
        await("Anthropic API 키를 넣어 주세요")
        assertEquals("sk-ant-half", app.connection.draft)
        back()
        await("어떤 AI를 쓸까요?")
        rule.onNode(hasText("Claude Haiku 5.5") and hasClickAction()).assertIsSelected()
        // 다른 회사를 고르면 적던 키를 비운다.
        tap("GPT-6 Luna")
        await("OpenAI API 키를 넣어 주세요")
        assertEquals("", app.connection.draft)
        back()
        back()
        await("보내기를 누른 문장 하나만 나가요")
        back()
        rule.onNodeWithText("보내기를 누른 말만 실제 AI에게 맡겨요").assertDoesNotExist()
        assertTrue(vendor.sent.isEmpty())
    }

    /** Android가 자동 완성 앱에 넘기는 화면 내용을 그대로 만들어 글자를 모은다. */
    private fun autofilled(): List<String> {
        fun texts(node: AssistStructure.ViewNode): List<String> =
            listOfNotNull(node.text?.toString(), node.autofillValue?.takeIf { it.isText }?.textValue?.toString()) + (0 until node.childCount).flatMap { texts(node.getChildAt(it)) }
        return rule.runOnIdle {
            val seen = AssistStructure::class.java.getDeclaredConstructor(Activity::class.java, Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .apply { isAccessible = true }.newInstance(rule.activity, true, 0)
            (0 until seen.windowNodeCount).flatMap { texts(seen.getWindowNodeAt(it).rootViewNode) }.filter { it.isNotEmpty() }
        }
    }

    @Test fun aTypedKeyIsNotHandedToTheAutofillApp() {
        rule.tapTab("LEAP AI")
        rule.onNodeWithTag("assistant-input").performTextInput("구독료 얼마야")
        assertTrue("다른 화면의 자동 완성은 그대로다", "구독료 얼마야" in autofilled())
        rule.onNodeWithTag("assistant-input").performTextClearance()
        tap("내 기록 · 기기에서만 처리")
        tap("실제 AI 연결")
        rule.toKey()
        rule.onNodeWithTag("vendor-key").performScrollTo().performTextReplacement(KEYS.getValue("luna"))
        assertEquals(emptyList<String>(), autofilled())
        leave()
        rule.onNodeWithTag("assistant-input").performTextInput("고정비 얼마야")
        assertTrue("고정비 얼마야" in autofilled())
    }

    @Test fun theKeySwitchIsOffByDefaultAndDisconnectingWipesTheKeptKey() {
        rule.openConnect()
        rule.toKey()
        keep().performScrollTo().assertIsOff().performClick().assertIsOn()
        rule.onNodeWithTag("vendor-key").performScrollTo().performTextReplacement(KEYS.getValue("luna"))
        tap("연결하기")
        tap("동의하지 않기")
        await("GPT-6 Luna 연결됨")
        val file = app.noBackupFilesDir.resolve("ai-key.v1")
        assertTrue(file.exists())
        keep().performScrollTo().assertIsOn().performClick()
        rule.waitUntil(6_000) { !app.connection.keeps }
        assertFalse(file.exists())
        assertNotNull(app.router)
        keep().assertIsOff().performClick()
        rule.waitUntil(6_000) { app.connection.keeps }
        assertTrue(file.exists())
        tap("연결 끊기")
        await("보내기를 누른 말만 실제 AI에게 맡겨요")
        assertFalse(file.exists())
        assertNull(app.router)
    }

    @Test fun disconnectingStopsSendingAndAnotherCompanyStartsOver() {
        rule.connect(KEYS.getValue("luna"))
        for (gone in listOf("채점", "예시 내역으로")) rule.onNodeWithText(gone, substring = true).assertDoesNotExist()
        tap("연결 끊기")
        await("보내기를 누른 말만 실제 AI에게 맡겨요")
        assertNull(app.router)
        rule.toKey("Claude Haiku 5.5")
        rule.onNodeWithTag("vendor-key").performScrollTo().performTextReplacement(KEYS.getValue("haiku"))
        tap("연결하기")
        tap("동의하지 않기")
        await("Claude Haiku 5.5 연결됨")
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        await("Claude Haiku 5.5 연결됨")
        assertNotNull(app.router)
    }

    @Test fun theConversationLeadsToTheConnectionAndBack() {
        rule.tapTab("LEAP AI")
        tap("내 기록 · 기기에서만 처리")
        tap("실제 AI 연결")
        rule.toKey()
        rule.onNodeWithTag("vendor-key").performScrollTo().performTextReplacement(KEYS.getValue("luna"))
        tap("연결하기")
        tap("동의하지 않기")
        tap("LEAP AI로 가기")
        await("내 기록 · 외부 AI는 보내기를 누를 때만")
        tap("내 기록 · 외부 AI는 보내기를 누를 때만")
        await("받은 회사는 그 회사의 정책대로 보관해요")
        rule.onNodeWithText("실제 AI 연결").assertDoesNotExist()
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss)
        rule.waitForIdle()
        rule.offer("넷플에 저번에 얼마나 뜯긴 거려나")
        assertEquals(1, vendor.sent.size)
    }
}
