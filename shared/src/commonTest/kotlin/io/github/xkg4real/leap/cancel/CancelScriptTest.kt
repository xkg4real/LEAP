package io.github.xkg4real.leap.cancel

import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.subscriptionServices
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val TICK = 500L
private const val CHROME = "com.android.chrome"

private fun offer(name: String, service: String? = null, channel: BillingChannel? = BillingChannel.GOOGLE_PLAY) =
    CancelOffer(name, service, "charge", channel, emptyList(), null)
private fun text(value: String) = ScreenNode(value)
private fun button(value: String, number: Int, enabled: Boolean = true) = ScreenNode(value, button = number, enabled = enabled)
private fun radio(value: String, picked: Boolean) = ScreenNode(value, button = 900 + value.length, picked = picked)

/** 시계와 앞에 떠 있는 화면만 있는 휴대폰. 서비스가 하는 것처럼 반 초마다 묻고, 누르라면 누른다. */
private class Phone(val run: CancelRun) {
    var now = 0L
    val pressed = mutableListOf<Int>()
    val script = run.script
    val app = script.app ?: CHROME

    fun screen(vararg nodes: ScreenNode, app: String = this.app, address: String? = script.host?.let { "$it/page" }, more: Boolean = false) =
        Screen(app, address, nodes.toList(), more)

    fun look(screen: Screen): CancelMove {
        now += TICK
        return run.next(screen, now).also {
            if (it is CancelMove.Press) {
                pressed += it.button
                run.pressed(it.button, screen, now)
            }
        }
    }

    /** 같은 화면을 [millis] 동안 보여 주고 그사이 처음으로 달라진 할 일을 돌려준다. */
    fun hold(screen: Screen, millis: Long): CancelMove {
        val first = look(screen)
        val until = now + millis
        while (now < until) look(screen).let { if (it != first) return it }
        return first
    }
}

private fun play(name: String = "넷플릭스", service: String? = "netflix") = Phone(assertNotNull(cancelRun(offer(name, service), 0)))
private fun web(id: String) = Phone(assertNotNull(cancelRun(offer(cancelScripts.single { it.id == id }.title, null, BillingChannel.WEB), 0)))
private fun reason(move: CancelMove) = assertIs<CancelMove.Stop>(move).reason

class CancelScriptTest {
    // Google Play의 화면을 차례로 지어낸 것. 글은 도움말의 단추 이름만 맞춘다.
    private val list = arrayOf(text("정기 결제"), button("Netflix", 1), button("다른 앱", 2))
    private val detail = arrayOf(text("넷플릭스"), text("월 13,500원"), button("결제 일시중지", 3), button("정기 결제 취소", 4))
    private fun survey(picked: Boolean) = arrayOf(text("정기 결제를 취소하는 이유"), radio("자주 쓰지 않음", picked), radio("비용", false), button("계속", 5, enabled = picked))
    private val confirm = arrayOf(text("넷플릭스 정기 결제를 취소할까요?"), button("나중에", 6), button("정기 결제 취소", 7))
    private val ended = arrayOf(text("넷플릭스"), text("2027년 1월 5일까지 이용"), button("정기 결제 재신청", 8))

    private fun Phone.toConfirm() {
        look(screen(*list)); look(screen(*detail)); look(screen(*survey(true)))
        assertEquals(listOf(1, 4, 5), pressed)
    }

    @Test fun googlePlayGoesFromTheListToTheProofAndAsksBeforeTheLastButton() {
        val phone = play()
        with(phone) {
            assertEquals(CancelMove.Press(1), look(screen(*list)))
            assertEquals(CancelMove.Wait, look(screen(*list)))
            assertEquals(CancelMove.Press(4), look(screen(*detail)))
            // 화면이 바뀌기 전이면 처음부터 있던 ‘결제 일시중지’가 아직 보인다. 끼어든 제안이 아니다.
            assertIs<CancelMove.Yours>(look(screen(*detail)))
            assertEquals(CancelMove.Yours("그만두는 이유는 직접 골라 주세요."), look(screen(*survey(false))))
            assertEquals(CancelMove.Press(5), look(screen(*survey(true))))
            assertEquals(CancelMove.Ask(7, "정기 결제 취소"), hold(screen(*confirm), 30_000))
            assertEquals(listOf(1, 4, 5), pressed)
            run.allow(now)
            assertEquals(CancelMove.Press(7), look(screen(*confirm)))
            assertEquals(CancelMove.Wait, look(screen(*confirm)))
            assertEquals(CancelMove.Done("정기 결제 재신청"), look(screen(*ended)))
        }
    }

