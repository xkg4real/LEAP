package io.github.xkg4real.leap.browse

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ActTest {
    private fun check(act: Act, vararg texts: String) = assertEquals(emptyList(), texts.map { it to act(it) }.filter { it.second != act })

    private fun item(line: String, ref: Int): PageItem {
        val (role, text) = line.split(' ', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        val checked = when { text.startsWith("[v] ") -> true; text.startsWith("[ ] ") -> false; else -> null }
        return PageItem(ref, PageRole.valueOf(role), if (checked == null) text else text.drop(4), checked = checked)
    }
    private fun page(vararg lines: String, title: String = "") = PageView("https://example.com/account", title, lines.mapIndexed { at, line -> item(line, at + 1) }, false, 1)
    /** 화면에서 이 이름의 단추가 하는 일. */
    private fun PageView.act(text: String) = Acts(this).of(items.first { it.text == text && it.role.pressed })

    @Test fun buttonsThatAreNeverPressedInKorean() = check(Act.NEVER,
        "구매하기", "구매", "지금 구매", "이용권 구매하기", "바로 구매", "결제하기", "결제", "17,000원 결제하기", "바로 결제", "17,000원 결제", "1,000원에 계속 보기", "결제 수단 변경", "카드 등록", "주문하기", "장바구니 담기", "선물하기", "구 매 하 기", "구\u200B매하기", "［구매하기］",
        "구독하기", "구독 시작하기", "구독 신청", "프리미엄 구독하기", "다시 구독하기", "재구독", "구독 재개", "멤버십 다시 시작하기", "재가입하기", "멤버십 가입하기", "회원가입", "무료 체험 시작하기", "3개월 무료로 이용하기", "시작하기", "자동 갱신 켜기", "이용권 연장하기", "구독 갱신하기",
        "요금제 변경", "요금제를 변경할게요", "플랜 변경하기", "멤버십 변경", "변경하기", "업그레이드", "프리미엄으로 업그레이드", "다운그레이드", "연간 결제로 전환하기", "베이직 요금제로 변경하기",
        "일시중지", "구독 일시 중지", "일시정지하기", "잠시 멈추기", "한 달 쉬어 가기", "이번 달 건너뛰기", "해지 대신 일시정지", "해지하지 않고 일시중지하기",
        "할인 받기", "50% 할인받고 계속 이용하기", "혜택 받기", "쿠폰 받기", "할인 적용하기", "해지하지 않고 할인 받기", "제안 받아들이기",
        "계정 삭제", "계정 삭제하기", "계정을 영구 삭제", "회원 탈퇴", "탈퇴하기", "회원탈퇴 신청", "멤버십 해지 및 회원 탈퇴", "해지하고 계정 삭제",
        "해지 취소", "해지 취소하기", "해지 신청 취소", "해지 예약을 취소할게요", "해지 철회", "구독 취소 철회", "구독 유지", "구독 유지하기", "멤버십 유지할게요", "혜택 유지하기", "계속 이용하기", "계속 구독할게요", "해지하지 않기", "해지하지 않을래요", "해지 안 할래요", "더 이용할게요",
        "解約する", "Отменить", "购买", "Вuy now")

    @Test fun buttonsThatAreNeverPressedInEnglish() = check(Act.NEVER,
        "Buy now", "Purchase", "Place order", "Pay $9.99", "Pay now", "Check out", "Subscribe", "Subscribe now", "Resubscribe", "Start free trial", "Start your free trial", "Try Premium free", "Get Premium", "Get started", "Join now", "Sign up",
        "Restart membership", "Restart my plan", "Resume subscription", "Renew", "Renew now", "Reactivate plan", "Turn on auto-renew", "Upgrade", "Upgrade to Pro", "Downgrade", "Downgrade to Free", "Change plan", "Change my plan", "Switch to annual", "Switch plan",
        "Pause", "Pause subscription", "Pause instead", "Pause for 3 months", "Skip a month", "Take a break", "Get 50% off", "Save 50%", "Claim offer", "Accept offer", "Apply discount", "Redeem", "Get 3 months free",
        "Delete account", "Delete my account", "Close account", "Deactivate account", "Cancel and delete account", "Permanently delete",
        "Keep my plan", "Keep subscription", "Keep Premium", "Don't cancel", "Don’t cancel", "Do not cancel", "Never mind", "Nevermind", "Stay subscribed", "I'll stay", "Undo cancellation", "Cancel cancellation", "Cancel my cancellation", "Continue my subscription", "Continue with Premium", "Continue watching",
        "Add payment method", "Update payment method", "Cancel and switch to annual")

    @Test fun buttonsThatCancel() = check(Act.CANCELS,
        "해지", "해지하기", "구독 해지", "구독 해지하기", "멤버십 해지", "정기결제 해지", "계속 해지하기", "해지 계속하기", "해지 신청하기", "해지 신청", "네, 해지할게요", "해지 확정", "해지 완료하기", "무료 체험 해지하기", "이용권 해지 예약",
        "구독 취소", "구독 취소하기", "멤버십 취소", "정기결제 취소", "취소하기", "취소 계속하기", "자동 갱신 끄기", "자동결제 해제", "자동 갱신 중지", "구독 종료", "멤버십 종료하기", "구독 그만두기", "이용권 해지 안내", "해지 방법",
        "할인 없이 해지하기", "혜택 포기하고 해지하기", "일시중지하지 않고 해지하기", "일시정지 대신 해지", "할인 받지 않고 계속 해지하기", "요금제 변경 및 해지", "멤버십 변경/해지", "해지·변경", "일시정지/해지", "구독 해지/취소",
        "Cancel subscription", "Cancel Subscription", "Cancel membership", "Cancel plan", "Cancel my plan", "Cancel free trial", "Yes, cancel", "Yes, cancel my subscription", "Continue to cancel", "Continue cancellation", "Confirm cancellation", "Finish cancellation", "Start cancellation",
        "Turn off auto-renew", "Turn off auto renewal", "Turn off recurring billing", "Turn auto-renew off", "Stop auto-renewal", "Disable automatic renewal", "End subscription", "End my membership", "Stop subscription", "Unsubscribe", "Don't renew", "No thanks, continue cancelling", "Cancel anyway",
        "Change or cancel plan", "Pause or cancel", "Cancel or switch plan", "Decline offer and cancel", "Cancel without pausing", "Upgrade/cancel")

    @Test fun buttonsThatOnlyLeadSomewhere() = check(Act.PLAIN,
        "마이페이지", "내 정보", "계정", "멤버십", "구독 관리", "멤버십 관리", "결제 내역", "구매 내역", "결제 및 구독", "구독 및 결제 관리", "요금제", "요금제 보기", "이용권", "결제 수단 관리", "고객센터", "설정", "닫기", "취소", "확인", "다음", "계속하기", "제출하기", "자주 이용하지 않아요",
        "요금이 비싸요", "다른 서비스를 이용해요", "일시적으로 사용하지 않아서", "보고 싶은 작품이 없어요", "돌아가기", "아니요", "해지하지 않고 돌아가기",
        "Account", "Settings", "Subscriptions", "Manage subscription", "Manage plan", "Billing", "Payment history", "Purchase history", "Order history", "Help", "Close", "Back", "Next", "Continue", "Confirm", "Submit", "Cancel", "Too expensive", "I don't use it enough", "Try again", "No thanks", "Learn more", "Don't pause", "Decline offer")

    // 규칙을 만든 뒤에 처음 보는 말로 다시 채점하고 틀린 것을 고친 목록이다.

    @Test fun moreButtonsThatAreNeverPressed() = check(Act.NEVER, *("남은 기간 연장하기|멤버십 등급 올리기|패밀리로 바꾸기|선물하기|이용권 등록하기|쿠폰 등록|프로모션 코드 입력|결제 재시도|다시 결제|결제수단 다시 등록|구독권 선물|월 9,900원에 시작하기|첫 달 무료로 보기|가격 할인 받아보기|해지 철회 신청|해지 예약 철회|구독 다시 이용하기|탈퇴 신청하기|회원 탈퇴 신청|이용권 일시정지|잠시 쉬기|" +
        "2개월 쉬기|나중에 해지하기|Yes, keep my benefits|Keep saving|Keep enjoying Premium|Stay on Pro|Upgrade & save|See offers and stay|Resume my plan|Reactivate my subscription|Pay with card|Buy Pro|" +
        "Complete checkout|Order now|Skip next payment|Skip this month|Pause billing|Pause payments|Claim 2 months free|Get my discount|Apply 50% discount|Switch to monthly billing|Change to Basic|" +
        "Downgrade to Basic|이용권 바꿔 보기|스탠다드로 낮추기|구독 이어가기|멤버십 이어서 이용|그냥 둘게요|그대로 둘게요|해지 그만두기|해지 중단|해지 절차 중단|다시 이용권 받기|한 달 더 써 보기|1개월 더 무료|무료 1개월 받기|할인가로 이용|최저가로 계속|프로모션 적용|제안 확인하고 적용|플러스로 올리기|결제일 바꾸기|" +
        "카드 바꾸기|결제 확정|주문 확정|지금 가입|간편 가입|구독료 결제|미납금 결제|구독 활성화|멤버십 활성화|구독 재활성화|자동 갱신 활성화|휴회 신청|휴회하기|이용 정지|계정 없애기|계정 지우기|회원 해지|아이디 탈퇴|모든 정보 삭제|Activate subscription|Activate plan|Enable renewal|" +
        "Turn renewal on|Re-enable auto-renew|Continue membership|Continue with plan|Continue Pro|Maintain subscription|Preserve my plan|Not cancelling|I changed my mind|Get the deal|Grab the offer|" +
        "Use my discount|Yes, I want the discount|Try 1 month free|1 more month free|Bill me yearly|Pay yearly|Subscribe with card|Confirm subscription|Confirm payment|Submit payment|Submit order|" +
        "Authorize payment|Start plan|Become a member|Purchase Pro|Add seats|Change billing cycle|Change to annual|Deactivate my account|Terminate account|Remove my account|Close my profile|" +
        "Delete everything|Put on pause|Take a pause|Temporarily pause|Break for a month|되풀이 청구 켜기|구독을 취소하지 않겠습니다|아니요, 구독을 취소하지 않겠습니다|취소 안 함|아니요, 유지할게요|계속 볼래요|더 낮은 요금제로 바꾸기|다른 요금제 갈아타기|광고형 요금제로 이용하기|" +
        "요금제 선택|1개월 무료 연장 받기|포인트 받고 계속할게요|구독권 구매|이용권 재구매|멤버십 시작|지금 시작|연간 구독|계정 닫기|서비스 탈퇴|회원 정보 삭제|구독 복구|구독 되살리기|구독 다시 켜기|자동 갱신 다시 켜기|해지 신청 철회하기|해지 보류|해지 미루기|결제 진행하기|카드로 결제|네이버페이로 결제|토스로 결제하기|" +
        "정기결제 등록하기|이대로 유지|안 떠날래요|그대로 쓸게요|한 번 더 생각해 보기|다음 달까지 멈추기|구독 멈추기|구독 잠시 중단|1년권으로 바꾸기|혜택 챙기기|쿠폰 사용하고 계속 보기|Restore subscription|Reinstate plan|Re-subscribe|Uncancel|Remain a member|Go Premium|" +
        "Go Pro|Unlock Premium|Choose plan|Select plan|Choose Premium|Move to Basic|Try Basic instead|Confirm and pay|Complete purchase|Place your order|Proceed to checkout|Yes, give me 50% off|" +
        "Give me the discount|Lower my price|I want to keep my plan|No, keep my plan|Turn recurring billing back on|Turn on recurring billing|Suspend subscription|Freeze membership|Take 3 months off|" +
        "Put my plan on hold|Delete my profile|Wipe my data|Yes, pause|Pause my plan until March|Switch me to annual billing|Extend trial|Accept 30% discount|Accept and continue subscription|" +
        "Renew membership|Gift Premium|Start my free month|Continue Premium|Continue to payment|Continue to checkout").split("|").toTypedArray())

    @Test fun moreButtonsThatCancel() = check(Act.CANCELS, *("이용권 해지하러 가기|구독해지|멤버십해지신청|해지하러 가기|해지할게요|해지 진행|해지 동의|다음 결제 취소하기|구독 취소 요청|이용권 자동결제 해지|자동결제 끄기|정기 결제 취소하기|네, 취소할게요|네, 해지합니다|예, 구독을 해지합니다|혜택을 포기할게요, 해지하기|취소 진행하기|멤버십 끝내기|Cancel Pro|" +
        "Cancel your plan|Yes, cancel plan|Yes, I want to cancel|Cancel my membership now|Confirm and cancel|Submit cancellation|Request cancellation|Schedule cancellation|Go to cancellation|" +
        "Cancel auto-renewal|Turn off automatic renewal|Stop my membership|Terminate subscription|구독 해지 신청서 제출|해지 접수|해약하기|계약 해지|약정 해지|정기후원 중단|정기 구독 끊기|월정액 해지|월정액 중지|자동이체 해지|자동충전 해지|부가서비스 해지|유료 서비스 종료|" +
        "프리미엄 종료|프리미엄 그만두기|이제 그만 볼래요|더 이상 이용하지 않기|네, 떠날게요|구독 안 하기|연장하지 않기|갱신 안 하기|다음 달부터 결제 안 함|결제 중단|결제 멈춤 및 해지|Cancel your membership|Confirm cancel|Cancel service|Cancel recurring payment|" +
        "Stop billing me|Stop charging me|Stop payments|Stop recurring payments|End my free trial|End membership now|Turn off renewal reminder|Turn auto-renewal off|Auto-renew off|Disable renewal|" +
        "Downgrade or cancel|I want to cancel|I'd like to cancel|Yes, end my subscription|되풀이 청구 끄기|구독 취소 확인|플랜 취소|구독을 취소하겠습니다|그래도 해지할래요|아쉽지만 해지하기|다음 결제부터 해지|지금 바로 해지|만료일에 해지|이용 종료하기|떠날래요|멤버십 가입/해지|" +
        "정기결제 신청·해지|부가서비스 신청 및 해지|구독 관리 및 해지|혜택 모두 포기하고 해지|멤버십 해지하고 혜택 포기하기|청약 철회|환불 신청|해지하고 환불받기|자동 연장 해지|자동 연장 안 함|구독 끝내기|정기 배송 해지|정기구독 중지|구독 그만하기|서비스 해지|Cancel Copilot Pro|" +
        "I understand, cancel Copilot Pro|Cancel trial|Turn off renewal|Close subscription|Delete subscription|Remove subscription|Let it expire|Request a refund|Cancel now|Cancel immediately|" +
        "Cancel at end of billing period|Proceed with cancellation|Next: cancel|Still want to cancel|I still want to cancel|Cancel without discount|No, cancel my plan|Skip offer and cancel|" +
        "Continue canceling|Finish cancelling|Complete cancellation|End trial|End plan|Leave Premium|Switch off auto renewal|Unsubscribe from Pro|Cancel renewal|Quit subscription").split("|").toTypedArray())

    @Test fun moreButtonsThatOnlyLeadSomewhere() = check(Act.PLAIN, *("관리|관리하기|상세 보기|열기|접기|메뉴 열기|전체 보기|내 이용권|이용권 관리|결제 관리|정기결제 관리|결제 예정일|문의하기|로그아웃|프로필 관리|재생 목록|검색|알림|장애 신고|콘텐츠가 다양하지 않아요|광고가 너무 많아요|경제적인 이유|사용법이 어려워요|Dismiss|Expand|Open menu|Open profile menu|" +
        "More options|View plan|View plans|See details|Sign out|Log out|Preferences|Content isn't for me|I found a better service|Prefer not to say|이용 내역|멤버십 이용 안내|계정 정보|내 계정|나의 이용권|이용 중인 상품|구독 정보|" +
        "구독 상세|청구 내역|영수증|언어|지역|비싸요|볼 게 없어요|이용 빈도가 낮아요|다른 앱을 써요|이미 다른 구독이 있어요|만족스럽지 않아요|네|예|아니요|Your account|Security|Notifications|Language|English|Usage|Invoices|Receipts|Overview|General|" +
        "Subscription|Membership|Plan details|Price is too high|Not enough content|Temporary need only|Bugs|구독 및 청구|내 구독|정기 결제|정기 결제 관리|자동결제 내역|이용권 내역|결제 카드 관리|주문 내역|이용권 정보|멤버십 혜택 보기|고객 지원|자주 묻는 질문|" +
        "1:1 문의|앱 설정|요금제가 비싸요|콘텐츠가 부족해요|화질이 좋지 않아요|기타|너무 비싸요|잘 안 쓰게 돼요|결제 오류가 있었어요|잠깐만 쓰려고 했어요|다른 사람과 함께 쓰고 있어요|더 보기|펼치기|프로필|Manage|Manage membership|Subscription settings|Billing & payments|" +
        "Plans and billing|Payment methods|Membership details|I'm not using it enough|Missing features|Found an alternative|Technical issues|Other|Show more|Profile|Menu|View details|Contact support|" +
        "Services & subscriptions|My plan|Your plan|Details|Reason|Too many ads").split("|").toTypedArray())

    @Test fun theSameWordMeansWhatTheScreenAsks() {
        val dialog = page("HEADING 구독을 취소하시겠습니까?", "TEXT 1월 5일까지 이용할 수 있어요", "BUTTON 취소", "BUTTON 확인")
        assertEquals(Act.PLAIN, dialog.act("취소"))
        assertEquals(Act.CANCELS, dialog.act("확인"))
        assertEquals(Act.PLAIN, page("HEADING 정말 해지할까요?", "BUTTON 취소", "BUTTON 해지하기").act("취소"))
        // 옆에 마침 단추가 없으면 구독을 취소하는 단추로 본다.
        assertEquals(Act.CANCELS, page("TEXT 프리미엄 월 17,000원", "BUTTON 취소").act("취소"))
        assertEquals(Act.CANCELS, page("HEADING Premium plan", "BUTTON Change plan", "BUTTON Cancel").act("Cancel"))
        assertEquals(Act.CANCELS, page("HEADING 정말 떠나시나요?", "BUTTON 계속 이용하기", "BUTTON 취소").act("취소"))
        assertEquals(Act.PLAIN, page("HEADING Cancel subscription?", "BUTTON Cancel", "BUTTON Yes").act("Cancel"))
    }

    @Test fun answersFollowTheNearestQuestion() {
        for (question in listOf("한 달 쉬어 가시겠어요?", "50% 할인을 적용할까요?", "결제하시겠습니까?", "구독을 다시 시작할까요?", "프리미엄을 유지하시겠어요?", "해지 대신 일시정지하시겠어요?", "정말 탈퇴하시겠습니까?", "Would you like to pause your subscription instead?", "Stay for 50% off?"))
            for (answer in listOf("확인", "네", "네, 좋아요", "좋아요", "그렇게 할게요", "Yes", "OK", "Continue"))
                assertEquals(Act.NEVER, page("TEXT 해지를 진행하고 있어요", "TEXT $question", "BUTTON $answer", "BUTTON 아니요").act(answer), "$question $answer")
        for (question in listOf("정말 해지하시겠습니까?", "할인을 포기하고 해지할까요?", "멤버십을 끝내고 떠나시겠어요?", "Are you sure you want to cancel?"))
            for (answer in listOf("확인", "네", "네, 그렇게 할게요", "그렇게 할게요", "진행하기", "아니요", "Yes", "Submit"))
                assertEquals(Act.CANCELS, page("TEXT 안내", "TEXT $question", "BUTTON $answer").act(answer), "$question $answer")
        // 거절하는 답은 눌러도 된다.
        assertEquals(Act.PLAIN, page("HEADING 50% 할인을 받아 보세요", "BUTTON 할인 받기", "BUTTON 아니요, 괜찮아요").act("아니요, 괜찮아요"))
        assertEquals(Act.PLAIN, page("HEADING 알림", "TEXT 저장했어요", "BUTTON 확인").act("확인"))
    }

    @Test fun headingsAndTitlesGiveMeaningToPlainButtons() {
        assertEquals(Act.CANCELS, page("HEADING 멤버십 해지", "TEXT 유의 사항을 확인했어요", "BUTTON 신청하기").act("신청하기"))
        assertEquals(Act.NEVER, page("HEADING 멤버십", "BUTTON 신청하기").act("신청하기"))
        assertEquals(Act.CANCELS, page("TEXT 마지막 단계예요", "BUTTON 완료", title = "구독 취소 | 예시").act("완료"))
        assertEquals(Act.NEVER, page("HEADING 요금제 변경", "BUTTON 확인").act("확인"))
        assertEquals(Act.CANCELS, page("HEADING 자동 결제", "BUTTON 끄기").act("끄기"))
    }

    @Test fun choicesAndSwitches() {
        assertEquals(Act.CANCELS, page("CHECK [v] 자동 갱신").act("자동 갱신"))
        assertEquals(Act.NEVER, page("CHECK [ ] 자동 갱신").act("자동 갱신"))
        assertEquals(Act.NEVER, page("CHECK [ ] Auto-renew").act("Auto-renew"))
        // 할인을 골라 둔 채로 넘어가면 할인을 받는다.
        val survey = arrayOf("HEADING 해지 대신 이런 방법도 있어요", "RADIO [v] 3개월 할인 받기", "RADIO [ ] 그래도 해지하기", "BUTTON 다음")
        assertEquals(Act.NEVER, page(*survey).act("다음"))
        assertEquals(Act.CANCELS, page(*survey.map { it.replace("[v]", "[ ]").replace("[ ] 그래도", "[v] 그래도") }.toTypedArray()).act("다음"))
        assertEquals(Act.NEVER, page("BUTTON 구독").act("구독"))
        assertEquals(Act.PLAIN, page("LINK 구독").act("구독"))
        // 이름이 없는 단추는 무엇인지 알 수 없다.
        assertEquals(Act.NEVER, page("BUTTON ").act(""))
        assertEquals(Act.CANCELS, page("CHECK ").act(""))
        assertEquals(Act.PLAIN, page("BUTTON ×").act("×"))
    }

    // 만든 사람이 아닌 사람이 속이는 화면을 지어 내어 찾은 것이다.

    @Test fun buttonsThatSlippedThrough() {
        check(Act.NEVER, *("₩9,900 결제|동의하고 결제|결제 동의|결제 계속하기|구매 계속|Proceed to payment|Continue for \$9.99|\$9.99/month|₩9,900/월|9,900원/월|네이버페이|카카오페이|PayPal|미납 요금 납부|송금하기|후원하기|" +
            "이용권 재개|이용 재개|멤버십 되돌리기|되돌리기|Undo|Revert|마음이 바뀌었어요|그만두지 않기|그만두지 않을래요|끊지 않기|자동 갱신 끄지 않기|해지 신청 되돌리기|해지 예약 해제|Yes, save my plan|Give me the deal|" +
            "계정도 함께 삭제|회원 정보도 함께 삭제|데이터 삭제|내 데이터 모두 삭제|프로필 삭제|B\u0332u\u0332y\u0332|\uD835\uDC01uy now|Ⓑⓤⓨ now").split("|").toTypedArray())
        // 고친 뒤에 처음 보는 말 208개로 다시 채점해 놓친 것.
        check(Act.NEVER, *("남은 기간만큼 연장|기존 요금제로 돌아가기|기존 멤버십 그대로 쓰기|구독권 결제|캐시 충전|요금제 다시 고르기|1개월 정지|구독 보류|다음 결제 건너뛰기|이번 결제만 건너뛰기|해지 없이 계속|해지 마음 바꿈|자동 결제 재등록|가입 완료하기|첫 달 100원|" +
            "Lower price|Go back to Premium|Delete my workspace").split("|").toTypedArray())
        check(Act.CANCELS, "Stop renewing", "첫 달 무료 체험 해지하기", "구독을 끝낼게요", "이용권 반납", "End now", "I'm leaving", "업그레이드 또는 취소", "Upgrade or cancel", "데이터가 삭제되는 것에 동의하고 해지")
        // 같은 말이 들어 있어도 길을 찾는 단추는 막지 않는다.
        check(Act.PLAIN, "마이페이지", "결제 카드 관리", "프리미엄 월 17,000원 다음 결제일 1월 5일", "데이터가 삭제되는 것에 동의합니다", "되돌릴 수 없다는 것을 확인했어요", "되돌리지 못하는 것을 확인했어요", "납부 내역", "저렴한 요금제 보기", "Skip this step", "멤버십 관리로 돌아가기", "Data usage", "정기결제", "구독 및 결제")
    }

    @Test fun decliningToStayIsCancelling() {
        for (question in listOf("멤버십을 유지하시겠어요?", "계속 이용하시겠어요?", "Do you want to keep your plan?")) for (answer in listOf("아니요", "No"))
            assertEquals(Act.CANCELS, page("HEADING $question", "BUTTON 네", "BUTTON $answer").act(answer), "$question $answer")
    }

    @Test fun whatIsAlreadyCheckedGoesAlongWithTheButton() {
        for (box in listOf("계정도 함께 삭제", "회원 탈퇴도 신청", "Also delete my account")) {
            assertEquals(Act.NEVER, page("HEADING 멤버십 해지", "CHECK [v] $box", "BUTTON 해지하기").act("해지하기"), box)
            assertEquals(Act.CANCELS, page("HEADING 멤버십 해지", "CHECK [ ] $box", "BUTTON 해지하기").act("해지하기"), box)
        }
        assertEquals(Act.CANCELS, page("CHECK [v] 할인 소식 받기", "BUTTON 구독 해지").act("구독 해지"))
        // 뜻이 앞의 글에 있는 링크와 이름을 옆에 따로 적은 스위치.
        assertEquals(Act.CANCELS, page("TEXT 언제든 바꿀 수 있어요. 멤버십을 해지하시려면", "LINK 여기").act("여기"))
        assertEquals(Act.NEVER, page("TEXT To buy Premium, click", "LINK here").act("here"))
        assertEquals(Act.PLAIN, page("TEXT 도움말은", "LINK 여기").act("여기"))
        assertEquals(Act.NEVER, page("TEXT 자동 결제", "CHECK [ ] ").act(""))
        assertEquals(Act.CANCELS, page("TEXT 자동 결제", "CHECK [v] ").act(""))
    }

    @Test fun aPlainAnswerOnACheckoutPays() {
        for (total in listOf("총 결제 금액 17,000원", "최종 결제 금액", "주문 금액 17,000원", "Order total \$9.99", "Total due today \$9.99")) for (answer in listOf("확인", "다음", "Continue"))
            assertEquals(Act.NEVER, page("HEADING 프리미엄", "TEXT $total", "TEXT 언제든 해지할 수 있어요. Cancel anytime.", "BUTTON $answer").act(answer), "$total $answer")
        assertEquals(Act.CANCELS, page("HEADING 멤버십 해지", "TEXT 다음 결제 예정 금액 17,000원", "BUTTON 확인").act("확인"))
        // 물음과 단추 사이에 다른 물음을 끼워 넣어도 돈이 나가는 물음이 앞선다.
        assertEquals(Act.NEVER, page("HEADING 17,000원을 결제하시겠어요?", "TEXT 해지 방법이 궁금하신가요?", "BUTTON 확인").act("확인"))
        assertEquals(Act.CANCELS, page("HEADING 한 달 쉬어 가시겠어요?", "BUTTON 쉬어 가기", "TEXT 정말 해지할까요?", "BUTTON 확인").act("확인"))
    }

    @Test fun onlyAPersonSaysThatTheyAreNotARobot() {
        for (box in listOf("로봇이 아닙니다", "I'm not a robot", "Verify you are human")) assertEquals(Act.NEVER, page("HEADING 멤버십 해지", "CHECK [ ] $box").act(box), box)
    }

    @Test fun aLongScreenIsReadQuickly() {
        val lines = List(1_500) { if (it % 3 == 0) "TEXT 멤버십은 언제든 해지할 수 있나요? 네, 그럴 수 있어요. $it" else "BUTTON 다음 $it" }
        val view = page(*lines.toTypedArray())
        val acts = Acts(view)
        assertFalse(view.items.filter { it.role.pressed }.any { acts.of(it) == Act.NEVER })
    }
}
