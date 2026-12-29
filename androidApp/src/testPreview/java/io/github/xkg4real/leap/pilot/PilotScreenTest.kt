package io.github.xkg4real.leap.pilot

import android.app.Application
import android.content.Intent
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.cancel.CancelMove
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.cancel.cancelRun
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.TestKeys
import io.github.xkg4real.leap.outside.CancelPilotHost
import io.github.xkg4real.leap.outside.KeyLinks
import io.github.xkg4real.leap.outside.OwnKeyAi
import io.github.xkg4real.leap.outside.SentLog
import io.github.xkg4real.leap.ownkey.await
import io.github.xkg4real.leap.ownkey.tap
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers

/** 동의 화면을 앱의 진짜 화면 틀 안에 띄운다. 카드에서 여는 길은 대화 쪽의 시험이 본다. */
internal class PilotApplication : Application(), OwnKeyAi, CancelPilotHost {
    override val pilot by lazy { Pilot(this) }
    override val router = null
    override val sent by lazy { SentLog(this) }
    var done = 0
    @Composable override fun ConnectScreen(links: KeyLinks) = pilot.ConsentScreen { done++ }
    @Composable override fun ExamScreen() = Unit
    override fun eraseKey() = Unit
}

private fun connect(): PilotService = Robolectric.buildService(PilotService::class.java).create().get()
    .also { ReflectionHelpers.callInstanceMethod<Any>(it, "onServiceConnected") }

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = PilotApplication::class, shadows = [SystemSide::class], qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PilotConsentScreenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app = ApplicationProvider.getApplicationContext<PilotApplication>()

    @Before fun setUp() = TestKeys.register()
    @After fun tearDown() = TestKeys.unregister()

    private fun open() {
        rule.tapTab("내 정보")
        rule.tap("실제 AI 연결")
        rule.await("해지 버튼까지 대신 누를까요?")
    }
    private fun opened(): Intent? = shadowOf(app).nextStartedActivity

    @Test fun everythingAgreedToIsOnTheScreenAndOnlyTheAgreeButtonAgrees() {
        open()
        rule.onNodeWithText(PilotTerms.opening).assertExists()
        for ((title, text) in PilotTerms.facts) {
            rule.onNodeWithText(title, substring = true).assertExists()
            rule.onNodeWithText(text, substring = true).assertExists()
        }
        val (yes, no) = listOf("동의", "나중에").map { rule.onNode(hasText(it) and hasClickAction()).fetchSemanticsNode().size }
        assertEquals(yes, no)
        rule.tap("나중에")
        assertEquals(1, app.done)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertFalse(app.pilot.agreed)
        assertNull(opened())
    }

    @Test fun afterAgreeingTheSettingsAreExplainedAndTurningItOnGoesBackToTheCard() {
        open()
        rule.tap("동의")
        rule.await("휴대폰 설정에서 켜 주세요")
        assertTrue(app.pilot.agreed)
        assertEquals("동의만으로는 넘어가지 않는다", 0, app.done)
        rule.onNodeWithText("‘LEAP 해지 도우미’를 골라 켜 주세요", substring = true).assertExists()
        rule.tap("접근성 설정 열기")
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, opened()!!.action)
        // 제한된 설정에 막혔을 때의 순서. 보안 기능을 끄라고 하지 않는다.
        for (step in listOf("‘앱’을 열고 ‘LEAP 체험판’을", "오른쪽 위의 메뉴를 열고 ‘제한된 설정 허용’을", "보안 기능은 끄지 말고")) rule.onNodeWithText(step, substring = true).assertExists()
        rule.tap("LEAP 앱 정보 열기")
        opened()!!.let {
            assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, it.action)
            assertEquals("package:${app.packageName}", it.dataString)
        }
        val service = connect()
        rule.waitForIdle()
        assertTrue(app.pilot.ready)
        assertEquals(1, app.done)
        rule.tap("동의 거두기")
        rule.await("해지 버튼까지 대신 누를까요?")
        assertFalse(app.pilot.agreed || app.pilot.ready)
        assertTrue(Shadow.extract<SystemSide>(service).off)
    }

    /** 글자가 두 배여도, 휴대폰을 눕혀도 두 단추가 모두 보인다. */
    @Test @Config(fontScale = 2f) fun bothButtonsFitWithLargeText() = bothButtonsFit()
    @Test @Config(qualifiers = "+w844dp-h390dp-land") fun bothButtonsFitSideways() = bothButtonsFit()
    private fun bothButtonsFit() {
        rule.runOnUiThread { app.pilot.agree() }
        rule.tapTab("내 정보")
        rule.tap("실제 AI 연결")
        rule.await("휴대폰 설정에서 켜 주세요")
        for (label in listOf("접근성 설정 열기", "나중에")) rule.onNode(hasText(label) and hasClickAction()).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = PilotApplication::class, shadows = [SystemSide::class], qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PilotBarTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<PilotApplication>()
    private val run = cancelRun(CancelOffer("넷플릭스", "netflix", null, BillingChannel.GOOGLE_PLAY, emptyList(), null), 0)!!
    private val pressed = mutableListOf<String>()
    private lateinit var service: PilotService

    private fun bar(): PilotBar {
        app.pilot.agree()
        service = connect()
        return PilotBar(service, { pressed += "멈추기" }, { pressed += "제가" }, { pressed += "누르기" }, { pressed += "LEAP" }, { pressed += "닫기" })
    }
    private fun PilotBar.show(move: CancelMove) { rule.runOnUiThread { show(run, move) }; rule.waitForIdle() }
    private fun place(bar: PilotBar) = ReflectionHelpers.getField<WindowManager.LayoutParams>(bar, "place")
    private fun tap(label: String) { rule.onNode((hasText(label) or hasContentDescription(label)) and hasClickAction()).performClick(); rule.waitForIdle() }

    @Test fun theBarSaysWhatIsHappeningAndCanBeStoppedOrMoved() {
        val bar = bar()
        bar.show(CancelMove.Wait)
        rule.onNodeWithText("LEAP · 4단계 중 1단계").assertIsDisplayed()
        rule.onNodeWithText("목록에서 ‘넷플릭스’ 항목을 찾고 있어요").assertIsDisplayed()
        rule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)).assertExists()
        val window = place(bar)
        assertEquals(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, window.type)
        assertTrue("앞의 앱이 그대로 눌린다", window.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        assertEquals(Gravity.BOTTOM, window.gravity)
        tap("위로 옮기기")
        assertEquals(Gravity.TOP, window.gravity)
        tap("아래로 옮기기")
        assertEquals(Gravity.BOTTOM, window.gravity)
        tap("멈추기")
        assertEquals(listOf("멈추기"), pressed)

        bar.show(CancelMove.Yours("그만두는 이유는 직접 골라 주세요."))
        rule.onNodeWithText("하고 나면 이어서 할게요.").assertIsDisplayed()
        bar.show(CancelMove.SignIn)
        rule.onNodeWithText("비밀번호는 읽지 않아요", substring = true).assertIsDisplayed()
        bar.close()
    }

    @Test fun theLastButtonIsAskedWithTwoButtonsOfTheSameSize() {
        val bar = bar()
        bar.show(CancelMove.Ask(7, "정기 결제 취소"))
        rule.onNodeWithText("LEAP이 누를까요?").assertIsDisplayed()
        rule.onNodeWithText("‘정기 결제 취소’ 버튼을 누르면 바로 해지될 수 있어요.").assertIsDisplayed()
        val (yes, no) = listOf("누르기", "제가 할게요").map { rule.onNode(hasText(it) and hasClickAction()).fetchSemanticsNode().size }
        assertEquals(yes, no)
        tap("누르기")
        tap("제가 할게요")
        assertEquals(listOf("누르기", "제가"), pressed)
        bar.show(CancelMove.Stop("3분이 지나 멈췄어요."))
        rule.onNodeWithText("3분이 지나 멈췄어요.").assertIsDisplayed()
        tap("LEAP으로 가기")
        tap("닫기")
        assertEquals(listOf("누르기", "제가", "LEAP", "닫기"), pressed)
        bar.close()
    }

    /** 큰 글자와 가로 화면에서도 두 단추와 옮기기가 모두 손가락으로 눌린다. */
    @Test @Config(fontScale = 2f, qualifiers = "ko-rKR-w360dp-h640dp-xhdpi") fun largeTextFits() = everyButtonFits()
    @Test @Config(fontScale = 2f, qualifiers = "ko-rKR-w640dp-h360dp-land-xhdpi") fun largeTextFitsSideways() = everyButtonFits()
    private fun everyButtonFits() {
        val bar = bar()
        bar.show(CancelMove.Ask(7, "정기 결제 취소"))
        for (label in listOf("누르기", "제가 할게요")) rule.onNode(hasText(label) and hasClickAction()).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithContentDescription("위로 옮기기").performScrollTo().assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp)
        bar.show(CancelMove.Wait)
        rule.onNode(hasText("멈추기") and hasClickAction()).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        bar.close()
    }
}
