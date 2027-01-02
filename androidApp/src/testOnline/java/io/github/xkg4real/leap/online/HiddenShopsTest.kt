package io.github.xkg4real.leap.online

import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.Shelf
import io.github.xkg4real.leap.automation.BankEvent
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.DetectionState
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.ConceptModel
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Navigation
import io.github.xkg4real.leap.concept.Page
import io.github.xkg4real.leap.concept.RECEIPT_ROUTE
import io.github.xkg4real.leap.concept.Scenario
import io.github.xkg4real.leap.concept.press
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.secretary.KeptReview
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate

private const val CLINIC = "별빛정신과의원"

/** ‘결제한 곳까지 보내기’를 끈 사람의 휴대폰에서 실제로 나간 본문에 가게의 이름이 있는지 본다. */
abstract class HiddenShops(daily: Boolean = false) : ServedTest(agreed = true, daily = daily) {
    internal val journal = File(app.noBackupFilesDir, "detection.v1")
    internal val vm get() = ViewModelProvider(rule.activity)[ConceptModel::class.java]
    internal val nav get() = ViewModelProvider(rule.activity)[Navigation::class.java]

    override fun prepare() {
        super.prepare()
        val day = LocalDate.now().toEpochDay()
        journal.delete()
        DetectionStore.update(app) { DetectionState(includeShops = true, payments = listOf(1L, 2L).map { Payment("p$it", SHOP, 41_000, day, it, shop = CLINIC) }) }
    }

    internal fun eraseDetections() {
        rule.runOnIdle { nav.push(Page.DETECTION_SETTINGS, "", null) }
        rule.press("감지 내역 삭제")
        rule.press("삭제")
        until { !vm.detection.busy && vm.detection.data.payments.isEmpty() }
        assertEquals("다시 읽어도 없다", 0, DetectionStore.read(app).payments.size)
        back()
    }
}

class HiddenShopsTest : HiddenShops() {
    @Test fun removingATaskDoesNotRevealTheNameInThePreviousAnswer() {
        backend.calls(Triple("t", "list_tasks", "{}")).says("[가게1] 결제가 멈췄는지 먼저 확인해 보세요").says("다른 지출도 살펴보세요")
        rule.runOnIdle { vm.record(listOf(Entry.Task(null, "$CLINIC 결제가 멈췄는지 확인", vm.state.today + 1, false))) { } }
        until { vm.state.tasks.any { CLINIC in it.title } }
        rule.tapTab("LEAP AI")
        ask("지출을 분석해서 뭐부터 하면 마음이 편할까?")
        rule.await("$CLINIC 결제가 멈췄는지 먼저 확인해 보세요")
        rule.runOnIdle { vm.record(listOf(Entry.Remove(Shelf.TASK, vm.state.tasks.single { CLINIC in it.title }.id))) { } }
        until { vm.state.tasks.none { CLINIC in it.title } }
        ask("그럼 뭐부터 줄이면 좋을까?")
        rule.await("다른 지출도 살펴보세요")
        assertEquals("[가게1] 결제가 멈췄는지 먼저 확인해 보세요", backend.bodies.last().getJSONArray("before").getJSONObject(1).getString("text"))
        for (body in backend.asked) assertFalse(body, "정신과" in body)
    }

    @Test fun aLaterPaymentCannotChangeAnAlreadySentQuestion() {
        backend.says("명세서를 확인해 보세요").says("구독부터 살펴보세요")
        rule.tapTab("LEAP AI")
        val question = "달빛책방에서 얼마나 쓴 건지 분석해 줘"
        ask(question)
        rule.await("명세서를 확인해 보세요")
        assertEquals(question, backend.bodies.single().getString("say"))
        DetectionStore.update(app) { it.copy(payments = it.payments + Payment("p3", SHOP, 12_000, LocalDate.now().toEpochDay(), 3, shop = "달빛책방")) }
        until { vm.detection.data.payments.size == 3 }
        ask("그럼 뭐부터 줄이면 좋을까?")
        rule.await("구독부터 살펴보세요")
        assertEquals(question, backend.bodies.last().getJSONArray("before").getJSONObject(0).getString("text"))
    }