    /** 순서마다 도움말에 적힌 이름을 하나씩 바꿔 가며 끝까지 간다. 완료 글을 모르는 곳은 해지됐다고 하지 않는다. */
    @Test fun everyScriptReachesItsEndWithEveryOfficialName() {
        for (script in cancelScripts) for (which in 0 until script.steps.maxOf { it.labels.size }) {
            val phone = if (script.id == GOOGLE_PLAY) play() else web(script.id)
            val name = text(script.names.firstOrNull() ?: "넷플릭스")
            with(phone) {
                script.steps.forEachIndexed { index, step ->
                    val label = step.labels.getOrNull(which) ?: step.labels.lastOrNull() ?: "Netflix"
                    val shown = screen(name, button("  ${label.uppercase()} ", index))
                    if (step.yours != null) assertEquals(CancelMove.Yours(step.yours), look(screen(name)), script.id)
                    // 바로 다음이 마지막이고 이름이 같은 단추도 묻는다.
                    if (index == script.steps.lastIndex || index == script.steps.lastIndex - 1 && label in script.steps.last().labels) {
                        assertEquals(CancelMove.Ask(index, label), look(shown), script.id)
                        run.allow(now)
                    }
                    assertEquals(CancelMove.Press(index), look(shown), "${script.id} $label")
                }
                val done = script.done.getOrNull(which) ?: script.done.firstOrNull()
                if (done == null) assertTrue("확인하지 못했어요" in reason(look(screen(name))), script.id)
                else assertEquals(CancelMove.Done(done), look(screen(name, text(done))), script.id)
            }
        }
    }

    /** 이름은 맨 위에 있고 단추는 내려야 보이는 화면. 내리기 전에 본 이름으로 안다. */
    @Test fun theNameSeenBeforeScrollingStillCounts() {
        val top = arrayOf(text("넷플릭스"), text("다음 결제일 1월 5일"), button("결제 일시중지", 3))
        val bottom = arrayOf(text("아래로 내려야 해지 버튼이 보여요"), button("정기 결제 취소", 4))
        with(play()) {
            look(screen(*list))
            assertEquals(CancelMove.Scroll, hold(screen(*top, more = true), 10_000))
            assertEquals(CancelMove.Press(4), look(screen(*bottom)))
            // 다음 화면에는 이름이 없다. 앞 화면에서 본 이름은 쓰지 않는다.
            look(screen(*survey(true)))
            assertTrue("이름이 없어" in reason(hold(screen(text("취소할까요?"), button("정기 결제 취소", 7)), 25_000)))
        }
        // 내리지 않았는데 이름이 사라졌으면 다른 구독의 화면이다.
        with(play()) {
            look(screen(*list)); look(screen(*top))
            assertTrue("이름이 없어" in reason(hold(screen(*bottom), 25_000)))
            assertEquals(listOf(1), pressed)
        }
    }

    @Test fun onlyAnExactlyEqualButtonIsPressed() {
        for (wrong in listOf("정기 결제 취소 안내", "정기 결제 취소하기", "‘정기 결제 취소’", "정기결제 취소", "취소")) with(play()) {
            look(screen(*list))
            assertTrue("보이지 않아" in reason(hold(screen(text("넷플릭스"), button(wrong, 4)), 25_000)), wrong)
            assertEquals(listOf(1), pressed)
        }
        // 글이 같아도 누를 수 없거나 꺼져 있으면 단추가 아니다.
        for (node in listOf(text("정기 결제 취소"), button("정기 결제 취소", 4, enabled = false))) with(play()) {
            look(screen(*list))
            assertIs<CancelMove.Stop>(hold(screen(text("넷플릭스"), node), 25_000))
        }
        // 글 대신 설명으로 이름을 단 단추도 읽는다. 한 단추에 글이 둘 있어도 하나로 본다.
        with(play()) {
            look(screen(*list))
            assertEquals(CancelMove.Press(4), look(screen(text("넷플릭스"), ScreenNode(null, "Cancel Subscription", 4), button("cancel subscription", 4))))
        }
    }

