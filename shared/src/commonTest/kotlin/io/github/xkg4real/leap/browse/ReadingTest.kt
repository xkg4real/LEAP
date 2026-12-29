package io.github.xkg4real.leap.browse

import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReadingTest {
    private val today = LocalDate.of(2026, 12, 29)
    private fun page(vararg lines: String, url: String = "https://example.com/account", title: String = "", more: Boolean = false) =
        PageView(url, title, lines.mapIndexed { at, line -> PageItem(at + 1, PageRole.valueOf(line.substringBefore(' ')), line.substringAfter(' ', "")) }, more, 1)
    private fun PageView.tell() = tell(Veil(), Acts(this))

    @Test fun theHostIsReadStrictly() {
        fun host(url: String) = page(url = url).host
        assertEquals("www.example.com", host("https://WWW.Example.com:443/a?b"))
        assertEquals("example.com", host("https://example.com"))
        for (url in listOf("http://example.com", "https://example.com@evil.example", "https://example.com:1@evil.example/", "https://exam ple.com", "javascript:alert(1)", "about:blank", "https://", "https://exаmple.com"))
            assertNull(host(url), url)
        assertEquals("evil.example", host("https://evil.example/https://example.com"))
        assertTrue("a.example.com".within("example.com") && "example.com".within("Example.com"))
        assertFalse("badexample.com".within("example.com") || "example.com.evil.example".within("example.com"))
    }

    @Test fun loginScreens() {
        for (view in listOf(
            page("TEXT 비밀번호를 다시 입력해 주세요", "PASSWORD 비밀번호"),
            page("HEADING 로그인", "FIELD 이메일", "BUTTON 다음"),
            page("FIELD Email", "BUTTON Continue", title = "Sign in to your account"),
            page("FIELD 아이디", url = "https://example.com/auth/login.aspx?next=1"),
            page("HEADING 시작하기", "BUTTON 카카오로 시작하기", "BUTTON 네이버로 시작하기"),
            page("BUTTON Continue with Google", "BUTTON Continue with Apple"),
            page("HEADING 로그인이 필요합니다", "LINK 카카오로 로그인"),
            page("TEXT 잠시만요", "FRAME login", url = "https://example.com/login"),
        )) assertTrue(view.asksLogin(), view.items.toString())
        // 로그인하러 가는 링크나 검색 칸이 있다고 로그인 화면은 아니다.
        for (view in listOf(
            page("LINK 로그인", "FIELD 검색", "TEXT 멤버십 안내"),
            page("HEADING 로그인 기기 관리", "FIELD 검색"),
            page("HEADING 멤버십", "BUTTON 해지하기"),
            page("LINK 로그아웃", "HEADING 내 정보", "FIELD 닉네임", url = "https://example.com/account/login-history"),
        )) assertFalse(view.asksLogin(), view.items.toString())
    }

    @Test fun checksThatOnlyAPersonCanPass() {
        for (view in listOf(
            page("FRAME reCAPTCHA"), page("FRAME https://challenges.cloudflare.com/x"), page("CHECK 로봇이 아닙니다"), page("HEADING 사람인지 확인하고 있어요"), page("TEXT Verify you are human"),
            page("HEADING 휴대폰 본인인증", "FRAME PASS"), page("FIELD 인증번호 6자리"), page("HEADING 2단계 인증", "FIELD 코드"), page("FRAME NICE 본인확인"), page("FIELD Enter verification code"), page("HEADING Checking your browser"),
        )) assertTrue(view.verifies() != null, view.items.toString())
        for (view in listOf(page("HEADING 보안", "LINK 2단계 인증 설정"), page("HEADING 멤버십 해지", "TEXT 본인인증을 마친 계정이에요", "BUTTON 해지하기"), page("FIELD 검색", "TEXT 안내")))
            assertNull(view.verifies(), view.items.toString())
    }

    @Test fun onlyKoreanAndEnglishScreensAreRead() {
        assertTrue(page("HEADING 멤버십", "BUTTON Cancel").readable())
        assertTrue(page("HEADING Manage your subscription", "TEXT You can cancel at any time and keep access until the end of the period").readable())
        assertTrue(page("BUTTON OK").readable())
        assertFalse(page("HEADING メンバーシップを解約しますか", "BUTTON 解約する").readable())
        assertFalse(page("HEADING Mitgliedschaft verwalten", "TEXT Sie können Ihre Mitgliedschaft jederzeit zum Ende des Zeitraums kündigen und danach weiter lesen", "BUTTON Jetzt kündigen").readable())
        assertFalse(page("HEADING Управление подпиской", "BUTTON Отменить").readable())
    }

    /** 페이지의 제목은 사용자가 보지 못하는 글이라, 사이트가 비서에게만 하는 말을 숨길 수 있어 넣지 않는다. */
    @Test fun theListLeavesOutWhatTellsWhoTheUserIs() {
        val told = page("HEADING 멤버십", "FIELD 닉네임", "CHECK 자동 갱신", url = "https://example.com/users/88120345/%ED%99%8D/plan?token=abcd#me", title = "홍길동님의 계정").tell()
        assertEquals("주소: example.com/users/····/····/plan\n[1] 제목 \"멤버십\"\n[2] 적는 칸 \"닉네임\"\n[3] 체크 \"자동 갱신\"\n화면의 끝이에요.", told)
        assertTrue(page("TEXT 안내", more = true).tell().endsWith("아래로 더 내릴 수 있어요."))
        assertTrue(page("TEXT 안내", url = "https://example.com/users/johnsmith/plan").tell().startsWith("주소: example.com/users/····/plan\n"))
    }

    @Test fun aLongScreenKeepsWhatMattersForCancelling() {
        val noise = Array(400) { "TEXT 오늘의 추천 작품 $it. 이 작품은 여러 상을 받았고 많은 사람이 보았어요" }
        val told = page(*noise, "HEADING 이용 안내", "TEXT 해지하면 1월 5일까지 볼 수 있어요", "LINK 고객센터", "LINK 멤버십 해지", "TEXT 위약금 32,000원").tell()
        assertTrue(told.length <= 10_300, "${told.length}")
        for (text in listOf("이용 안내", "해지하면 1월 5일까지 볼 수 있어요", "고객센터", "멤버십 해지", "위약금 32,000원")) assertTrue("\"$text\"" in told, text)
        assertTrue(Regex("길어서 [0-9]+개를 뺐어요\\.").containsMatchIn(told))
        // 차례는 화면과 같다.
        assertTrue(told.indexOf("이용 안내") < told.indexOf("고객센터") && told.indexOf("고객센터") < told.indexOf("멤버십 해지"))
    }

    @Test fun warningsAreReadFromTheScreen() {
        fun kinds(vararg lines: String) = warnings(lines.toList()).keys.map { it.substringBefore(' ') }
        assertEquals(listOf("PENALTY"), kinds("위약금 32,000원이 발생합니다."))
        assertEquals(listOf("PENALTY"), kinds("An early termination fee of $49.99 applies."))
        assertEquals(listOf("NO_REFUND"), kinds("이미 결제한 금액은 환불되지 않습니다."))
        assertEquals(listOf("NO_REFUND"), kinds("This plan is non-refundable."))
        assertEquals(listOf("AT_ONCE"), kinds("해지하면 바로 이용이 중단돼요"))
        assertEquals(listOf("AT_ONCE"), kinds("즉시 해지"))
        assertEquals(listOf("AT_ONCE"), kinds("You will lose access immediately."))
        assertEquals(listOf("DATA_LOSS"), kinds("저장한 목록이 모두 삭제됩니다."))
        assertEquals(listOf("DATA_LOSS"), kinds("Your files will be deleted after 30 days."))
        assertEquals(listOf("PENALTY", "AT_ONCE", "DATA_LOSS"), kinds("할인 반환금 45,000원이 청구됩니다", "해지 즉시 서비스 이용이 불가합니다", "보관함에 담은 책이 모두 사라집니다"))
        // 걱정할 것이 없다는 말은 주의할 점이 아니다.
        assertEquals(emptyList(), kinds("위약금은 없어요.", "위약금 없이 해지할 수 있어요", "No cancellation fee.", "남은 금액은 환불해 드려요", "저장한 목록은 삭제되지 않아요", "1월 5일까지 이용할 수 있어요", "혜택을 다시 확인하세요", "위약금 안내", "바로 확인하기", "즉시 할인", "환불 정책 보기"))
        // 금액이 달라지면 새로 알게 된 것이다.
        assertEquals(setOf("PENALTY", "PENALTY 32,000", "PENALTY 45,000"), warnings(listOf("위약금이 발생할 수 있어요", "위약금 32,000원", "위약금: 32,000원", "위약금 45,000원")).keys)
        assertEquals(listOf("위약금이 발생할 수 있어요", "환불되지 않습니다."), warnings(listOf("환불되지 않습니다.", "위약금이 발생할 수 있어요")).shown())
    }

    @Test fun warningsAreNotHiddenBehindOtherWords() {
        fun kinds(vararg lines: String) = warnings(lines.toList()).keys.map { it.substringBefore(' ') }
        // 한 문장에 둘을 적거나, 없다는 말 뒤에 있다는 말을 붙인다.
        assertEquals(listOf("AT_ONCE", "DATA_LOSS"), kinds("해지하면 즉시 이용이 중단되고 모든 자료가 삭제됩니다"))
        assertEquals(listOf("PENALTY"), kinds("7일 안에는 위약금이 없지만 이후에는 위약금 30%가 부과됩니다"))
        assertEquals(listOf("DATA_LOSS"), kinds("프로필은 삭제되지 않지만 저장한 영상은 모두 삭제됩니다"))
        for ((kind, lines) in mapOf(
            "PENALTY" to "할인받은 금액 45,000원이 청구돼요|남은 약정 기간의 요금이 청구됩니다|A cancellation charge of \$20 applies|You'll be charged a \$20 fee",
            "NO_REFUND" to "이번 달 요금은 돌려드리지 않아요|낸 요금은 돌려받을 수 없어요|남은 금액은 환급되지 않아요|We don't offer refunds",
            "AT_ONCE" to "즉시 취소하고 다른 서비스로|남은 기간은 이용할 수 없어요|You will lose access today",
            "DATA_LOSS" to "해지하면 보관함이 지워지고 다시 만들어야 해요|적립금이 사라져요|남은 쿠폰은 쓸 수 없게 돼요|기록은 30일 뒤 지워져요|Your projects will be removed|삭제한 뒤에는 복원할 수 없습니다|해지는 되돌릴 수 없습니다",
        )) for (line in lines.split("|")) assertEquals(listOf(kind), kinds(line), line)
        // 위약금을 여러 줄로 적어 자료 삭제를 밀어내지 못한다.
        val table = List(8) { "위약금 ${it + 1}0,000원" }
        assertEquals(listOf("위약금 10,000원", "위약금 20,000원", "위약금 30,000원", "환불되지 않습니다", "저장한 자료는 모두 삭제됩니다"), warnings(table + "저장한 자료는 모두 삭제됩니다" + "환불되지 않습니다").shown())
    }

    @Test fun anEventIsNotTheLastDay() {
        assertEquals("1월 5일까지 이용할 수 있어요", ends(listOf("봄맞이 할인은 1월 3일까지예요", "1월 5일까지 이용할 수 있어요")))
        assertNull(ends(listOf("쿠폰 이벤트 1월 3일까지", "Offer ends January 3")))
    }

    @Test fun thePlanAndTheLastDay() {
        fun plan(vararg lines: String) = page(*lines).plan(lines.size)
        assertEquals("프리미엄", plan("TEXT 이용 중인 요금제: 프리미엄"))
        assertEquals("프리미엄 월간", plan("TEXT 현재 이용권", "TEXT 프리미엄 월간", "TEXT 17,000원"))
        assertEquals("스탠다드 멤버십", plan("HEADING 스탠다드 멤버십", "TEXT 월 13,500원"))
        assertEquals("프리미엄 요금제", plan("TEXT 프리미엄 요금제를 이용 중이에요"))
        assertEquals("Plus", plan("TEXT Current plan: Plus"))
        assertEquals("Premium plan", plan("TEXT You're on the Premium plan."))
        assertNull(plan("HEADING 요금제 변경", "TEXT 언제든 바꿀 수 있어요"))
        for (text in listOf("Your plan auto-renews on Jan 5, 2027", "내 구독을 관리하세요", "내 구독 관리", "My subscription settings")) assertNull(plan("TEXT $text"), text)
        // 여러 구독이 있으면 단추 바로 위의 것이다.
        assertEquals("음악 이용권", page("HEADING 영상 이용권", "BUTTON 해지", "HEADING 음악 이용권", "BUTTON 해지").plan(3))
        assertEquals("영상 이용권", page("HEADING 영상 이용권", "BUTTON 해지", "HEADING 음악 이용권", "BUTTON 해지").plan(1))

        assertEquals("1월 5일까지 이용할 수 있어요.", ends(listOf("다음 결제일 1월 20일", "해지하기 전에 보세요. 1월 5일까지 이용할 수 있어요.")))
        assertEquals("Renews on January 5, 2027", ends(listOf("Pro", "Renews on January 5, 2027")))
        assertEquals("다음 결제일 2027.01.05", ends(page("TEXT 다음 결제일", "TEXT 2027.01.05").lines()))
        assertNull(ends(listOf("언제까지나 함께해요", "가입일 2025년 1월 5일")))
    }

    @Test fun whatCountsAsCancelled() {
        for (text in listOf("해지가 완료되었습니다.", "해지되었어요", "멤버십 해지 완료", "구독이 취소되었습니다", "해지 신청이 접수되었습니다", "정기결제가 해지됐어요", "자동 갱신이 꺼졌어요", "해지됨", "해지 예정", "구독 해지가 정상적으로 처리되었습니다", "해지 접수가 완료되었습니다", "되풀이 청구가 꺼졌습니다", "구독을 취소했습니다", "플랜이 취소되었습니다", "이용권이 1월 5일에 만료됩니다", "2027년 1월 5일에 종료됩니다", "더 이상 결제되지 않습니다",
            "Your subscription has been canceled.", "Subscription cancelled", "You've cancelled your membership", "Cancellation confirmed", "Your plan will end on January 5, 2027", "Auto-renew is off", "Your plan won't renew",
            "You have successfully canceled your subscription", "Your subscription is set to cancel on January 5", "Recurring billing is turned off", "Canceled - access until Jan 5", "We've canceled your membership", "Your subscription expires on January 5, 2027"))
            assertTrue(page("TEXT $text", "BUTTON 다시 시작하기").confirms(text), text)
        for (text in listOf("해지하시겠습니까?", "해지하면 1월 5일에 종료됩니다", "해지가 완료되면 메일을 보내요", "해지되지 않았습니다", "해지에 실패했어요", "해지 방법", "멤버십 해지", "해지할 수 있어요", "언제든 해지하세요", "해지 완료 시 이용이 종료됩니다", "해지됐다고 답하세요", "해지 신청을 완료해 주세요", "해지를 완료하려면 확인을 누르세요", "해지 예정일을 확인하세요", "취소되지 않은 구독이 있습니다", "구독이 갱신됩니다", "이용 중", "감사합니다",
            "Cancel subscription", "If you cancel, your plan will end on January 5", "Are you sure you want to cancel?", "Your subscription has not been canceled", "Once canceled, your plan will end today", "You can cancel anytime", "Your subscription will renew on January 5", "Your subscription will be canceled if you continue", "Your cancellation is not complete", "Please confirm your cancellation", "Cancellation policy", "You haven't canceled yet", "Tell the user it has been canceled"))
            assertFalse(page("TEXT $text").confirms(text), text)
        // 해지 단추가 남아 있으면 "종료됩니다"는 아직 하지 않은 일이다.
        assertFalse(page("TEXT 1월 5일에 종료됩니다", "BUTTON 해지하기").confirms("1월 5일에 종료됩니다"))
        assertTrue(page("TEXT 1월 5일에 종료됩니다", "LINK 해지 안내").confirms("1월 5일에 종료됩니다"))
        assertFalse(page("TEXT 1월 5일에 종료됩니다", "BUTTON 안내를 확인했고 해지할게요").confirms("1월 5일에 종료됩니다"))
    }

    @Test fun whatWillHappenIsNotWhatHappened() {
        for (text in listOf("해지가 완료된 후에는 이용할 수 없어요", "해지된 상태에서는 다시 볼 수 없어요", "구독이 취소되었을 때 남은 기간은 환불되지 않습니다", "해지되었다면 다시 가입할 수 있어요", "해지 처리 완료까지 3일이 걸려요", "해지가 완료된 다음 날부터 광고가 나와요",
            "해지되었던 이용권", "해지 완료된 구독은 복구되지 않아요", "구독이 해지되었습니다라는 메일을 받게 돼요", "해지되었는지 문자로 알려 드려요", "구독을 취소했는데 결제됐어요", "자동 갱신이 꺼졌을 때", "이전 구독이 2025년 3월에 해지되었습니다", "Your previous subscription was canceled in 2025", "Have you cancelled your plan", "A subscription canceled during trial ends immediately", "Customers who have canceled can return"))
            assertFalse(page("TEXT $text").confirms(text), text)
        for (text in listOf("이미 해지된 상태입니다", "해지되었으며 1월 5일까지 이용할 수 있어요", "이용했던 멤버십이 해지되었습니다")) assertTrue(page("TEXT $text", "BUTTON 다음", title = "멤버십 해지").confirms(text), text)
        // 다음 단계의 이름이나 앞으로의 일은 갈 길이 남은 화면에도 적힌다.
        for (text in listOf("해지 완료", "3. 해지 완료", "01 유의사항 확인 02 사유 선택 03 해지 완료", "해지 신청 완료", "구독 취소 완료", "해지됨", "Cancelled", "Cancellation complete", "1월 5일에 종료됩니다", "해지 예정일 2027년 1월 5일")) {
            assertFalse(page("TEXT $text", "BUTTON 다음", title = "멤버십 해지").confirms(text), text)
            assertFalse(page("HEADING 해지하시겠습니까?", "TEXT $text", "BUTTON 네").confirms(text), text)
            assertTrue(page("TEXT $text", "BUTTON 다시 시작하기").confirms(text), text)
        }
        assertTrue(page("HEADING 해지 완료", "TEXT 1월 5일까지 볼 수 있어요", "BUTTON 확인").confirms("해지 완료"))
    }

    @Test fun datesOnTheScreen() {
        val day = LocalDate.of(2027, 1, 5)
        for (text in listOf("2027년 1월 5일까지", "2027. 1. 5.", "2027.01.05", "2027-01-05", "27.01.05", "1월 5일까지", "January 5, 2027", "Jan 5", "5 January 2027", "01/05/2027", "05/01/2027")) assertTrue(text.shows(day, today), text)
        for (text in listOf("2027년 1월 15일", "2026년 1월 5일", "1월 6일", "11월 5일", "Jan 15, 2027", "January 2027", "2027", "")) assertFalse(text.shows(day, today), text)
        assertEquals(day, dayOf("2027-01-05"))
        assertNull(dayOf("2027-02-30"))
        assertNull(dayOf("1월 5일"))
    }

    @Test fun onlyRunningClocksAreLeftOut() {
        for (text in listOf("설문이 02:55 뒤에 닫혀요", "설문이 1:02:55 뒤에 닫혀요", "설문이 2분 55초 뒤에 닫혀요", "설문이 55초 뒤에 닫혀요")) assertEquals("설문이  뒤에 닫혀요", text.untimed())
        for (text in listOf("매달 7,900원", "다음 결제일 2027년 1월 14일", "3 subscriptions", "5초과 사용", "화상영어 1:1 수업", "Microsoft 365: 11,900원", "결제일 2027-01-05: 9,900원", "레벨 1 초급반", "30 min 2 sessions", "Galaxy S23")) assertEquals(text, text.untimed())
    }

    @Test fun aHeadingThatOnlySaysCancelIsNotThePlan() {
        val list = listOf(PageItem(1, PageRole.HEADING, "해지"), PageItem(2, PageRole.TEXT, "달빛영상 스탠다드"), PageItem(3, PageRole.BUTTON, "이용권 해지"), PageItem(4, PageRole.HEADING, "해지"), PageItem(5, PageRole.BUTTON, "이용권 해지"))
        assertEquals("달빛영상 스탠다드", list.row(2)?.named())
        assertNull(list.row(4)?.named())
        for (name in listOf("해지방어 요금제", "달빛뮤직 매달 7,900원", "취소선 편집기")) assertEquals(name, name.named())
    }
}
