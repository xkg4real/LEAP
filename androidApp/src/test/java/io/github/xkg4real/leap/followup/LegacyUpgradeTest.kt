package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.automation.*
import io.github.xkg4real.leap.concept.*
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/** resources/legacy-083은 0.8.3의 저장 코드로 만든 합성 기록이다. 손으로 고치지 않는다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35], qualifiers = "ko-rKR")
class LegacyUpgradeTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val ledgerFile get() = File(context.noBackupFilesDir, "follow-ups.v1")
    private val journalFile get() = File(context.noBackupFilesDir, "detection.v1")
    private val day = LocalDate.of(2026, 12, 20).toEpochDay()
    private val month = YearMonth.of(2026, 12)

    @Before fun setUp() = TestKeys.register()
    @After fun tearDown() = TestKeys.unregister()

    private fun legacy(name: String) = requireNotNull(javaClass.getResource("/legacy-083/$name")).readText()

    private fun key(alias: String) = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(alias, null)

    private fun install(file: File, alias: String, json: String) {
        file.parentFile?.mkdirs()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(alias))
        file.writeBytes(cipher.iv + cipher.doFinal(json.encodeToByteArray()))
    }

    private fun plain(file: File, alias: String): String {
        val bytes = file.readBytes()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(alias), GCMParameterSpec(128, bytes, 0, 12))
        return cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
    }

    private fun ledger(version: Int): Ledger {
        FollowUpStore.write(context, Ledger(emptyList(), emptyList())) // Creates the key.
        install(ledgerFile, "leap.followup.v1", legacy("ledger-v$version.json"))
        return FollowUpStore.read(context)
    }

    // Compare as data. Key order in a JSON object carries no meaning.
    private fun JSONObject.sorted(): String = keys().asSequence().sorted().joinToString(",", "{", "}") { "$it:${normal(get(it))}" }
    private fun normal(value: Any?): String = when (value) {
        is JSONObject -> value.sorted()
        is JSONArray -> List(value.length()) { normal(value.get(it)) }.joinToString(",", "[", "]")
        else -> value.toString()
    }
    private fun same(expected: String, actual: String) =
        assertEquals(normal(JSONTokener(expected).nextValue()), normal(JSONTokener(actual).nextValue()))

    @Test fun every083LedgerIsReadWithoutLosingOrChangingAValue() {
        for (version in 1..5) {
            val ledger = ledger(version)
            val before = ledgerFile.readBytes()
            assertEquals(listOf("record-1", "record-2"), ledger.records.map { it.id })
            assertEquals(1_795_000_000_000L, ledger.records[1].checkedAtMillis)
            assertEquals(if (version == 1) 0 else 21, ledger.expenses.size)
            for (item in ledger.expenses) {
                assertEquals(item.id, item.service)
                assertEquals(Currency.KRW to "", item.currency to item.label)
                assertEquals(item.name, item.title)
            }
            assertEquals(if (version >= 3) 2 else 0, ledger.bankPlans.size)
            assertEquals(if (version >= 4) 300_000L else null, ledger.goals.singleOrNull()?.history?.get(month))
            assertEquals(if (version == 5) 3_215_000L else null, ledger.spaces.singleOrNull()?.snapshots?.single()?.salary)
            assertArrayEquals("읽기만 해서는 파일을 다시 쓰지 않는다", before, ledgerFile.readBytes())
            // 새 기능을 쓰지 않고 저장하면 0.8.3이 쓰던 내용과 같다.
            FollowUpStore.write(context, ledger)
            same(legacy("ledger-v$version.json"), plain(ledgerFile, "leap.followup.v1"))
        }
    }

    @Test fun legacyTotalsAndExcludedMonthsAreUnchanged() {
        val ledger = ledger(5)
        fun state(date: LocalDate) = ConceptUiState(today = date.toEpochDay(), expenses = ledger.expenses,
            records = ledger.records, candidate = null, demo = false, bankPlans = ledger.bankPlans)
        val december = state(LocalDate.of(2026, 12, 20))
        assertEquals(1_800_069_000L, december.total)
        assertEquals(1_800_000_000L, december.subscriptions)
        assertTrue(december.foreign.isEmpty())
        assertEquals(1_800_039_000L, state(LocalDate.of(2027, 1, 20)).total)
        assertEquals(setOf("tving", "mobile"), ledger.expenses.filter { it.remind }.map { it.id }.toSet())
    }

    @Test fun newKindsOfExpensesUpgradeTheFileAndKeepEverythingElse() {
        val before = ledger(5)
        val added = listOf(
            Expense("netflix-2", "넷플릭스", 17_000, 20, service = "netflix", label = "부모님"),
            Expense("custom-1", "헬스장", 55_000, 25, service = CUSTOM_SERVICE, remind = true, merchant = "한빛헬스장 강남점"),
            Expense("custom-2", "월세", 700_000, 28, fixed = true, service = CUSTOM_SERVICE),
            Expense("chatgpt-2", "ChatGPT", 2_000, 27, service = "chatgpt", label = "업무용", currency = Currency.USD),
        )
        val after = before.copy(expenses = before.expenses + added)
        assertTrue(FollowUpStore.writeIfCurrent(context, before, after))
        assertEquals(after, FollowUpStore.read(context))
        val saved = JSONObject(plain(ledgerFile, "leap.followup.v1"))
        assertEquals(6, saved.getInt("version"))
        val old = JSONObject(legacy("ledger-v5.json"))
        for (part in listOf("records", "bankPlans", "goals", "tasks", "spaces", "ideaPauses")) {
            assertEquals(part, normal(old.get(part)), normal(saved.get(part)))
        }
        for (i in 0 until 21) assertEquals(normal(old.getJSONArray("expenses").get(i)), normal(saved.getJSONArray("expenses").get(i)))
        assertFalse(ledgerFile.readBytes().decodeToString().contains("한빛"))
        // 새 항목을 모두 지우면 이전 형식으로 돌아간다.
        assertTrue(FollowUpStore.writeIfCurrent(context, after, before))
        same(legacy("ledger-v5.json"), plain(ledgerFile, "leap.followup.v1"))
    }

    @Test fun unreadableNewFilesAreLeftUntouched() {
        ledger(5)
        for (json in listOf(
            JSONObject(legacy("ledger-v5.json")).put("version", 8).toString(),
            legacy("ledger-v5.json").replaceFirst("\"fixed\":false", "\"fixed\":false,\"currency\":\"XYZ\""),
        )) {
            install(ledgerFile, "leap.followup.v1", json)
            val bytes = ledgerFile.readBytes()
            assertThrows(Exception::class.java) { FollowUpStore.read(context) }
            assertThrows(Exception::class.java) { FollowUpStore.save(context, emptyList()) }
            assertArrayEquals(bytes, ledgerFile.readBytes())
        }
    }

    @Test fun the083DetectionJournalIsReadAsIsAndOnlyForeignPaymentsChangeItsVersion() {
        DetectionStore.update(context) { it.copy(includeShops = true) } // Creates the key.
        install(journalFile, "leap.detection.v1", legacy("detection-v3.json"))
        val journal = DetectionStore.read(context)
        assertEquals(listOf(13_500L, 4_500L, 100_000_000L), journal.payments.map { it.amount })
        assertTrue(journal.payments.all { it.currency == Currency.KRW })
        assertEquals("새봄카페" to PaymentChannel.NAVER, journal.payments[1].shop to journal.payments[0].channel)
        assertEquals(setOf("RECURRING:p-1:"), journal.dismissed)
        assertEquals(3_215_000L, journal.bankEvents.single().amount)
        assertEquals(2, journal.misses.single().count)

        DetectionStore.update(context) { it.copy(includeShops = false) }
        DetectionStore.update(context) { it.copy(includeShops = true) }
        same(legacy("detection-v3.json"), plain(journalFile, "leap.detection.v1"))
        val dollars = Payment("usd", "chatgpt", 2_000, day, 1_797_000_000_001L, currency = Currency.USD)
        DetectionStore.update(context) { it.copy(payments = it.payments + dollars) }
        assertEquals(4, JSONObject(plain(journalFile, "leap.detection.v1")).getInt("version"))
        assertEquals(journal.copy(payments = journal.payments + dollars), DetectionStore.read(context))
        val refund = journal.payments[1].copy(id = "refund", amount = 1_000, cancelled = true, partial = true)
        DetectionStore.update(context) { it.copy(payments = journal.payments + refund) }
        assertEquals(5, JSONObject(plain(journalFile, "leap.detection.v1")).getInt("version"))
        assertEquals(journal.payments + refund, DetectionStore.read(context).payments)
    }

    @Test fun invalidNamesAndDuplicateIdsNeverReachTheFile() {
        for (bad in listOf("", " 헬스장", "가".repeat(MAX_NAME + 1), "카드 1234567", "줄\n바꿈")) {
            assertThrows(bad, IllegalArgumentException::class.java) { Expense("c", bad, 1_000, 1, service = CUSTOM_SERVICE) }
        }
        assertThrows(IllegalArgumentException::class.java) { Expense("n", "넷플릭스", 1_000, 1, label = "가".repeat(13)) }
        assertThrows(IllegalArgumentException::class.java) { Expense("netflix", "넷플릭스", 1_000, 1, merchant = "새봄마트") }
        val gym = Expense("c", "헬스장", 1_000, 1, service = CUSTOM_SERVICE)
        assertThrows(IllegalArgumentException::class.java) { Ledger(emptyList(), listOf(gym, gym.copy(name = "수영장"))) }
        assertThrows(IllegalArgumentException::class.java) { Ledger(emptyList(), listOf(gym.copy(amount = MAX_PRICE + 1))) }
        val many = List(MAX_EXPENSES) { Expense("c$it", "항목 $it", MAX_PRICE, 1, service = CUSTOM_SERVICE) }
        val full = Ledger(emptyList(), many)
        FollowUpStore.write(context, full)
        assertEquals(full, FollowUpStore.read(context))
        assertEquals(20_000_000_000L, many.wonTotal())
        assertThrows(IllegalArgumentException::class.java) { Ledger(emptyList(), many + gym) }
    }
}