    /** Google One은 첫 단추와 확인하는 단추의 이름이 같다. 화면이 늦게 바뀌거나 둘이 함께 보여도 한 번 누른 것은 다시 누르지 않는다. */
    @Test fun aPressedButtonIsNeverPressedAgainForTheNextStepWithTheSameName() = with(web("googleone")) {
        look(screen(button("메뉴", 1))); look(screen(button("설정", 2)))
        val first = button("멤버십 취소", 3)
        // 첫 단추도 마지막 단추와 이름이 같아 누르기 전에 묻는다.
        assertEquals(CancelMove.Ask(3, "멤버십 취소"), look(screen(text("Google One"), first)))
        run.allow(now)
        assertEquals(CancelMove.Press(3), look(screen(text("Google One"), first)))
        assertEquals(CancelMove.Wait, hold(screen(text("Google One"), first), 10_000))
        assertEquals(CancelMove.Ask(4, "멤버십 취소"), look(screen(text("Google One"), first, button("멤버십 취소", 4))))
    }

    @Test fun offersPausesAndPlanChangesThatCutInAreNeverChosen() {
        val cuts = listOf(
            arrayOf(text("3개월 동안 50% 할인을 드릴게요"), button("계속", 20)),
            arrayOf(button("할인 받고 유지하기", 20), button("정기 결제 취소", 21), text("넷플릭스")),
            arrayOf(button("일시중지", 20), button("계속", 21)), arrayOf(text("Pause instead?"), button("Continue", 20)),
            arrayOf(text("더 저렴한 요금제로 요금제 변경"), button("계속", 20)), arrayOf(text("Special offer"), button("Continue", 20)),
        )
        for (cut in cuts) with(play()) {
            look(screen(*list)); look(screen(*detail))
            assertTrue("권하는 화면" in reason(look(screen(*cut))), cut.first().toString())
            assertEquals(listOf(1, 4), pressed)
        }
        // 마지막 단추를 누른 뒤에 나와도 끝났다고 하지 않는다.
        with(play()) {
            toConfirm()
            run.allow(now)
            look(screen(*confirm))
            assertIs<CancelMove.Stop>(look(screen(text("넷플릭스"), text("지금 돌아오면 할인"))))
        }
    }

    @Test fun nothingOutsideTheAppIsReadAndStayingAwayStops() {
        with(play()) {
            for (app in listOf("com.example.bank", "", "io.github.xkg4real.leap.preview", CHROME)) assertFalse(run.reads(app, null), app)
            assertTrue(run.reads("com.android.vending", null))
            // 다른 앱의 화면에 같은 글과 비밀번호 칸이 있어도 보지 않는다.
            val other = screen(*list, ScreenNode(null, password = true), app = "com.example.bank")
            assertEquals(CancelMove.Wait, look(other))
            assertTrue("열리지 않아" in reason(hold(other, 25_000)), "해지할 앱이 뜨지 않았다")
            assertEquals(emptyList(), pressed)
        }
        with(play()) {
            look(screen(text("불러오는 중")))
            assertTrue("다른 앱" in reason(hold(screen(*list, app = "com.example.bank"), 25_000)))
            assertEquals(emptyList(), pressed)
        }
    }

    @Test fun onlyTheOfficialAddressIsTouchedOnTheWeb() {
        val page = arrayOf(text("GitHub Copilot"), button("Licensing", 1))
        for (address in listOf(null, "", "github.com.evil.com/settings", "evil.com/github.com", "github.com@evil.com/", "http://github.com/settings", "docs.github.com", "github.com:8443/"))
            with(web("githubcopilot")) {
                assertFalse(run.reads(CHROME, address), "$address")
                assertTrue("공식 사이트" in reason(hold(screen(*page, address = address), 25_000)), "$address")
                assertEquals(emptyList(), pressed)
            }
        for (address in listOf("github.com", "https://github.com/settings/billing", "GitHub.com/settings?x=1", "github.com#a")) with(web("githubcopilot")) {
            assertEquals(CancelMove.Press(1), look(screen(*page, address = address)), address)
        }
        with(web("githubcopilot")) {
            assertFalse(run.reads("org.mozilla.firefox", "github.com"))
            assertEquals(CancelMove.Press(1), look(screen(*page, app = "com.sec.android.app.sbrowser")))
        }
    }