    @Test fun erasingTheDetectionsAlsoStopsTheWordsAboutThem() {
        backend.says("[가게1]에 가장 많이 갔어요").says("구독부터 살펴보세요")
        rule.tapTab("LEAP AI")
        ask("$CLINIC 말고 또 어디를 많이 갔을까? 지출을 분석해 줘")
        rule.await("${CLINIC}에 가장 많이 갔어요")
        assertEquals("[가게1] 말고 또 어디를 많이 갔을까? 지출을 분석해 줘", backend.bodies.single().getString("say"))
        eraseDetections()
        ask("그럼 뭐부터 줄이면 좋을까?")
        rule.await("구독부터 살펴보세요")
        assertFalse(backend.bodies.last().has("before"))
        for (body in backend.asked) assertFalse(body, "정신과" in body)
    }

    /** 가게에서 쓴 돈은 앱이 계산해 화면에만 보인다. 이어서 묻는 말과 보낸 내역에도 없다. */
    @Test fun whatWasSpentIsShownButNeverSent() {
        val spent = { place: String -> Triple("s", "spending", """{"month":null,"place":$place}""") }
        backend.calls(spent("\"[가게1]\""), spent("null")).says("아래에서 확인해 주세요").says("그대로예요")
        rule.tapTab("LEAP AI")
        ask("${CLINIC}에서 쓴 돈을 분석해 줘")
        rule.await("아래에서 확인해 주세요")
        rule.press("확인한 기록 1가지")
        // 거의 같은 때 온 두 알림은 한 결제다.
        rule.await("41,000원 · 1건")
        assertTrue(says("$CLINIC · "))
        ask("그게 많은 편일까?")
        rule.await("그대로예요")
        assertEquals(3, backend.asked.size)
        for (body in backend.asked) assertFalse(body, "41,000" in body || "1건" in body || "정신과" in body)
        rule.runOnIdle { nav.push(Page.SENT, "", null) }
        rule.waitForIdle()
        assertFalse(says("41,000원") || says(CLINIC) || says("결제 합계"))
    }

    /** 정식 앱은 합계를 보내지 않아 결제가 더 와도 앞뒤를 빼서 알 수 있는 것이 없다. */
    @Test fun aNewPaymentDoesNotCutTheConversation() {
        backend.says("[가게1]에 가장 많이 갔어요").says("두 번이에요").says("구독부터 살펴보세요")
        rule.tapTab("LEAP AI")
        ask("$CLINIC 말고 또 어디를 많이 갔을까? 지출을 분석해 줘")
        rule.await("${CLINIC}에 가장 많이 갔어요")
        DetectionStore.update(app) { it.copy(payments = it.payments + Payment("p3", SHOP, 12_000, LocalDate.now().toEpochDay(), 3, shop = "달빛책방")) }
        until { vm.detection.data.payments.size == 3 }
        ask("그 곳은 몇 번 갔더라?")
        rule.await("두 번이에요")
        assertEquals(listOf("[가게1] 말고 또 어디를 많이 갔을까? 지출을 분석해 줘", "[가게1]에 가장 많이 갔어요"), backend.bodies.last().getJSONArray("before").objects().map { it.getString("text") })
        // 직접 적은 기록을 바꿔도 이어진다.
        rule.runOnIdle { vm.record(listOf(Entry.Remove(Shelf.CHARGE, gym.id))) { } }
        until { vm.state.expenses.size == 1 }
        ask("그럼 뭐부터 줄이면 좋을까?")
        rule.await("구독부터 살펴보세요")
        assertEquals(4, backend.bodies.last().getJSONArray("before").length())
        for (body in backend.asked) assertFalse(body, "정신과" in body || "달빛" in body)
    }

