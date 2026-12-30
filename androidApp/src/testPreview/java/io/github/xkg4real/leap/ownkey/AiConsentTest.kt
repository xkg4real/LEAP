package io.github.xkg4real.leap.ownkey

import android.app.Application
import android.os.Looper
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.browser.BrowserTerms
import io.github.xkg4real.leap.followup.TestKeys
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.secretary.DAILY
import io.github.xkg4real.leap.secretary.LAPSED
import io.github.xkg4real.leap.secretary.SHOPS
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.TimeUnit

private val files = listOf("ai-consent.v1", "ai-key.v1", "sent.v1")
internal const val ADULT = "만 19세 이상이에요"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AiConsentTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val file = File(context.noBackupFilesDir, "ai-consent.v1")
    private val luna = spec.models[0]
    private val haiku = spec.models[1]

    @Before fun setUp() = TestKeys.register()
    @After fun tearDown() {
        TestKeys.unregister()
        for (name in files) File(context.noBackupFilesDir, name).deleteRecursively()
    }

    private suspend fun connected(model: VendorModel = luna) = connection(Vendor()).also { it.restore(); it.connect(model, KEYS.getValue(model.id)) }

    @Test fun connectingAsksAndOnlyAgreeingOpensTheWay() = runBlocking {
        val connection = connected()
        val asked = connection.asking!!
        assertFalse("선택 항목은 꺼진 채로 묻는다", asked.shops || asked.daily || asked.careful)
        assertNull(connection.line)
        assertFalse(file.exists())
        assertTrue(connection.agree(asked.copy(at = 7)))
        assertNull(connection.asking)
        assertFalse(connection.line!!.share.shops)
        assertFalse("보내는" in file.readBytes().decodeToString())
        assertEquals(asked.copy(at = 7), KeptConsent(context).read())
        assertTrue(connection.agree(connection.agreed!!.copy(shops = true)))
        assertTrue(connection.line!!.share.shops)
        connection.withdraw()
        assertTrue(connection.line == null && connection.agreed == null && !file.exists())
        assertNotNull("동의를 거둬도 연결은 남는다", connection.router)
    }

    @Test fun theSameCompanyIsNotAskedAgainAndAnotherOneIs() = runBlocking {
        connected().let { it.agree(it.asking!!) }
        connected().let {
            assertNull(it.asking)
            assertNotNull(it.line)
        }
        connected(haiku).let {
            assertTrue(it.line == null && it.agreed == null)
            assertEquals("Anthropic", it.asking!!.company)
        }
        assertFalse("다른 회사에 한 동의는 남기지 않는다", file.exists())
        connected().let {
            assertNotNull(it.asking)
            it.agree(it.asking!!)
            it.disconnect()
        }
        assertFalse("연결을 끊으면 동의도 지운다", file.exists())
    }

    /** 누르자마자 화면을 떠나면 하던 일이 취소된다. 그래도 키와 동의가 휴대폰에 남으면 안 된다. */
    @Test fun leavingWhileDisconnectingStillErasesTheKeyAndTheConsent() = runBlocking {
        val connection = connected()
        connection.agree(connection.asking!!.copy(daily = true))
        val key = File(context.noBackupFilesDir, "ai-key.v1")
        assertTrue(key.exists() && file.exists())
        launch(start = CoroutineStart.UNDISPATCHED) { connection.disconnect() }.cancelAndJoin()
        assertFalse(file.exists())
        assertFalse(key.exists())
        assertNull(connection(Vendor()).also { it.restore() }.model)
    }

    @Test fun changedWordsOrAnUnreadableFileMeanNoConsent() = runBlocking {
        val consent = KeptConsent(context)
        val now = AiConsent("OpenAI")
        consent.write(now.copy(text = now.text.replace("30일", "10일")))
        assertNull(consent.read())
        // 키를 보관한 사람은 연결된 채로 비서만 꺼진다. 앱을 다시 켜도 까닭을 알리고, 글이 되돌아가도 되살아나지 않는다.
        repeat(2) { connection(Vendor()).also { it.restore() }.let { assertTrue(it.lapsed && it.agreed == null) } }
        io.github.xkg4real.leap.secretary.KeptConsent(context) { now.text.replace("30일", "10일") }.let { assertNull(it.read()) }
        connection(Vendor()).also { it.restore(); it.withdraw() }.let { assertFalse(it.lapsed) }
        connection(Vendor()).also { it.restore() }.let { assertFalse("거둔 사람에게는 알리지 않는다", it.lapsed) }
        connected().let { assertTrue(it.line == null && it.asking?.text == now.text) }
        consent.write(now)
        file.writeText("읽을 수 없는 파일")
        connected().let {
            assertTrue(it.line == null && it.asking != null)
            assertTrue("열 수 없는 파일이 있어도 다시 동의할 수 있다", it.agree(it.asking!!))
        }
        // 저장하지 못하면 켜지지 않는다.
        file.delete()
        File(file, "inside").apply { parentFile!!.mkdirs() }.writeText("x")
        connected().let {
            assertFalse(it.agree(it.asking!!))
            assertTrue(it.line == null && it.agreed == null && it.asking != null)
        }
    }

    @Test fun lookingEveryDayNeedsTheKeptKey() = runBlocking {
        val connection = connected()
        assertFalse(connection.keeps)
        connection.agree(connection.asking!!.copy(daily = true))
        assertTrue(connection.keeps && connection.agreed!!.daily)
        // 앱을 다시 켜도 키와 동의가 함께 돌아온다.
        val again = connection(Vendor()).also { it.restore() }
        assertTrue(again.line != null && again.agreed!!.daily)
        assertTrue(again.setKeeps(false))
        assertTrue("보관만 끄면 비서는 남는다", again.line != null && !again.agreed!!.daily)
        assertFalse(KeptConsent(context).read()!!.daily)
        // 키를 보관하지 못하면 이것만 켜지 않는다.
        File(context.noBackupFilesDir, "ai-key.v1/inside").apply { parentFile!!.mkdirs() }.writeText("x")
        assertTrue(again.agree(again.agreed!!.copy(daily = true)))
        assertTrue(again.line != null && !again.agreed!!.daily && !again.keeps)
    }

    @Test fun bothVendorsDescribeDeviceAnswersAndManualChecks() {
        for (name in listOf("OpenAI", "Anthropic")) {
            val terms = ConsentTerms(name)
            for (part in listOf("앱이 답한 질문", "앱의 답 본문", "“응”", "이번 달에 직접 확인")) assertTrue(part, part in terms.text)
            assertFalse("일정이 확인됐는지" in terms.change.second)
        }
    }

    @Test fun theTermsSayWhatTheLawAsksForEachCompany() {
        for ((company, contact, kept) in listOf(Triple("OpenAI", "privacy@openai.com", "30일까지"), Triple("Anthropic", "privacy@anthropic.com", "2년까지"))) {
            val terms = ConsentTerms(company)
            val titles = terms.facts.map { it.first }
            for (part in listOf("달라지는 점", "보내는 것", "보내지 않는 것", "받는 곳", "때와 방법", "목적", "보관 기간", "동의하지 않아도", "요금", "AI가 답을 만들어요"))
                assertTrue(part, titles.any { part in it })
            for (part in listOf(company, "미국", contact, kept, "비서 동의 거두기", "여러 번", "틀릴 수 있어요", "엄마 용돈", "병원처럼", "묻지 않아도")) assertTrue(part, part in terms.text)
            for (part in listOf("여섯 마디, 곧 주고받은 세 번까지", "넷플릭스처럼 누구나 아는 구독의 이름과 줄여 적은", "질문에 적은 가게 이름도 번호로 바꿔 보내요",
                "알림에서 찾은 것이라도 확인해서 정기지출, 입출금 일정이나 할 일로 저장했으면 내 기록이라 이름, 금액, 날짜를 보내요.")) assertTrue(part, part in terms.text)
            assertFalse(terms.text.any { it in "→—" })
            // 미국에서만 처리하게 하면 이용자의 요금이 오른다. 해지를 맡기는 동의에도 적는다.
            for (told in listOf(terms.rest, BrowserTerms(company).rest)) assertEquals(company == "Anthropic", "미국에서만 처리하게 해서 요금이 10% 더 들어요." in told.toMap().getValue("요금은 본인 키로 나가요"))
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = OwnKeyApplication::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AiConsentScreenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<OwnKeyApplication>()
    private val connection get() = app.connection

    @Before fun setUp() {
        TestKeys.register()
        app.fake = https(Vendor())
    }
    @After fun tearDown() {
        TestKeys.unregister()
        for (name in files) File(app.noBackupFilesDir, name).delete()
    }

    private fun switch(title: String) = rule.onNode(hasText(title) and isToggleable()).performScrollTo()
    private fun agree(button: String = "동의하고 바꾸기") {
        if (button == "동의하고 비서 켜기") switch(ADULT).assertIsOff().performClick()
        rule.tap(button)
        rule.waitUntil(6_000) { connection.asking == null }
        rule.waitForIdle()
    }

    @Test fun afterConnectingTheTermsAreShownWithBothChoicesAtTheSameSize() {
        rule.enterKey(KEYS.getValue("haiku"), "Claude Haiku 5.5")
        rule.await("내 돈을 챙기는 비서를 켤까요?")
        val terms = ConsentTerms("Anthropic")
        // 저장하는 글은 화면에 보인 글과 같다.
        for ((title, text) in terms.facts) {
            rule.onNodeWithText(title, substring = true).assertExists()
            rule.onNodeWithText(text, substring = true).assertExists()
        }
        for (extra in terms.extras) for (part in listOf(extra.title, extra.gain, extra.sends, extra.caution)) rule.onNode(hasText(part) and isToggleable()).assertExists()
        rule.onNodeWithText(terms.opening).assertExists()
        switch(SHOPS).assertIsOff()
        switch(DAILY).assertIsOff()
        switch(ADULT).assertIsOff()
        rule.onNode(hasText("동의하고 비서 켜기") and hasClickAction()).assertIsNotEnabled()
        rule.onNode(hasText(terms.adult.second) and isToggleable()).assertExists()
        assertTrue("${terms.adult.first}: ${terms.adult.second}" in terms.text)
        val (yes, no) = listOf("동의하고 비서 켜기", "동의하지 않기").map { rule.onNode(hasText(it) and hasClickAction()).fetchSemanticsNode().size }
        assertEquals(yes, no)
        rule.tap("동의하지 않기")
        rule.await("Claude Haiku 5.5 연결됨")
        rule.onNodeWithText("한 문장씩, 가려서 보내요").assertExists()
        rule.onNodeWithText("보내기를 누르지 않으면 나가지 않아요.", substring = true).assertExists()
        assertNull(app.secretary)
        assertFalse(File(app.noBackupFilesDir, "ai-consent.v1").exists())
        // 뒤로 가도 동의한 것이 아니다.
        rule.tap("비서 켜기")
        rule.await("내 돈을 챙기는 비서를 켤까요?")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.await("Claude Haiku 5.5 연결됨")
        assertNull(app.secretary)
    }

    @Test fun theConnectedScreenSaysWhatTheSecretarySendsAndNarrowsAtOnceButAsksBeforeWidening() {
        rule.enterKey(KEYS.getValue("haiku"), "Claude Haiku 5.5")
        rule.await("내 돈을 챙기는 비서를 켤까요?")
        agree("동의하고 비서 켜기")
        rule.await("비서가 켜져 있어요")
        assertNotNull(app.secretary)
        // 비서가 켜진 동안에는 보내기를 누른 문장만 나간다고 말하지 않는다.
        for (old in listOf("보내기를 누른 문장 하나만 나가요", "보내기를 누르지 않으면 나가지 않아요", "결제 알림과 저장한 기록은 보내지 않아요")) rule.onNodeWithText(old, substring = true).assertDoesNotExist()
        rule.onNodeWithText("결제한 곳의 이름은 보내지 않아요").assertExists()
        rule.onNodeWithText("알림에서 찾은 것이라도 확인해서 정기지출, 입출금 일정이나 할 일로 저장했으면 내 기록이라 이름, 금액, 날짜를 보내요.", substring = true).assertExists()

        switch(SHOPS).assertIsOff().performClick()
        rule.await("비서에게 맡길 것을 바꿀까요?")
        assertFalse("다시 동의하기 전에는 늘어나지 않는다", connection.agreed!!.shops)
        switch(SHOPS).assertIsOn()
        agree()
        assertTrue(connection.line!!.share.shops)
        rule.onNodeWithText("결제한 곳의 이름도 나가요").assertExists()
        switch(SHOPS).assertIsOn().performClick()
        rule.waitUntil(6_000) { connection.agreed?.shops == false }
        rule.waitForIdle()
        rule.onNodeWithText("결제한 곳의 이름은 보내지 않아요").assertExists()

        // 다시 읽어 보고 그만두어도 켜 둔 비서는 그대로다.
        rule.tap("동의한 내용 보기")
        rule.await("비서에게 맡길 것을 바꿀까요?")
        rule.tap("바꾸지 않기")
        rule.await("비서가 켜져 있어요")

        switch(DAILY).performClick()
        rule.await("비서에게 맡길 것을 바꿀까요?")
        agree()
        assertTrue(connection.keeps && connection.agreed!!.daily)
        rule.onNode(hasText("이 휴대폰에 키 보관") and isToggleable()).performScrollTo().assertIsOn().performClick()
        rule.waitUntil(6_000) { !connection.keeps && connection.agreed?.daily == false }
        rule.waitForIdle()
        switch(DAILY).assertIsOff()

        rule.onNodeWithText("요금이 약 20배 들어요", substring = true).assertExists()
        rule.tap("꼼꼼하게")
        rule.waitUntil(6_000) { connection.agreed?.careful == true }
        assertEquals("Anthropic · Claude Sonnet 5.6", connection.line!!.provider)

        rule.tap("비서 동의 거두기")
        rule.waitUntil(6_000) { connection.agreed == null }
        rule.await("한 문장씩, 가려서 보내요")
        assertNull(app.secretary)
        assertNotNull(app.router)
    }

    /** 보관하지 않은 키는 잊어도 동의는 남는다. 같은 회사의 키를 넣으면 바로 비서가 켜지므로 그렇게 말하고, 키가 없어도 거둘 수 있다. */
    @Test fun aConsentWaitingForTheKeyIsToldAndCanBeWithdrawnWithoutTheKey() {
        rule.enterKey(KEYS.getValue("haiku"), "Claude Haiku 5.5")
        rule.await("내 돈을 챙기는 비서를 켤까요?")
        agree("동의하고 비서 켜기")
        rule.runOnUiThread { connection.expire() }
        rule.await("Anthropic API 키를 넣어 주세요")
        rule.onNodeWithText("연결하면 전에 동의한 비서도 다시 켜져요.", substring = true).assertExists()
        repeat(2) {
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.waitForIdle()
        }
        for (old in listOf("보내기를 누른 말만", "보내기를 누른 문장 하나만 나가요", "결제 알림과 저장한 기록은 보내지 않아요")) rule.onNodeWithText(old, substring = true).assertDoesNotExist()
        rule.onNodeWithText("질문과 비서가 찾아본 기록이 나가요").assertExists()
        rule.tap("비서 동의 거두기")
        rule.await("보내기를 누른 문장 하나만 나가요")
        assertNull(connection.agreed)
        // 동의는 바로 거두고 파일은 뒤이어 지운다.
        rule.waitUntil(6_000) { !File(app.noBackupFilesDir, "ai-consent.v1").exists() }
    }

    /** 새 화면이 앞의 화면보다 먼저 시작해도 앱을 떠난 것으로 보지 않는다. */
    @Test fun aSecondScreenDoesNotStartTheClock() {
        rule.connect(KEYS.getValue("luna"))
        val next = Robolectric.buildActivity(MainActivity::class.java).create().start()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        shadowOf(Looper.getMainLooper()).idleFor(OwnKeyConnection.KEEP_MILLIS + 1, TimeUnit.MILLISECONDS)
        assertNotNull(app.router)
        next.stop()
        shadowOf(Looper.getMainLooper()).idleFor(OwnKeyConnection.KEEP_MILLIS + 1, TimeUnit.MILLISECONDS)
        assertNull(app.router)
        next.destroy()
    }

    /** 예시를 보던 중에 비서를 쓰러 가면 예시를 그대로 묻는다. 말없이 내 기록으로 바꾸면 실제 기록이 나간다. */
    @Test fun usingTheSecretaryDuringAnExampleStaysInTheExample() {
        rule.enterKey(KEYS.getValue("haiku"), "Claude Haiku 5.5")
        rule.await("동의하고 비서 켜기")
        agree("동의하고 비서 켜기")
        rule.openExample()
        rule.await("예시 내역 · Anthropic에 보내요")
        rule.onNodeWithContentDescription("뒤로").performClick()
        rule.waitForIdle()
        rule.openConnect()
        rule.tap("내 비서 사용하기")
        rule.await("예시 내역 · Anthropic에 보내요")
        rule.onNodeWithText("내 기록 · Anthropic에 보내요").assertDoesNotExist()
    }
}

/** 0.12.0에서 키를 보관하고 비서를 켠 사람이 글이 바뀐 앱을 덮어 설치했다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = OwnKeyApplication::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LapsedConsentTest {
    private val app get() = ApplicationProvider.getApplicationContext<OwnKeyApplication>()
    @get:Rule(order = 0) val before = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            app.fake = https(Vendor())
            KeptKey(app).write(KeptKey.Saved("haiku", KEYS.getValue("haiku")))
            KeptConsent(app).write(AiConsent("Anthropic", daily = true).copy(text = "예전 글"))
            // 기록이 없으면 처음 안내가 먼저 나온다.
            FollowUpStore.write(app, Ledger(emptyList(), listOf(Expense("netflix", "넷플릭스", 13_500, 12))))
        }
        override fun after() {
            for (name in files + "follow-ups.v1") File(app.noBackupFilesDir, name).delete()
            TestKeys.unregister()
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun theAppSaysWhyTheSecretaryIsOffUntilItIsAgreedToAgain() {
        rule.tapTab("LEAP AI")
        rule.tap("안내가 바뀌었어요. 비서 다시 켜기")
        rule.await("Claude Haiku 5.5 연결됨")
        assertNull(app.secretary)
        rule.await(LAPSED)
        rule.tap("비서 켜기")
        rule.await("내 돈을 챙기는 비서를 켤까요?")
        rule.onNodeWithText(LAPSED).assertExists()
        rule.onNode(hasText(DAILY) and isToggleable()).assertIsOff()
        rule.onNode(hasText(ADULT) and isToggleable()).assertIsOff().performScrollTo().performClick()
        rule.tap("동의하고 비서 켜기")
        rule.await("비서가 켜져 있어요")
        rule.onNodeWithText(LAPSED).assertDoesNotExist()
        assertNotNull(app.secretary)
        assertFalse(app.lapsed)
    }
}
