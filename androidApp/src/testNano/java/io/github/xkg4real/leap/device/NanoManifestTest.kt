package io.github.xkg4real.leap.device

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NanoManifestTest {
    @Suppress("DEPRECATION")
    @Test fun sdkCannotAddNetworkAccessOrTelemetryJobs() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val info = app.packageManager.getPackageInfo(
            app.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS,
        )
        val permissions = info.requestedPermissions.orEmpty()
        assertTrue("com.google.android.apps.aicore.service.BIND_SERVICE" in permissions)
        assertFalse(Manifest.permission.INTERNET in permissions)
        assertFalse(Manifest.permission.ACCESS_NETWORK_STATE in permissions)
        val registered = info.services.orEmpty().map { it.name } + info.receivers.orEmpty().map { it.name }
        assertFalse(registered.any { it.startsWith("com.google.android.datatransport.") })
    }

    @Config(sdk = [26])
    @Test fun minimumSupportedAndroidReturnsTheOfflineExplanation() = runBlocking {
        val result = DeviceAi.explainRule()
        assertFalse(result.generated)
        assertTrue(result.message.endsWith(RULE_EXAMPLE))
    }
}