    @Test fun theNameMustBeOnTheScreenBeforeCancelling() {
        // 엉뚱한 구독이 열렸으면 첫 해지 단추도 누르지 않는다.
        with(play()) {
            look(screen(*list))
            assertTrue("이름이 없어" in reason(hold(screen(text("디즈니+"), button("정기 결제 취소", 4)), 25_000)))
            assertEquals(listOf(1), pressed)
        }
        with(play()) {
            toConfirm()
            val nameless = screen(text("정기 결제를 취소할까요?"), button("정기 결제 취소", 7))
            assertEquals(CancelMove.Wait, look(nameless))
            assertTrue("이름이 없어" in reason(hold(nameless, 25_000)))
            assertEquals(listOf(1, 4, 5), pressed)
        }
        with(play("없는 구독", null)) { assertTrue("‘없는 구독’ 이름이 없어" in reason(hold(screen(*list), 25_000))) }
        with(play()) { assertTrue("여러 개" in reason(look(screen(button("Netflix", 1), button("넷플릭스", 2))))) }
    }

    @Test fun signingInIsWaitedForWithoutReadingAndDoesNotUseTheTime() {
        val login = arrayOf(text("GitHub Copilot"), button("Licensing", 1), ScreenNode(null, password = true))
        with(web("githubcopilot")) {
            // 같은 화면에 찾던 글이 있어도 비밀번호 칸이 있으면 누르지 않는다.
            assertEquals(CancelMove.SignIn, hold(screen(*login), 200_000))
            // 인증번호를 묻는 화면에는 비밀번호 칸이 없다.
            assertEquals(CancelMove.SignIn, hold(screen(text("Two-factor authentication")), 60_000))
            assertEquals(CancelMove.Press(1), look(screen(text("GitHub Copilot"), button("Licensing", 1))))
            assertEquals(CancelMove.Press(2), look(screen(button("Manage subscription", 2))))
        }
        with(web("githubcopilot")) {
            assertEquals(CancelMove.SignIn, hold(screen(*login), 299_000))
            assertTrue("로그인을 5분" in reason(hold(screen(*login), 2_000)))
        }
        // 로그인하는 사이트가 따로 있으면 읽지 않고 기다린다. 돌아오면 사용자가 할 일을 알린다.
        with(web("chatgpt")) {
            val away = screen(text("Email"), address = "auth.openai.com/log-in")
            assertFalse(run.reads(CHROME, "auth.openai.com/log-in"))
            assertEquals(CancelMove.SignIn, hold(away, 100_000))
            assertEquals(CancelMove.Yours("로그인한 다음 계정 메뉴를 열어 주세요."), look(screen(text("ChatGPT"))))
            assertEquals(CancelMove.Press(1), look(screen(button("설정", 1))))
        }
        // 마지막 단추 뒤에 비밀번호를 다시 물어도 끝났다고 하지 않는다.
        with(play()) {
            toConfirm()
            run.allow(now)
            look(screen(*confirm))
            assertEquals(CancelMove.SignIn, hold(screen(ScreenNode(null, password = true)), 60_000))
            assertEquals(CancelMove.Done("정기 결제 재신청"), look(screen(*ended)))
        }
    }

    @Test fun aStepLastsTwentySecondsAndTheWholeThreeMinutes() {
        with(play()) {
            look(screen(*list))
            val begun = now
            assertEquals(CancelMove.Wait, look(screen()))
            while (run.next(screen(), now) == CancelMove.Wait) now += TICK
            assertEquals(20_000L, now - begun)
        }
        // 사용자가 할 일을 하는 동안 단계의 시간은 가지 않지만 전체 시간은 간다.
        with(play()) {
            look(screen(*list)); look(screen(*detail))
            assertTrue("3분" in reason(hold(screen(*survey(false)), 200_000)))
            assertEquals(180_000L, now)
        }
        // 물어보고 기다리는 시간도 전체 시간에 든다. 답을 받은 뒤에는 바로 누른다.
        with(play()) {
            toConfirm()
            assertIs<CancelMove.Ask>(hold(screen(*confirm), 100_000))
            run.allow(now)
            assertEquals(CancelMove.Press(7), look(screen(*confirm)))
        }
        with(play()) {
            toConfirm()
            assertTrue("3분" in reason(hold(screen(*confirm), 200_000)))
        }
        // 단추가 눌리지 않으면 같은 것을 끝없이 누르지 않는다.
        with(play()) {
            val stuck = screen(*list)
            while (run.next(stuck, now) == CancelMove.Press(1)) now += TICK
            assertEquals(20_000L, now)
            assertTrue("눌리지 않아" in reason(run.next(stuck, now)))
        }
    }

