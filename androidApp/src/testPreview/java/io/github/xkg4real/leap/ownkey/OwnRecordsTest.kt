package io.github.xkg4real.leap.ownkey

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.automation.PaymentIntake
import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.CustomSpace
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.TestKeys
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private const val CARD = "com.kbcard.cxh.appcard"
private const val NOTICE = "KB국민카드1234승인\n홍*아님\n23,400원 일시불\n12/22 10:11\n달빛책방\n누적912,300원"

/** 내 기록이 있는 체험판에서 실제로 나간 요청을 통째로 잡아, 보여 준 문장 말고는 아무것도 없는지 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = OwnKeyApplication::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OwnRecordsTest {
    private val app = ApplicationProvider.getApplicationContext<OwnKeyApplication>()
    private val vendor = Vendor()

    @get:Rule(order = 0) val records = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            app.fake = client(vendor)
            FollowUpStore.write(app, Ledger(emptyList(), listOf(Expense("custom:gym", "한빛피트니스", 88_000, 17), Expense("netflix", "넷플릭스", 13_500, 12),
                Expense("custom:old", "달빛 모임비", 30_000, 5, excludedFrom = YearMonth.of(2020, 1))),
                tasks = listOf(CheckTask("t", "별빛네 서류 떼기", 30_000)), spaces = listOf(CustomSpace("s", "이혼 준비방"))))
            DetectionStore.update(app) { it.copy(enabled = true, sources = setOf(CARD), includeShops = true) }
            // 결제 알림을 실제로 읽는 길로 하나 받아 둔다. 체험판에서도 감지는 전과 같다.
            assertTrue(PaymentIntake.accept(app, CARD) {
                RawNotification(Platform.ANDROID, CARD, System.currentTimeMillis() - 60_000, title = "카드 알림", text = NOTICE, key = "synthetic-key")
            })
            assertEquals(1, DetectionStore.read(app).payments.size)
        }
        override fun after() {
            listOf("follow-ups.v1", "detection.v1", "sent.v1", "ai-key.v1").forEach { File(app.noBackupFilesDir, it).delete() }
            TestKeys.unregister()
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    /** 채점한 요청에서 문장 자리만 바뀌었는지. 이것이 맞으면 다른 정보가 들어갈 자리가 없다. */
    private fun assertOnlyTheSentence(request: Vendor.Request, field: String, sentence: String) {
        assertEquals(sentence, request.question)
        val template = JSONObject(File("../ml/requests.json").readText()).getJSONArray("models")
            .let { all -> List(all.length()) { all.getJSONObject(it) } }.first { it.getString("url") == request.url.toString() }.getJSONObject(field)
        assertEquals(template.toString(), request.body.toString().replace(JSONObject.quote(request.question), "\"{{question}}\""))
        val body = request.bytes.toString("UTF-8")
        for (secret in listOf("한빛피트니스", "88,000", "88000", "8만", "17일", "13,500", "13500", "12일", "달빛책방", "23,400", "23400", "912,300", "KB국민카드", "홍*아", "일시불", "synthetic-key",
            EARLIER, KEYS.getValue("luna"), KEYS.getValue("haiku"))) assertFalse(secret, secret in body)
    }

    private fun send(model: String) {
        if (model == "haiku") rule.openConnect().also { rule.tap("Claude Haiku 5.5") }
        else rule.openConnect()
        rule.onNodeWithTag("vendor-key").performScrollTo().performTextReplacement(KEYS.getValue(model))
        rule.tap("연결하기")
        rule.tap("내 기록으로 대화하기")
        rule.await("내 기록 · 외부 AI는 보내기를 누를 때만")
        assertEquals("연결할 때는 앱이 정한 문장만 나간다", 1, vendor.sent.size)
        assertOnlyTheSentence(vendor.sent.single(), "body", CHECK_QUESTION)

        // 앞에서 나눈 대화. 휴대폰이 답하므로 나가지 않는다.
        rule.ask(EARLIER)
        assertEquals(1, vendor.sent.size)
        rule.ask(UNCLEAR)
        rule.await("“$UNCLEAR”")
        assertEquals("보내기를 누르기 전에는 나가지 않는다", 1, vendor.sent.size)
        rule.tap("이 문장 보내기")
        rule.waitUntil(6_000) { vendor.sent.size == 2 }
        assertOnlyTheSentence(vendor.sent.last(), "body", UNCLEAR)

        rule.ask("한빛피트니스 이번에 95000원으로 올랐네 매달 21일")
        rule.tap("잘못 읽었나요? 외부 AI로 읽기")
        assertEquals(2, vendor.sent.size)
        rule.tap("이 문장 보내기")
        rule.waitUntil(6_000) { vendor.sent.size == 3 }
        assertOnlyTheSentence(vendor.sent.last(), "record_body", "[항목1] 이번에 [금액1]으로 올랐네 매달 [날짜1]")
        // 전송 기록도 나간 문장과 같다.
        assertEquals(vendor.sent.drop(1).map { it.question }, app.sent.read(System.currentTimeMillis()).map { it.text })
    }

    @Test fun onlyTheShownSentenceReachesOpenAi() = send("luna")
    @Test fun onlyTheShownSentenceReachesAnthropic() = send("haiku")

    @Test fun nothingLeavesWithoutAKeyOrForAQuestionWithAnAmountOrAName() {
        rule.tapTab("LEAP AI")
        rule.onNodeWithText("내 기록 · 기기에서만 처리").assertExists()
        for (said in listOf(UNCLEAR, "왓챠를 요새 본다고 매달 3일에 9900원")) {
            rule.ask(said)
            rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
            rule.onNodeWithText("외부 AI로 읽기", substring = true).assertDoesNotExist()
        }
        assertNull(app.router)
        assertTrue(vendor.sent.isEmpty())
        rule.connect(KEYS.getValue("luna"))
        rule.tap("내 기록으로 대화하기")
        for (question in listOf("한빛피트니스 저번에 얼마나 뜯긴 거려나", "저번에 88000원 뜯긴 거 뭐려나")) {
            rule.ask(question)
            rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
        }
        assertEquals("연결을 확인한 문장뿐이다", listOf(CHECK_QUESTION), vendor.sent.map { it.question })
    }

    @Test fun ownNamesStayHiddenWhereverTheyWereWrittenAndInTheExampleToo() {
        rule.connect(KEYS.getValue("luna"))
        askAboutOwnNames("내 기록으로 대화하기", "내 기록")
        rule.openConnect()
        // 예시를 둘러보는 엔진은 내 기록을 모른다. 그래도 내가 지은 이름이 그대로 나가면 안 된다.
        askAboutOwnNames("예시 내역으로 연습하기", "예시 내역")
        assertEquals("연결을 확인한 문장뿐이다", listOf(CHECK_QUESTION), vendor.sent.map { it.question })
    }

    private fun askAboutOwnNames(button: String, place: String) {
        rule.tap(button)
        rule.await("$place · 외부 AI는 보내기를 누를 때만")
        // 정기지출, 합계에서 뺀 항목, 직접 만든 공간, 확인할 일의 이름이다.
        for (name in listOf("한빛피트니스", "달빛 모임비", "이혼 준비방", "별빛네 서류 떼기")) {
            rule.ask("$name 저번에 얼마나 뜯긴 거려나")
            rule.await("금액이나 날짜, 직접 지은 이름이")
            rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
        }
        rule.ask("이혼 준비방 이제 그만 볼래")
        rule.await("[항목1] 이제 그만 볼래")
    }

    @Test fun aSentenceThatCannotBeLoggedIsNotSent() {
        File(app.noBackupFilesDir, "sent.v1").writeText("읽을 수 없는 파일")
        rule.connect(KEYS.getValue("luna"))
        rule.tap("내 기록으로 대화하기")
        rule.ask(UNCLEAR)
        rule.tap("이 문장 보내기")
        rule.await("보내지 않았어요")
        assertEquals(1, vendor.sent.size)
    }

    private companion object {
        const val EARLIER = "이번 달 구독료 얼마야?"
        const val UNCLEAR = "넷플에 저번에 얼마나 뜯긴 거려나"
    }
}
