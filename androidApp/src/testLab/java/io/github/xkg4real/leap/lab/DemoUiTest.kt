package io.github.xkg4real.leap.lab

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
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

    private fun ask(topic: DemoTopic) {
        rule.onNodeWithTag("ask-${topic.name}").performScrollTo().assertIsEnabled().performClick()
        rule.waitForIdle()
    }

    @Test fun localQuestionsUseOnlyExamplesAndResetWhenLeavingTheScreen() {
        tap("AI에게 묻기")
        tap("Mistral 5 Flash 체험")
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
        await("Mistral 5 Flash 체험")
        tap("Mistral 5 Flash 체험")
        rule.onNodeWithTag("demo-code").assertDoesNotExist()
    }

    // Opt in with LEAP_TEST_PYTHON=/path/to/python after installing server/requirements.txt.
    // This starts only our own mock child process. Never connect to an existing live gateway.
    @Test fun androidToFastApiThroughLoopbackWithPairingContextAndFallback() {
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
            tap("기타")
            tap("Mistral 5 Flash 체험")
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
            await("앞서 살펴본 넷플릭스")
            tap("초기화")
            rule.onNodeWithText("162,000원", substring = true).assertDoesNotExist()
            rule.onNodeWithTag("ask-PRIORITY").assertIsNotEnabled()
        } finally {
            child.destroy()
            if (!child.waitFor(4, TimeUnit.SECONDS)) child.destroyForcibly()
        }
    }
}