    @Test fun pressingIsNotFinishing() {
        with(play()) {
            toConfirm()
            run.allow(now)
            look(screen(*confirm))
            assertTrue("확인하지 못했어요" in reason(hold(screen(text("넷플릭스"), text("처리 중")), 25_000)))
        }
        // 다른 구독의 재신청 단추가 처음부터 보이던 것이면 이번 해지의 증거가 아니다.
        val another = text("정기 결제 재신청")
        with(play()) {
            look(screen(*list, another)); look(screen(*detail)); look(screen(*survey(true)))
            run.allow(now)
            look(screen(*confirm))
            assertIs<CancelMove.Stop>(hold(screen(*list, another), 25_000))
        }
        // 이름 없이 완료 글만 있어도 끝난 것이 아니다.
        with(play()) {
            toConfirm()
            run.allow(now)
            look(screen(*confirm))
            assertEquals(CancelMove.Wait, look(screen(another)))
        }
    }

    @Test fun anEndedErrandNeverMovesAgain() {
        with(play()) {
            val stopped = hold(screen(), 25_000)
            assertIs<CancelMove.Stop>(stopped)
            run.allow(now)
            assertEquals(stopped, run.next(screen(*list), 0))
            assertEquals(stopped, look(screen(*list)))
            assertEquals(emptyList(), pressed)
        }
    }

    @Test fun theUserMayPressAheadAndTheListIsScrolled() {
        // 이유를 고르고 ‘계속’까지 직접 눌렀다. 그래도 마지막 단추 앞에서는 묻는다.
        with(play()) {
            look(screen(*list)); look(screen(*detail)); look(screen(*survey(false)))
            assertEquals(CancelMove.Ask(7, "정기 결제 취소"), look(screen(*confirm)))
        }
        // 첫 ‘정기 결제 취소’부터 직접 눌렀으면, 이름이 같은 마지막 단추를 첫 단추로 알고 누르면 안 된다.
        with(play()) {
            look(screen(*list))
            assertEquals(CancelMove.Yours("그만두는 이유는 직접 골라 주세요."), look(screen(*survey(false))))
            assertEquals(CancelMove.Ask(7, "정기 결제 취소"), look(screen(*confirm)))
            assertEquals(listOf(1), pressed)
        }
        with(play()) {
            val top = screen(button("다른 앱", 2), more = true)
            assertEquals(CancelMove.Wait, look(top))
            assertEquals(CancelMove.Scroll, hold(top, 3_000))
            assertEquals(CancelMove.Wait, look(screen(button("다른 앱", 2))))
            assertEquals(CancelMove.Press(1), look(screen(button("넷플릭스", 1), more = true)))
        }
    }

    /** 바로 다음 단추와 이름이 같으면 사용자가 앞의 것을 먼저 눌러 이미 마지막 화면일 수 있다. */
    @Test fun aButtonThatMayAlreadyBeTheLastOneIsAskedToo() {
        with(web("laftel")) {
            look(screen(button("MY", 1))); look(screen(button("라프텔 멤버십", 2)))
            assertIs<CancelMove.Yours>(look(screen(text("라프텔 멤버십"))))
            // ‘결제 예정’을 누른 김에 ‘멤버십 해지하기 >’까지 직접 눌렀다.
            assertEquals(CancelMove.Ask(4, "멤버십 해지하기"), look(screen(text("라프텔 멤버십을 해지할까요?"), button("멤버십 해지하기", 4))))
            assertEquals(listOf(1, 2), pressed)
        }
        // 이름이 다르면 마지막 단추가 아니므로 바로 누른다.
        with(web("laftel")) {
            look(screen(button("MY", 1))); look(screen(button("라프텔 멤버십", 2)))
            assertEquals(CancelMove.Press(3), look(screen(button("멤버십 해지하기 >", 3))))
        }
        // 한 번 허락한 것으로 다음 단추까지 누르지 않는다.
        with(web("googleone")) {
            look(screen(button("메뉴", 1))); look(screen(button("설정", 2)))
            assertTrue("이름이 없어" in reason(hold(screen(button("멤버십 취소", 3)), 25_000)))
        }
        with(web("googleone")) {
            look(screen(button("메뉴", 1))); look(screen(button("설정", 2)))
            val first = screen(text("Google One"), button("멤버십 취소", 3))
            assertEquals(CancelMove.Ask(3, "멤버십 취소"), look(first))
            run.allow(now)
            assertEquals(CancelMove.Press(3), look(first))
            assertEquals(CancelMove.Ask(4, "멤버십 취소"), look(screen(text("Google One"), button("멤버십 취소", 4))))
        }
    }

