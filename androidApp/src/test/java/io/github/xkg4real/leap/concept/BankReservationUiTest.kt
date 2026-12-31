package io.github.xkg4real.leap.concept

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.util.AtomicFile
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** 앱 실행 요청만 Robolectric에서 검사한다. 실제 서비스에 연결하지 않는다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BankReservationUiTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val today = LocalDate.now().toEpochDay()
    private val plan = BankPlan("trip", BankKind.SAVINGS, "여행 적금", 700_000, 14)
    private val original = Ledger(emptyList(), emptyList(), listOf(plan))
    private val mark = BankReservation(plan.amount, plan.reservationDates(today).first(), today)
    private val pending = original.updateReservation(plan, mark, today)

    @get:Rule(order = -1) val name = TestName()
    @get:Rule(order = 0) val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            FollowUpStore.write(app, if (name.methodName.startsWith("restored")) pending else original)
        }
        override fun after() {
            try { AtomicFile(File(app.noBackupFilesDir, "follow-ups.v1")).delete() }
            finally { TestKeys.unregister() }
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    private fun open() {
        val model = ViewModelProvider(rule.activity)[ConceptModel::class.java]
        rule.waitUntil(8_000) { rule.waitForIdle(); !model.loading && model.state.bankPlans.isNotEmpty() }
        rule.runOnIdle { ViewModelProvider(rule.activity)[Navigation::class.java].push(Page.BANK, "", null) }
        rule.waitForIdle()
    }

    private fun reveal(label: String) {
        rule.waitUntil(8_000) { rule.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("bank-feed").performScrollToNode(hasText(label))
        rule.waitForIdle()
    }

    @Test fun persistsBeforeOpeningOnlyTheChosenLauncherAndDoesNotAssumeSuccess() {
        open()
        reveal("예약 변경 준비")
        rule.press("예약 변경 준비")
        rule.onNodeWithText(fullDate(mark.firstDay)).assertExists()
        assertEquals(original, FollowUpStore.read(app))
        rule.press("KB스타뱅킹")
        reveal("은행 예약 결과 미확정")
        assertEquals(pending, FollowUpStore.read(app))
        val launch = requireNotNull(shadowOf(rule.activity).nextStartedActivity)
        assertEquals(Intent.ACTION_MAIN, launch.action)
        assertEquals(setOf(Intent.CATEGORY_LAUNCHER), launch.categories)
        assertEquals("com.kbstar.kbbank", launch.`package`)
        assertNull(launch.data)
        assertNull(launch.extras)
        assertNull(launch.clipData)
        assertNull(shadowOf(rule.activity).nextStartedActivity)
        rule.onNodeWithText("예약 변경 준비").assertDoesNotExist()
    }

    @Test fun restoredPendingRecordRequiresExplicitChecksAndNeverConfirmsAPayment() {
        rule.tapTab("목표")
        rule.press("은행 예약 확인")
        reveal("은행 예약 결과 미확정")
        rule.onNodeWithText("예약 변경 준비").assertDoesNotExist()
        rule.onNodeWithText("기존 예약 조회할 앱 선택").assertExists()
        if (System.getenv("LEAP_ACTION_SHOTS") == "1") {
            rule.onNodeWithTag("bank-feed").performScrollToIndex(0)
            rule.waitForIdle()
            val image = rule.onRoot().captureToImage().asAndroidBitmap()
            val folder = File("build/action-shots").apply { mkdirs() }
            assertTrue(File(folder, "bank-reservation.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) })
        }
        reveal("예약 조회 결과 기록")
        rule.press("예약 조회 결과 기록")
        rule.onNodeWithText("예약 일치 기록").assertIsNotEnabled()
        rule.press("나중에 확인")
        assertEquals(pending, FollowUpStore.read(app))
        rule.press("예약 조회 결과 기록")
        rule.press("예약 1건 · 700,000원")
        rule.onNodeWithText("예약 일치 기록").assertIsNotEnabled()
        rule.press("첫 적용일 · ${fullDate(mark.firstDay)}")
        rule.press("예약 일치 기록")
        reveal("은행 예약 일치 · 직접 확인")
        val saved = FollowUpStore.read(app).bankPlans.single()
        assertEquals(ReservationStatus.MATCHED, saved.reservation?.status)
        assertEquals(plan, saved.copy(reservation = null))
        assertNull(saved.checkedMonth)
        assertNull(shadowOf(rule.activity).nextStartedActivity)
    }
}
