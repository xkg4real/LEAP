package io.github.xkg4real.leap.concept

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.util.AtomicFile
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.DetectionAccess
import io.github.xkg4real.leap.automation.BankEvent
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.DetectionState
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.TestKeys
import org.junit.Assert.*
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BankHandoffTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val source = "com.kbstar.kbbank"
    private val plan = BankPlan("trip", BankKind.SAVINGS, "여행 적금", 700_000, 14)
    private val ledger = Ledger(emptyList(), emptyList(), bankPlans = listOf(plan))

    @get:Rule(order = 0) val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            FollowUpStore.write(app, ledger)
        }
        override fun after() {
            try {
                AtomicFile(File(app.noBackupFilesDir, "follow-ups.v1")).delete()
                DetectionStore.clear(app)
            } finally {
                TestKeys.unregister()
            }
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun comparingAChangedPlanNeverConfirmsPaymentAndHiddenEvidenceDisappears() {
        val model = ViewModelProvider(rule.activity)[ConceptModel::class.java]
        rule.waitUntil(8_000) { rule.waitForIdle(); !model.loading && model.state.bankPlans == listOf(plan) }
        val notices = rule.runOnIdle {
            model.reset(Scenario.BANK)
            val savings = model.bankEvents.filter { it.kind == BankKind.SAVINGS }.sortedBy { it.day }
            model.saveBankPlan(plan.copy(day = 16, eventId = savings.first().id)) {}
            ViewModelProvider(rule.activity)[Navigation::class.java].push(Page.BANK, "", null)
            savings
        }
        rule.waitForIdle()
        val compare = hasContentDescription("여행 적금 출금 알림 대조하기")
        rule.onNodeWithTag("bank-feed").performScrollToNode(compare)
        rule.onNodeWithText("예정액보다 200,000원 적어요", substring = true).assertExists()
        rule.onNode(compare).performClick()
        rule.onNodeWithText("출금 알림만으로 납입 여부를 확인할 수 없어요.").assertExists()
        rule.runOnIdle {
            assertNull(model.state.bankPlans.single().checkedMonth)
            model.hideBank(notices.last())
        }
        rule.waitForIdle()
        rule.onNodeWithText("대조할 출금 알림이 없어요", substring = true).assertExists()
        rule.onNodeWithText("500,000원", substring = true).assertDoesNotExist()
        rule.onNodeWithText("은행 앱 선택").assertDoesNotExist()
        assertNull(shadowOf(rule.activity).nextStartedActivity)
        assertEquals(ledger, FollowUpStore.read(app))
    }

    @Test fun manualChoiceOpensOnlyTheChosenLauncherAndNeverChangesTheLedgerOrConsent() {
        val model = ViewModelProvider(rule.activity)[ConceptModel::class.java]
        rule.waitUntil(8_000) { rule.waitForIdle(); model.state.bankPlans == listOf(plan) }
        rule.runOnIdle { ViewModelProvider(rule.activity)[Navigation::class.java].push(Page.BANK, "", null) }
        rule.waitForIdle()
        val choose = hasContentDescription("여행 적금 은행 앱 선택")
        rule.onNodeWithTag("bank-feed").performScrollToNode(choose)
        rule.onNode(choose).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("매월 14일 · 예정액 700,000원").assertExists()
        rule.onNodeWithText("닫기").performClick()
        rule.waitForIdle()
        assertNull(shadowOf(rule.activity).nextStartedActivity)
        rule.onNode(choose).performClick()
        rule.waitForIdle()
        rule.onNode(hasText("KB스타뱅킹") and hasClickAction()).performClick()
        rule.waitForIdle()
        val launch = requireNotNull(shadowOf(rule.activity).nextStartedActivity)
        assertEquals(Intent.ACTION_MAIN, launch.action)
        assertEquals(setOf(Intent.CATEGORY_LAUNCHER), launch.categories)
        assertEquals(source, launch.`package`)
        assertNull(launch.data)
        assertNull(launch.clipData)
        assertNull(launch.extras)
        assertNull(shadowOf(rule.activity).nextStartedActivity)
        assertEquals(ledger, FollowUpStore.read(app))
        assertEquals(DetectionState(), DetectionStore.read(app))
    }

    @Test fun onlyAnUnambiguousSelectedVisibleOutgoingSourceCanBeSuggested() {
        val e = BankEvent("withdrawal", source, plan.kind, 500_000, 20_000, 1_728_000_000_000L, false)
        val linked = plan.copy(eventId = e.id)
        val rows = bankHistory(listOf(e), listOf(linked))
        fun suggest(p: BankPlan = linked, events: List<BankRow> = rows,
            access: DetectionAccess = DetectionAccess.READY, selected: Set<String> = setOf(source)) =
            p.bankShortcut(access, events, selected)

        assertEquals(source, suggest())
        for (state in DetectionAccess.entries.filterNot { it == DetectionAccess.READY }) assertNull(suggest(access = state))
        assertNull(suggest(plan))
        assertNull(suggest(selected = emptySet()))
        assertNull(suggest(events = rows + rows))
        assertNull(suggest(events = bankHistory(listOf(e), listOf(linked), setOf("bank:${e.id}"))))
        assertNull(suggest(events = bankHistory(listOf(e.copy(incoming = true)), listOf(linked))))
        assertNull(suggest(events = bankHistory(listOf(e.copy(kind = BankKind.CMA)), listOf(linked))))
        val unknown = e.copy(source = "other.app")
        assertNull(suggest(events = bankHistory(listOf(unknown), listOf(linked)), selected = setOf(unknown.source)))
        for (kind in BankKind.entries) {
            val candidate = linked.copy(kind = kind)
            val actual = suggest(candidate, bankHistory(listOf(e.copy(kind = kind)), listOf(candidate)))
            assertEquals(kind in setOf(BankKind.SAVINGS, BankKind.CMA, BankKind.TRANSFER), actual == source)
        }
    }

    @Test fun anUnknownOrUnavailableAppNeverOpensAFallback() {
        for (failure in listOf(ActivityNotFoundException(), SecurityException())) {
            val launches = mutableListOf<Intent>()
            val context = object : ContextWrapper(app) {
                override fun startActivity(intent: Intent) {
                    launches += intent
                    throw failure
                }
            }
            assertFalse(openBankApp(context, "other.app"))
            assertTrue(launches.isEmpty())
            assertFalse(openBankApp(context, source))
            assertEquals(source, launches.single().`package`)
        }
    }
}