    /** 화면이 바뀌어도 아래쪽 단추는 그대로 두고 글만 바꾸는 앱이 많다. */
    @Test fun aButtonThatGotANewNameIsAnotherButton() = with(play()) {
        toConfirm()
        assertEquals(CancelMove.Ask(5, "정기 결제 취소"), look(screen(text("넷플릭스 정기 결제를 취소할까요?"), button("정기 결제 취소", 5))))
    }

    @Test fun theQuestionNamesTheButtonOnTheScreen() = with(web("githubcopilot")) {
        for ((index, label) in listOf("Plans and usage", "Manage subscription", "Cancel subscription").withIndex()) look(screen(button(label, index)))
        assertEquals(CancelMove.Ask(9, "Cancel Copilot Max"), look(screen(text("GitHub Copilot"), button("cancel copilot max", 9))))
    }

    /** 오래 생각하다 알림 창을 잠깐 내려도, 화면 읽기로 막대를 만져도 바로 멈추지 않는다. */
    @Test fun thinkingAboutTheLastButtonDoesNotUseTheStep() = with(play()) {
        toConfirm()
        hold(screen(*confirm), 60_000)
        assertEquals(CancelMove.Wait, look(screen(app = "com.android.systemui")))
        assertEquals(CancelMove.Ask(7, "정기 결제 취소"), look(screen(*confirm)))
    }

    /** 로그인하고 나온 화면에서 단추가 아래에 있으면 내려서 찾는다. 가만히 두면 5분 동안 로그인하라고만 한다. */
    @Test fun afterSigningInTheButtonIsLookedForFurtherDown() = with(web("microsoft365")) {
        assertEquals(CancelMove.SignIn, hold(screen(address = "login.live.com/login"), 30_000))
        val page = screen(text("Microsoft 365"), more = true)
        assertEquals(CancelMove.SignIn, look(page))
        assertEquals(CancelMove.Scroll, hold(page, 5_000))
        assertEquals(CancelMove.SignIn, look(screen(ScreenNode(null, password = true), more = true)))
        assertEquals(CancelMove.Press(1), look(screen(button("관리", 1))))
    }

    /** 완료 글까지 확인한 순서는 다시 묻지 않는다. 앱에는 아직 그런 순서가 없다. */
    @Test fun aCheckedScriptDoesNotAsk() {
        val script = CancelScript("test", "시험", app = "test.app", steps = listOf(CancelStep(listOf("구독 해지"))), done = listOf("해지했어요"), checked = true)
        with(Phone(CancelRun(script, listOf("시험 구독"), 0))) {
            assertEquals(CancelMove.Press(1), look(screen(text("시험 구독"), button("구독 해지", 1))))
            assertEquals(CancelMove.Done("해지했어요"), look(screen(text("시험 구독"), text("해지했어요"))))
        }
        assertTrue(cancelScripts.none { it.checked })
    }

