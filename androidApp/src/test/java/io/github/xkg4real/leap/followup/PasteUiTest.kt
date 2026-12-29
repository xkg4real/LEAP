package io.github.xkg4real.leap.followup

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.concept.ConceptModel
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Navigation
import io.github.xkg4real.leap.concept.Page
import io.github.xkg4real.leap.concept.assertRow
import io.github.xkg4real.leap.concept.fix
import io.github.xkg4real.leap.concept.pickDate
import io.github.xkg4real.leap.concept.pickDay
import io.github.xkg4real.leap.concept.press
import io.github.xkg4real.leap.concept.save
import io.github.xkg4real.leap.concept.saved
import io.github.xkg4real.leap.concept.uncover
import io.github.xkg4real.leap.date.fullDate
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

/** 결제 문자 한 건을 붙여 넣어 정기지출을 적는 흐름. 문구는 모두 지어냈다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PasteUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val today = LocalDate.now()
    private val paid = today.minusDays(3)
    private val stamp = "%02d/%02d 09:12".format(paid.monthValue, paid.dayOfMonth)

    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        private fun clear() = listOf("follow-ups.v1", "detection.v1").forEach { File(context.noBackupFilesDir, it).delete() }
        override fun before() {
            clear()
            TestKeys.register()
            FollowUpStore.write(context, Ledger(
                listOf(FollowUp("stop", "wavve", BillingChannel.WEB, today.toEpochDay() - 10, today.toEpochDay() + 5, false)),
                listOf(
                    Expense("netflix", "넷플릭스", 13_500, 5),
                    Expense("gym", "우리 헬스장", 60_000, 20, service = CUSTOM_SERVICE, merchant = "새봄헬스"),
                ),
            ))
        }
        override fun after() = try { clear() } finally { TestKeys.unregister() }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private val pages get() = ViewModelProvider(rule.activity)[Navigation::class.java]
    private fun ledger() = FollowUpStore.read(context)
    private fun await(matcher: SemanticsMatcher) {
        rule.waitUntil(8_000) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }
    private fun tap(label: String) {
        await(hasText(label) and hasClickAction())
        val node = rule.onAllNodes(hasText(label) and hasClickAction()).onFirst()
        if (!node.isDisplayed()) node.performScrollTo()
        rule.uncover(node)
        node.assertIsEnabled().performClick()
        rule.waitForIdle()
    }
    private fun copy(clip: ClipData) = context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)

    private fun openPaste() {
        await(hasText("정기지출 추가") and hasClickAction())
        tap("정기지출 추가")
        tap("결제 문구 붙여 넣기")
        await(hasTestTag("paste-text"))
    }
    private fun systemBack() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }
    private fun write(text: String) {
        rule.onNodeWithTag("paste-text").performTextReplacement(text)
        rule.waitForIdle()
    }

    @Test fun aCopiedMessageBecomesAnExpenseAndReturnsHome() {
        openPaste()
        copy(ClipData.newPlainText("문자", "[Web발신]\n신한카드 승인 홍*동님 9,900원 일시불 $stamp 새봄서점 누적1,234,567원"))
        tap("복사한 글 붙여 넣기")
        await(hasText("새봄서점"))
        rule.onNodeWithText("9,900원").assertExists()
        rule.onNodeWithText("매달 나가는 돈인지", substring = true).assertExists()
        // 화면을 돌려도 적어 둔 글이 남는다.
        rule.activityRule.scenario.recreate()
        rule.onNodeWithTag("paste-text").assertTextContains("새봄서점", substring = true)
        tap("이 내용으로 적기")
        // 읽은 것은 다시 묻지 않고 한 장으로 보여 준다. 저장하기 전에는 뒤로 가서 글을 고칠 수 있다.
        await(hasText("이대로 저장할까요?"))
        rule.onNodeWithText("붙여 넣은 글에서 읽은 내용이에요", substring = true).assertExists()
        rule.assertRow("금액", "9,900원")
        systemBack()
        await(hasTestTag("paste-text"))
        rule.onNodeWithTag("paste-text").assertTextContains("새봄서점", substring = true)
        tap("이 내용으로 적기")
        rule.assertRow("금액", "9,900원")
        rule.assertRow("결제일", "${paid.dayOfMonth}일")
        rule.fix("이름", "expenseName", "책 구독")
        rule.save("지출 저장")
        rule.waitUntil(8_000) { ledger().expenses.size == 3 }
        assertEquals("빈 입력 화면을 거치지 않는다", Page.HOME, pages.current.page)
        val saved = ledger().expenses.single { it.name == "책 구독" }
        assertEquals("이름을 바꾸면 글에서 읽은 가게 이름은 남기지 않는다", listOf(9_900L, paid.dayOfMonth, ""),
            listOf(saved.amount, saved.day, saved.merchant))

        // 이미 적어 둔 결제라면 두 번 적지 않게 따로 추가하는 까닭을 먼저 묻는다.
        openPaste()
        write("새봄헬스 60,000원 승인 $stamp")
        await(hasText("같은 금액으로 이미 적어 뒀어요."))
        rule.onNodeWithText("다른 계정으로 따로 내는 결제일 때만", substring = true).assertExists()
        rule.onNodeWithText("따로 추가하기").assertExists()
    }

    @Test fun aNewPriceUpdatesTheChosenItemAndKeepsItsDay() {
        openPaste()
        write("넷플릭스 17,000원 승인 $stamp")
        await(hasText("금액 고치기"))
        tap("넷플릭스")
        await(hasText("이렇게 고칠까요?"))
        rule.assertRow("금액", "17,000원")
        rule.assertRow("결제일", "5일")
        rule.save("수정 저장")
        rule.waitUntil(8_000) { ledger().expenses.first { it.id == "netflix" }.amount == 17_000L }
        assertEquals(2, ledger().expenses.size)
        rule.waitForIdle()
        assertEquals(Page.HOME, pages.current.page)
    }

    /** 주기가 바뀌면 옛 주기의 다음 결제일이 아니라 글의 날짜부터 센다. 글에 날짜가 없으면 옛 날짜로 두지 않고 묻는다. */
    @Test fun aNewCycleTakesItsDateFromTheMessage() {
        fun change(text: String) {
            openPaste()
            write(text)
            tap("새봄클래스")
        }
        await(hasText("정기지출 추가") and hasClickAction())
        val old = Expense("class", "새봄클래스", 17_000, 1, service = CUSTOM_SERVICE, every = 6, first = today.plusDays(40).withDayOfMonth(1).toEpochDay())
        val model = ViewModelProvider(rule.activity)[ConceptModel::class.java]
        rule.runOnUiThread { model.saveExpense(old) {} }
        rule.saved(model)
        change("새봄클래스 연간 이용권 170,000원 승인 $stamp")
        await(hasText("이렇게 고칠까요?"))
        rule.assertRow("한 번에 내는 금액", "170,000원")
        rule.save("수정 저장")
        rule.waitUntil(8_000) { ledger().expenses.first { it.id == "class" }.every == 12 }
        assertEquals(paid.toEpochDay(), ledger().expenses.first { it.id == "class" }.first)
        rule.waitForIdle()
        change("새봄클래스 1개월 이용권 17,000원 결제완료")
        await(hasText("매월 며칠에 나가나요?"))
        rule.pickDay(9)
        await(hasText("이렇게 고칠까요?"))
        rule.save("수정 저장")
        rule.waitUntil(8_000) { ledger().expenses.first { it.id == "class" }.every == 1 }
        assertEquals(17_000L to 9, ledger().expenses.first { it.id == "class" }.let { it.amount to it.day })
    }

    /** 광고 문구 때문에 주기를 잘못 읽었으면, 주기만 되돌려도 적어 둔 결제일이 돌아온다. */
    @Test fun goingBackToTheOldCycleBringsBackItsDay() {
        val year = fullDate(paid.toEpochDay())
        openPaste()
        write("넷플릭스 17,000원 승인 $stamp\n연간 이용권 출시")
        tap("넷플릭스")
        await(hasText("이렇게 고칠까요?"))
        rule.assertRow("결제일", year)
        rule.press("결제 주기")
        rule.press("매월")
        rule.assertRow("결제일", "5일")
        rule.press("결제 주기")
        rule.press("매년")
        rule.assertRow("결제일", year)
        rule.press("결제 주기")
        rule.press("매월")
        rule.save("수정 저장")
        rule.waitUntil(8_000) { ledger().expenses.first { it.id == "netflix" }.amount == 17_000L }
        assertEquals(Triple(5, 1, null), ledger().expenses.first { it.id == "netflix" }.run { Triple(day, every, first) })
    }

    /** 글에 날짜가 없어 직접 고른 날은 주기를 되돌려도 남고, 결제 주기를 고치다가 닫으면 날짜도 그대로다. */
    @Test fun aDateChosenByHandStaysWhenTheCycleGoesBack() {
        val chosen = today.withDayOfMonth(if (today.dayOfMonth == 20) 21 else 20)
        openPaste()
        write("넷플릭스 연간 구독 17,000원 결제완료")
        tap("넷플릭스")
        await(hasText("결제일이 언제인가요?"))
        rule.pickDate(chosen)
        await(hasText("이렇게 고칠까요?"))
        rule.assertRow("결제일", fullDate(chosen.toEpochDay()))
        rule.press("결제 주기")
        rule.press("매월")
        rule.assertRow("결제일", "${chosen.dayOfMonth}일")
        rule.save("수정 저장")
        rule.waitUntil(8_000) { ledger().expenses.first { it.id == "netflix" }.amount == 17_000L }
        assertEquals(Triple(chosen.dayOfMonth, 1, null), ledger().expenses.first { it.id == "netflix" }.run { Triple(day, every, first) })
    }

    /** 새로 적을 때도 직접 고친 날은 주기를 바꿔도 남는다. */
    @Test fun aNewItemKeepsTheDateChosenByHand() {
        val chosen = today.withDayOfMonth(if (paid.dayOfMonth == 20) 21 else 20)
        openPaste()
        write("티빙 13,900원 승인 $stamp\n연간 이용권 출시")
        tap("이 내용으로 적기")
        await(hasText("이대로 저장할까요?"))
        rule.press("결제일")
        rule.pickDate(chosen)
        rule.assertRow("결제일", fullDate(chosen.toEpochDay()))
        rule.press("결제 주기")
        rule.press("매월")
        rule.assertRow("결제일", "${chosen.dayOfMonth}일")
        rule.save("지출 저장")
        rule.waitUntil(8_000) { ledger().expenses.size == 3 }
        assertEquals(Triple(chosen.dayOfMonth, 1, null), ledger().expenses.first { it.service == "tving" }.run { Triple(day, every, first) })
    }

    /** 체험을 켜서 고른 첫 결제일은 체험을 끄면 결제일에 남지 않는다. 주기를 갔다 와도 글의 날짜 그대로다. */
    @Test fun aTrialThatWasTurnedOffLeavesTheDateAlone() {
        val trialEnd = today.plusMonths(1).withDayOfMonth(if (paid.dayOfMonth == 12) 13 else 12)
        openPaste()
        write("티빙 13,900원 승인 $stamp")
        tap("이 내용으로 적기")
        await(hasText("이대로 저장할까요?"))
        rule.press("무료 체험 중")
        rule.pickDate(trialEnd)
        rule.assertRow("첫 결제일", fullDate(trialEnd.toEpochDay()))
        rule.press("무료 체험 중")
        rule.assertRow("결제일", "${paid.dayOfMonth}일")
        rule.press("결제 주기")
        rule.press("매년")
        rule.assertRow("결제일", fullDate(paid.toEpochDay()))
        rule.press("결제 주기")
        rule.press("매월")
        rule.assertRow("결제일", "${paid.dayOfMonth}일")
        rule.press("무료 체험 중")
        rule.assertRow("첫 결제일", fullDate(trialEnd.toEpochDay()))
        rule.press("무료 체험 중")
        rule.save("지출 저장")
        rule.waitUntil(8_000) { ledger().expenses.size == 3 }
        assertEquals(listOf(paid.dayOfMonth, 1, null, false), ledger().expenses.first { it.service == "tving" }.run { listOf(day, every, first, trial) })
    }

    @Test fun aChargeAfterCancellingLeadsToItsRecordFirst() {
        openPaste()
        write("웨이브 13,900원 승인 $stamp")
        await(hasText("해지 기록이 있어요"))
        rule.onNodeWithText("해지를 신청한 뒤에 결제됐어요", substring = true).assertExists()
        rule.onNodeWithText("이 내용으로 적기").assertExists()
        tap("해지 기록 확인")
        assertEquals(Page.REVIEW to "stop", pages.current.page to pages.current.id)
        rule.runOnUiThread { pages.pop() }
        await(hasTestTag("paste-text"))
        rule.onNodeWithTag("paste-text").assertTextContains("웨이브", substring = true)
    }

    @Test fun onlyAProcessorNameAsksForTheService() {
        openPaste()
        write("APPLE.COM/BILL 14,900원 승인 $stamp")
        await(hasText("어떤 서비스인지", substring = true))
        tap("이 내용으로 적기")
        await(hasText("무엇을 내고 있나요?"))
        rule.onNodeWithText("결제 문구 붙여 넣기").assertDoesNotExist()
        rule.onNodeWithTag("service-search").performTextInput("티빙")
        rule.onNode(hasText("티빙") and hasClickAction() and !hasTestTag("service-search")).performClick()
        rule.waitForIdle()
        rule.assertRow("금액", "14,900원")
        rule.save("지출 저장")
        rule.waitUntil(8_000) { ledger().expenses.any { it.service == "tving" && it.amount == 14_900L } }
    }

    @Test fun onlyWhatTheMessageDoesNotSayIsAsked() {
        openPaste()
        write("새봄서점 9,900원 결제 완료")
        await(hasText("이 내용으로 적기"))
        tap("이 내용으로 적기")
        await(hasText("매월 며칠에 나가나요?"))
        rule.pickDay(7)
        await(hasText("이대로 저장할까요?"))
        rule.save("지출 저장")
        rule.waitUntil(8_000) { ledger().expenses.any { it.name == "새봄서점" && it.day == 7 && it.amount == 9_900L } }
        assertEquals(Page.HOME, pages.current.page)
    }

    /** 항목을 지우면 붙여 넣은 글로 돌아온다. 저장한 때와 달리 적을 것이 남아 있다. */
    @Test fun deletingTheOldItemComesBackToTheMessage() {
        openPaste()
        write("넷플릭스 17,000원 승인 $stamp")
        tap("넷플릭스")
        tap("지출 삭제")
        tap("삭제")
        rule.waitUntil(8_000) { ledger().expenses.none { it.id == "netflix" } }
        await(hasTestTag("paste-text"))
        rule.onNodeWithText("이 내용으로 적기").assertExists()
    }

    @Test fun nothingUsefulInTheClipboardKeepsWhatWasTyped() {
        await(hasText("정기지출 추가") and hasClickAction())
        tap("정기지출 추가")
        tap("티빙")
        rule.onNodeWithTag("expenseAmount").performTextInput("17000")
        systemBack()
        tap("결제 문구 붙여 넣기")
        await(hasTestTag("paste-text"))
        write("내일 저녁에 만나요")
        await(hasText("금액이 보이지 않아요", substring = true))
        for (clip in listOf(ClipData.newPlainText("", " "), ClipData.newRawUri("사진", Uri.parse("content://example.invalid/1")))) {
            copy(clip)
            tap("복사한 글 붙여 넣기")
            await(hasText("복사한 글이 없어요", substring = true))
            rule.onNodeWithTag("paste-text").assertTextContains("내일 저녁에 만나요")
        }
        tap("직접 입력하기")
        await(hasText("무엇을 내고 있나요?"))
        tap("티빙")
        rule.onNodeWithTag("expenseAmount").assertTextContains("17,000", substring = true)
        rule.runOnUiThread { pages.pop() }
        rule.waitForIdle()
        assertEquals(Page.HOME, pages.current.page)
    }

    @Test fun theExamplesNeverAskForARealMessage() {
        await(hasText("정기지출 추가") and hasClickAction())
        rule.runOnUiThread { pages.select(Page.MORE); pages.push(Page.SCENARIOS, "", null) }
        tap("일반 사용")
        tap("선택한 상황 체험하기")
        tap("둘러보기")
        await(hasText("예시", substring = true))
        rule.runOnUiThread { pages.push(Page.EXPENSE, "", null) }
        await(hasText("무엇을 내고 있나요?"))
        rule.onNodeWithText("결제 문구 붙여 넣기").assertDoesNotExist()
    }
}
