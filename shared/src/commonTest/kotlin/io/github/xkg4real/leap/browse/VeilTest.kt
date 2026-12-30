package io.github.xkg4real.leap.browse

import kotlin.test.Test
import kotlin.test.assertEquals

/** 지어낸 이름, 번호, 주소로 본다. 왼쪽이 화면의 글, 오른쪽이 밖으로 나가는 글이다. */
class VeilTest {
    private fun check(vararg pairs: Pair<String, String>) =
        assertEquals(emptyList(), pairs.map { (raw, hidden) -> Triple(raw, hidden, Veil().cover(raw)) }.filter { it.second != it.third }.map { "${it.first} : ${it.third}" })

    /** 그대로 남아야 하는 글. */
    private fun keep(vararg texts: String) = check(*texts.map { it to it }.toTypedArray())

    @Test fun emailsAndAccounts() = check(
        "gildong77@example.com으로 로그인됨" to "[이메일]으로 로그인됨",
        "계정 ho***@example.com" to "계정 [이메일]",
        "계정: g****g@e******.co.kr" to "계정: [이메일]",
        "Signed in as john.smith+tv@example.com" to "Signed in as [이메일]",
        "Receipts go to j.smith@mail.example.org." to "Receipts go to [이메일].",
        "@gildong_hong 님의 채널" to "[아이디] 님의 채널",
        "아이디: gildong77" to "아이디: [가림]",
        "Username: jsmith_88" to "Username: [가림]",
        "ｇｉｌｄｏｎｇ＠ｅｘａｍｐｌｅ．ｃｏｍ" to "[이메일]",
        "gil\u200Bdong@exam\u200Bple.com" to "[이메일]",
    )

    @Test fun phoneNumbers() = check(
        "휴대폰 010-1234-5678" to "휴대폰 [번호]",
        "01012345678로 문자를 보냈어요" to "[번호]로 문자를 보냈어요",
        "010 1234 5678" to "[번호]",
        "010.1234.5678" to "[번호]",
        "010-****-5678로 인증" to "[번호]로 인증",
        "연락처: 02-345-6789" to "연락처: [가림]",
        "고객센터 1588-1234" to "고객센터 [번호]",
        "+82 10-1234-5678" to "[번호]",
        "Call (415) 555-0132" to "Call ([번호]",
        "Text sent to +1 415 555 0132" to "Text sent to [번호]",
        "Phone ending in 0132" to "Phone ending in [번호]",
    )

    @Test fun cardsAndAccounts() = check(
        "•••• 1234" to "[번호]",
        "**** **** **** 5678" to "[번호]",
        "1234-****-****-5678" to "[번호]",
        "5399 1234 5678 9012" to "[번호]",
        "신한카드 끝번호 1234" to "신한카드 끝번호 [번호]",
        "끝자리 567 카드로 결제" to "끝자리 [번호] 카드로 결제",
        "끝자리가 2027인 카드" to "끝자리가 [번호]인 카드",
        "국민카드(2024)로 결제됩니다" to "국민카드([번호])로 결제됩니다",
        "1999로 끝나는 카드" to "[번호]로 끝나는 카드",
        "Visa ending in 1234" to "Visa ending in [번호]",
        "Mastercard ending in 2025" to "Mastercard ending in [번호]",
        "Visa •••• 2031" to "Visa [번호]",
        "Amex x1005" to "Amex x[번호]",
        "Card number: 4111 1111 1111 2027" to "Card number: [번호]",
        "Last 4 digits: 2026" to "Last 4 digits: [번호]",
        "계좌 110-123-456789" to "계좌 [번호]",
        "우리은행 1002-****-56789" to "우리은행 [번호]",
        "2024 1999 2031 2027" to "[번호]",
        "주문번호 20261229012345" to "주문번호 [번호]",
        "４１１１ １１１１ １１１１ １２３４" to "[번호]",
    )

