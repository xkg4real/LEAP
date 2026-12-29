package io.github.xkg4real.leap.concept

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.provider.Settings
import android.util.TypedValue
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.R
import io.github.xkg4real.leap.followup.Reminders
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.time.LocalDate
import kotlin.math.abs

/** 앱을 여는 장면이 언제 얼마나 보이고, 시스템이 그린 그림에서 이어지며, 제때 끝나는지 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LaunchSceneTest {
    @get:Rule val rule = createEmptyComposeRule()

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val days get() = context.getSharedPreferences("launch", Context.MODE_PRIVATE)
    private val brand = Color(0xFF176B59)
    private lateinit var scenario: ActivityScenario<MainActivity>

    private fun choose(fresh: Boolean = true, urgent: Boolean = false, still: Boolean = false, reading: Boolean = false, last: Long = 99) =
        Opening.choose(fresh, urgent, still, reading, today = 100, last = last)

    @Test fun onlyTheFirstOpeningOfADayShowsTheWholeScene() {
        assertEquals(Opening.FULL, choose())
        assertEquals("한 번도 연 적이 없다", Opening.FULL, choose(last = -1))
        assertEquals("휴대폰의 날짜를 앞으로 돌렸다", Opening.FULL, choose(last = 101))
        assertEquals(Opening.SHORT, choose(last = 100))
        assertTrue("조금 길어졌지만 매번 기다리게 하지는 않는다", Opening.FULL.millis in 1_400..1_600 && Opening.SHORT.millis in 600..700)
    }

    @Test fun nothingPlaysWhenThePersonIsInTheMiddleOfSomethingOrAskedForStillness() {
        for (last in listOf(99L, 100L)) {
            assertNull("돌리거나 되살린 화면", choose(fresh = false, last = last))
            assertNull("알림을 눌러 연 화면", choose(urgent = true, last = last))
            assertNull("애니메이션 삭제", choose(still = true, last = last))
            assertNull("화면 낭독기", choose(reading = true, last = last))
        }
    }

    @Test fun onlyTheDayIsRemembered() {
        assertEquals(Opening.FULL, Opening.begin(context, fresh = true, urgent = false, today = 100))
        assertEquals(Opening.SHORT, Opening.begin(context, fresh = true, urgent = false, today = 100))
        assertNull(Opening.begin(context, fresh = false, urgent = false, today = 101))
        assertEquals("돌린 것은 연 것이 아니다", 100L, days.getLong("day", 0))
        assertNull(Opening.begin(context, fresh = true, urgent = true, today = 101))
        assertEquals("알림으로 열었어도 오늘 연 것이다", Opening.SHORT, Opening.begin(context, fresh = true, urgent = false, today = 101))
        assertEquals(mapOf("day" to 101L), days.all)
    }

    @Test fun thePhoneSettingsAreAsked() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        assertNull(Opening.begin(context, fresh = true, urgent = false, today = 100))
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        val access = shadowOf(context.getSystemService(AccessibilityManager::class.java))
        access.setEnabled(true)
        access.setTouchExplorationEnabled(true)
        assertNull(Opening.begin(context, fresh = true, urgent = false, today = 101))
        access.setTouchExplorationEnabled(false)
        assertEquals(Opening.SHORT, Opening.begin(context, fresh = true, urgent = false, today = 101))
    }

    /** 색과 비스듬히 잰 네모. 위쪽을 더 눕힌 만큼은 셋째 막대에만 있다. */
    private class Shape(val color: Color, val left: Float, val right: Float, val top: Float, val bottom: Float, val tuck: Float) {
        fun covers(x: Float, y: Float) = y in top..bottom && x + 17 / 36f * y in left..right
    }

    private fun shapes(opening: Opening, millis: Int, width: Float = 390f, height: Float = 844f) = buildList {
        Bands(width, height) { color, left, right, top, bottom, tuck ->
            if (bottom > top && right > left) add(Shape(color, left, right, top, bottom, tuck))
        }.draw(opening, millis)
    }

    private fun points(width: Float, height: Float) = buildList {
        for (i in 0..40) for (j in 0..80) add((i / 40f - .5f) * width to (j / 80f - .5f) * height)
    }

    @Test fun atMostEightShapesHideTheHomeUntilTheyPartAndThenLeaveNothing() {
        // 세로와 가로, 펼친 화면, 반으로 나눈 화면, 태블릿, 좁고 긴 화면.
        for ((width, height) in listOf(390f to 844f, 844f to 390f, 670f to 720f, 390f to 400f, 1_280f to 800f, 300f to 900f)) for (opening in Opening.entries) {
            val points = points(width, height)
            for (millis in 0..opening.millis) {
                val shapes = shapes(opening, millis, width, height)
                assertTrue("$opening $millis: ${shapes.size}", shapes.size <= 8)
                if (millis <= opening.parting && millis % 10 == 0 || millis == opening.parting) {
                    val open = points.filter { (x, y) -> shapes.none { it.covers(x, y) } }
                    assertTrue("$opening ${width}x$height ${millis}ms ${open.take(3)}", open.isEmpty())
                }
            }
            val left = shapes(opening, opening.millis, width, height)
            assertTrue("$opening", points.none { (x, y) -> left.any { it.covers(x, y) } })
        }
    }

    /** 카드가 움직이기 시작하는 때에 뒤의 화면이 얼마나 보이는지. */
    @Test fun aboutHalfOfTheHomeIsVisibleWhenTheCardsStart() {
        for (opening in Opening.entries) {
            val points = points(390f, 844f)
            val shapes = shapes(opening, opening.reveal)
            val open = points.count { (x, y) -> shapes.none { it.covers(x, y) } } * 100 / points.size
            assertTrue("$opening $open%", open in 35..65)
            assertTrue("$opening", opening.reveal in opening.parting + 1 until opening.millis)
        }
        assertEquals(1_170, Opening.FULL.reveal)
    }

    /** 띠에 가려진 채로 떠오르기를 마치지 않는다. 장면을 건너뛰면 바로 놓인다. */
    @Test fun cardsRiseWhereTheyCanBeSeen() {
        for (opening in Opening.entries) for (skip in listOf(false, true)) {
            val launch = Launch(opening).apply { uncovered = true }
            lateinit var entrance: Entrance
            var pressed = 0
            rule.mainClock.autoAdvance = false
            open {
                LaunchedEffect(launch) { launch.run { true } }
                CompositionLocalProvider(LocalLaunch provides launch) {
                    entrance = rememberEntrance(plain = false)
                    CompositionLocalProvider(LocalEntrance provides entrance) {
                        Column(Modifier.fillMaxSize().skipping(launch)) {
                            repeat(4) { Box(Modifier.testTag("card$it").rising().fillMaxWidth().height(80.dp).clickable { pressed++ }) }
                        }
                    }
                }
            }
            while (launch.millis < opening.parting + 20) rule.mainClock.advanceTimeByFrame()
            assertEquals("아직 가려져 있다", 0f, entrance.shown(0))
            assertEquals(24.dp, entrance.below(0))
            if (skip) {
                val card = rule.onNodeWithTag("card0")
                card.performTouchInput { down(center) }
                repeat(4) { rule.mainClock.advanceTimeByFrame() }
                assertTrue(launch.over)
                assertEquals("건너뛰면 바로 놓인다", List(4) { 0.dp }, (0..3).map(entrance::below))
                assertEquals(List(4) { 1f }, (0..3).map(entrance::shown))
                card.performTouchInput { up() }
                rule.mainClock.advanceTimeBy(500)
                assertEquals("보이지 않던 카드는 눌리지 않는다", 0, pressed)
                card.performTouchInput { click() }
                rule.mainClock.advanceTimeBy(500)
                assertEquals(1, pressed)
            } else {
                while (!launch.revealed) rule.mainClock.advanceTimeByFrame()
                assertFalse(launch.over)
                assertTrue("$opening 반쯤 보일 때 첫 카드가 아직 움직인다", entrance.below(0) > 20.dp)
                while (!launch.over) rule.mainClock.advanceTimeByFrame()
                assertTrue("$opening 띠가 다 걷힌 뒤에도 마지막 카드가 움직인다", entrance.below(3) > 0.dp)
                rule.mainClock.advanceTimeBy(500)
                assertEquals(List(4) { 0.dp }, (0..3).map(entrance::below))
            }
            scenario.close()
        }
    }

    @Test fun partingBandsAreNotWhiteSoDarkScreensDoNotFlash() {
        for (millis in Opening.FULL.parting..Opening.FULL.millis)
            assertTrue("$millis", shapes(Opening.FULL, millis).none { it.color == Color.White })
    }

    private fun launchDrawable(width: Int, height: Int) = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
        val picture = context.getDrawable(R.drawable.launch)!!
        picture.setBounds(0, 0, width, height)
        picture.draw(Canvas(it))
    }

    private fun differing(a: Bitmap, b: Bitmap): Int {
        var count = 0
        for (y in 0 until a.height) for (x in 0 until a.width) {
            val p = a.getPixel(x, y); val q = b.getPixel(x, y)
            if ((0..16 step 8).any { abs((p shr it and 255) - (q shr it and 255)) > 64 }) count++
        }
        return count
    }

    @Test fun theFirstFrameIsThePictureTheSystemWasShowing() {
        for (opening in Opening.entries) {
            open { LaunchScene(Launch(opening)) }
            val scene = rule.onRoot().captureToImage().asAndroidBitmap()
            val system = launchDrawable(scene.width, scene.height)
            val white = (0 until system.height).sumOf { y -> (0 until system.width).count { system.getPixel(it, y) == -1 } }
            assertTrue("막대가 그려졌다", white > 5_000)
            // 가장자리를 부드럽게 그리는 방법만 조금 다르다.
            assertTrue("$opening ${differing(scene, system)}", differing(scene, system) < 40)
            scenario.close()
        }
    }

    @Test fun systemPictureHasTheSameColourSizeAndMark() {
        val theme = context.resources.newTheme().apply { applyStyle(R.style.Theme_Leap, true) }
        fun value(id: Int) = TypedValue().also { assertTrue(theme.resolveAttribute(id, it, true)) }
        assertEquals(context.getColor(R.color.brand), value(android.R.attr.windowSplashScreenBackground).data)
        assertEquals(R.drawable.brand_mark, value(android.R.attr.windowSplashScreenAnimatedIcon).resourceId)
        assertEquals(R.drawable.launch, value(android.R.attr.windowBackground).resourceId)
        assertEquals(brand, Color(context.getColor(R.color.brand)))
        val info = context.packageManager.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)
        assertEquals(R.style.Theme_Leap, info.themeResource)
    }

    @Test fun lateFramesJumpAheadInsteadOfSlowingDown() = runBlocking {
        val clock = BroadcastFrameClock()
        val launch = Launch(Opening.FULL)
        var ready = false
        val job = launch(clock, CoroutineStart.UNDISPATCHED) { launch.run { ready } }
        suspend fun frame(at: Long) { clock.sendFrame(at * 1_000_000); yield() }
        frame(1_000); frame(1_016); frame(1_032)
        assertEquals("시스템의 그림이 걷히기 전에는 첫 모습 그대로다", 0, launch.millis)
        launch.uncovered = true; ready = true
        frame(1_048); frame(1_064); frame(1_080)
        assertEquals(0, launch.millis)
        frame(1_096)
        assertEquals(16, launch.millis)
        frame(1_496)
        assertEquals(416, launch.millis)
        assertFalse(launch.parted)
        frame(1_976)
        assertFalse(launch.parted)
        frame(1_992)
        assertTrue(launch.parted)
        frame(5_000)
        assertTrue(launch.over)
        yield()
        assertTrue(job.isCompleted)
    }

    @Test fun aSlowStartIsNotWaitedForLongerThanAMoment() = runBlocking {
        val clock = BroadcastFrameClock()
        val launch = Launch(Opening.SHORT)
        val job = launch(clock, CoroutineStart.UNDISPATCHED) { launch.run { false } }
        var at = 0L
        while (launch.millis == 0 && at < 2_000) { clock.sendFrame(at * 1_000_000); yield(); at += 16 }
        assertTrue("$at", at in 400..500)
        job.cancel()
    }

    private fun open(content: @Composable () -> Unit) {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { it.setContent(content = content) }
        rule.waitForIdle()
    }

    @Test fun aTapEndsTheSceneWithoutPressingWhatIsHidden() {
        val launch = Launch(Opening.FULL)
        var pressed = 0
        open {
            Box(Modifier.fillMaxSize().skipping(launch)) {
                Button({ pressed++ }) { Text("뒤의 단추") }
                LaunchScene(launch)
            }
        }
        val button = rule.onNodeWithText("뒤의 단추")
        button.performTouchInput { click() }
        rule.waitForIdle()
        assertTrue(launch.over)
        assertEquals("보이지 않던 단추는 눌리지 않는다", 0, pressed)
        button.performTouchInput { click() }
        rule.waitForIdle()
        assertEquals(1, pressed)
    }

    /** 띠가 갈라지는 동안 [x]쪽을 누르고 뗀다. 눌린 횟수를 돌려준다. */
    private fun pressWhileParting(x: Float): Int {
        val launch = Launch(Opening.FULL).apply { uncovered = true }
        var pressed = 0
        rule.mainClock.autoAdvance = false
        open {
            LaunchedEffect(launch) { launch.run { true } }
            Box(Modifier.fillMaxSize().skipping(launch)) {
                Box(Modifier.fillMaxSize().testTag("home").clickable { pressed++ })
                LaunchScene(launch)
            }
        }
        while (launch.millis < 1_080) rule.mainClock.advanceTimeByFrame()
        assertFalse(launch.over)
        val home = rule.onNodeWithTag("home")
        home.performTouchInput { down(Offset(width * x, centerY)) }
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        assertTrue("누르면 바로 끝난다", launch.over)
        home.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(500)
        return pressed.also { scenario.close() }
    }

    @Test fun whileTheBandsPartATapPressesOnlyWhatCanBeSeen() {
        assertEquals("갈라진 틈으로 보이는 것", 1, pressWhileParting(.5f))
        assertEquals("띠에 가려진 것", 0, pressWhileParting(.05f))
    }

    /** 최근 앱 목록에는 화면 대신 이 색만 보인다. 다크에서 돌아올 때 하얗게 번쩍이지 않는다. */
    @Test fun recentsShowTheColourOfTheChosenMode() {
        for (mode in listOf(DisplayMode.GLASS, DisplayMode.GRAY, DisplayMode.DARK)) {
            mode.save(context)
            rule.mainClock.autoAdvance = true
            scenario = ActivityScenario.launch(MainActivity::class.java)
            rule.waitUntil(6_000) { rule.onAllNodes(bottomTab("오늘")).fetchSemanticsNodes().isNotEmpty() }
            rule.waitForIdle()
            scenario.onActivity {
                val card = ReflectionHelpers.getField<ActivityManager.TaskDescription>(it, "mTaskDescription")
                assertEquals("$mode", (it.window.decorView.background as ColorDrawable).color, card.backgroundColor)
            }
            scenario.close()
        }
    }

    private fun corner(): Color {
        val picture = rule.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap()
        return Color(picture.getPixel(4, picture.height - 4))
    }

    /** 시계를 멈춘 채 앱을 켠다. */
    private fun start(intent: Intent = Intent(context, MainActivity::class.java)) {
        rule.mainClock.autoAdvance = false
        scenario = ActivityScenario.launch(intent)
        rule.mainClock.advanceTimeByFrame()
    }

    @Test fun theHomeIsAlreadyBehindTheSceneAndRotatingDoesNotReplayIt() {
        start()
        assertEquals(brand, corner())
        var frames = 0
        while (rule.onAllNodes(bottomTab("오늘")).fetchSemanticsNodes().isEmpty() && frames++ < 20) {
            Thread.sleep(50)
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }
        rule.onNode(bottomTab("오늘")).assertExists()
        assertEquals("뒤에 이미 놓여 있고 아직 가려져 있다", brand, corner())
        assertEquals(LocalDate.now().toEpochDay(), days.getLong("day", 0))
        rule.mainClock.advanceTimeBy(2_000)
        assertNotEquals(brand, corner())
        scenario.recreate()
        rule.mainClock.advanceTimeByFrame()
        assertNotEquals(brand, corner())
    }

    @Test fun aNotificationOpensItsScreenAtOnce() {
        start(Intent(context, MainActivity::class.java).setAction(Reminders.SHOW_ACTIVITY))
        assertNotEquals(brand, corner())
    }

    @Test fun withoutAnimationsTodayIsThereAtOnce() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        start()
        assertNotEquals(brand, corner())
    }
}
