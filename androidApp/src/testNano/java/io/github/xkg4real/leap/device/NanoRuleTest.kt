package io.github.xkg4real.leap.device

import com.google.mlkit.genai.common.FeatureStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NanoRuleTest {
    private class Fake(
        val availability: Int = FeatureStatus.AVAILABLE,
        val response: suspend () -> String? = { RULE_EXAMPLE },
    ) : RuleModel {
        var closed = 0
        var calls = 0
        override suspend fun status() = availability
        override suspend fun generate(): String? {
            calls++
            return response()
        }
        override fun close() { closed++ }
    }

    @Test fun unsupportedAndroidDoesNotOpenClient() = runBlocking {
        val result = explainOnDevice(28, { throw AssertionError() })
        assertFalse(result.generated)
        assertTrue(result.message.contains("정확히 30만 원이면 알리지 않아요"))
    }

    @Test fun missingBusyAndUnknownModelsCannotGenerate() = runBlocking {
        for (status in listOf(FeatureStatus.UNAVAILABLE, FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING, -10)) {
            val model = Fake(status)
            val result = explainOnDevice(35, { model })
            assertFalse(result.generated)
            assertEquals(0, model.calls)
            assertEquals(1, model.closed)
        }
    }

    @Test fun validExplanationFromInstalledModelIsRecognized() = runBlocking {
        val model = Fake()
        val result = explainOnDevice(35, { model })
        assertTrue(result.generated)
        assertEquals(RULE_EXAMPLE, result.message)
        assertEquals(1, model.calls)
        assertEquals(1, model.closed)
    }

    @Test fun incorrectBoundaryAndUntrustedModelTextNeverReachUi() = runBlocking {
        for (answer in listOf(null, "", "잔액이 30만 원 이하면 알려줘요.", "이체를 실행했어요.", "$RULE_EXAMPLE https://example.org")) {
            val result = explainOnDevice(35, { Fake { answer } })
            assertFalse(result.generated)
            assertTrue(result.message.endsWith(RULE_EXAMPLE))
            if (!answer.isNullOrBlank()) assertFalse(result.message.contains(answer))
        }
    }

    @Test fun failureAndTimeoutCloseClientAndDoNotLeakErrors() = runBlocking {
        val unavailable = explainOnDevice(35, { throw NoClassDefFoundError("private") })
        assertFalse(unavailable.generated)
        assertFalse(unavailable.message.contains("private"))
        for (model in listOf(Fake { error("private") }, Fake { awaitCancellation() })) {
            val result = explainOnDevice(35, { model }, timeoutMs = 200)
            assertFalse(result.generated)
            assertFalse(result.message.contains("private"))
            assertEquals(1, model.closed)
        }
    }

    @Test fun cancellationClosesClientAndPropagates() = runBlocking {
        val model = Fake { throw CancellationException() }
        try {
            explainOnDevice(35, { model })
            throw AssertionError("Cancellation must propagate")
        } catch (_: CancellationException) {
            assertEquals(1, model.closed)
        }
    }
}
