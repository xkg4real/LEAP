package io.github.xkg4real.leap.ownkey

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.TestKeys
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val QUESTION = "구독을 정리하고 싶은데 뭐부터 하면 좋을까?"

private fun change(vararg values: Pair<String, Any>) = JSONObject().apply {
    for (name in listOf("action", "id", "key", "name", "label", "kind", "amount", "currency", "day", "every", "date", "month", "trial", "included", "channel", "plan_ids", "monthly"))
        put(name, values.toMap()[name] ?: JSONObject.NULL)
}

/** 체험판의 실제 연결과 도구로 질문부터 저장, 되돌리기까지 잇는다. 회사의 답만 정해 두었다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = OwnKeyApplication::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SecretaryTalkTest {
    private val app = ApplicationProvider.getApplicationContext<OwnKeyApplication>()
    private val company = Company.ANTHROPIC
    private val changes = JSONObject().put("changes", JSONArray(listOf(change("action" to "remove_charge", "id" to "c1"), change("action" to "change_charge", "id" to "c2", "day" to 21))))
    private val server = Scripted(company.says(NETFLIX), company.calls(Triple("a0", "calculate", JSONObject().put("expression", "300,000원 * 2").put("assume", "300,000원").toString()), Triple("a1", "overview", "{}")), company.calls(Triple("b1", "propose_changes", changes.toString())),
        company.says("넷플릭스부터 정리하는 안이에요. 아래에서 확인해 주세요."), null)
    /** 두 번째 도구를 부르는 요청을 붙잡아 둔다. */
    private val gate = CountDownLatch(1)
    private val gym = Expense("custom:gym", "한빛피트니스", 88_000, 17)
    private val netflix = Expense("netflix", "넷플릭스", 13_500, 12)

    @get:Rule(order = 0) val records = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            app.fake = Https { url ->
                if (server.sent.size == 2) check(gate.await(20, TimeUnit.SECONDS))
                server.Request(url)
            }
            FollowUpStore.write(app, Ledger(emptyList(), listOf(netflix, gym)))
        }
        override fun after() {
            listOf("follow-ups.v1", "sent.v1", "ai-key.v1", "ai-consent.v1").forEach { File(app.noBackupFilesDir, it).delete() }
            TestKeys.unregister()
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private fun expenses() = FollowUpStore.read(app).expenses

    @Test fun aQuestionBecomesAProposalThatIsSavedAndTakenBack() {
        rule.tapTab("LEAP AI")
        rule.tap("내 비서 켜기")
        rule.toKey("Claude Haiku 5.5")
        rule.onNodeWithTag("vendor-key").performScrollTo().performTextReplacement(company.key)
        rule.tap("연결하기")
        rule.tap(ADULT)
        rule.tap("동의하고 비서 켜기")
        rule.tap("내 비서 사용하기")
        rule.await("내 기록 · 외부 전송 켜짐")
        rule.onNodeWithText("비서 켜기", substring = true).assertDoesNotExist()

        rule.onNodeWithTag("assistant-input").performTextInput(QUESTION)
        rule.onNodeWithContentDescription("보내기").performClick()
        rule.await("이번 달 상황을 확인하고 있어요")
        // 화면을 돌리고 다른 화면에 다녀와도 요청은 하나로 이어진다.
        rule.activityRule.scenario.recreate()
        rule.await(QUESTION)
        rule.tapTab("목표")
        gate.countDown()
        rule.tapTab("LEAP AI")
        rule.await("넷플릭스부터 정리하는 안이에요")
        assertEquals(4, server.sent.size)
        rule.onAllNodesWithText("AI가 만든 답").assertCountEquals(2)
        rule.onNodeWithText("Anthropic", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Claude", substring = true).assertDoesNotExist()
        rule.onNodeWithText("비서가 정한 가정 · 300,000원").assertExists()
        rule.onNodeWithText("넷플릭스 삭제").assertExists()
        assertEquals("누르기 전에는 바뀌지 않는다", listOf(netflix, gym), expenses())

        rule.tap("1건 기록하고 1건 삭제하기")
        rule.await("기록하고 삭제했어요")
        assertEquals(listOf(gym.copy(day = 21)), expenses())
        rule.tap("되돌리기")
        rule.await("되돌렸어요")
        assertEquals(setOf(netflix, gym), expenses().toSet())
        for (request in server.sent) assertFalse("앱 안의 식별자는 나가지 않는다", "custom:gym" in request.text)

        // 답을 기다리는 사이에 다른 화면에서 동의를 거두면 요청이 끊기고 물은 말만 남는다.
        rule.onNodeWithTag("assistant-input").performTextInput("그럼 다음 달은 어떨까?")
        rule.waitUntil(6_000) { rule.onAllNodes(hasContentDescription("보내기") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("보내기").performClick()
        rule.waitUntil(6_000) { rule.waitForIdle(); server.sent.size == 5 }
        assertTrue("카드가 어디까지 갔는지 비서가 안다", "저장했다가 되돌림" in server.sent.last().text)
        rule.tapTab("내 정보")
        rule.tap("실제 AI 연결")
        rule.tap("비서 동의 거두기")
        rule.waitUntil(6_000) { rule.waitForIdle(); app.secretary == null && server.sent.last().isClosed }
        rule.onNodeWithContentDescription("뒤로").performClick()
        rule.tapTab("LEAP AI")
        rule.await("내 기록 · 외부 AI에 보냈어요")
        rule.onNodeWithTag("assistant-input").assertTextEquals("그럼 다음 달은 어떨까?")
        rule.onNodeWithText("비서가 답하지 못해", substring = true).assertDoesNotExist()
        assertEquals(5, server.sent.size)
    }
}
