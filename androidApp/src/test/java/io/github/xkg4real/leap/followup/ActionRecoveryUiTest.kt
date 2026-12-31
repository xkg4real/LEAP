package io.github.xkg4real.leap.followup

import android.app.Application
import android.graphics.Bitmap
import android.util.AtomicFile
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.concept.ConceptModel
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.reviewKey
import io.github.xkg4real.leap.concept.tapTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ActionRecoveryUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val file get() = AtomicFile(File(context.noBackupFilesDir, "follow-ups.v1"))
    private val today = LocalDate.now()
    private val day = today.toEpochDay()
    private val nextBill = today.plusDays(3)
    private val charge = Expense("netflix", "넷플릭스", 17_000, nextBill.dayOfMonth)
    private val mark = CancelCheck(charge.id, charge.service, BillingChannel.WEB, nextBill.toEpochDay())
    private val pending = CheckTask("pending", "구독 해지 결과 확인", day, cancelCheck = mark)
    private val plan = BankPlan("saving", BankKind.SAVINGS, "여행 적금", 700_000, today.dayOfMonth)
    private val review = CheckTask("review", "입출금 일정 확인", day, ideaKey = plan.reviewKey)
    private val original = Ledger(emptyList(), listOf(charge), listOf(plan), tasks = listOf(pending, review))

    // MainActivity가 열리기 전에 이전 실행에서 남긴 두 점검을 암호화해 저장한다.
    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            FollowUpStore.write(context, original)
        }

        override fun after() {
            try { file.delete() } finally { TestKeys.unregister() }
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private fun tap(text: String) {
        val target = hasText(text) and hasClickAction()
        rule.waitUntil(10_000) { rule.onAllNodes(target).fetchSemanticsNodes().isNotEmpty() }
        val node = rule.onNode(target)
        if (!node.isDisplayed()) node.performScrollTo()
        node.assertIsEnabled().performClick()
        rule.waitForIdle()
    }

    /** 실제 기록을 불러오지 않는 이 시험의 합성 화면만 선택적으로 보관한다. */
    private fun shot(name: String) {
        if (System.getenv("LEAP_ACTION_SHOTS") != "1") return
        rule.waitForIdle()
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        val folder = File("build/action-shots").apply { mkdirs() }
        assertTrue(File(folder, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) })
    }

    private fun openTasks() {
        rule.tapTab("목표")
        tap("점검 일정")
        assertEquals(original, FollowUpStore.read(context))
        val bytes = file.readFully().decodeToString()
        assertFalse(mark.serviceId in bytes || pending.title in bytes || plan.label in bytes)
        assertNull(shadowOf(rule.activity).nextStartedActivity)
    }

    @Test fun recoveredCancellationRequiresExplicitConfirmationAndNeverReopensTheProvider() {
        openTasks()
        rule.onNodeWithText("확인한 결과를 기록해요.", substring = true).assertExists()
        shot("review")
        val confirm = "해지 신청을 확인했어요"
        tap(confirm)
        rule.waitUntil(10_000) { rule.onAllNodesWithText(confirm).fetchSemanticsNodes().isEmpty() }
        val saved = FollowUpStore.read(context)
        val record = saved.records.single()
        assertEquals(FollowUp(record.id, mark.serviceId, mark.channel, day, mark.nextBill, record.remind), record)
        assertEquals(original.copy(tasks = listOf(review), records = listOf(record)), saved)
        rule.onNodeWithText(confirm).assertDoesNotExist()
        assertNull(shadowOf(rule.activity).nextStartedActivity)
    }

    @Test fun oneTapConfirmsTodaysWithdrawalAndItsLinkedTaskWithoutStartingABankApp() {
        openTasks()
        val confirm = "${won(plan.amount)} 출금 확인 · 점검 완료"
        rule.onNode(hasText(confirm) and hasClickAction()).performScrollTo()
        tap(confirm)
        rule.waitUntil(10_000) { rule.onAllNodesWithText("지난 점검").fetchSemanticsNodes().isNotEmpty() }
        val expected = original.copy(bankPlans = listOf(plan.copy(checkedMonth = YearMonth.from(today).toString())),
            tasks = listOf(pending, review.complete(day)))
        assertEquals(expected, FollowUpStore.read(context))
        rule.onNodeWithText(confirm).assertDoesNotExist()
        assertNull(shadowOf(rule.activity).nextStartedActivity)
    }

    @Test fun encryptedWritePrecedesLaunchAndExistingTaskIsNotSubmittedTwice() {
        openTasks()
        val vm = rule.runOnIdle { ViewModelProvider(rule.activity)[ConceptModel::class.java] }
        val offer = CancelOffer(charge.name, charge.service, charge.id, BillingChannel.WEB, emptyList(), mark.nextBill)
        tap("이 점검만 지우기")
        rule.waitUntil(10_000) { rule.onAllNodesWithText("해지 신청을 확인했어요").fetchSemanticsNodes().isEmpty() }
        rule.runOnIdle {
            assertFalse(vm.saving)
            assertEquals(listOf(review), vm.state.tasks)
            assertEquals(original.withoutTask(pending.id), FollowUpStore.read(context))
        }
        var prepared: CheckTask? = null
        rule.runOnIdle { vm.prepareCancellation(offer, { task ->
            assertEquals(task, FollowUpStore.read(context).tasks.single { it.cancelCheck != null })
            prepared = task
        }, { fail(it) }) }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("해지 신청을 확인했어요").fetchSemanticsNodes().isNotEmpty() }
        val checkpoint = requireNotNull(prepared)
        assertEquals(mark, checkpoint.cancelCheck)
        val saved = FollowUpStore.read(context)
        assertEquals(listOf(review, checkpoint), saved.tasks)
        assertTrue(saved.records.isEmpty())
        var problem: String? = null
        rule.runOnIdle { vm.prepareCancellation(offer, { fail("열지 않음") }, { problem = it }) }
        assertTrue(problem.orEmpty().contains("이전 해지"))
        assertEquals(saved, FollowUpStore.read(context))
        assertNull(shadowOf(rule.activity).nextStartedActivity)
    }
}