    /** 예시의 결제에는 없는 이름이라도 실제로 다닌 곳이면 가린다. */
    @Test fun realShopsStayHiddenInTheExample() {
        backend.says("[가게9]는 예시 내역에 없어요").says("그대로예요")
        rule.runOnIdle {
            vm.reset(Scenario.TRIP)
            nav.restart()
        }
        rule.tapTab("LEAP AI")
        rule.await("예시 내역 · 외부 전송 켜짐")
        ask("${CLINIC}에서 얼마나 쓴 건지 분석해 줘")
        until { backend.asked.size == 1 }
        assertFalse(backend.asked.single(), "정신과" in backend.asked.single())
        assertTrue("[가게" in backend.bodies.single().getString("say"))
        assertTrue(backend.bodies.single().getBoolean("demo"))
        assertTrue("조회할 결제에는 넣지 않는다", vm.payments.none { it.shop == CLINIC })
        // 예시를 보던 중에 실제 내역을 지우면 그 이름이 든 앞말도 끊는다.
        rule.await("예시 내역에 없어요")
        rule.runOnIdle { vm.detection.clear() }
        until { !vm.detection.busy && vm.detection.data.payments.isEmpty() }
        ask("그럼 다른 데는 어떨까?")
        rule.await("그대로예요")
        assertFalse(backend.asked.last(), "정신과" in backend.asked.last())
    }
}

/** 알림에서 찾은 것을 저장하면 내 기록이 되어 나간다. */
class SavedFromNoticesTest : HiddenShops() {
    private val told = "비서가 켜져 있어, 저장하면 이름, 금액, 날짜를 LEAP 서버와 OpenAI에도 보내요."

    override fun prepare() {
        super.prepare()
        val day = LocalDate.now().toEpochDay()
        DetectionStore.update(app) { it.copy(bankEvents = listOf(BankEvent("b1", "com.kbstar.kbbank", BankKind.SALARY, 3_000_000, day, 1, true))) }
    }
    private fun opens(page: Page, id: String, seen: String): Boolean {
        rule.runOnIdle { nav.push(page, id, null) }
        rule.await(seen)
        return says(told).also { rule.runOnIdle { nav.pop() }; rule.waitForIdle() }
    }

    @Test fun savingWhatWasFoundTellsThatItWillLeave() {
        until { app.secretary != null && vm.bankRows.isNotEmpty() }
        assertTrue(opens(Page.EXPENSE, RECEIPT_ROUTE + "p1", "알림에서 찾은 금액이에요."))
        assertTrue(opens(Page.BANK_FORM, "event:b1", "알림에서 찾은 금액과 날짜예요."))
        // 직접 적은 기록을 고치는 화면에서는 말하지 않는다.
        assertFalse(opens(Page.EXPENSE, gym.id, "계획을 세우기 위한 기록이에요."))
        openSecretary()
        rule.press("비서 동의 거두기")
        until { app.secretary == null }
        assertFalse(opens(Page.EXPENSE, RECEIPT_ROUTE + "p1", "알림에서 찾은 금액이에요."))
        assertFalse(opens(Page.BANK_FORM, "event:b1", "알림에서 찾은 금액과 날짜예요."))
    }
}

/** 감지 내역의 파일이 깨졌다. */
class UnreadableShopsTest : HiddenShops() {
    override fun prepare() {
        super.prepare()
        journal.writeText("읽을 수 없는 파일")
    }

    @Test fun nothingLeavesWhileTheNamesCannotBeHidden() {
        backend.says("답")
        rule.tapTab("LEAP AI")
        ask("${CLINIC}에서 얼마나 쓴 건지 분석해 줘")
        rule.await("비서가 답하지 못해 앱이 답했어요. 감지 내역을 읽지 못해 결제한 곳의 이름을 가릴 수 없어서 보내지 않았어요. 감지 설정에서 다시 읽어 주세요.")
        assertTrue(backend.asked.isEmpty())
    }
}

/** 내역은 읽었지만 감지를 멈추던 일이 끝났는지 확인하지 못했다. 가릴 이름을 알므로 답한다. */
class UnconfirmedStopTest : HiddenShops() {
    private val permit = File(app.noBackupFilesDir, "detection.allowed")
    override fun prepare() {
        super.prepare()
        DetectionStore.update(app) { it.copy(enabled = true, sources = setOf("com.kbcard.cxh.appcard")) }
        check(permit.delete())
    }

