package io.github.xkg4real.leap.followup

import android.app.ActivityManager
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.concept.RuleVault
import io.github.xkg4real.leap.concept.liveState
import io.github.xkg4real.leap.rules.MoneyRules
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankEvent
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.DetectionState
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.concept.ConceptModel
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.GuideStore
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.Undo
import io.github.xkg4real.leap.concept.saved
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.date.YearMonth
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate

private val today = LocalDate.now()
private const val SECRET = "우리집 비상금 2026"
private val kept = Ledger(emptyList(), listOf(Expense("netflix", "넷플릭스", 13_500, 12)), holdings = listOf(
    Holding("safe", AssetKind.SAVINGS, "비상금", mapOf(YearMonth.parse("$today".take(7)) to 3_000_000L), today.toEpochDay())))
private fun payment(id: String, shop: String, daysAgo: Long) = Payment(id, SHOP, 4_500, today.toEpochDay() - daysAgo,
    System.currentTimeMillis() - daysAgo * 86_400_000, false, shop = shop)
private val event = BankEvent("salary", "com.kakaobank.channel", BankKind.SALARY, 3_000_000, today.toEpochDay() - 3, 1, incoming = true)
private fun Application.clearFiles() = listOf("follow-ups.v1", "money-rules.v1", "detection.v1", "detection.allowed").forEach { File(noBackupFilesDir, it).delete() }

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35], application = Application::class)
class BackupTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() = TestKeys.register()
    @After fun tearDown() { TestKeys.unregister(); context.clearFiles() }

    private fun problem(bytes: ByteArray, password: String = SECRET) =
        assertThrows(BackupException::class.java) { BackupFile.open(bytes, password) }.problem

    @Test fun aBackupOpensOnlyWithItsPasswordAndNeverShowsItsContent() {
        val detected = DetectionState(enabled = true, sources = setOf("com.kbcard.cxh.appcard"), includeShops = true,
            payments = listOf(payment("a", "새봄카페", 1)), bankEvents = listOf(event), dismissed = setOf("bank:salary"))
        val bytes = BackupFile.seal(Backup(1_797_000_000_000, kept, detected), SECRET)
        val opened = BackupFile.open(bytes, SECRET)
        assertEquals(kept, opened.ledger)
        assertEquals(1_797_000_000_000, opened.madeAt)
        // 감지 동의와 고른 앱은 휴대폰마다 다시 정한다.
        assertEquals(DetectionState(payments = detected.payments, bankEvents = detected.bankEvents, dismissed = detected.dismissed), opened.detected)
        for (word in listOf("넷플릭스", "새봄카페", "13500", "ledger")) assertFalse(word in bytes.decodeToString())
        assertFalse(bytes.contentEquals(BackupFile.seal(Backup(1_797_000_000_000, kept, detected), SECRET)))

        assertEquals(BackupProblem.LOCKED, problem(bytes, "우리집 비상금 2027"))
        for (index in listOf(13, 30, 45, bytes.lastIndex)) assertEquals("$index", BackupProblem.LOCKED, problem(bytes.clone().also { it[index] = (it[index] + 1).toByte() }))
        assertEquals(BackupProblem.LOCKED, problem(bytes.copyOf(bytes.size - 1)))
        // 반복 횟수를 꾸며 휴대폰을 멈추게 할 수 없다.
        assertEquals(BackupProblem.NOT_BACKUP, problem(bytes.clone().also { it[8] = 0x7f }))
        for (other in listOf(ByteArray(0), "LEAPBK01".encodeToByteArray(), ByteArray(4_000), bytes.drop(1).toByteArray())) assertEquals(BackupProblem.NOT_BACKUP, problem(other))
        assertThrows(IllegalArgumentException::class.java) { BackupFile.seal(Backup(1, kept), "1234567") }
    }

    @Test fun theSameHangulPasswordOpensTheFileHoweverItWasTyped() {
        val composed = "우리집비밀번호가나"
        val apart = java.text.Normalizer.normalize(composed, java.text.Normalizer.Form.NFD)
        assertNotEquals(composed, apart)
        assertEquals(kept, BackupFile.open(BackupFile.seal(Backup(1, kept), composed), apart).ledger)
    }

    /** 아이폰 앱의 `BackupTests`가 같은 바이트를 만든다. 형식을 바꾸면 두 시험이 함께 실패한다. */
    @Test fun opensTheFileTheIphoneAppMakes() {
        val opened = BackupFile.open(java.util.Base64.getMimeDecoder().decode("""
            TEVBUEJLMDEACSfAAAECAwQFBgcICQoLDA0ODyAhIiMkJSYnKCkqK1lTp5CtLdoZ84sesyhUAYJdjZO+8sqBwFyUAVA3HfNk+8LE3xr7nmHlDXiiNnbIAFSa
            ZoMF0LXqpXZeWDcSPNmdwRuC1ILHXZAqG7gkjbVADeJEr1QH0Yht5hAu0puJEflG2Sx4Ea7XM38SS5/Sk+jUgQl6jnXAMy61WtRiLl1Fdtep5cV5dqQArpHp
            oUpCGp28WhRoe3JZh7snSKdS4q0dQkHssTc66SgpaqJsGexf+Xf937YKFwbr/Et98/NU41ivmErVDzNZwxM0KnRjQ+EQNqgyc3wpBG5/OP83Cji0CjQAGvln
            Gp7Fag4LjVz+dFY2KCA56V97bMGEv2CmvkF4YtKb82A8kzauzQgf5H7U6P3tN8IzR9MYGV0uimZk9Ix59WWEWHWG217BFZJLArkvKw/DolPArE0nYRpa+aIk
            29jnx8Jzdg0qExkR2cYjzNr+L6mM8FaYYXAteIkHuZpY6JaZlK7claPhpxrWLWd4rHBD+aE95BsOTt9O/XG8pSsxo/ZtALCoTa3moUMufWi9tyW7d/Gjhi5X
            b7BauJOKPYbKLX9e1d+0DDIa6lWeRv8IPdhi
        """), SECRET)
        assertEquals(1_797_000_000_000, opened.madeAt)
        assertNull(opened.detected)
        assertEquals(listOf(Expense("netflix", "넷플릭스", 13_500, 12)), opened.ledger.expenses)
        assertEquals(listOf(Holding("safe", AssetKind.SAVINGS, "비상금", mapOf(YearMonth.of(2026, 12) to 3_000_000L), 20_813)), opened.ledger.holdings)
    }

    @Test fun restoringTheSameBookRevokesStaleApprovalsAndClearsRuleHistory() {
        val book = Ledger(emptyList(), listOf(Expense("rent", "월세", 900_000, 1, fixed = true)))
        FollowUpStore.write(context, book)
        val version = RuleVault.generation
        val state = liveState(book)
        val add = { raw: String -> MoneyRules.approve(raw, "매월 정기지출이 50만 원을 넘으면 알려줘") }
        val first = RuleVault.evaluate(context, state, "", version, add)
        assertEquals(1, first.history.size)
        assertThrows(IllegalStateException::class.java) { RuleVault.evaluate(context, state, "", version, add) }
        val firstApproval = RuleVault.generation
        val remove = { raw: String -> MoneyRules.remove(raw, first.rules.single().id) }
        RuleVault.evaluate(context, state, first.raw, firstApproval, remove)
        val second = RuleVault.evaluate(context, state, "", RuleVault.generation, add)
        assertEquals(first.raw, second.raw)
        assertThrows(IllegalStateException::class.java) {
            RuleVault.evaluate(context, state, first.raw, firstApproval, remove)
        }
        val beforeRestore = RuleVault.generation
        RuleVault.restore(context, book)
        assertThrows(IllegalStateException::class.java) { RuleVault.evaluate(context, state, "", beforeRestore, add) }
        val restored = RuleVault.evaluate(context, state, null, RuleVault.generation) { it }
        assertTrue(restored.rules.isEmpty() && restored.history.isEmpty())
        assertEquals(book, FollowUpStore.read(context))
    }

    @Test fun replacingWorksEvenWhenTheOldFileCannotBeOpened() {
        FollowUpStore.write(context, Ledger(emptyList(), listOf(Expense("melon", "멜론", 7_900, 1))))
        FollowUpStore.replace(context, kept)
        assertEquals(kept, FollowUpStore.read(context))
        File(context.noBackupFilesDir, "follow-ups.v1").writeBytes(ByteArray(64) { 7 })
        assertThrows(Exception::class.java) { FollowUpStore.read(context) }
        FollowUpStore.replace(context, kept)
        assertEquals(kept, FollowUpStore.read(context))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackupUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val place = Uri.parse("content://io.github.xkg4real.files/document/1")

    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            FollowUpStore.write(context, kept)
            DetectionStore.update(context) { it.copy(payments = listOf(payment("a", "새봄카페", 1)), bankEvents = listOf(event)) }
        }
        override fun after() { try { context.clearFiles() } finally { TestKeys.unregister() } }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    /** 아이폰에서 추가 납입을 기록한 백업. 은행 예약 대조가 있으면 v9, 없으면 v8이다. */
    @Test fun restoredSavingsKeepCashChecksAcrossDeletesAndUndo() {
        val model = rule.runOnIdle { ViewModelProvider(rule.activity)[ConceptModel::class.java] }
        rule.waitUntil(8_000) { rule.waitForIdle(); !model.loading }
        val month = model.state.currentMonth
        val day = model.state.today
        val goal = Goal("trip", "여행", GoalKind.COMBINED, 1_000_000, month)
        val cash = Holding("wallet", AssetKind.CASH, "생활비", mapOf(month to 300_000L), day)
        val savings = Ledger(emptyList(), emptyList(), goals = listOf(goal), holdings = listOf(cash))
            .withAdditionalSaving(goal, month, 50_000)
        val plan = BankPlan("plan", BankKind.SAVINGS, "여행 적금", 100_000, model.state.dayOfMonth,
            reservation = BankReservation(100_000, day, day))
        for (original in listOf(savings, savings.copy(bankPlans = listOf(plan)))) {
            rule.runOnIdle { model.restore(Backup(1, original)) {} }
            rule.waitUntil(8_000) { rule.waitForIdle(); !model.saving && !model.loading }
            assertEquals(SavingsGuard(month, false, setOf(cash.id)), model.state.savingsGuard)
            rule.runOnIdle { model.error = null }

            lateinit var undoCash: Undo
            rule.runOnIdle { model.deleteHolding(cash.id) { undoCash = it } }
            rule.saved(model)
            assertEquals(original.withoutHolding(cash.id), FollowUpStore.read(context))
            rule.runOnIdle { undoCash { assertTrue(it) } }
            rule.saved(model)
            assertEquals(original, FollowUpStore.read(context))

            lateinit var undoGoal: () -> Unit
            rule.runOnIdle { model.deleteGoal(goal.id) { undoGoal = it } }
            rule.saved(model)
            assertEquals(SavingsGuard(month, true, emptySet()), FollowUpStore.read(context).savingsGuard)
            rule.runOnIdle { undoGoal() }
            rule.saved(model)
            assertEquals(original, FollowUpStore.read(context))

            // 자산이 사라진 뒤 예전 되돌리기를 눌러도 다시 확인할 자산으로 불러오지 않는다.
            rule.runOnIdle { model.deleteGoal(goal.id) { undoGoal = it } }
            rule.saved(model)
            rule.runOnIdle { model.deleteHolding(cash.id) {} }
            rule.saved(model)
            rule.runOnIdle { undoGoal() }
            rule.saved(model)
            assertEquals(original.withoutGoalForMonth(goal.id, month).withoutHolding(cash.id), FollowUpStore.read(context))
        }
    }

    private fun await(text: String) {
        rule.waitUntil(8_000) { rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }
    private fun tap(label: String) {
        await(label)
        val node = rule.onAllNodes(hasText(label) and hasClickAction()).onFirst()
        if (!node.isDisplayed()) node.performScrollTo()
        node.assertIsEnabled().performClick()
        rule.waitForIdle()
    }
    private fun openData() {
        rule.tapTab("내 정보")
        tap("데이터 관리")
        await("저장한 내용")
    }

    /** 파일 앱이 위치를 돌려준 것처럼 답한다. */
    private fun answer(action: String): Intent {
        val shadow = shadowOf(rule.activity)
        var started = shadow.nextStartedActivityForResult
        rule.waitUntil(8_000) {
            rule.waitForIdle()
            if (started == null) started = shadow.nextStartedActivityForResult
            started != null
        }
        assertEquals(action, started!!.intent.action)
        rule.runOnUiThread { shadow.receiveResult(started!!.intent, Activity.RESULT_OK, Intent().setData(place)) }
        rule.waitForIdle()
        return started!!.intent
    }

    @Test fun aBackupIsMadeOnRequestAndRestoredOnlyAfterConfirmation() {
        val output = ByteArrayOutputStream()
        val resolver = shadowOf(context.contentResolver)
        resolver.registerOutputStreamSupplier(place) { output }
        resolver.registerInputStreamSupplier(place) { ByteArrayInputStream(output.toByteArray()) }
        openData()
        rule.onNodeWithText("감지한 결제와 입출금").assertExists()
        tap("백업 파일 만들기")
        fun masked(tag: String) = rule.onNodeWithTag(tag)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("•".repeat(SECRET.length))))
        // 한 번에 하나만 묻는다. 비밀번호가 짧거나 두 번 적은 것이 다르면 다음으로 갈 수 없다.
        rule.onNodeWithText("저장할 위치 고르기").assertDoesNotExist()
        rule.onNodeWithTag("backupAgain").assertDoesNotExist()
        rule.onNodeWithText("다음").assertIsNotEnabled()
        rule.onNodeWithTag("backupPassword").performTextInput("1234567")
        rule.onNodeWithText("다음").assertIsNotEnabled()
        rule.onNodeWithTag("backupPassword").performTextReplacement(SECRET)
        masked("backupPassword")
        tap("다음")
        rule.onNodeWithTag("backupAgain").performTextInput("1234567")
        await("앞에 적은 비밀번호와 달라요.")
        rule.onNodeWithText("다음").assertIsNotEnabled()
        rule.onNodeWithTag("backupAgain").performTextReplacement(SECRET)
        masked("backupAgain")
        tap("다음")
        tap("감지한 내역까지")
        await("이대로 백업할까요?")
        // 확인 화면에도 비밀번호는 적지 않는다.
        rule.onNodeWithText(SECRET, substring = true).assertDoesNotExist()
        tap("저장할 위치 고르기")
        val made = answer(Intent.ACTION_CREATE_DOCUMENT)
        assertEquals("LEAP-$today.leapbackup", made.getStringExtra(Intent.EXTRA_TITLE))
        await("백업 파일을 저장했어요")
        assertEquals(kept, BackupFile.open(output.toByteArray(), SECRET).ledger)

        // 다른 휴대폰에서 새로 적은 기록이 있는 상황.
        FollowUpStore.write(context, Ledger(emptyList(), listOf(Expense("melon", "멜론", 7_900, 1), Expense("wavve", "웨이브", 10_900, 1))))
        DetectionStore.update(context) { it.copy(payments = listOf(payment("b", "새봄책방", 0)), bankEvents = emptyList()) }
        rule.activityRule.scenario.recreate()
        rule.runOnUiThread { rule.activity.viewModelStore.clear() }
        rule.activityRule.scenario.recreate()
        openData()
        tap("백업에서 되살리기")
        tap("백업 파일 고르기")
        answer(Intent.ACTION_OPEN_DOCUMENT)
        await("정한 비밀번호를 입력해")
        rule.onNodeWithTag("restorePassword").performTextInput("틀린 비밀번호")
        tap("백업 열기")
        await("비밀번호가 다르거나 파일이 손상됐어요.")
        rule.onNodeWithTag("restorePassword").performTextReplacement(SECRET)
        tap("백업 열기")
        await("에 만든 백업")
        rule.onNodeWithText("구독과 고정비 1건 · 자산 1건 · 감지한 내역 2건").assertExists()
        rule.onNodeWithText("지금 저장된 기록 2건은 백업의 내용으로 바뀌어요.").assertExists()
        assertEquals(2, FollowUpStore.read(context).expenses.size)
        Reminders.configureWatch(context, WatchRules(), WatchRules(transfers = true))
        assertTrue(WatchStore.read(context).rules.active)
        tap("이 백업으로 되살리기")
        await("백업에서 되살렸어요.")
        assertFalse(WatchStore.read(context).rules.active)
        assertEquals(kept, FollowUpStore.read(context))
        val journal = DetectionStore.read(context)
        assertEquals(setOf("a", "b"), journal.payments.map { it.id }.toSet())
        assertEquals(listOf(event), journal.bankEvents)
        assertFalse(journal.enabled)
        tap("확인")
        await("오늘")
    }

    @Test fun aFailedWriteIsReportedAndAnotherFileIsRefused() {
        val resolver = shadowOf(context.contentResolver)
        // 저장 공간이 모자라 앞부분만 쓰인 파일.
        resolver.registerOutputStreamSupplier(place) { ByteArrayOutputStream() }
        resolver.registerInputStreamSupplier(place) { ByteArrayInputStream("사진 파일".encodeToByteArray()) }
        openData()
        tap("백업 파일 만들기")
        rule.onNodeWithTag("backupPassword").performTextInput(SECRET)
        tap("다음")
        rule.onNodeWithTag("backupAgain").performTextInput(SECRET)
        tap("다음")
        tap("직접 적은 기록만")
        tap("저장할 위치 고르기")
        answer(Intent.ACTION_CREATE_DOCUMENT)
        await("파일을 저장하지 못했어요. 다른 위치를 골라 주세요.")
        // 뒤로 가기는 확인 화면에서 질문을 하나씩 되짚어 데이터 관리로 돌아간다.
        repeat(4) { rule.onNodeWithContentDescription("뒤로").performClick(); rule.waitForIdle() }
        tap("백업에서 되살리기")
        tap("백업 파일 고르기")
        answer(Intent.ACTION_OPEN_DOCUMENT)
        await("LEAP 백업 파일이 아니에요.")
        assertEquals(kept, FollowUpStore.read(context))
    }

    @Test fun erasingAsksOnceAndClearsTheWholeApp() {
        val manager = shadowOf(context.getSystemService(ActivityManager::class.java))
        openData()
        tap("모든 기록 지우기")
        await("지우면 되돌릴 수 없고 앱이 바로 닫혀요.")
        tap("취소")
        assertFalse(manager.isApplicationUserDataCleared)
        tap("모든 기록 지우기")
        tap("모두 지우기")
        assertTrue(manager.isApplicationUserDataCleared)
    }

    @Test fun anUnreadableLedgerCanBeRestoredFromTheFirstScreen() {
        val bytes = BackupFile.seal(Backup(System.currentTimeMillis(), kept), SECRET)
        shadowOf(context.contentResolver).registerInputStreamSupplier(place) { ByteArrayInputStream(bytes) }
        File(context.noBackupFilesDir, "follow-ups.v1").writeBytes(ByteArray(64) { 7 })
        // 처음 안내를 보던 중에 기록을 열지 못했다.
        context.getSharedPreferences("guide", Context.MODE_PRIVATE).edit().putString("seen", "TODAY,SPACES").commit()
        rule.runOnUiThread { rule.activity.viewModelStore.clear() }
        rule.activityRule.scenario.recreate()
        await("기록을 열 수 없어요")
        tap("백업에서 되살리기")
        tap("백업 파일 고르기")
        answer(Intent.ACTION_OPEN_DOCUMENT)
        await("정한 비밀번호를 입력해")
        rule.onNodeWithTag("restorePassword").performTextInput(SECRET)
        tap("백업 열기")
        tap("이 백업으로 되살리기")
        await("백업에서 되살렸어요.")
        assertEquals(kept, FollowUpStore.read(context))
        assertEquals("되살린 기록 위에 처음 안내를 다시 띄우지 않는다", "DONE", GuideStore.saved(context))
    }
}
