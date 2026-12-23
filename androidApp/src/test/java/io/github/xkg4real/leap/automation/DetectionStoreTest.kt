package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.TestKeys
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.security.KeyStore
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35], qualifiers = "ko-rKR")
class DetectionStoreTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val file get() = File(context.noBackupFilesDir, "detection.v1")
    private val payment = Payment("payment-1", "netflix", 13_500, 20_000L, 1_728_000_000_000L)
    private val sample = DetectionState(
        enabled = true,
        sources = setOf("example.card", "example.bank"),
        payments = listOf(payment, payment.copy(id = "payment-2", atMillis = payment.atMillis + 60_000, cancelled = true)),
        dismissed = setOf("RECURRING:payment-1:"),
    )

    @Before fun setUp() = TestKeys.register()
    @After fun tearDown() = TestKeys.unregister()

    @Test fun defaultAndUnchangedUpdatesDoNotWriteOrNotify() {
        val start = DetectionStore.changes.value
        assertEquals(DetectionState(), DetectionStore.read(context))
        DetectionStore.update(context) { it }
        assertFalse(file.exists())
        assertEquals(start, DetectionStore.changes.value)

        assertEquals(sample, DetectionStore.update(context) { sample })
        assertEquals(sample, DetectionStore.read(context))
        val encrypted = file.readBytes()
        for (text in listOf("example.card", "netflix", "payment-1", "RECURRING")) {
            assertFalse(encrypted.decodeToString().contains(text))
        }
        DetectionStore.update(context) { it.copy() }
        assertArrayEquals(encrypted, file.readBytes())
        assertEquals(start + 1, DetectionStore.changes.value)
    }

    @Test fun v1PaymentConsentSurvivesUpgradeWithoutEnablingBankEvents() {
        val source = "com.kakaobank.channel"
        DetectionStore.update(context) { it.copy(enabled = true, sources = setOf(source)) }
        val legacy = """
            {"version":1,"enabled":true,"sources":["com.kakaobank.channel"],
             "payments":[{"id":"payment-1","merchant":"netflix","amount":13500,
                          "day":20000,"at":1728000000000,"cancelled":false}],
             "dismissed":["RECURRING:payment-1:"]}
        """.trimIndent()
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keys.getKey("leap.detection.v1", null))
        file.writeBytes(cipher.iv + cipher.doFinal(legacy.encodeToByteArray()))

        val old = sample.copy(sources = setOf(source), payments = listOf(payment))
        assertEquals(old, DetectionStore.read(context))
        val event = BankEvent("bank-event", source, BankKind.DEPOSIT, 3_250_000_000L, payment.day,
            payment.atMillis + 1, true)
        val expected = old.copy(bankApps = setOf(source), bankEvents = listOf(event))
        DetectionStore.update(context) { it.copy(bankApps = setOf(source), bankEvents = listOf(event)) }
        assertEquals(expected, DetectionStore.read(context))
        val ciphertext = file.readBytes().decodeToString()
        for (privateValue in listOf(source, event.id, event.kind.name, event.amount.toString())) {
            assertFalse(ciphertext.contains(privateValue))
        }
        DetectionStore.clear(context)
        assertEquals(DetectionState(), DetectionStore.read(context))
    }

    private fun write(json: String) {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keys.getKey("leap.detection.v1", null))
        file.writeBytes(cipher.iv + cipher.doFinal(json.encodeToByteArray()))
    }

    @Test fun missCountsAreOptionalAndAnUnknownReasonDoesNotLockTheJournal() {
        val counted = sample.copy(misses = listOf(Miss("2026-12", "example.card", MissReason.FOREIGN, 2)))
        DetectionStore.update(context) { counted }
        assertEquals(counted, DetectionStore.read(context))
        assertFalse(file.readBytes().decodeToString().contains("FOREIGN"))
        val body = """"enabled":true,"includeShops":false,"sources":["a"],"payments":[],"dismissed":[],"bankApps":[],"bankEvents":[]"""
        write("""{"version":3,$body}""")
        assertEquals(emptyList<Miss>(), DetectionStore.read(context).misses)
        write("""{"version":3,$body,"misses":[{"month":"2026-12","source":"a","reason":"LATER","count":1},
            {"month":"2026-12","source":"a","reason":"AMOUNT","count":3}]}""")
        assertEquals(listOf(Miss("2026-12", "a", MissReason.AMOUNT, 3)), DetectionStore.read(context).misses)
    }

    @Test fun listenerAndScreenCannotOverwriteEachOthersChanges() {
        val app = context
        val start = DetectionStore.changes.value
        val pool = Executors.newFixedThreadPool(2)
        val gate = CountDownLatch(1)
        try {
            val writes = (0 until 8).map { index ->
                pool.submit {
                    gate.await()
                    DetectionStore.update(app) { state ->
                        if (index % 2 == 0) {
                            state.copy(payments = state.payments + payment.copy(id = "payment-$index"))
                        } else {
                            state.copy(dismissed = state.dismissed + "signal-$index")
                        }
                    }
                }
            }
            gate.countDown()
            writes.forEach { it.get(10, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
        val result = DetectionStore.read(app)
        assertEquals(setOf("payment-0", "payment-2", "payment-4", "payment-6"), result.payments.map { it.id }.toSet())
        assertEquals(setOf("signal-1", "signal-3", "signal-5", "signal-7"), result.dismissed)
        assertEquals(start + 8, DetectionStore.changes.value)
    }

    @Test fun corruptFileBlocksChangesUntilExplicitClear() {
        DetectionStore.update(context) { sample }
        val before = DetectionStore.changes.value
        val original = file.readBytes()
        val changed = original.copyOf().apply { this[lastIndex] = last().inc() }
        for (invalid in listOf(changed, original.copyOf(5))) {
            file.writeBytes(invalid)
            assertThrows(Exception::class.java) { DetectionStore.read(context) }
            assertThrows(Exception::class.java) { DetectionStore.update(context) { DetectionState() } }
            assertArrayEquals(invalid, file.readBytes())
            assertEquals(before, DetectionStore.changes.value)
        }
        DetectionStore.clear(context)
        assertFalse(file.exists())
        assertEquals(DetectionState(), DetectionStore.read(context))
        assertEquals(before + 1, DetectionStore.changes.value)
        DetectionStore.update(context) { sample }
        assertEquals(sample, DetectionStore.read(context))
    }

    @Test fun missingKeyCannotReplaceJournal() {
        DetectionStore.update(context) { sample }
        val original = file.readBytes()
        val before = DetectionStore.changes.value
        TestKeys.unregister()
        TestKeys.register()
        assertThrows(Exception::class.java) { DetectionStore.update(context) { DetectionState() } }
        assertThrows(Exception::class.java) { DetectionStore.read(context) }
        assertArrayEquals(original, file.readBytes())
        assertEquals(before, DetectionStore.changes.value)
        DetectionStore.clear(context)
        assertEquals(DetectionState(), DetectionStore.read(context))
    }

    @Test fun clearDeletesOnlyTheDetectionJournalAndItsKey() {
        val records = listOf(FollowUp("manual", "chatgpt", BillingChannel.GOOGLE_PLAY, 20_000L, 20_003L, true))
        FollowUpStore.save(context, records)
        DetectionStore.update(context) { sample }
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        assertTrue(keys.containsAlias("leap.detection.v1"))
        assertTrue(file.renameTo(File(file.path + ".bak")))
        assertEquals(sample, DetectionStore.read(context))
        DetectionStore.clear(context)
        assertFalse(keys.containsAlias("leap.detection.v1"))
        assertEquals(DetectionState(), DetectionStore.read(context))
        assertEquals(records, FollowUpStore.load(context))
    }
}