    @Test fun theSecretaryStillAnswersAndHidesTheNames() {
        backend.says("[가게1]은 답 아래에서 보세요")
        rule.tapTab("LEAP AI")
        until { vm.detection.failed }
        ask("${CLINIC}에서 얼마나 쓴 건지 분석해 줘")
        rule.await("${CLINIC}은 답 아래에서 보세요")
        assertEquals("[가게1]에서 얼마나 쓴 건지 분석해 줘", backend.bodies.single().getString("say"))
        assertFalse(backend.asked.single(), "정신과" in backend.asked.single())
    }
}

/** 감지 내역은 없고, 전에 알림에서 이어 둔 결제처만 정기지출에 남아 있다. */
class LinkedShopTest : HiddenShops() {
    private val counsel = Expense("custom:c", "상담", 41_000, 5, service = CUSTOM_SERVICE, merchant = CLINIC)
    override fun prepare() {
        super.prepare()
        journal.delete()
        FollowUpStore.write(app, Ledger(emptyList(), listOf(netflix, counsel)))
    }

    /** 그 정기지출을 지우면 어느 말이 가게의 이름인지 더는 모른다. */
    @Test fun deletingTheLinkedRecordStopsTheWordsAboutTheShop() {
        backend.says("[가게1]은 한 달에 한 번이에요").says("구독부터 살펴보세요")
        rule.tapTab("LEAP AI")
        ask("$CLINIC 말고 또 뭘 줄일 수 있을까? 지출을 분석해 줘")
        rule.await("${CLINIC}은 한 달에 한 번이에요")
        rule.runOnIdle { vm.record(listOf(Entry.Remove(Shelf.CHARGE, counsel.id))) { } }
        until { vm.state.expenses.size == 1 }
        ask("그럼 뭐부터 줄이면 좋을까?")
        rule.await("구독부터 살펴보세요")
        assertFalse(backend.bodies.last().has("before"))
        for (body in backend.asked) assertFalse(body, "정신과" in body)
    }
}

class ErasedLookTest : HiddenShops(daily = true) {
    override fun prepare() {
        super.prepare()
        // 번호는 처음 나올 때 매긴다. 살펴보기에서는 할 일의 제목에 줄여 적은 가게가 1번이다.
        FollowUpStore.write(app, Ledger(emptyList(), listOf(netflix, gym), tasks = listOf(CheckTask("t", "별빛정신과 예약", LocalDate.now().plusDays(40).toEpochDay()))))
        backend.calls(Triple("l", "list_tasks", "{}"), Triple("r", "report_today", """{"items":[{"title":"[가게1] 확인하기","reason":"이번 달에 두 번 갔어요","open":"charges","idea":null}]}"""), left = 20)
    }
    private val kept = File(app.noBackupFilesDir, "daily.v1")

    /** 살펴본 글에는 가게의 이름과 금액이 있을 수 있다. 내역을 지우면 휴대폰에도 화면에도 남지 않는다. */
    @Test fun erasingTheDetectionsErasesTheWordsOfToday() {
        rule.await("$CLINIC 확인하기")
        until { kept.exists() }
        assertFalse(CLINIC in kept.readBytes().decodeToString())
        assertEquals(listOf(CLINIC), KeptReview(app).read(LocalDate.now().toEpochDay())?.found?.restored)
        rule.runOnIdle { nav.push(Page.DETECTION_SETTINGS, "", null) }
        rule.press("감지 내역 삭제")
        assertTrue(says("비서가 오늘 먼저 살펴본 글도 함께 지워요."))
        rule.press("삭제")
        until { !vm.detection.busy && !kept.exists() }
        back()
        rule.tapTab("오늘")
        assertFalse(says(CLINIC))
        rule.await("오늘 한 번 보냈지만 결과가 남아 있지 않아요.")
        assertEquals("다시 보내지 않는다", 1, backend.asked.size)
    }
}

class UnreadableLookTest : HiddenShops(daily = true) {
    override fun prepare() {
        super.prepare()
        backend.says("답")
        journal.writeText("읽을 수 없는 파일")
    }

    /** 할 일의 제목에도 가게의 이름이 들어 있을 수 있다. */
    @Test fun nothingIsLookedAtWhileTheNamesCannotBeHidden() {
        until { vm.detection.failed }
        rule.waitForIdle()
        assertTrue(backend.asked.isEmpty())
        assertFalse(File(app.noBackupFilesDir, "daily.day").exists())
    }
}
