package io.github.xkg4real.leap.lab

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import io.github.xkg4real.leap.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = DemoApplication::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DemoUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun await(text: String) {
        rule.waitUntil(12_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun tap(text: String) {
        await(text)
        val node = rule.onNode(hasText(text) and hasClickAction())
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
        rule.waitForIdle()
    }

    private fun openOldTrial() {
        tap("AI 모델 체험")
        tap("이전 시험 방식 열기")
    }

    private fun ask(topic: DemoTopic) {
        rule.onNodeWithTag("ask-${topic.name}").performScrollTo().assertIsEnabled().performClick()
        rule.waitForIdle()
    }

    @Test fun localQuestionsUseOnlyExamplesAndResetWhenLeavingTheScreen() {
        tap("LEAP AI")
        openOldTrial()
        rule.onNodeWithTag("assistant-input").assertDoesNotExist()
        rule.onNodeWithTag("demo-code").assertDoesNotExist()
        ask(DemoTopic.BUDGET)
        await("2,957,500원")
        await("기기에서 계산한 예시")
        tap("초기화")
        rule.onNodeWithText("2,957,500원", substring = true).assertDoesNotExist()
        tap("PC 서버로 질문하기")
        val code = rule.onNodeWithTag("demo-code")
        code.performTextReplacement("invalid")
        rule.onNodeWithTag("ask-CANCEL").assertIsNotEnabled()
        code.performTextReplacement("00000001")
        rule.onNodeWithTag("ask-CANCEL").assertIsEnabled()
        rule.onNodeWithContentDescription("뒤로").performClick()
        tap("AI 모델 체험")
        rule.onNodeWithTag("demo-code").assertDoesNotExist()
    }

    @Test fun theLabNeverAsksForARealPaymentMessage() {
        tap("정기지출 추가")
        await("항목 선택")
        rule.onNodeWithText("결제 문구 붙여 넣기").assertDoesNotExist()
    }

    @Test fun mobileModeNeedsNoPcAndDropsTestKeyWhenBackgrounded() {
        tap("LEAP AI")
        await("질문 처리 점검 완료")
        openOldTrial()
        tap("Mistral 직접 시험")
        rule.onNodeWithTag("demo-code").assertDoesNotExist()
        rule.onNodeWithTag("ask-BUDGET").assertIsNotEnabled()
        rule.onNodeWithTag("mobile-key").performScrollTo().performTextReplacement("local-synthetic-token")
        rule.onNodeWithTag("ask-BUDGET").assertIsEnabled()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        await("지금은 기기에서 계산해요")
        rule.onNodeWithTag("mobile-key").assertDoesNotExist()
        tap("Mistral 직접 시험")
        rule.onNodeWithTag("ask-BUDGET").assertIsNotEnabled()
    }

    @Test fun backgroundClearsPairingAndRestoresLocalMode() {
        tap("내 정보")
        openOldTrial()
        tap("PC 서버로 질문하기")
        rule.onNodeWithTag("demo-code").performTextReplacement("00000001")
        rule.onNodeWithTag("ask-PRIORITY").assertIsEnabled()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        await("지금은 기기에서 계산해요")
        rule.onNodeWithTag("demo-code").assertDoesNotExist()
        tap("PC 서버로 질문하기")
        rule.onNodeWithTag("ask-PRIORITY").assertIsNotEnabled()
    }

    // Opt in with LEAP_TEST_PYTHON=/path/to/python after installing server/requirements.txt.
    // This starts only our own mock child process. Never connect to an existing live gateway.
    @Test fun androidToFastApiThroughLoopbackWithPairingEmptyHistoryAndFallback() {
        val python = System.getenv("LEAP_TEST_PYTHON")
        assumeNotNull(python)
        val root = File("..").canonicalFile
        check(File(root, "server/__main__.py").isFile)
        Socket().use { probe ->
            check(runCatching { probe.connect(InetSocketAddress("127.0.0.1", 8787), 300) }.isFailure) {
                "Port 8787 must be free for the mock gateway test"
            }
        }
        val builder = ProcessBuilder(python, "-m", "server").directory(root)
        builder.environment().remove("MISTRAL_API_KEY")
        builder.environment()["PYTHONUTF8"] = "1"
        val child = builder.start()
        try {
            val first = child.inputStream.bufferedReader().readLine()
            val code = Regex("모의 응답 · 연결 코드 ([0-9]{8})").find(first.orEmpty())?.groupValues?.last()
            check(code != null)
            tap("내 정보")
            openOldTrial()
            tap("PC 서버로 질문하기")
            assertTrue(child.isAlive)
            val input = rule.onNodeWithTag("demo-code")
            input.performTextReplacement((if (code[0] == '0') "1" else "0") + code.drop(1))
            ask(DemoTopic.BUDGET)
            await("PC에 표시된 연결 코드를 다시")
            await("기기에서 계산한 예시")
            rule.onNodeWithTag("ask-BUDGET").assertIsNotEnabled()
            input.performScrollTo().performTextReplacement(code)
            ask(DemoTopic.CANCEL)
            await("실제로 해지하지는 않았어요")
            await("162,000원")
            await("PC 서버 · 모의 응답")
            ask(DemoTopic.PRIORITY)
            await("넷플릭스를 얼마나 자주 보는지도 확인해 보세요")
            rule.onNodeWithText("앞서 살펴본 넷플릭스", substring = true).assertDoesNotExist()
            tap("초기화")
            rule.onNodeWithText("162,000원", substring = true).assertDoesNotExist()
            rule.onNodeWithTag("ask-PRIORITY").assertIsNotEnabled()
        } finally {
            child.destroy()
            if (!child.waitFor(4, TimeUnit.SECONDS)) child.destroyForcibly()
        }
    }
}