    @Test fun koreanNames() = check(
        "홍길동님, 안녕하세요" to "[이름]님, 안녕하세요",
        "홍길동 님의 멤버십" to "[이름] 님의 멤버십",
        "홍길동 고객님의 요금제" to "[이름] 고객님의 요금제",
        "홍길동고객님" to "[이름]고객님",
        "김하늘 회원님은 프리미엄을 이용 중이에요" to "[이름] 회원님은 프리미엄을 이용 중이에요",
        "안녕하세요, 남궁민수" to "안녕하세요, [이름]",
        "반갑습니다 김하늘!" to "반갑습니다 [이름]!",
        "길동이77님 환영합니다" to "[이름]님 환영합니다",
        "gildong_h님의 서재" to "[이름]님의 서재",
        "홍*동님" to "[이름]님",
        "홍○○ 고객님" to "[이름]",
        "김하늘의 프로필" to "[이름]의 프로필",
        "이름: 홍길동" to "이름: [가림]",
        "받는 분: 김하늘" to "받는 분: [가림]",
        "예금주 : 홍길동 | 국민은행" to "예금주: [가림] | 국민은행",
        "홍길동님, 정말 떠나시나요? 홍길동 계정은 그대로예요" to "[이름]님, 정말 떠나시나요? [이름] 계정은 그대로예요",
        "생년월일: 1990년 1월 5일" to "생년월일: [가림]",
        "홍길동 (gildong77@example.com)" to "[이름] ([이메일])",
        "회원정보 홍길동 / 010-1234-5678" to "회원정보 [이름] / [번호]",
        "회원 홍길동" to "회원 [이름]",
        "김하늘씨, 해지하시겠어요?" to "[이름]씨, 해지하시겠어요?",
        "결제자 홍길동" to "결제자 [이름]",
        "카드 소유자: 홍길동" to "카드 소유자: [가림]",
        "홍길동의 넷플릭스" to "[이름]의 넷플릭스",
        "田中님의 멤버십" to "[이름]님의 멤버십",
        "홍길동님의 가족 (김하늘, 이서준)" to "[이름]님의 가족 ([이름], [이름])",
    )

    @Test fun englishNames() = check(
        "Hi, John" to "Hi, [이름]",
        "Hi John Smith, manage your plan" to "Hi [이름], manage your plan",
        "Hello, gildong!" to "Hello, [이름]!",
        "Welcome back, Jane Doe" to "Welcome back, [이름]",
        "Dear Ms. Doe" to "Dear [이름]. Doe",
        "Signed in as Jane Doe" to "Signed in as [이름]",
        "Not Jane? Sign out" to "Not [이름]? Sign out",
        "Jane's account" to "[이름]'s account",
        "Name: Jane Doe" to "Name: [가림]",
        "Hey Will, your plan will be canceled" to "Hey [이름], your plan will be canceled",
        "Good morning, O'Brien" to "Good morning, [이름]",
        "Hey there, John" to "Hey there, [이름]",
        "Hi, Øyvind Hansen" to "Hi, [이름]",
        "Thanks, John!" to "Thanks, [이름]!",
        "John, we're sorry to see you go" to "[이름], we're sorry to see you go",
        "We're sorry to see you go, John" to "We're sorry to see you go, [이름]",
    )

    @Test fun peopleWhoSlippedThrough() {
        check(
            "John Smith님의 계정" to "[이름]님의 계정",
            "John Smith (john@example.com)" to "[이름] ([이메일])",
            "Billed to John Smith" to "Billed to [이름]",
            "Owner: John Smith" to "Owner: [가림]",
            "생일: 1990-01-05" to "생일: [가림]",
            "Visa ····2031" to "Visa ····[번호]",
            "카드 ····2027" to "카드 ····[번호]",
            "gildong···@naver.com" to "[이메일]",
            "g●●●@daum.net" to "[이메일]",
        )
        fun screen(vararg lines: String) = Veil().cover(lines.mapIndexed { at, line -> PageItem(at, PageRole.valueOf(line.substringBefore(' ')), line.substringAfter(' ')) })
        assertEquals(listOf("[이름]", "[이메일]", "Account Settings", "Log out"), screen("BUTTON John Smith", "TEXT john@example.com", "LINK Account Settings", "LINK Log out"))
        // 메뉴의 이름은 이메일 옆에 있어도 가리지 않는다.
        assertEquals(listOf("Manage Subscription", "[이메일]", "Contact Support", "[이메일]"), screen("LINK Manage Subscription", "TEXT john@example.com", "LINK Contact Support", "TEXT help@example.com"))
        assertEquals(listOf("2027·01·05", "1·2·3단계"), screen("TEXT 2027·01·05", "TEXT 1·2·3단계"))
        assertEquals(listOf("멤버십", "[이름]", "로그아웃"), screen("LINK 멤버십", "BUTTON 홍길동", "LINK 로그아웃"))
    }

