package io.github.xkg4real.leap.pilot

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.concept.hands
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.TestKeys
import io.github.xkg4real.leap.outside.PilotState
import io.github.xkg4real.leap.ownkey.OwnKeyApplication
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAccessibilityNodeInfo
import org.robolectric.shadows.ShadowAccessibilityService
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.util.concurrent.TimeUnit

/** 시스템이 맡는 부분만 흉내 낸다. 서비스가 꺼 달라고 한 것과 받겠다고 한 앱을 적어 둔다. */
@Implements(AccessibilityService::class)
class SystemSide : ShadowAccessibilityService() {
    var off = false
    /** 앞 화면을 들여다본 횟수. */
    var looks = 0
    var broken = false
    private var info: AccessibilityServiceInfo? = AccessibilityServiceInfo()

    @Implementation fun disableSelf() { off = true }
    @Implementation fun getServiceInfo() = info
    @Implementation fun setServiceInfo(value: AccessibilityServiceInfo?) { info = value }
    @Implementation override fun getRootInActiveWindow(): AccessibilityNodeInfo? {
        looks++
        check(!broken)
        return super.getRootInActiveWindow()
    }
}

/** 글을 읽은 것을 세고, 휴대폰의 진짜 뷰에 붙은 이름으로만 찾아 준다. 웹 페이지의 요소는 찾아지지 않는다. */
@Implements(AccessibilityNodeInfo::class)
class Node : ShadowAccessibilityNodeInfo() {
    @RealObject private lateinit var node: AccessibilityNodeInfo
    var name: String? = null
    var reads = 0
    /** 휴대폰에서 이미 바뀐 글. 다시 읽으면 이것이 나온다. */
    var fresh: String? = null
    /** Robolectric은 부를 때마다 사본을 주어 센 것이 사라진다. */
    val inside = mutableListOf<AccessibilityNodeInfo>()

    @Implementation override fun getChildCount() = inside.size
    @Implementation override fun getChild(index: Int): AccessibilityNodeInfo = inside[index]
    @Implementation override fun getText(): CharSequence? { reads++; return super.getText() }
    @Implementation override fun refresh() = super.refresh().also { fresh?.let(node::setText) }
    @Implementation fun findAccessibilityNodeInfosByViewId(id: String): List<AccessibilityNodeInfo> =
        (if (name == id) listOf(node) else emptyList<AccessibilityNodeInfo>()) + inside.flatMap { shadow(it).findAccessibilityNodeInfosByViewId(id) }
}

private fun shadow(node: AccessibilityNodeInfo): Node = Shadow.extract(node)
private const val STORE = "com.android.vending"
private const val CHROME = "com.android.chrome"

@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = OwnKeyApplication::class, shadows = [SystemSide::class, Node::class], qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
class PilotTest {
    private val app = ApplicationProvider.getApplicationContext<OwnKeyApplication>()
    private val pilot get() = app.pilot
    private var ids = 0L
    private lateinit var controller: ServiceController<PilotService>
    private val service get() = controller.get()
    private val system: SystemSide get() = Shadow.extract(service)
    private val netflix = CancelOffer("넷플릭스", "netflix", "charge", BillingChannel.GOOGLE_PLAY, emptyList(), null)
    private val copilot = CancelOffer("GitHub Copilot", null, "charge", BillingChannel.WEB, emptyList(), null)

