package io.github.xkg4real.leap.concept

import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.Recorded
import io.github.xkg4real.leap.assistant.UNDO_TOO_LATE
import io.github.xkg4real.leap.assistant.ui.CancelCard
import io.github.xkg4real.leap.assistant.ui.CancelFlow
import io.github.xkg4real.leap.assistant.ui.CancelHands
import io.github.xkg4real.leap.assistant.ui.CancelHost
import io.github.xkg4real.leap.assistant.ui.CancelTracking
import io.github.xkg4real.leap.followup.CancelCheck
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.cancel.CancelStage
import io.github.xkg4real.leap.cancel.CancelWay
import io.github.xkg4real.leap.date.LocalDate as Day
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.outside.CancelPilot
import io.github.xkg4real.leap.outside.PilotState
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 해지할지 묻고, 화면을 열고, 돌아오면 마쳤는지 묻고, 마쳤다고 할 때만 적는 카드. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CancelCardTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val today = LocalDate.of(2026, 12, 29).toEpochDay()
    private val due = LocalDate.of(2027, 1, 5).toEpochDay()
    private val netflix = CancelOffer("넷플릭스", "netflix", "n", null,
        listOf("금액" to "월 17,000원", "다음 결제일" to "2027년 1월 5일", "1년에 줄어드는 금액" to "204,000원"), due)

    private val opened = mutableListOf<CancelWay>()
    private val asked = mutableListOf<CancelOffer>()
    /** 기록 화면에 미리 골라 둔 날. */
    private val days = mutableListOf<Day?>()
    private var saved: ((Card, Undo) -> Unit)? = null
    private val recorded = mutableListOf<Entry>()
    private var opens = true
    private var problem: String? = null
    /** 되돌리기가 되는지. */
    private var undoes = true
    private val undo: Undo = { it(undoes) }
    private val pilot = Pilot()
    private var consents = 0
    private var shown by mutableStateOf(true)
    private var example = false
    /** 카드의 구독이 아닌 다른 해지가 돌고 있는지. */
    private var busy = false
    private val browser = Browser()
    private var tracking: CancelTracking? = null

    /** 화면의 글을 밖으로 보내며 진행하고, 마지막에 해지하지 않기로 할 수 있는 방법. */
    private class Browser {
        var on = false
        var doing by mutableStateOf<String?>(null)
        var declined by mutableStateOf(false)
        /** 해지된 화면에서 읽은 끝나는 날. */
        var end by mutableStateOf<Day?>(null)
        fun hands() = if (!on) null else CancelHands(listOf("비서가 해지하는 화면을 찾아요."), true, doing, end != null, null, { doing = "해지하고 있어요"; true }, {}, { declined = false; end = null }, {}, until = end, declined = declined)
    }

    private class Pilot : CancelPilot {
        var steps: List<String>? = null
        override var ready by mutableStateOf(true)
        override var state by mutableStateOf<PilotState?>(null)
        var starts = true
        var stops = 0
        override fun plan(offer: CancelOffer) = steps
        override fun start(offer: CancelOffer) = starts.also { if (it) state = PilotState.Running("정기 결제 목록을 찾고 있어요") }
        override fun stop() { stops++ }
        override fun clear() { state = null }
        @Composable override fun ConsentScreen(done: () -> Unit) = Unit
    }

    private fun show(offer: CancelOffer, flow: CancelFlow = CancelFlow(offer)): CancelFlow {
        val host = CancelHost({ opened += it; opens }, { about, until, done -> asked += about; days += until; saved = done }, { entries, done ->
            recorded += entries
            done(problem?.let { Recorded.Failed(it) } ?: Recorded.Done(undo))
        }, { browser.hands() ?: pilot.hands(it) { consents++ } }, example = example, busy = { busy }, tracking = tracking)
        rule.runOnUiThread {
            rule.activity.setContent {
                ConceptTheme(DisplayMode.LIGHT) {
                    Surface(Modifier.fillMaxSize(), color = backdrop) {
                        // 대화처럼 카드가 화면 아래에 붙는다.
                        if (shown) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), Arrangement.Bottom) { CancelCard(flow, today, host, enabled = true) }
                    }
                }
            }
        }
        rule.waitForIdle()
        return flow
    }

    private fun button(text: String) = rule.onNode(hasText(text) and hasClickAction())
    private fun tap(text: String) {
        // 사람이 다음 단추를 찾아 누를 만한 시간. 이보다 빠르면 두 번 누른 것으로 본다.
        rule.mainClock.advanceTimeBy(400)
        button(text).performScrollTo().assertIsEnabled().performClick()
        rule.waitForIdle()
    }
    private fun sees(text: String) = rule.onNode(hasText(text, substring = true)).assertExists()
    private fun misses(text: String) = rule.onNode(hasText(text, substring = true)).assertDoesNotExist()
    /** 다른 앱에 다녀오면 대화 화면은 새로 그려진다. */
    private fun leaveAndReturn() {
        shown = false
        rule.waitForIdle()
        shown = true
        rule.waitForIdle()
    }

    @Test fun nothingOpensUntilTheBillerAndTheButtonAreChosen() {
        val flow = show(netflix)
        sees("넷플릭스를 해지할까요?")
        for (fact in listOf("월 17,000원", "2027년 1월 5일", "204,000원")) sees(fact)
        button("해지하기").assertIsNotEnabled()
        misses("화면을 열어요")
        tap("서비스 직접 결제")
        sees("넷플릭스 멤버십 관리 화면을 열어요. 마지막 버튼은 직접 눌러 주세요.")
        misses("일시정지하면")
        tap("순서 보기")
        sees("일시정지하면")
        assertTrue(opened.isEmpty() && recorded.isEmpty())
        tap("해지하기")
        assertEquals("https://www.netflix.com/cancelplan", (opened.single() as CancelWay.Open).url)
        assertEquals(CancelStage.OPENED, flow.stage)
        sees("화면을 열었어요")
        assertTrue("화면을 연 것만으로 적지 않는다", recorded.isEmpty())
    }

    @Test fun comingBackAsksAndNotYetOpensAgain() {
        val flow = show(netflix.copy(channel = BillingChannel.GOOGLE_PLAY))
        tap("해지하기")
        leaveAndReturn()
        sees("해지를 마쳤나요?")
        tap("아직이에요")
        sees("Google Play 정기 결제 화면을 열어요")
        tap("해지하기")
        assertEquals(2, opened.size)
        leaveAndReturn()
        assertEquals(CancelStage.CHECKING, flow.stage)
        assertTrue(recorded.isEmpty())
    }

    @Test fun finishingRecordsOnceAndCanBeTakenBack() {
        show(netflix.copy(channel = BillingChannel.WEB))
        tap("해지하기")
        leaveAndReturn()
        tap("마쳤어요")
        assertEquals(listOf(Entry.Stop("netflix", BillingChannel.WEB, today, due)), recorded)
        sees("해지 기록을 남겼어요")
        sees("2027년 1월 5일")
        button("마쳤어요").assertDoesNotExist()
        tap("되돌리기")
        sees("해지를 마쳤나요?")
        undoes = false
        tap("마쳤어요")
        tap("되돌리기")
        sees(UNDO_TOO_LATE)
        button("되돌리기").assertDoesNotExist()
    }

    @Test fun anUnknownPaymentDayIsAskedOnTheRecordScreen() {
        show(netflix.copy(channel = BillingChannel.WEB, rows = emptyList(), due = null))
        tap("해지하기")
        leaveAndReturn()
        sees("다음 결제일을 물어봐요")
        tap("마쳤어요")
        assertTrue(recorded.isEmpty())
        assertEquals(BillingChannel.WEB, asked.single().channel)
        // 날짜를 적지 않고 돌아오면 아직 적은 것이 아니다.
        sees("해지를 마쳤나요?")
        rule.runOnUiThread { saved!!(Card(Entry.Stop("netflix", BillingChannel.WEB, today, due), "넷플릭스", emptyList()), undo) }
        rule.waitForIdle()
        sees("해지 기록을 남겼어요")
        button("되돌리기").assertExists()
    }

    @Test fun aSubscriptionOutsideTheCatalogLeavesATask() {
        show(CancelOffer("한빛헬스장", null, "gym", BillingChannel.WEB, listOf("금액" to "월 55,000원"), due))
        sees("해지하는 순서와 보낼 문구를 알려드려요")
        tap("해지하기")
        assertTrue("열 화면이 없으면 순서와 문구만 보여 준다", opened.isEmpty())
        sees("이 순서로 신청해 주세요")
        sees("한빛헬스장 해지를 신청합니다.")
        leaveAndReturn()
        sees("해지를 마쳤나요?")
        tap("문구 복사")
        val clip = rule.activity.getSystemService(ClipboardManager::class.java).primaryClip!!
        assertTrue(clip.getItemAt(0).text.endsWith("가입한 이메일: "))
        assertTrue(clip.description.extras.getBoolean("android.content.extra.IS_SENSITIVE"))
        tap("마쳤어요")
        assertEquals(listOf(Entry.Task(null, "한빛헬스장 결제가 멈췄는지 확인", due, monthly = false)), recorded)
        sees("확인할 일로 남겼어요")
        sees("‘한빛헬스장 지워줘’")
    }

    @Test fun failingToOpenOrSaveSaysWhyAndKeepsTheWay() {
        opens = false
        show(netflix.copy(channel = BillingChannel.WEB))
        tap("해지하기")
        sees("화면을 열 수 없어요")
        sees("www.netflix.com/cancelplan")
        sees("일시정지하면")
        problem = "같은 서비스와 결제처에 같은 날짜로 남긴 해지 기록이 있어요."
        tap("마쳤어요")
        sees(problem!!)
        button("마쳤어요").assertIsEnabled()
        show(CancelOffer("Grammarly", null, null, BillingChannel.WEB, emptyList(), null))
        tap("해지하기")
        sees("care@superhuman.com로 아래 문구를 보내 주세요")
        button("문구 복사").assertExists()
    }

    /** 급하게 두 번 누르면 두 번째는 같은 자리에 막 놓인 ‘마쳤어요’에 닿는다. */
    @Test fun aHurriedSecondTapNeverRecords() {
        val flow = show(netflix.copy(channel = BillingChannel.WEB))
        fun twice(text: String) {
            val at = button(text).performScrollTo().fetchSemanticsNode().boundsInRoot.center
            repeat(2) { rule.onRoot().performTouchInput { click(at) } }
            rule.waitForIdle()
        }
        twice("해지하기")
        assertEquals(CancelStage.OPENED, flow.stage)
        assertEquals(1, opened.size)
        assertTrue(recorded.isEmpty())
        leaveAndReturn()
        twice("아직이에요")
        assertEquals("두 번째는 ‘그대로 두기’가 아니다", CancelStage.ASKING, flow.stage)
        // 천천히 누르면 눌린다.
        tap("그대로 두기")
        assertEquals(CancelStage.KEPT, flow.stage)
    }

    @Test fun keepingEndsTheCard() {
        val flow = show(netflix)
        tap("그대로 두기")
        sees("그대로 두었어요")
        button("해지하기").assertDoesNotExist()
        assertEquals(CancelStage.KEPT, flow.stage)
        assertTrue(opened.isEmpty() && recorded.isEmpty())
    }

    /** 상태는 화면이 아니라 대화가 갖고 있어 화면을 새로 그려도 남는다. */
    @Test fun theChosenBillerOutlivesTheScreen() {
        val flow = show(netflix)
        tap("통신사·제휴사")
        show(netflix, flow)
        sees("넷플릭스 계정 화면을 열어요")
        tap("결제처 바꾸기")
        button("해지하기").assertIsNotEnabled()
        button("Apple App Store").assertExists()
    }

    @Test fun pressingForTheUserNeedsConsentAndRecordsWhatItSaw() {
        pilot.steps = listOf("‘정기 결제 취소’를 눌러요.")
        pilot.ready = false
        val flow = show(netflix.copy(channel = BillingChannel.GOOGLE_PLAY, serviceId = "youtube", name = "YouTube Premium"))
        sees("LEAP이 해지 버튼까지 눌러요. 처음에는")
        tap("순서 보기")
        sees("‘정기 결제 취소’를 눌러요.")
        tap("해지하기")
        assertEquals(1, consents)
        assertEquals(CancelStage.ASKING, flow.stage)
        pilot.ready = true
        rule.waitForIdle()
        misses("처음에는")
        tap("해지하기")
        sees("정기 결제 목록을 찾고 있어요")
        tap("멈추기")
        assertEquals(1, pilot.stops)
        assertTrue(opened.isEmpty() && recorded.isEmpty())
        pilot.state = PilotState.Done("구독이 취소되었습니다")
        rule.waitForIdle()
        assertEquals(listOf(Entry.Stop("youtube", BillingChannel.GOOGLE_PLAY, today, due)), recorded)
        assertEquals(null, pilot.state)
        sees("해지 기록을 남겼어요")
        button("되돌리기").assertExists()
    }

    @Test fun whenPressingStopsTheUserGoesOnAlone() {
        pilot.steps = listOf("‘정기 결제 취소’를 눌러요.")
        val flow = show(netflix.copy(channel = BillingChannel.APPLE))
        tap("해지하기")
        pilot.state = PilotState.Stopped("다른 화면이 나와서 멈췄어요. 남은 버튼은 직접 눌러 주세요.")
        rule.waitForIdle()
        sees("다른 화면이 나와서 멈췄어요")
        assertTrue(recorded.isEmpty())
        tap("아직이에요")
        sees("Apple 구독 관리 화면을 열어요")
        tap("해지하기")
        assertEquals(CancelStage.OPENED, flow.stage)
        assertNotNull(opened.single())
        // 멈춘 까닭을 없앤 뒤에는 다시 맡길 수 있다.
        leaveAndReturn()
        tap("아직이에요")
        tap("LEAP에 맡길게요")
        sees("LEAP이 해지 버튼까지 눌러요")
        tap("해지하기")
        assertEquals(CancelStage.PRESSING to 1, flow.stage to opened.size)
        pilot.state = null
        // 맡기고 싶지 않으면 처음부터 화면만 열 수 있다. 시작하지 못했을 때도 화면을 연다.
        show(netflix.copy(channel = BillingChannel.APPLE))
        tap("화면만 열고 직접 누를게요")
        sees("Apple 구독 관리 화면을 열어요")
        tap("결제처 바꾸기")
        tap("Apple App Store")
        sees("LEAP이 해지 버튼까지 눌러요")
        pilot.starts = false
        show(netflix.copy(channel = BillingChannel.APPLE))
        tap("해지하기")
        assertEquals(2, opened.size)
        // 해지된 것을 보았어도 다음 결제일을 모르면 물어본다.
        pilot.starts = true
        show(netflix.copy(channel = BillingChannel.APPLE, due = null))
        tap("해지하기")
        pilot.state = PilotState.Done("구독이 취소되었습니다")
        rule.waitForIdle()
        sees("해지됐다는 글을 확인했어요")
        assertTrue(recorded.isEmpty() && asked.isEmpty())
    }

    /** 마지막에 묻는 창에서 그만두면 멈춘 것이 아니라 아무것도 하지 않은 것이다. */
    @Test fun decliningAtTheLastQuestionStartsOver() {
        browser.on = true
        val flow = show(netflix.copy(channel = BillingChannel.WEB))
        tap("해지하기")
        assertEquals(CancelStage.PRESSING, flow.stage)
        rule.runOnUiThread { browser.doing = null; browser.declined = true }
        rule.waitForIdle()
        assertEquals(CancelStage.ASKING, flow.stage)
        assertEquals(null to false, flow.problem to browser.declined)
        sees("넷플릭스를 해지할까요?")
        misses("해지를 마쳤나요?")
        tap("해지하기")
        assertEquals("다시 맡길 수 있다", CancelStage.PRESSING, flow.stage)
        assertTrue(opened.isEmpty() && recorded.isEmpty())
    }

    /** 비서가 읽은 끝나는 날은 그 해지의 기록에만 미리 골라 둔다. 틀렸다고 하고 직접 한 해지나 다른 계정의 해지에는 쓰지 않는다. */
    @Test fun theEndDayBelongsToItsOwnCancellation() {
        val unknown = netflix.copy(channel = BillingChannel.WEB, rows = emptyList(), due = null)
        browser.on = true
        show(unknown)
        tap("해지하기")
        val end = Day.of(2027, 1, 21)
        rule.runOnUiThread { browser.doing = null; browser.end = end }
        rule.waitForIdle()
        tap("마쳤어요")
        assertEquals(listOf<Day?>(end), days)
        tap("아직이에요")
        tap("화면만 열고 직접 누를게요")
        tap("해지하기")
        leaveAndReturn()
        tap("마쳤어요")
        assertEquals(listOf(end, null), days)
        // 같은 서비스의 다른 계정은 카드의 구독이 똑같이 생겼다.
        browser.on = false
        show(unknown)
        tap("해지하기")
        leaveAndReturn()
        tap("마쳤어요")
        assertEquals(listOf(end, null, null), days)
    }

    /** 앞에서 맡긴 해지가 같은 앱을 누르는 동안에는 직접 하는 화면도 열지 않는다. */
    @Test fun anotherCancellationHasToEndFirst() {
        pilot.steps = listOf("‘정기 결제 취소’를 눌러요.")
        pilot.state = PilotState.Running("다른 구독을 해지하고 있어요")
        val flow = show(netflix.copy(channel = BillingChannel.GOOGLE_PLAY))
        tap("해지하기")
        sees("하고 있는 해지가 끝난 뒤에 해 주세요.")
        tap("화면만 열고 직접 누를게요")
        tap("해지하기")
        sees("하고 있는 해지가 끝난 뒤에 해 주세요.")
        assertTrue(flow.stage == CancelStage.ASKING && opened.isEmpty())
        pilot.state = null
        tap("해지하기")
        misses("하고 있는 해지가")
        assertEquals(CancelStage.OPENED to 1, flow.stage to opened.size)
        // 대신 누를 순서가 없는 구독과 비서가 맡는 구독도 마찬가지다.
        busy = true
        for (on in listOf(false, true)) {
            pilot.steps = null
            browser.on = on
            val other = show(netflix.copy(channel = BillingChannel.WEB))
            tap("해지하기")
            sees("하고 있는 해지가 끝난 뒤에 해 주세요.")
            assertEquals(CancelStage.ASKING to 1, other.stage to opened.size)
        }
    }

    @Test fun theExampleSaysWhereTheRecordStays() {
        val note = "예시 내역이라 기록은 예시에만 남아요. 실제로 해지하려면 내 기록에서 해 주세요."
        show(netflix)
        misses(note)
        example = true
        show(netflix)
        sees(note)
    }

    private val unknown = CancelOffer("별빛서재", null, "b", BillingChannel.WEB, listOf("금액" to "월 9,900원"), due)
    private fun site() = rule.onNodeWithTag("cancel-site").performScrollTo()

    /** 적지 않아도 되는 칸이다. 비운 채로 완료를 눌러도 잘못 적었다고 하지 않는다. */
    @Test fun leavingTheSiteBlankIsNotAMistake() {
        val flow = show(unknown)
        for (blank in listOf("", "  ")) {
            site().performTextReplacement(blank)
            site().performImeAction()
            misses("사이트 주소로 읽을 수 없어요")
            assertTrue(flow.stage == CancelStage.ASKING && flow.typed.isEmpty())
        }
    }

    /** 적기만 한 사이트를 버리지 않는다. 그 사이트로 무엇을 하는지 보인 뒤 한 번 더 눌러야 시작한다. */
    @Test fun aSiteThatWasTypedButNotConfirmedIsNotDropped() {
        val flow = show(unknown)
        site().performTextInput("example")
        tap("해지하기")
        sees("사이트 주소로 읽을 수 없어요")
        assertEquals(CancelStage.ASKING, flow.stage)
        site().performTextReplacement("https://www.example.com/plans")
        misses("사이트 주소로 읽을 수 없어요")
        tap("해지하기")
        sees("www.example.com 화면을 열어요")
        assertTrue(flow.stage == CancelStage.ASKING && opened.isEmpty())
        tap("해지하기")
        assertEquals("https://www.example.com/", (opened.single() as CancelWay.Open).url)
        assertEquals(CancelStage.OPENED, flow.stage)
    }

    /** 칸이 사라져도 적던 글은 남고, 사이트를 묻지 않는 결제처로 바꾸면 막지 않는다. */
    @Test fun aTypedSiteWaitsOnlyWhereItIsAsked() {
        val flow = show(unknown)
        site().performTextInput("example.com")
        tap("결제처 바꾸기")
        tap("서비스 직접 결제")
        site().assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("example.com")))
        tap("결제처 바꾸기")
        tap("Google Play")
        tap("해지하기")
        assertEquals(CancelStage.OPENED to 1, flow.stage to opened.size)
    }

    private fun assertTwins() {
        val (go, stay) = listOf("해지하기", "그대로 두기").map { button(it).fetchSemanticsNode().size }
        assertEquals(go, stay)
        assertTrue(go.height >= 48 * rule.density.density)
    }

    @Test fun theTwoButtonsAreTheSameSize() {
        show(netflix.copy(channel = BillingChannel.WEB))
        assertTwins()
        val (go, stay) = listOf("해지하기", "그대로 두기").map { button(it).fetchSemanticsNode().boundsInRoot }
        assertEquals(go.top, stay.top)
    }

    @Test @Config(fontScale = 2f) fun nothingIsCutWhenLettersAreTwiceAsLarge() {
        val flow = show(netflix)
        val width = rule.onRoot().fetchSemanticsNode().boundsInRoot.width
        fun whole() {
            for (node in rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()) {
                val found = mutableListOf<TextLayoutResult>()
                node.config[SemanticsActions.GetTextLayoutResult].action!!(found)
                val text = found.single()
                assertFalse(text.layoutInput.text.text, text.didOverflowHeight || (0 until text.lineCount).any { text.getLineRight(it) > text.size.width })
                assertTrue(node.boundsInRoot.left >= 0 && node.boundsInRoot.right <= width)
            }
        }
        whole()
        for (label in listOf("서비스 직접 결제", "Apple App Store", "통신사·제휴사", "잘 모르겠어요")) 
            assertTrue(label, button(label).performScrollTo().fetchSemanticsNode().touchBoundsInRoot.height >= 48 * rule.density.density)
        tap("서비스 직접 결제")
        tap("순서 보기")
        whole()
        assertTwins()
        tap("해지하기")
        assertEquals(CancelStage.OPENED, flow.stage)
        whole()
        for (label in listOf("마쳤어요", "아직이에요")) button(label).assertHeightIsAtLeast(48.dp)
    }

    @Test fun onlyFixedAddressesAndAWrittenMailAreOpened() {
        val app = shadowOf(RuntimeEnvironment.getApplication())
        val page = CancelWay.Open("https://www.disneyplus.com/account/cancel-subscription", "디즈니+ 해지 화면 열기", emptyList())
        assertTrue(rule.activity.openCancel(page))
        app.nextStartedActivity.let { assertEquals(Intent.ACTION_VIEW to page.url, it.action to it.dataString) }
        val mail = CancelWay.Mail("care@superhuman.com", "Cancel my Grammarly subscription", "Hello & bye?\nAccount email: ", emptyList())
        assertTrue(rule.activity.openCancel(mail))
        app.nextStartedActivity.let { intent ->
            assertEquals(Intent.ACTION_SENDTO, intent.action)
            assertEquals("mailto", intent.data!!.scheme)
            assertEquals("mailto:care@superhuman.com?subject=Cancel%20my%20Grammarly%20subscription&body=Hello%20%26%20bye%3F%0AAccount%20email%3A%20", intent.dataString)
        }
        assertFalse(rule.activity.openCancel(CancelWay.Guide("문구", emptyList())))
        app.checkActivities(true)
        assertFalse(rule.activity.openCancel(page))
        assertFalse(rule.activity.openCancel(mail))
    }

    @Test fun trackedLaunchWaitsForStorageAndReturningDoesNotCompleteIt() {
        val marker = CheckTask("ticket", "구독 해지 결과 확인", today,
            cancelCheck = CancelCheck("n", "netflix", BillingChannel.WEB, due))
        lateinit var ready: (CheckTask?) -> Unit
        var resolved = 0
        var prepared = 0
        tracking = CancelTracking({ _, next, _ -> prepared++; ready = next }, { task, done ->
            assertEquals(marker, task)
            resolved++
            done(Recorded.Done(undo))
        }, { error("완료한 해지의 표식을 따로 지우지 않는다") })
        val flow = show(netflix.copy(channel = BillingChannel.WEB))
        tap("해지하기")
        assertEquals(CancelStage.SAVING, flow.stage)
        assertTrue(opened.isEmpty())
        rule.runOnUiThread { ready(marker); ready(marker) }
        rule.waitForIdle()
        assertEquals(1, prepared)
        assertEquals(1, opened.size)
        leaveAndReturn()
        assertEquals(0, resolved)
        sees("점검 일정에서 확인")
        tap("마쳤어요")
        assertEquals(1, resolved)
        assertTrue(recorded.isEmpty())
        assertEquals(CancelStage.RECORDED, flow.stage)
    }

    @Test fun failedCheckpointNeverOpensAnExternalScreen() {
        tracking = CancelTracking({ _, _, fail -> fail("중복 요청을 확인해 주세요.") },
            { _, _ -> error("기록 금지") }, { error("지우기 금지") })
        val flow = show(netflix.copy(channel = BillingChannel.WEB))
        tap("해지하기")
        sees("중복 요청을 확인해 주세요.")
        assertEquals(CancelStage.ASKING, flow.stage)
        assertTrue(opened.isEmpty())
    }

    @Test fun explicitlyNotSubmittedReleasesOnlyTheCheck() {
        val marker = CheckTask("ticket", "구독 해지 결과 확인", today,
            cancelCheck = CancelCheck("n", "netflix", BillingChannel.WEB, due))
        val removed = mutableListOf<CheckTask>()
        tracking = CancelTracking({ _, next, _ -> next(marker) },
            { _, _ -> error("기록 금지") }, { removed += it })
        val flow = show(netflix.copy(channel = BillingChannel.WEB))
        tap("해지하기")
        leaveAndReturn()
        assertTrue(removed.isEmpty())
        tap("신청 안 했어요")
        assertEquals(listOf(marker), removed)
        assertTrue(recorded.isEmpty())
        assertEquals(CancelStage.ASKING, flow.stage)
    }
}