    @Test fun buttonsThatSpendOrChangeCannotBeWrittenIntoAScript() {
        val refused = listOf(
            "구매", "결제하기", "결제 예정 >", "정기 결제", "정기 결제 변경", "결제 취소", "요금제 변경", "업그레이드 또는 취소", "프리미엄으로 업그레이드", "일시중지", "결제 일시중지", "구독 일시정지",
            "계정 삭제", "회원 탈퇴", "할인 받기", "50% 할인 받고 계속", "혜택을 유지", "정기 결제 재신청", "해지하지 않기", "취소하지 않기", "정기 결제 취소하고 할인 받기", "환불 요청", "반복 청구 켜기", "",
            "Buy now", "Pay", "Payment method", "Change plan", "Upgrade", "Upgrade or cancel", "Pause payments", "Delete account", "Get 50% offer", "Claim discount", "Keep my benefits", "Resubscribe", "Turn on recurring billing", "Subscribe",
        )
        for (label in refused) {
            assertTrue(offLimits(label), label)
            assertFailsWith<IllegalArgumentException>(label) { CancelStep(listOf(label)) }
        }
        for (script in cancelScripts) {
            for (step in script.steps) for (label in step.labels) assertFalse(offLimits(label), "${script.id} $label")
            assertTrue(script.steps.last().labels.isNotEmpty(), script.id)
        }
        // 웹의 순서는 공식 사이트에서만, 확인한 완료 글이 있을 때만 확인된 것으로 둘 수 있다.
        val last = listOf(CancelStep(listOf("해지")))
        assertFailsWith<IllegalArgumentException> { CancelScript("a", "a", host = "a.com", url = "https://a.com.evil.com/", steps = last) }
        assertFailsWith<IllegalArgumentException> { CancelScript("a", "a", host = "a.com", url = "http://a.com/", steps = last) }
        assertFailsWith<IllegalArgumentException> { CancelScript("a", "a", app = "a", steps = last, checked = true) }
        assertFailsWith<IllegalArgumentException> { CancelScript("a", "a", app = "a", steps = listOf(CancelStep(listOf("해지")), CancelStep(listOf("다음")))) }
    }

    @Test fun theSevenSurveyedServicesAreTheOnlyScripts() {
        assertEquals(listOf(GOOGLE_PLAY, "googleone", "googleaipro", "githubcopilot", "microsoft365", "chatgpt", "laftel"), cancelScripts.map { it.id })
        for (script in cancelScripts) for (word in script.plan()) assertFalse(word.any { it in "→—" }, word)
        // 결제처가 Google Play면 어떤 서비스든 같은 순서이고, 이름만 다르다.
        for (service in subscriptionServices) assertEquals(GOOGLE_PLAY, cancelRun(offer(service.name, service.id), 0)?.script?.id, service.id)
        assertNull(cancelRun(offer("넷플릭스", "netflix", BillingChannel.WEB), 0))
        for (channel in listOf(null, BillingChannel.APPLE, BillingChannel.PARTNER, BillingChannel.UNKNOWN))
            for (service in listOf("googleone", "chatgpt")) assertNull(cancelRun(offer("ChatGPT", service, channel), 0))
        for ((name, service, id) in listOf(Triple("구독", "googleone", "googleone"), Triple("google ai pro", null, "googleaipro"), Triple("깃허브 코파일럿", null, "githubcopilot"),
            Triple("MS 365", "microsoft365", "microsoft365"), Triple("챗GPT", null, "chatgpt"), Triple("라프텔", "laftel", "laftel")))
            assertEquals(id, cancelRun(offer(name, service, BillingChannel.WEB), 0)?.script?.id, name)
        // 직접 지은 이름이 눌러서는 안 되는 말이면 목록에서 고를 수 없다.
        for (name in listOf("구매", "결제 수단 변경", "Upgrade", "X", " ")) assertNull(cancelRun(offer(name), 0), name)
        // 단추의 글에 든 이름은 어느 화면에나 있어 그 구독이 맞는지 가릴 수 없다.
        for (name in listOf("구독", "취소", "Subscription")) assertNull(cancelRun(offer(name), 0), name)
    }

    private fun CancelScript.plan() = CancelRun(this, names.ifEmpty { listOf("넷플릭스") }, 0).plan

    @Test fun thePlanSaysWhatIsPressedWhatIsLeftToTheUserAndThatItIsBeingTried() {
        assertEquals(listOf("구독 목록에서 ‘넷플릭스’ 항목을 눌러요.", "‘정기 결제 취소’ 버튼을 눌러요.", "그만두는 이유는 직접 골라 주세요.", "‘계속’ 버튼을 눌러요.",
            "마지막으로 ‘정기 결제 취소’ 버튼을 눌러요.", "아직 시험 중이에요. 마지막 버튼은 누르기 전에 한 번 더 물어요."), play().run.plan)
        val one = web("googleone").run
        assertTrue("해지됐는지는 화면에서 직접 확인해 주세요." in one.plan && "Google One으로 묶인 다른 구독도 함께 끝날 수 있어요." in one.plan)
        assertEquals("‘메뉴’ 버튼을 찾고 있어요", one.doing)
        assertEquals(1 to 4, one.number to one.count)
    }
}
