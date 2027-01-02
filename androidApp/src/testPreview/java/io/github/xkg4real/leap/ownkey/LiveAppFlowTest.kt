package io.github.xkg4real.leap.ownkey

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.press
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.WatchStore
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.TestKeys
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 실제 과금이 발생한다. 명시적으로 켠 시험에서만 완전히 합성된 원장으로 앱의 HTTPS 경로를 사용한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = OwnKeyApplication::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveAppFlowTest {
    private val app = ApplicationProvider.getApplicationContext<OwnKeyApplication>()
    private val plan = BankPlan("synthetic-trip", BankKind.SAVINGS, "여행 적금", 500_000, 14)
    @get:Rule(order = 0) val testName = org.junit.rules.TestName()
    private val initial by lazy {
        val month = java.time.LocalDate.now().let { YearMonth.of(it.year, it.monthValue) }
        val goals = if (testName.methodName.startsWith("saving")) {
            listOf(Goal("trip", "여행", GoalKind.COMBINED, 2_400_000, month, month.plusMonths(6)))
        } else emptyList()
        Ledger(emptyList(), emptyList(), listOf(plan), goals = goals)
    }
    private val dir = File("build/live-app")
    @get:Rule(order = 1) val records = object : ExternalResource() {
        override fun before() {
            assumeTrue(System.getenv("LEAP_LIVE_UI") == "1")
            TestKeys.register()
            check(app.fake == null)
            FollowUpStore.write(app, initial)
            dir.mkdirs()
        }
        override fun after() {
            try {
                runBlocking { app.connection.disconnect() }
                WatchStore.clear(app)
                for (name in listOf("follow-ups.v1", "sent.v1", "ai-key.v1", "ai-consent.v1")) {
                    File(app.noBackupFilesDir, name).delete()
                }
            } finally { TestKeys.unregister() }
        }
    }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private fun shot(id: String) {
        rule.waitForIdle()
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$id.png").outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Test fun luna() = exercise("luna", "OPENAI_API_KEY")
    @Test fun haiku() = exercise("haiku", "ANTHROPIC_API_KEY")

    @Test fun purchaseLuna() = exercise("luna", "OPENAI_API_KEY", purchase = true)
    @Test fun purchaseHaiku() = exercise("haiku", "ANTHROPIC_API_KEY", purchase = true)

    @Test fun budgetLuna() = exercise("luna", "OPENAI_API_KEY", budget = true)
    @Test fun budgetHaiku() = exercise("haiku", "ANTHROPIC_API_KEY", budget = true)

    @Test fun savingLuna() = exercise("luna", "OPENAI_API_KEY", saving = true)
    @Test fun savingHaiku() = exercise("haiku", "ANTHROPIC_API_KEY", saving = true)

    private fun exercise(id: String, variable: String, purchase: Boolean = false, budget: Boolean = false, saving: Boolean = false) {
        val vendor = RequestSpec(app.assets.open("requests.json").bufferedReader().use { it.readText() }).models.single { it.id == id }
        val connection = app.connection
        val report = JSONObject().put("model", vendor.agents.first().name).put("scenario", if (saving) "saving" else if (budget) "budget" else if (purchase) "purchase" else "synthetic-plan")
        val output = File(dir, if (saving) "$id-saving.json" else if (budget) "$id-budget.json" else if (purchase) "$id-purchase.json" else "$id.json")
        fun stage(step: String) {
            report.put("stage", step).put("requests", connection.requests).put("unknownCost", connection.unpriced)
                .put("estimatedUsd", connection.cost)
            output.writeText(report.toString(2))
        }
        rule.waitUntil(30_000) { rule.waitForIdle(); connection.ready }
        check(!connection.keeps && app.fake == null)
        stage("connecting")
        try {
            runBlocking {
                val key = cleanKey(requireNotNull(System.getenv(variable)))
                check(keyProblem(vendor, key) == null)
                connection.connect(vendor, key)
                check(connection.agree(AiConsent(vendor.company)))
            }
            check(app.secretary != null && !connection.keeps)
            report.put("connectionCost", connection.cost).put("connectionRequests", connection.requests)
            stage("connected")
            if (purchase) {
                rule.tapTab("목표")
                rule.press("구매 시점 비교")
                for ((tag, value) in listOf("purchaseCash" to "3456789", "purchaseLiving" to "500000", "purchasePrice" to "400000")) {
                    rule.waitUntil(10_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
                    rule.onNodeWithTag(tag).performTextReplacement(value)
                    rule.waitForIdle()
                }
                rule.press("비서와 검토하기")
                rule.await("구매 검토 질문 초안")
                assertEquals(connection.requests, report.getInt("connectionRequests"))
                val start = System.nanoTime()
                rule.press("검토 질문 보내기")
                stage("requested")
                rule.waitUntil(135_000) {
                    rule.onAllNodesWithText("AI가 만든 답").fetchSemanticsNodes().isNotEmpty() ||
                        rule.onAllNodesWithText("구매 검토를 마치지 못했어요", substring = true).fetchSemanticsNodes().isNotEmpty()
                }
                report.put("uiMillis", (System.nanoTime() - start) / 1_000_000)
                stage("answered")
                check(app.fake == null && connection.requests > report.getInt("connectionRequests"))
                rule.onNodeWithText("AI가 만든 답").assertExists()
                rule.onNodeWithText("기록하기", substring = true).assertDoesNotExist()
                rule.onNodeWithText("AI가 만든 답").performScrollTo()
                shot("$id-purchase")
                assertEquals(initial, FollowUpStore.read(app))
                assertNull(shadowOf(rule.activity).nextStartedActivity)
                report.put("noLedgerChange", true).put("price", 400000)
                stage("verified")
                return
            }
            rule.tapTab("LEAP AI")
            rule.await("내 기록 · 외부 전송 켜짐")
            if (budget || saving) {
                val message = if (saving) "내 기준으로 월 생활비 최소 90만 원, 남길 돈 35만 원, 저축 상한 20만 원이야. 저축 자동 점검 입력 화면을 준비해 줘."
                    else "매달 들어오는 돈은 310만 원, 월 생활비는 95만 원이야. 지금 잔액 240만 원에 가전 구매 80만 원, 매달 추가 지출 7만 원으로 잡고 6개월 예측과 구매 점검 입력 화면을 둘 다 준비해 줘."
                rule.onNodeWithTag("assistant-input").performTextReplacement(message)
                rule.waitUntil(8_000) { rule.onAllNodes(hasContentDescription("보내기") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
                rule.onNodeWithContentDescription("보내기").performClick()
                rule.await("AI로 입력 조건 정리")
                assertEquals(connection.requests, report.getInt("connectionRequests"))
                val start = System.nanoTime()
                rule.press("조건 정리하기")
                stage("requested")
                rule.waitUntil(135_000) {
                    rule.onAllNodesWithText(if (saving) "저축 조건 검토" else "예측 조건 검토").fetchSemanticsNodes().isNotEmpty() ||
                        rule.onAllNodesWithText("입력 조건을 확인하지 못했어요").fetchSemanticsNodes().isNotEmpty()
                }
                report.put("uiMillis", (System.nanoTime() - start) / 1_000_000)
                stage("answered")
                check(app.fake == null && connection.requests > report.getInt("connectionRequests"))
                if (saving) {
                    rule.tap("저축 조건 검토")
                    rule.waitUntil(10_000) { rule.onAllNodesWithTag("watchLimit").fetchSemanticsNodes().isNotEmpty() }
                    for ((tag, value) in listOf("watchLimit" to "200000", "watchReserve" to "350000", "watchFloor" to "900000")) {
                        rule.onNodeWithTag(tag).assertTextContains(value)
                    }
                    rule.onNodeWithTag("watchFloor").performScrollTo()
                    shot("$id-saving")
                    assertFalse(WatchStore.read(app).rules.active)
                    assertEquals(initial, FollowUpStore.read(app))
                    assertNull(shadowOf(rule.activity).nextStartedActivity)
                    report.put("noLedgerChange", true).put("watchStillOff", true).put("fieldsVerified", 3)
                    stage("verified")
                    return
                }
                rule.onNodeWithText("구매 조건 검토").assertExists()
                rule.onNodeWithText("예측 조건 검토").performScrollTo()
                shot("$id-budget")
                rule.tap("예측 조건 검토")
                rule.waitUntil(10_000) { rule.onAllNodesWithTag("forecastIncome").fetchSemanticsNodes().isNotEmpty() }
                rule.onNodeWithText("6개월").assertIsSelected()
                for ((tag, value) in listOf("forecastIncome" to "3100000", "forecastLiving" to "950000", "forecastPurchase" to "800000", "forecastExtra" to "70000")) {
                    rule.onNodeWithTag(tag).assertTextContains(value)
                }
                shot("$id-forecast")
                rule.press("구매 시점 비교")
                rule.waitUntil(10_000) { rule.onAllNodesWithTag("purchaseCash").fetchSemanticsNodes().isNotEmpty() }
                for ((tag, value) in listOf("purchaseCash" to "2400000", "purchaseLiving" to "950000", "purchasePrice" to "800000", "purchaseExtra" to "70000")) {
                    rule.onNodeWithTag(tag).assertTextContains(value)
                }
                shot("$id-compare")
                assertEquals(initial, FollowUpStore.read(app))
                assertNull(shadowOf(rule.activity).nextStartedActivity)
                report.put("noLedgerChange", true).put("views", 2).put("months", 6).put("fieldsVerified", 8)
                stage("verified")
                return
            }
            val q = "LEAP에 등록한 여행 적금 일정의 금액을 50만 원에서 70만 원으로 바꾸고, 이 일정에 연결해서 다음 납입일에 한 번만 출금 내역을 확인할 점검도 함께 제안해 줘. 두 건을 한 번에 검토할게."
            rule.onNodeWithTag("assistant-input").performTextReplacement(q)
            rule.waitUntil(8_000) { rule.onAllNodes(hasContentDescription("보내기") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            val start = System.nanoTime()
            rule.onNodeWithContentDescription("보내기").performClick()
            stage("requested")
            rule.waitUntil(135_000) {
                rule.onAllNodesWithText("2건 기록하기").fetchSemanticsNodes().isNotEmpty() ||
                    rule.onAllNodesWithText("AI가 만든 답").fetchSemanticsNodes().isNotEmpty()
            }
            report.put("uiMillis", (System.nanoTime() - start) / 1_000_000)
            stage("answered")
            check(app.fake == null && connection.requests > report.getInt("connectionRequests"))
            assertEquals(initial, FollowUpStore.read(app))
            rule.onNodeWithText("2건 기록하기").performScrollTo()
            shot("$id-proposal")
            rule.tap("2건 기록하기")
            rule.await("기록했어요")
            val updated = FollowUpStore.read(app)
            assertEquals(listOf(plan.copy(amount = 700_000)), updated.bankPlans)
            val task = updated.tasks.single()
            check(!task.monthly && !task.done && task.ideaKey != null)
            assertEquals(14, java.time.LocalDate.ofEpochDay(task.dueDay).dayOfMonth)
            check(updated.copy(tasks = emptyList(), bankPlans = initial.bankPlans) == initial)
            report.put("beforeApproval", 500000).put("afterApproval", 700000)
                .put("linkedCheck", true).put("checkDay", java.time.LocalDate.ofEpochDay(task.dueDay).toString())
            stage("saved")
            rule.onNodeWithText("되돌리기").performScrollTo()
            shot("$id-saved")
            rule.tap("되돌리기")
            rule.await("되돌렸어요")
            assertEquals(initial, FollowUpStore.read(app))
            assertNull(shadowOf(rule.activity).nextStartedActivity)
            report.put("undoVerified", true)
            stage("verified")
        } catch (e: Throwable) {
            stage(report.getString("stage") + "-failed")
            if (report.has("connectionRequests")) try { shot(output.nameWithoutExtension + "-check") } catch (_: Exception) { }
            throw e
        }
    }
}