    private fun install(vararg packages: String) = packages.forEach { name ->
        val about = ApplicationInfo().apply { packageName = name }
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = name
            applicationInfo = about
            activities = arrayOf(ActivityInfo().apply { packageName = name; this.name = "$name.Main"; applicationInfo = about; exported = true })
        })
    }

    private fun node(text: String? = null, tap: Boolean = false, app: String = STORE, password: Boolean = false, picked: Boolean? = null, vararg inside: AccessibilityNodeInfo) = AccessibilityNodeInfo().also { node ->
        // 시스템은 화면의 요소마다 번호를 붙이고, 같은 번호면 같은 요소로 본다.
        ReflectionHelpers.callInstanceMethod<Any>(node, "setSourceNodeId", ClassParameter.from(Long::class.java, ++ids), ClassParameter.from(Int::class.java, 1))
        node.packageName = app
        node.text = text
        node.isClickable = tap
        node.isEnabled = true
        node.isVisibleToUser = true
        node.isPassword = password
        if (picked != null) { node.isCheckable = true; node.isChecked = picked }
        shadow(node).inside += inside
    }
    private fun button(text: String, app: String = STORE) = node(text, tap = true, app = app)
    private fun screen(vararg inside: AccessibilityNodeInfo, app: String = STORE) = node(app = app, inside = inside)
    private fun AccessibilityNodeInfo.taps() = shadow(this).performedActions.count { it == AccessibilityNodeInfo.ACTION_CLICK }

    private fun idle(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS)
    /** 앞 화면을 바꾸고 서비스가 한 번 볼 때까지 기다린다. */
    private fun front(root: AccessibilityNodeInfo?) { system.setRootInActiveWindow(root); look() }
    private fun look() = idle(LOOK_MILLIS + 50)

    /** 사용자가 휴대폰 설정에서 켰다. */
    private fun switchOn() {
        controller = Robolectric.buildService(PilotService::class.java).create()
        service.reading = Dispatchers.Unconfined
        ReflectionHelpers.callInstanceMethod<Any>(service, "onServiceConnected")
        idle(0)
    }
    private fun ready() {
        install(STORE, CHROME)
        pilot.agree()
        switchOn()
    }

    @Before fun setUp() = TestKeys.register()
    @After fun tearDown() = TestKeys.unregister()

    /** 동의한 뒤에야 나타나게 하면 Android가 접근성 설정의 목록을 새로 읽지 않아 켤 수 없다. 늘 나타나되 동의하기 전에는 켜자마자 꺼진다. */
    @Test fun theServiceIsAlwaysListedButTurnsItselfOffWithoutConsent() {
        val packages = app.packageManager
        fun listed() = packages.queryIntentServices(Intent(AccessibilityService.SERVICE_INTERFACE), PackageManager.GET_META_DATA).filter { it.serviceInfo.packageName == app.packageName }
        install(STORE)
        assertEquals(1, listed().size)
        assertFalse(pilot.agreed || pilot.ready)
        assertFalse(pilot.start(netflix))
        // 동의하지 않은 채로 시스템이 연결해도 쓰지 않고 끈다.
        switchOn()
        assertTrue(system.off)
        assertFalse(pilot.ready || pilot.start(netflix))

        pilot.agree()
        val info = listed().single().serviceInfo
        assertEquals("LEAP 해지 도우미", info.loadLabel(packages))
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE", info.permission)
        assertFalse(info.exported)
        assertFalse("권한을 켜기 전에는 준비된 것이 아니다", pilot.ready)
        assertTrue("다시 켜도 동의가 남는다", Pilot(app).agreed)

        switchOn()
        assertTrue(pilot.ready)
        app.eraseKey()
        assertTrue(system.off)
        assertFalse(pilot.agreed || pilot.ready)
        assertEquals(1, listed().size)
        switchOn()
        assertTrue("동의를 거두면 켜도 바로 꺼진다", system.off && !pilot.ready)
        // 동의한 글이 바뀌면 다시 묻는다.
        pilot.agree()
        app.getSharedPreferences("pilot", 0).edit().putString("agreed", "전에 동의한 글").commit()
        assertFalse(Pilot(app).agreed)
    }

    @Test fun anIdleServiceNeverLooksAtTheScreenAndTurnsItselfOff() {
        ready()
        val secret = node("잔액 1,000,000원", app = "com.kakaobank.channel")
        system.setRootInActiveWindow(screen(secret, app = "com.kakaobank.channel"))
        service.onAccessibilityEvent(null)
        idle(IDLE_MILLIS - 1)
        assertEquals(0, system.looks)
        assertEquals(0, shadow(secret).reads)
        assertFalse(system.off)
        idle(1)
        assertTrue(system.off)
        assertFalse(pilot.ready)
    }

    @Test fun oneErrandGoesToTheEndAsksOnceAndComesBack() {
        ready()
        assertEquals(6, pilot.plan(netflix)!!.size)
        assertTrue(pilot.start(netflix))
        val opened = shadowOf(app).nextStartedActivity
        assertEquals("https://play.google.com/store/account/subscriptions", opened.dataString)
        assertEquals(STORE, opened.`package`)
        assertArrayEquals("그 앱의 알림만 받는다", arrayOf(STORE), service.serviceInfo.packageNames)
        assertFalse("한 번에 하나만 한다", pilot.start(netflix))
        assertEquals("다른 구독의 카드도 하고 있는 해지가 있는 것을 안다", (pilot.state as PilotState.Running).what, pilot.hands(copilot) {}!!.doing)
        assertNull(shadowOf(app).nextStartedActivity)

        // 글은 안쪽에 있고 눌리는 것은 바깥 줄이다.
        val row = node(tap = true, inside = arrayOf(node("Netflix"), node("월 13,500원")))
        front(screen(node("정기 결제"), row))
        assertEquals(1, row.taps())
        assertTrue("읽은 것을 셀 수 있다", shadow(shadow(row).inside.first()).reads > 0)
        val cancel = button("정기 결제 취소")
        front(screen(node("넷플릭스"), cancel))
        assertEquals(1, cancel.taps())
        val reason = node("비용", tap = true, picked = false)
        val next = button("계속")
        front(screen(reason, next))
        assertEquals(PilotState.Running("그만두는 이유는 직접 골라 주세요."), pilot.state)
        assertEquals("이유는 사용자가 고른다", 0, reason.taps() + next.taps())
        reason.isChecked = true
        look()
        assertEquals(1, next.taps())
        val last = button("정기 결제 취소").apply { setBoundsInScreen(Rect(0, 2_300, 1_170, 2_450)) }
        front(screen(node("넷플릭스 정기 결제를 취소할까요?"), last))
        idle(5_000)
        assertEquals("묻기 전에는 누르지 않는다", 0, last.taps())
        assertEquals(PilotState.Running("LEAP이 누를까요?"), pilot.state)
        assertEquals("아래에 있는 버튼을 가리지 않는다", Gravity.TOP, bar.gravity)
        yes()
        look()
        assertEquals(1, last.taps())
        assertTrue("눌렀다고 끝난 것이 아니다", pilot.state is PilotState.Running)
        front(screen(node("넷플릭스"), button("정기 결제 재신청")))
        assertEquals(PilotState.Done("정기 결제 재신청"), pilot.state)
        assertTrue(system.off)
        assertFalse(pilot.ready)
        assertEquals("LEAP으로 돌아온다", MainActivity::class.java.name, shadowOf(app).nextStartedActivity.component!!.className)
        val looks = system.looks
        idle(60_000)
        assertEquals("끝난 뒤에는 보지 않는다", looks, system.looks)
        assertFalse("일감은 한 번 쓰고 버린다", pilot.start(netflix))
        pilot.clear()
        assertNull(pilot.state)
    }

    private val bar get() = ReflectionHelpers.getField<WindowManager.LayoutParams>(ReflectionHelpers.getField(service, "bar"), "place")
    /** 막대의 ‘누르기’. 화면 시험은 [PilotBarTest]에 있다. */
    private fun yes() = ReflectionHelpers.getField<() -> Unit>(ReflectionHelpers.getField(service, "bar"), "yes")()

    @Test fun otherAppsAreNotReadEvenWhileAnErrandIsRunning() {
        ready()
        pilot.start(netflix)
        val secret = node("잔액 1,000,000원", app = "com.kakaobank.channel")
        val same = button("넷플릭스", app = "com.kakaobank.channel")
        front(screen(secret, same, app = "com.kakaobank.channel"))
        idle(20_000)
        assertEquals(0, shadow(secret).reads + shadow(same).reads + same.taps())
        assertEquals(PilotState.Stopped("해지 화면이 열리지 않아 멈췄어요."), pilot.state)
        // 해지할 앱의 화면에 섞여 든 다른 앱의 부분도 읽지 않는다.
        idle(60_000)
        switchOn()
        pilot.start(netflix)
        val mixed = button("넷플릭스", app = "com.example.ad")
        front(screen(mixed))
        assertEquals(0, shadow(mixed).reads + mixed.taps())
    }

    @Test fun aPasswordOnTheScreenIsNeverReadAndNeitherIsAnythingBesideIt() {
        ready()
        pilot.start(netflix)
        val email = node("me@example.com")
        val password = node("secret", password = true)
        val same = button("넷플릭스")
        front(screen(email, same, password))
        assertEquals(PilotState.Running("로그인해 주세요"), pilot.state)
        assertEquals("아래에 올라오는 자판을 가리지 않는다", Gravity.TOP, bar.gravity)
        idle(200_000)
        assertEquals(0, shadow(email).reads + shadow(password).reads + shadow(same).reads + same.taps())
        idle(100_000)
        assertEquals(PilotState.Stopped("로그인을 5분 동안 기다리다 멈췄어요."), pilot.state)
    }

    @Test fun aWebPageIsTouchedOnlyUnderTheRealAddressBar() {
        ready()
        fun page(vararg inside: AccessibilityNodeInfo, address: String, focused: Boolean = false): AccessibilityNodeInfo {
            val bar = node(address, app = CHROME)
            shadow(bar).name = "$CHROME:id/url_bar"
            bar.isFocused = focused
            return screen(bar, *inside, app = CHROME)
        }
        pilot.start(copilot)
        assertEquals(CHROME, shadowOf(app).nextStartedActivity.`package`)
        assertArrayEquals(arrayOf(CHROME), service.serviceInfo.packageNames)
        val text = node("GitHub Copilot", app = CHROME)
        val button = button("Licensing", app = CHROME)
        front(page(text, button, address = "github.com.evil.com/settings"))
        front(page(text, button, address = "github.com", focused = true))
        // 주소창이 보이지 않으면 어느 사이트인지 모른다. 웹 페이지가 만든 같은 이름의 칸은 찾아지지 않는다.
        front(screen(node("github.com", app = CHROME).apply { viewIdResourceName = "$CHROME:id/url_bar" }, text, button, app = CHROME))
        assertEquals(0, shadow(text).reads + shadow(button).reads + button.taps())
        front(page(text, button, address = "github.com/settings/billing"))
        assertEquals(1, button.taps())
        front(page(text, button, address = "example.com"))
        idle(20_000)
        assertEquals(PilotState.Stopped("공식 사이트인지 확인하지 못해 멈췄어요."), pilot.state)
        assertEquals(1, button.taps())
    }

    @Test fun stoppingEndsAtOnceAndAReasonIsShownBeforeTurningOff() {
        ready()
        pilot.start(netflix)
        pilot.stop()
        assertEquals(PilotState.Stopped("멈추기를 눌러 멈췄어요."), pilot.state)
        assertTrue(system.off)
        assertEquals(0, system.looks)
        idle(60_000)
        assertEquals(0, system.looks)

        switchOn()
        pilot.start(netflix)
        front(screen(node("넷플릭스")))
        idle(20_000)
        assertTrue(pilot.state is PilotState.Stopped)
        assertArrayEquals("멈춘 뒤에는 그 앱의 알림도 받지 않는다", arrayOf(app.packageName), service.serviceInfo.packageNames)
        val looks = system.looks
        assertFalse(system.off)
        assertFalse("까닭을 보이는 동안에도 다시 시작하지 않는다", pilot.start(netflix))
        idle(READ_MILLIS.toLong())
        assertTrue(system.off)
        assertEquals(looks, system.looks)
        assertFalse(pilot.ready)

        // 설정에서 권한을 끄면 하던 일도 멈춘다.
        switchOn()
        pilot.start(netflix)
        controller.destroy()
        assertEquals(PilotState.Stopped("접근성 권한이 꺼져 멈췄어요."), pilot.state)
        assertFalse(pilot.ready)
    }

    @Test fun aScreenThatCannotBeReadStopsTheErrand() {
        ready()
        pilot.start(netflix)
        system.broken = true
        look()
        assertEquals(PilotState.Stopped("화면을 읽지 못해 멈췄어요."), pilot.state)
        assertTrue(system.off)
    }

    @Test fun aButtonThatIsGoneIsNotCountedAsPressed() {
        ready()
        pilot.start(netflix)
        val row = button("Netflix")
        shadow(row).setRefreshReturnValue(false)
        front(screen(row))
        assertEquals(0, row.taps())
        shadow(row).setRefreshReturnValue(true)
        look()
        assertEquals(1, row.taps())
    }

    /** 화면을 읽는 사이에 목록의 줄이나 웹의 단추가 다른 글로 바뀔 수 있다. */
    @Test fun aButtonWhoseTextChangedWhileReadingIsNotPressed() {
        ready()
        pilot.start(netflix)
        val row = button("Netflix")
        shadow(row).fresh = "디즈니+"
        front(screen(row))
        assertEquals(0, row.taps())
        val inner = node("Netflix")
        val outer = node(tap = true, inside = arrayOf(inner))
        shadow(inner).fresh = "디즈니+"
        front(screen(outer))
        assertEquals(0, outer.taps())
    }

    /** 찾는 것이 없으면 내려 보되, 사용자가 인증번호 같은 것을 적고 있으면 그 자리를 움직이지 않는다. */
    @Test fun theListIsScrolledButNotWhileTheUserIsTyping() {
        ready()
        pilot.start(netflix)
        val field = node("123", tap = true).apply { isEditable = true; isFocused = true }
        val list = node(inside = arrayOf(button("다른 앱"), field)).apply {
            addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
            setBoundsInScreen(Rect(0, 0, 1_170, 2_000))
        }
        fun scrolls() = shadow(list).performedActions.count { it == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }
        front(screen(list).apply { setBoundsInScreen(Rect(0, 0, 1_170, 2_532)) })
        idle(5_000)
        assertEquals(0, scrolls())
        field.isFocused = false
        look()
        assertEquals(1, scrolls())
        assertEquals(0, field.taps() + shadow(field).reads)
    }

    /** 막대가 바뀌기 전에 ‘누르기’를 한 번 더 눌러도 다음에 물을 것까지 허락한 것이 아니다. */
    @Test fun aSecondTapDoesNotAnswerTheNextQuestion() {
        val one = "com.google.android.apps.subscriptions.red"
        val main = ComponentName(one, "$one.Main")
        shadowOf(app.packageManager).addActivityIfNotPresent(main)
        shadowOf(app.packageManager).addIntentFilterForActivity(main, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        pilot.agree()
        switchOn()
        assertTrue(pilot.start(netflix.copy(name = "Google One", serviceId = "googleone", channel = BillingChannel.WEB)))
        assertEquals(main, shadowOf(app).nextStartedActivity.component)
        for (label in listOf("메뉴", "설정")) front(screen(button(label, app = one), app = one))
        val first = button("멤버십 취소", app = one)
        front(screen(node("Google One", app = one), first, app = one))
        assertEquals(0, first.taps())
        yes()
        look()
        assertEquals(1, first.taps())
        yes()
        val last = button("멤버십 취소", app = one)
        front(screen(node("Google One", app = one), last, app = one))
        look()
        assertEquals(0, last.taps())
        assertEquals(PilotState.Running("LEAP이 누를까요?"), pilot.state)
        yes()
        look()
        assertEquals(1, last.taps())
    }

    /** 화면 읽기로 막대를 만지면 막대가 앞 화면으로 잡힌다. 그때 글을 바꾸면 손가락 아래의 단추가 사라진다. */
    @Test fun touchingTheBarDoesNotTakeTheQuestionAway() {
        ready()
        pilot.start(netflix)
        front(screen(button("Netflix")))
        front(screen(node("넷플릭스"), button("정기 결제 취소")))
        front(screen(button("계속")))
        val last = button("정기 결제 취소")
        front(screen(node("넷플릭스"), last))
        assertEquals(PilotState.Running("LEAP이 누를까요?"), pilot.state)
        idle(30_000)
        front(screen(node("LEAP이 누를까요?", app = app.packageName), app = app.packageName))
        assertEquals(PilotState.Running("LEAP이 누를까요?"), pilot.state)
        yes()
        look()
        front(screen(node("넷플릭스"), last))
        assertEquals(1, last.taps())
    }

    @Test fun onlyInstalledAppsAndSurveyedSubscriptionsHaveAPlan() {
        assertNull("앱이 없으면 화면을 열어 주기만 한다", pilot.plan(netflix))
        install(STORE)
        assertNotNull(pilot.plan(netflix))
        assertNull(pilot.plan(copilot))
        install("com.sec.android.app.sbrowser")
        assertNotNull("Chrome이 없으면 삼성 인터넷을 쓴다", pilot.plan(copilot))
        assertNull(pilot.plan(netflix.copy(channel = null)))
        assertNull(pilot.plan(netflix.copy(channel = BillingChannel.WEB)))
        assertNull(pilot.plan(netflix.copy(name = "Google One", serviceId = "googleone", channel = BillingChannel.WEB)))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PilotManifestTest {
    @Test fun theServiceAsksForLittleAndIsNotCalledAnAccessibilityTool() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val service = context.packageManager.getServiceInfo(ComponentName(context, PilotService::class.java), PackageManager.GET_META_DATA)
        assertTrue("나중에 켜면 접근성 설정의 목록에 나타나지 않는다", service.enabled)
        val settings = java.io.File("src/preview/res/xml/pilot_service.xml").readText()
        for (extra in listOf("isAccessibilityTool", "canPerformGestures", "canTakeScreenshot", "canRequest", "typeAllMask", "flagRetrieveInteractiveWindows", "flagIncludeNotImportantViews"))
            assertFalse(extra, extra in settings)
        // 일감이 없을 때는 자기 앱의 알림만 받는다. 실제 휴대폰의 앱 이름과 같아야 한다.
        assertTrue("android:packageNames=\"${context.packageName}\"" in settings)
        assertTrue(context.packageName.endsWith(".preview"))
        val about = context.getString(io.github.xkg4real.leap.R.string.pilot_about)
        for (part in listOf("먼저 동의해야", "‘해지하기’를 누른 동안에만", "버튼 이름", "비밀번호 칸은 읽지 않아요", "저장하거나 보내지 않아요", "스스로 꺼져요")) assertTrue(part, part in about)
    }

    /** 누르는 방법과 화면의 글이 새는 길을 소스에서 막는다. */
    @Test fun theSourceOnlyClicksAndKeepsNothing() {
        val files = java.io.File("src/preview/kotlin/io/github/xkg4real/leap/pilot").listFiles()!!.toList()
        assertEquals(4, files.size)
        val service = files.single { it.name == "PilotService.kt" }.readText()
        assertEquals(setOf("ACTION_CLICK", "ACTION_SCROLL_FORWARD"), Regex("\\bACTION_\\w+").findAll(service).map { it.value }.toSet())
        for (file in files) for (word in listOf("dispatchGesture", "performGlobalAction", "takeScreenshot", "Log.", "println", "File(", "openFile", "secretary", "connection.", "AgentBook", "Https", "SentLog"))
            assertFalse("${file.name} $word", word in file.readText().substringAfter("internal "))
        assertFalse("화면의 글은 설정에 남기지 않는다", "SharedPreferences" in service)
        // 다른 앱에는 서비스도 순서를 누르는 코드도 없다.
        for (other in listOf("main", "online", "debug")) {
            assertFalse(other, "BIND_ACCESSIBILITY_SERVICE" in java.io.File("src/$other/AndroidManifest.xml").readText())
            assertTrue(other, java.io.File("src/$other/kotlin").walk().filter { it.extension == "kt" }.none { "AccessibilityService" in it.readText() })
        }
    }

    @Test fun theTermsSayWhatIsReadWhenItEndsAndWhatBanksMayDo() {
        for (part in listOf("접근성 권한", "‘해지하기’를 누른 그 구독만", "버튼과 구독의 이름, 할인 제안, 해지됐다는 글", "앱 이름만 확인", "AI가 버튼을 고르지 않아요", "외부 AI에도 보내지 않아요", "비밀번호 칸", "권한을 꺼요", "10분 동안", "은행", "거둘 수 있어요"))
            assertTrue(part, part in PilotTerms.text)
        assertFalse(PilotTerms.text.any { it in "→—" })
    }
}
