package io.github.xkg4real.leap.followup

import android.app.Application
import android.util.AtomicFile
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.answer
import io.github.xkg4real.leap.concept.assertRow
import io.github.xkg4real.leap.concept.fix
import io.github.xkg4real.leap.concept.save
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.date.YearMonth
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AssetUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val today = LocalDate.now()
    private val month = YearMonth.parse("$today".take(7))
    private fun ledger() = FollowUpStore.read(context)

    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            FollowUpStore.write(context, Ledger(emptyList(), emptyList(), holdings = listOf(
                Holding("old", AssetKind.SAVINGS, "청년 적금", mapOf(month.minusMonths(1) to 3_000_000L), month.minusMonths(1).atEndOfMonth().toEpochDay()),
                Holding("loan", AssetKind.LOAN, "학자금 대출", mapOf(month.minusMonths(1) to 1_000_000L), month.minusMonths(1).atEndOfMonth().toEpochDay()),
            )))
        }
        override fun after() {
            try { AtomicFile(File(context.noBackupFilesDir, "follow-ups.v1")).delete() } finally { TestKeys.unregister() }
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private fun await(matcher: SemanticsMatcher) {
        rule.waitUntil(6_000) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun tap(matcher: SemanticsMatcher) {
        await(matcher and hasClickAction())
        val node = rule.onAllNodes(matcher and hasClickAction()).onFirst()
        if (!node.isDisplayed()) node.performScrollTo()
        node.assertIsEnabled().performClick()
        rule.waitForIdle()
    }
    private fun tap(label: String) = tap(hasText(label))

    private fun openAssets() {
        rule.tapTab("공간")
        tap("자산")
        await(hasText("월별 순자산") or hasText("순자산"))
    }

    @Test fun recordingUpdatingClosingAndAskingUseTheSameNumbers() {
        openAssets()
        rule.onNodeWithContentDescription("2,000,000원").assertExists()

        tap("자산 추가")
        tap("예금")
        rule.onNodeWithTag("assetAmount").performTextInput("50000000")
        rule.onNodeWithText("5,000만 원").assertExists()
        tap("다음")
        rule.onNodeWithTag("assetName").performTextInput("110-123-456789")
        rule.onNodeWithText("다음").assertIsNotEnabled()
        rule.answer("assetName", "비상금 통장")
        rule.onNodeWithText("만기가 언제인가요?").assertExists()
        // 앞의 답을 누르면 그 질문으로 돌아간다. 현금에는 만기가 없다.
        tap(hasText("종류"))
        tap("입출금·현금")
        rule.assertRow("이름", "비상금 통장")
        rule.onNodeWithText("만기일").assertDoesNotExist()
        rule.fix("잔액", "assetAmount", "500000")
        rule.save("자산 저장")
        await(hasText("비상금 통장"))
        assertEquals(500_000L, ledger().holdings.single { it.name == "비상금 통장" }.amount)
        rule.onNodeWithContentDescription("2,500,000원").assertExists()
        // The new account is not reported as a gain.
        rule.onNodeWithText("이번 달에 처음 적은 1개는 비교에서 뺐어요.").assertExists()
        rule.onNodeWithText("자산 구성").assertExists()

        tap("청년 적금")
        rule.assertRow("잔액", "3,000,000원")
        tap("잔액")
        rule.onNodeWithTag("assetAmount").performTextReplacement("3500000")
        rule.onNodeWithText("적어 둔 금액보다 +500,000원", substring = true).assertExists()
        tap("바꾸기")
        tap("오늘 금액으로 저장")
        await(hasText("+500,000원", substring = true))
        val savings = ledger().holdings.single { it.id == "old" }
        assertEquals(mapOf(month.minusMonths(1) to 3_000_000L, month to 3_500_000L), savings.history)
        assertEquals(today.toEpochDay(), savings.checkedDay)

        val last = month.minusMonths(1)
        tap(hasContentDescription("${last.year}년 ${last.monthValue}월 2,000,000원"))
        rule.onNodeWithText("${last.monthValue}월 말").assertExists()

        tap(hasText("AI에게 묻기"))
        // 31일에는 지난달 말에 확인한 대출을 다시 살펴보라는 제안이 앞서서 첫 세 질문이 달라진다.
        tap("더 보기")
        val inGuide = hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))
        tap(hasText("내 자산 얼마야?") and inGuide)
        await(hasText("순자산 3,000,000원"))
        tap("자산 보기")
        await(hasText("월별 순자산"))

        tap("학자금 대출")
        rule.fix("남은 대출금", "assetAmount", "0")
        tap("오늘 금액으로 저장")
        await(hasText("정리한 항목"))
        tap("비상금 통장")
        tap("자산 삭제")
        tap("삭제")
        await(hasText("정리한 항목"))
        assertEquals(setOf("old", "loan"), ledger().holdings.map { it.id }.toSet())
    }
}