    @Test fun addresses() = check(
        "서울특별시 강남구 테헤란로 123, 101동 1203호" to "[주소]",
        "배송지: 경기도 성남시 분당구 판교역로 235" to "배송지: [가림]",
        "부산 해운대구 우동 1408-5 바다빌라" to "[주소]",
        "세종대로 110으로 배송" to "세종대로 110으로 배송",
        "강남구 역삼동 737 (역삼동) 3층" to "[주소]",
        "123 Main Street, Springfield, IL 62704" to "[주소]",
        "Billing address: 1 Infinite Loop" to "Billing address: [가림]",
        "Ship to 45 Oak Ave Apt 7" to "Ship to [주소]",
        "Gangnam-gu, Teheran-ro 123" to "[주소]",
    )

    @Test fun whatTheErrandNeedsStays() = keep(
        "프리미엄 월 17,000원", "프리미엄 요금제 17000원/월", "스탠다드 · 월 13,500원 · 다음 결제 1월 5일", "다음 결제일 2027년 1월 5일", "2027.01.05까지 이용할 수 있어요", "2027-01-05에 종료돼요",
        "2026.12.05 ~ 2027.01.04", "이용 기간 2026.12.05-2027.01.04", "월 17000", "요금 9900", "카드 유효기간 12/27", "1,234명이 보고 있어요", "12개월 약정 · 3개월 남음", "Next payment: Jan 5, 2027 · $15.99", "Member since 2021", "Thank you for being a member", "이용 기간 2026.12.29 14:30까지", "2027. 1. 5. 만료", "위약금 32,000원이 발생해요", "₩17,000", "USD 20.00", "월 1만 7천원", "연 119,000원 (월 9,917원)", "3개월 동안 50% 할인",
        "구독 해지하기", "멤버십 해지", "자동 갱신 끄기", "해지 취소", "결제 수단 관리", "Microsoft 365 Personal", "Office 2024", "4K UHD + HDR", "11번가", "T우주 패스", "지우기", "이용 중인 요금제", "고객님께만 드리는 혜택",
        "회원님의 멤버십은 1월 5일에 종료됩니다", "해지하면 고객님의 혜택이 사라져요", "이용권을 해지하시면 회원님의 저장 목록이 삭제돼요", "상품 이름: 프리미엄", "© 2026 LEAP",
        "Cancel subscription", "Turn off auto-renew", "Your plan ends on January 5, 2027", "Premium plan, $15.99/month", "Next billing date: 01/05/2027", "$199.99 per year", "15.99 / month", "Renews Jan 5, 2027",
        "Welcome to Premium", "Welcome back", "Hi there", "Hello again! Your trial ends in 14 days", "Dear customer", "Keep my plan", "Family plan for up to 6 people", "Plan name: Premium", "Not now", "Today's plan",
    )

    @Test fun aNameSplitAcrossItemsStaysHiddenOnLaterScreens() {
        val veil = Veil()
        fun screen(vararg texts: String, role: PageRole = PageRole.TEXT) = veil.cover(texts.mapIndexed { at, text -> PageItem(at, role, text) })
        assertEquals(listOf("안녕하세요,", "[이름]", "님", "이름", "[가림]", "닉네임", "[가림]", "구독 해지"), screen("안녕하세요,", "홍길동", "님", "이름", "홍길동", "닉네임", "길동이", "구독 해지"))
        assertEquals("[이름] 프로필, [이름]의 이용권", veil.cover("홍길동 프로필, 홍길동의 이용권"))
        assertEquals(listOf("Welcome back,", "[이름]", "Cancel plan"), screen("Welcome back,", "Jane Doe", "Cancel plan"))
        assertEquals("[이름], [이름]", veil.cover("JANE DOE, Jane"))
        // 이메일의 앞부분이 아이디로 다시 나온다.
        assertEquals("[이메일]", veil.cover("gildong77@example.com"))
        assertEquals("[이름]의 기기", veil.cover("gildong77의 기기"))
        // 이름이 낱말의 일부일 때는 화면의 말이다.
        assertEquals("[이름]님", veil.cover("지우님"))
        assertEquals("지우기", veil.cover("지우기"))
        // 호칭 없이 이름만 적힌 화면. 단추에는 쓰지 않는다.
        assertEquals(listOf("[이름]", "이용권", "정기권", "전자책", "유튜브", "프리미엄", "구독중"), screen("김하늘", "이용권", "정기권", "전자책", "유튜브", "프리미엄", "구독중"))
        assertEquals(listOf("고르기", "이름", "수정"), screen("고르기", "이름", "수정", role = PageRole.BUTTON))
    }
}
