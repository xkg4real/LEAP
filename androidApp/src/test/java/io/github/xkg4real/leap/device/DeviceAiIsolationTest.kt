package io.github.xkg4real.leap.device

import io.github.xkg4real.leap.BuildConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DeviceAiIsolationTest {
    @Test fun onlyIsolatedBuildCanInvokeNano() = runBlocking {
        val nano = BuildConfig.BUILD_TYPE == "nano"
        assertEquals(nano, DeviceAi.enabled)
        if (!nano) {
            assertFalse(DeviceAi.explainRule().generated)
            assertFalse(runCatching { Class.forName("com.google.mlkit.genai.prompt.Generation") }.isSuccess)
        }
    }
}
