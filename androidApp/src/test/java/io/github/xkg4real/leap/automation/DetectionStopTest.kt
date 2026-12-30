package io.github.xkg4real.leap.automation

import android.app.Application
import io.github.xkg4real.leap.concept.DetectionController
import io.github.xkg4real.leap.followup.TestKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR")
class DetectionStopTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val source = "com.kbcard.cxh.appcard"
    private val bank = "com.kbstar.kbbank"
    private val permit get() = File(app.noBackupFilesDir, "detection.allowed")

    @Before fun setUp() {
        TestKeys.register()
        DetectionStore.update(app) { it.copy(enabled = true, sources = setOf(source)) }
    }

    @After fun tearDown() {
        try { DetectionStore.clear(app) } finally { TestKeys.unregister() }
    }

    private fun withController(test: suspend DetectionController.() -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val controller = DetectionController(app, scope)
            controller.awaitIdle()
            controller.test()
        } finally {
            scope.cancel()
        }
    }

    private suspend fun DetectionController.awaitIdle() = withTimeout(6000) {
        while (loading || busy) delay(10)
    }

    private fun assertClosed(packageName: String = source) {
        assertFalse(PaymentIntake.accept(app, packageName) { error("Unexpected notification read") })
    }

    // A non-empty directory at AtomicFile's temporary path cannot be opened
    // for writing or automatically deleted during recovery on API 35.
    private suspend fun DetectionController.failOnce(packageName: String = source, action: () -> Unit) {
        val blocked = File(app.noBackupFilesDir, "detection.v1.new")
        val child = File(blocked, "block")
        check(blocked.mkdir() && child.createNewFile())
        try {
            // Hold the same monitor as the store so a fast IO thread cannot
            // finish the injected failure before we observe the pending stop.
            synchronized(DetectionStore) {
                action()
                assertTrue(stopping)
                assertTrue(data.enabled)
                assertClosed(packageName)
            }
            awaitIdle()
            assertFalse(stopping)
            assertTrue(failed && stopFailed)
            assertFalse(permit.exists())
            assertClosed(packageName)
        } finally {
            check(child.delete() && blocked.delete())
        }
    }

    @Test fun failedStopBlocksBodiesAcrossRefreshAndRetryCommitsTheChange() = withController {
        failOnce { enable(false) }
        assertTrue(DetectionStore.read(app).enabled)
        refresh()
        assertTrue(data.enabled && stopFailed && failed)
        assertClosed()
        retry()
        awaitIdle()
        assertFalse(failed || stopFailed || data.enabled)
        assertFalse(DetectionStore.read(app).enabled)
        assertClosed()
        enable(true)
        awaitIdle()
        assertTrue(data.enabled && permit.isFile)
    }

    @Test fun stopDuringAnEditClosesIntakeImmediatelyAndRunsAfterTheEdit() = withController {
        val other = "com.kakaobank.channel"
        synchronized(DetectionStore) {
            select(other, true)
            assertTrue(busy)
            enable(false)
            assertTrue(stopping)
            assertClosed()
        }
        awaitIdle()
        assertFalse(failed || stopping || data.enabled || permit.exists())
        assertEquals(setOf(source, other), data.sources)
        assertEquals(data, DetectionStore.read(app))
        assertClosed()
    }

    @Test fun markerCleanupFailureDoesNotSkipEncryptedStopAndRequiresRetry() = withController {
        check(permit.delete() && permit.mkdir())
        val child = File(permit, "block")
        check(child.createNewFile())
        try {
            enable(false)
            awaitIdle()
            assertFalse(DetectionStore.read(app).enabled)
            assertTrue(failed && stopFailed && DetectionStore.pauseRequested)
            assertClosed()
        } finally {
            check(child.delete())
        }
        retry()
        awaitIdle()
        assertFalse(failed || DetectionStore.pauseRequested || permit.exists() || data.enabled)
    }

    @Test fun coldStartWithoutPermitCannotTrustOldEnabledFlag() {
        check(permit.delete())
        assertFalse(DetectionStore.pauseRequested)
        assertClosed()
        withController {
            assertTrue(data.enabled && stopFailed && needsConfirmation)
            assertTrue("감지 중지만 확인하지 못했고 내역은 읽었다", failed && !unread)
            assertClosed()
            retry()
            awaitIdle()
            assertFalse(failed || needsConfirmation || DetectionStore.read(app).enabled)
            assertEquals(setOf(source), data.sources)
        }
    }

    @Test fun retryAfterDeselectingLastSourceAlsoRemovesTheSelection() = withController {
        failOnce { select(source, false) }
        retry()
        awaitIdle()
        assertFalse(failed)
        assertEquals(DetectionState(), DetectionStore.read(app))
        assertClosed()
    }

    @Test fun successfulDeselectionKeepsOnlyOtherConsentedSourcesEnabled() = withController {
        val other = "com.kakaobank.channel"
        select(other, true)
        awaitIdle()
        select(source, false)
        awaitIdle()
        assertTrue(data.enabled && permit.isFile)
        assertEquals(setOf(other), data.sources)
        assertClosed()
    }

    @Test fun bankOnlyActivationAndFailedFinalBankRemovalHonorTheSameGate() = withController {
        select(source, false)
        awaitIdle()
        selectBank(bank, true)
        awaitIdle()
        assertFalse(data.enabled)
        assertClosed(bank)
        enable(true)
        awaitIdle()
        assertTrue(data.enabled && permit.isFile && data.sources.isEmpty())
        assertEquals(setOf(bank), data.bankApps)
        assertClosed()
        failOnce(bank) { selectBank(bank, false) }
        assertEquals(setOf(bank), DetectionStore.read(app).bankApps)
        retry()
        awaitIdle()
        assertFalse(failed || permit.exists())
        assertEquals(DetectionState(), data)
        assertClosed(bank)
    }

    @Test fun removingEitherCategoryKeepsTheOtherOneEnabled() = withController {
        selectBank(bank, true)
        awaitIdle()
        select(source, false)
        awaitIdle()
        assertTrue(data.enabled && permit.isFile && data.bankApps == setOf(bank))
        assertClosed()
        select(source, true)
        awaitIdle()
        selectBank(bank, false)
        awaitIdle()
        assertTrue(data.enabled && permit.isFile && data.sources == setOf(source))
        assertClosed(bank)
    }

    @Test fun bankAndPaymentDismissalsCanBeRestoredIndependently() {
        val today = LocalDate.now().toEpochDay()
        val event = BankEvent("test", bank, BankKind.SALARY, 3_215_000L, today, 1000, true)
        val payment = Payment("card", "netflix", 15_000, today, 2000)
        val signal = Signal(SignalKind.DUPLICATE, payment, count = 2)
        DetectionStore.update(app) { it.copy(payments = listOf(payment), bankEvents = listOf(event)) }
        withController {
            dismissBank(event)
            awaitIdle()
            dismiss(signal)
            awaitIdle()
            assertEquals(setOf("bank:test", signal.id), data.dismissed)
            restore()
            awaitIdle()
            assertEquals(setOf("bank:test"), data.dismissed)
            dismiss(signal)
            awaitIdle()
            restoreBanks()
            awaitIdle()
            assertEquals(setOf(signal.id), data.dismissed)
        }
    }

    @Test fun retryAfterConfirmedDeletionFinishesDeletion() = withController {
        failOnce { clear() }
        retry()
        awaitIdle()
        assertFalse(failed || File(app.noBackupFilesDir, "detection.v1").exists())
        assertEquals(DetectionState(), data)
        assertClosed()
    }
}
