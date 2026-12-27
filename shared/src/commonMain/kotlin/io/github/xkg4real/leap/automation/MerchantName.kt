package io.github.xkg4real.leap.automation

private const val WON = "[-−]?(?:(?:[₩￦]|KRW) ?[0-9][0-9,]{0,19}(?: ?원)?|[0-9][0-9,]{0,19} ?원(?=[^가-힣]|$|이|을|를|은|에|의|정|중|일시불|승인|결제|취소|환불|잔액|누적|출금|입금|사용|이용|할부|적립))"
private const val FOREIGN = "[-−]?(?:(?:USD|EUR|JPY|CNY|GBP) ?[0-9][0-9.,]{0,19}[0-9]|(?:USD|EUR|JPY|CNY|GBP) ?[0-9]|(?<![0-9:/.,])[0-9][0-9.,]{0,19} ?(?:(?:USD|EUR|JPY|CNY|GBP)(?![A-Z])|(?:달러|유로|엔|위안|파운드)(?:(?![가-힣])|(?=(?:을|를|이|가)(?![가-힣])))))"
internal const val MONEY = "(?:$WON|$FOREIGN)"

/** 카드 문자에 가려서 적힌 이용자 이름. "정*아님"의 "아님"이 거래 실패 문구로 읽히지 않게 먼저 지운다. */
internal val maskedPerson = Regex("(?<![가-힣])(?:[가-힣][*○●〇]{1,2}[가-힣]?|[가-힣]{2}[*○●〇])(?: ?(?:고객 ?)?님(?:의|께서|이)?)?(?![가-힣*○●〇])")

/** 금액, 상태, 그 밖에 뜻을 아는 글, 카드 이름을 지운 자리. 남은 글이 무엇과 붙어 있었는지 알아야 한다. */
private const val PAID = '\u0001'
private const val STATE = '\u0002'
private const val KNOWN = '\u0003'
private const val CARD = '\u0004'
private const val EDGE = "\\n\u0001-\u0004"

internal const val TIME = "(?:(?:오전|오후|AM|PM) ?)?(?<![0-9.])[0-9]{1,2}(?::[0-9]{2}(?::[0-9]{2})?(?![0-9])|시 ?[0-9]{1,2}분)"
internal const val DATE = "(?:(?<![0-9])(?:20)?[0-9]{2}[./-] ?[0-9]{1,2}[./-] ?[0-9]{1,2}(?![0-9])|(?:[0-9]{4}년 ?)?(?<![0-9])[0-9]{1,2}월 ?(?:3[01]|[12][0-9]|0?[1-9])일|(?<![0-9])[0-9]{1,2}/[0-9]{1,2}(?![0-9])|" +
    "(?<![0-9])[0-9]{1,2}[.-][0-9]{1,2}(?= ?(?:\\(?[월화수목금토일](?:요일)?\\)? ?)?[0-9]{1,2}(?::|시)))(?: ?\\(?[월화수목금토일](?:요일)?\\)?(?![가-힣A-Z]))?"
/** 날짜와 시각이 붙어 있으면 이미 일어난 거래를 적은 자리일 때가 많다. */
internal val timestamp = Regex("$DATE[ \n]*$TIME")

internal const val ISSUER = "(?:KB국민|국민|신한|삼성|현대|롯데|하나|우리|NH농협|농협|NH|BC|비씨|씨티|CITI|IBK기업|기업|IBK|KB|SC제일|카카오|토스|케이|K|새마을금고|MG|신협|SH수협|수협|우체국|트래블|" +
    "BNK부산|BNK경남|BNK|부산|경남|광주|전북|제주|대구|IM|JB|DGB|KJ|SC|KDB산업|산업|SHINHAN|SAMSUNG|HYUNDAI|LOTTE|HANA|WOORI)"

/**
 * 카드 승인 문구에서 결제처 이름만 찾는다. 아는 요소(카드, 이용자, 날짜, 금액, 상태)를 모두 지우고 남은 조각이
 * 하나일 때만 이름으로 본다. 설명할 수 없는 글이 하나라도 더 있으면 짐작하지 않는다.
 * 사람 이름, 전화번호, 계좌번호, 주문번호로 보이는 값은 어떤 경우에도 돌려주지 않는다.
 */
internal object MerchantName {
    // 이름이 짧거나 다른 상호의 일부라서 따로 적어 두는 상점. 목록에 없어도 카드 문구의 자리로 읽을 수 있다.
    private val knownShops = listOf(
        "스타벅스", "배달의민족", "쿠팡", "쿠팡이츠", "요기요", "올리브영", "이마트", "이마트24", "다이소", "마켓컬리", "무신사",
        "GS25", "CU", "세븐일레븐", "홈플러스", "롯데마트", "코스트코", "이디야커피", "메가MGC커피", "컴포즈커피", "투썸플레이스",
        "파리바게뜨", "뚜레쥬르", "맥도날드", "버거킹", "롯데리아", "카카오T", "본죽", "던킨", "공차", "이디야", "김가네", "써브웨이",
        "한샘몰", "예스24", "지마켓", "11번가", "오늘의집", "하이마트", "하나로마트", "유니클로", "이케아", "교보문고",
    )

    /** 앞이 비어 있는 자리. 아이폰의 정규식은 `(?<![^...])`를 만나면 글자마다 처음까지 되짚어 긴 글에서 느려진다. */
    private const val START = "(?:^|(?<=[$EDGE]))"
    private const val LEFT = "(?<![가-힣A-Z0-9])"
    private const val CARD_NUMBER = "(?:\\([0-9*]{3,9}\\)|[*]{2,4} ?[0-9]{4}(?![0-9,])|[0-9][0-9*]{3}(?![0-9,]))"
    // "카드승인", "정상승인", "체크카드 결제"처럼 이어 쓴 상태도 낱말의 합으로 읽는다.
    private const val STATUS = "(?:승인|취소|환불|현장결제|매출|거래|원거래|당초|최초|무이자|할부|통장|결제|사용|이용|출금|재입금|입금|납부|이체|자동|정기|일시불|완료|안내|알림|내역|합계|체크|신용|카드(?:로|에서)?|주문|예매|반품|부분|일부|전체|전액|QR|바코드|정상|처리|해외|국내|됨)"
    // "승인되었습니다", "결제가 완료됐어요"처럼 끝난 결제나 취소만 말하는 서술어.
    private const val VERB = "(?:(?:정상(?:적으로)?|부분|일부|전체|전액|승인|결제) ?)?(?:승인|결제|취소|환불|처리|완료)(?:이|가|를)?(?: ?(?:정상|정상적으로|잘))? ?(?:승인|완료|취소|처리|환불)? ?(?:되었|됐|했|하셨|하였)(?:습니다|어요|음)[.!~]*"
    // 카드사 앱과 결제 앱의 이름. 알림 제목이나 첫 줄에 온다.
    private const val APP = "(?:KB PAY|NH ?PAY|신한 ?SOL ?페이|SOL ?페이|하나 ?PAY|디지로카|페이북|우리 ?WON ?(?:카드|뱅킹|페이)|모니모|I-ONE ?BANK|SAMSUNG WALLET|삼성월렛|씨티모바일|SOL ?트래블|스마일페이|SSG ?PAY|SSG페이|L[.]?PAY|엘페이|" +
        "쿠페이(?:머니)?|트래블월렛|트래블로그|트래블러스|제로페이|차이|핀크|토스|카카오뱅크|케이뱅크|토스뱅크|카카오톡)"
    private const val COUNTRY = "(?:미국|일본|중국|영국|프랑스|독일|스페인|이탈리아|네덜란드|아일랜드|스위스|캐나다|호주|싱가포르|홍콩|대만|베트남|태국|필리핀|USA?|JPN?|GBR?|FRA?|DEU?|IRL|SGP?)"

    /** [needs]는 이 규칙에 맞는 글이면 꼭 하나는 들어 있는 글자. 하나도 없으면 정규식을 돌리지 않아 긴 글도 빨리 읽는다. */
    private class Noise(pattern: String, private val mark: Char, private val needs: String = "") {
        private val regex = Regex(pattern)
        fun erase(text: String): String = if (needs.isEmpty() || text.any { it in needs }) regex.replace(text, mark.toString()) else text
    }
    private const val DIGITS = "0123456789"

    private val noise = listOf(
        Noise("(?:WEB|웹|국제|국외) ?발신", KNOWN),
        Noise("$LEFT(?:$STATUS ?){1,6}[:：]", STATE, ":："),
        Noise("(?:무이자 ?)?(?:할부 ?)?(?<![0-9])[0-9]{1,2} ?개월(?: ?(?:무이자 ?)?할부)?(?![가-힣])", STATE),
        Noise("(?:승인|거래|주문|카드|계좌|결제|예약|관리|회원|고객)번호 ?[:：]? ?[A-Z0-9*.-]+", KNOWN),
        Noise("$LEFT(?:$ISSUER(?:카드|은행|뱅크)?|카드|체크|신용)(?: ?체크(?:카드)?| ?신용(?:카드)?)? ?$CARD_NUMBER", CARD),
        // "NH올바른카드", "KB국민 톡톡(1907)", "하나카드 1Q DAILY+(9*9*)"처럼 상품 이름이 카드 번호 앞에 온다.
        Noise("$LEFT$ISSUER(?:카드|은행|뱅크)? ?[가-힣A-Z0-9 +:&.]{1,18}? ?(?:\\([0-9*]{3,9}\\)|(?<=[ 가-힣A-Z])[0-9][*][0-9][*])", CARD, "(*"),
        Noise("$START[^$EDGE]{0,12}(?:체크카드|신용카드) ?\\([0-9*]{3,5}\\)", CARD, "("),
        Noise("$START(?:$APP|$ISSUER)(?= (?:$STATUS)| ?[,$EDGE]| ?$)", CARD),
        // 알림 제목으로 오는 은행 앱 이름. "KB스타알림", "NH스마트알림"
        Noise("$START$ISSUER ?[가-힣A-Z]{0,6}(?:알림|알리미|뱅킹)(?= ?[$EDGE]| ?$)", CARD),
        Noise("$LEFT$ISSUER ?(?:[가-힣]{0,3} ?체크카드|신용카드|카드|CARD|은행|뱅크|뱅킹|BANK|체크)(?:(?![가-힣A-Z0-9])|(?=승인|취소|결제|사용))", CARD),
        Noise("$LEFT(?:VISA|MASTERCARD|MASTER|AMEX|JCB|UNIONPAY)?(?: ?[•·]{2,4} ?[0-9]{4})(?:\\(으\\)로)?", CARD, "•·"),
        Noise("$LEFT(?:VISA|MASTERCARD|AMEX|UNIONPAY)(?![가-힣A-Z0-9])", CARD),
        // "현대카드MX"처럼 상품 이름이 카드 이름에 붙는다.
        Noise("$LEFT$ISSUER(?:카드|체크|뱅크)[A-Z][A-Z0-9]{0,8}(?![가-힣A-Z0-9])", CARD),
        Noise("$LEFT[가-힣A-Z]{1,8}체크(?:카드)?(?:(?![가-힣A-Z0-9])|(?=승인|취소))", CARD),
        Noise("$LEFT[0-9*-]{2,}[*][0-9*-]*", KNOWN, "*"),
        Noise(maskedPerson.pattern + "(?: ?\\([0-9*]{3,9}\\))?", KNOWN, "*○●〇"),
        Noise("$LEFT[가-힣]{2,4} ?님(?:의|께서|께|이)?(?![가-힣])", KNOWN, "님"),
        Noise("$LEFT(?:고객|회원)님?(?:의|께서)?(?![가-힣])", KNOWN),
        // 뜻을 모르는 항목은 줄째 지운다. 상품명이나 예금주를 결제처로 쓰지 않는다.
        Noise("$START[가-힣 ]{1,10} ?[:：][^$EDGE]*", KNOWN, ":："),
        Noise("(?:이용)? ?문의[^\\n]*", KNOWN),
        Noise("\\([^()\\n]{0,60}(?:수 있음|기준|참고)[^()\\n]{0,60}\\)", KNOWN, "("),
        Noise("\\($COUNTRY\\)", KNOWN, "("),
        Noise("\\(?(?<![0-9])[0-9]{2,4}-[0-9]{3,4}(?:-[0-9]{4})?\\)?", KNOWN, "-"),
        Noise("(?:[가-힣]{0,4}(?:일시|시각|일자|날짜|시간) ?)?$DATE", KNOWN, DIGITS),
        Noise(TIME, KNOWN, DIGITS),
        Noise("(?:(?:총|이번 ?달|당월|(?:출금|결제|거래|이용|사용) ?후) ?)?(?:누적|누계|잔액|잔고|한도)(?:액|금액|이용금액|사용액|은)? ?[:：]? ?$MONEY", KNOWN, DIGITS),
        Noise("(?:\\(?[가-힣]{0,6} ?금액\\)? ?[:：]? ?)?$MONEY(?:이|을|를)?", PAID, DIGITS),
        // "토스머니로 결제했어요", "외화통장에서 결제", "카카오페이머니로 환불되었습니다"
        Noise("$LEFT[가-힣A-Z]{0,8} ?(?:카드|머니|페이|포인트|계좌|통장)(?:으로|로|에서) ?(?:$VERB|결제|사용|환불)(?![가-힣])", STATE),
        Noise("$LEFT[가-힣A-Z]{0,8}(?:카드|머니|페이)로(?![가-힣A-Z0-9])", KNOWN),
        Noise("$LEFT[가-힣]{0,8}(?:통장|계좌)(?: ?\\([0-9*]{3,9}\\))?(?![가-힣A-Z0-9])", KNOWN),
        Noise("$LEFT(?:승인|결제|구매|주문)(?:이|가)? ?취소되어", STATE),
        Noise("$LEFT(?:$VERB|돌려 ?(?:받았|드렸)(?:어요|습니다)[.!~]*)", STATE),
        Noise("$LEFT(?:$STATUS ?){1,12}(?![가-힣A-Z])", STATE),
    )

    // 항목 이름이 두 개인 "가맹점명/금액: 새봄카페/4,500원"도 있다.
    private const val SHOP_LABEL = "(?:(?:이용|승인|취소|사용|결제) ?)?(?:가맹점명?|상점명?|상호명?|가게명|업체명|매장명|교환처|사용처|이용처|결제처|구매처|판매처|판매자명?|(?:판매자 ?)?스토어)"
    private val shopLabel = Regex(
        "(?:^|[\\s|,])(?:$SHOP_LABEL|가게|음식점)(?:/[가-힣]{2,4})? *[:：] *|\\[$SHOP_LABEL\\] *|(?:^|\\n)$SHOP_LABEL(?: *[|] *| +)"
    )
    // 은행 문자의 "내용", "적요"는 상점일 때도 사람일 때도 있어 이름의 앞부분으로만 지운다.
    private val leadingLabel = Regex("^(?:$SHOP_LABEL|적요|내용|거래처) ?[:：]? ?(?=[^ ])")
    private val endField = Regex("""[\n\r|,;/]| +(?:승인|취소|해외|일시불|결제|잔액|누적|금액|[₩￦]|$MONEY|(?:KRW|USD|EUR|JPY|CNY|GBP)(?![A-Z]))""")
    // "버거킹 신도림점에서 11,700원 결제했어요", "마켓컬리에서 결제하신 38,640원이 정상 승인되었습니다", "새봄카페에서 KB국민카드로 4,500원을 결제"
    private val paidAt = Regex("""(?:^|\n|\] ?)([^\n\]]{2,40}?)에서 (?:결제하신 |[가-힣A-Z ]{0,10}(?:카드|머니|페이|체크)로 )?(?:$MONEY(?:을|를|이)?|결제한 금액을)(?= |\n|$)""")
    private val endings = listOf("니다", "어요", "해요", "세요", "예요", "에요", "네요", "군요")
    private val sentence = Regex("(?:${endings.joinToString("|")})[.!~]*$")
    // 결제처를 말하지 않는 인사와 안내. 지워도 뜻이 달라지지 않는다.
    private val courtesy = Regex("(?:감사합니다|감사해요|바랍니다|확인하세요|확인해 ?(?:주세요|보세요)|문의하세요|알려 ?드려요|알려 ?드립니다|알려드릴게요)[.!~]*$")
    // 결제 내용과 한 줄에 적히기도 하는 인사. "오늘도 즐거운 하루 되세요", "이용해 주셔서 감사합니다"
    private val greeting = Regex("(?:(?:(?:(?<![가-힣])(?:오늘도|오늘|언제나|항상|늘|기분|행복|건강|사랑|가득) ?)*(?:[가-힣]{1,3}[은한운] ?)?하루 ?(?:되|보내)세요|(?:[가-힣]+ ?주셔서 ?)?감사(?:합니다|해요))[.!~ ]*)+$")
    private val shortcut = Regex("^[^0-9]*(?:보러|쓰러|바로) ?가기[.!~]*$")
    // "[마이페이지] 주문내역 바로가기"의 대괄호는 상점이 아니라 앱의 메뉴다.
    private val menu = Regex("마이 ?페이지|고객 ?센터|상담|더 ?보기|질문|문의|채널|리뷰|후기|메뉴|알림|설정|홈페이지|(?:^| )(?:앱|어플)$")
    private val receiptLink = Regex("^\\[[^\\]\\n]{1,40}\\](?= ?(?:주문|결제|구매|영수증))")
    private val afterTime = Regex("""(?<![0-9])[0-9]{1,2}/[0-9]{1,2}[ \n]+[0-9]{1,2}:[0-9]{2}[ \n]+""")
    private val bullet = Regex("(?:^|(?<=\n))[■▶▷●○•※◆◇★☆✔✅▪-] *(?=[가-힣A-Z])")
    // "6,100원/일시불/모루", "새봄카페 · 4,500원". 날짜의 빗금과 APPLE.COM/BILL, 이름 속 가운뎃점은 나누지 않는다.
    private val separator = Regex(" *[|;] *| +[·/-] +|, +|(?<=[가-힣)]),(?=[가-힣(])|(?<![0-9A-Z])/|/(?![0-9A-Z])|(?<=[0-9])/(?=[A-Z])|(?<=[A-Z])/(?=[0-9])")
    // "[KB]"나 "[단골순대국]"은 따로 떼어 읽고, "롯데마트[서울역점]"처럼 이름에 붙은 괄호는 남긴다.
    private val bracket = Regex("(?:^|(?<=[\\s|/]))\\[([^\\]\\n]{1,40})\\]")
    private val sentenceEnd = Regex("(?<=[다요])[.!~]+ +(?=[^ ])")

    private val safeShop = Regex("""[#&]?[가-힣A-Z0-9][가-힣A-Z0-9 &().·#'\[\]+-]{0,38}[가-힣A-Z0-9)\]]""")
    private val privateField = Regex("계좌|송금|예금주|고객|회원|님|전화|연락처|카드번호|주문번호|통장|본인|신고|[가-힣]{1,4}[구군] [가-힣0-9]+(?:로|길|동)(?: |$)")
    private val statusField = Regex("입금|출금|이체(?!험)|잔액|결제|승인|취소|환불|누적|금액|합계|한도|인증|실패|거절|할부|예정|쿠폰|무료|캐시백|대기|신청|접수|불가|부족|실적")
    private val phrase = Regex("하신|드립|드려|주셔|감사|안내|확인|까지|부터|상품의|이용권|요금제|구독료|월회비|이용료|상품권|어요|아요|습니다|에게|한테|아니면|하면| 외$|(?: |[0-9])(?:세트|[0-9]+(?:개|매|병|팩|입|종|ML|KG|G|L))$")
    // 업종이 드러나는 끝말. "승인이네분식"의 승인처럼 상태와 같은 글자가 들어 있어도 상호로 볼 근거가 된다.
    private val trade = Regex("(?:점|식당|분식|카페|커피|찻집|다방|치킨|피자|포차|주점|호프|이자카야|약국|의원|병원|치과|마트|슈퍼|편의점|문구|문고|서점|책방|사진관|스튜디오|여행사|호텔|모텔|펜션|미용실|헤어|네일|학원|교습소|" +
        "세탁소|주유소|충전소|주차장|국밥|해장국|감자탕|김밥|떡볶이|갈비|곱창|족발|보쌈|횟집|찜닭|순대국|굴밥|토스트|도시락|반점|짜장|국수|냉면|돈카츠|돈까스|버거|빵집|베이커리|제과|꽃집|화원|안경원|안경|철물|정육점|상회|상사|스포츠|가구|조명|전자|동복|의류|신발|플라워|한복대여|목욕탕|사우나|찜질방|노래방|PC방|세차장|정비소|샵|숍|마켓|BAKERY|CAFE|COFFEE|DINER|PUB|KITCHEN|SHOP|공방|완구|문방구|서점|체육관|필라테스|요가|빙수|시장)(?: ?[가-힣A-Z0-9]{1,10}점)?$")
    // 상호가 아니라 결제나 상품을 가리키는 말로만 된 조각.
    private val generic = Regex("(?:(?:판매|상품|구매|주문|정기|구독|서비스|멤버십|이용|이번|달|오늘|월|연간|월간|매월|내|앱|스토어|가맹점|매장|고객|회원|본인|가족|법인|개인|공용|카드|포인트|머니|선물|충전|요금|할인|배송|택배|예약|티켓|온라인|오프라인|쇼핑|포함|" +
        "예금주|결제|승인|취소|환불|사용|매출|거래|원거래|당초|최초|할부|무이자|한국시간|현지시간|일반|간편|자동|신규|금액|총|건|외|및|전|후|현재|기준|님|귀하|은행|계좌|통장|일시|시각|시간|오전|오후|유효|기간|바로|가기|보기|확인|상세|자세히|영수증|에서|으로|잔액|잔여|남은|적립|누적|일시불|원화|환산|약|예상|청구|수수료|환율|국내|해외) ?){1,12}")
    private val cardProduct = Regex("(?:[가-힣A-Z0-9 .-]{0,14}(?:은행|뱅크|뱅킹|BANK|카드|CARD|PAY|페이|머니|WALLET|월렛|금고|체크)|$APP|$COUNTRY|APPLE|GOOGLE|NAVER|KAKAO|애플|구글|네이버|카카오|카드의 ?정석.*|.*에디션|딥드림|굿데이|미스터라이프|탄탄대로|청춘대로|노리|다담|$ISSUER ?(?:카드 ?)?[A-Z0-9][A-Z0-9 +:&.-]*(?: ?카드)?)")
    private const val SURNAMES = "김이박최정강조윤장임한오서신권황안송류유전홍고문양손배백허남심노하곽성차주우구민진지엄채원천방공현함변염여추도소석선설마길연위표명기반왕금옥육인맹제모탁국어은편용"
    private val person = Regex("[$SURNAMES][가-힣]{1,2}|(?:남궁|황보|제갈|선우|독고|사공|서문)[가-힣]{1,2}")
    // "1988포차"의 연도나 "5,000냥한식뷔페"의 숫자는 전화번호나 카드번호가 아니다.
    private val number = Regex("^(?:(?:19|20)[0-9]{2}|[0-9]{3,4}(?=커피|원[가-힣])|[0-9]{1,3},[0-9]{3})(?=[가-힣])(?!원(?:$|[^가-힣]))|(?<=[가-힣]{3})[0-9]{4}(?= ?[가-힣]{1,8}점$)")
    // 결제 대행사와 앱 마켓이 상점 이름 앞에 붙이는 표시.
    private val gateway = Regex("^(?:GOOGLE|PAYPAL|세틀뱅크|헥토파이낸셜|페이레터|갤럭시아머니트리|스마트로|KICC|KSNET) ?[*_-] ?")
    private val corporation = Regex("\\(주\\)|㈜|주식회사|\\(유\\)|유한(?:책임)?회사")
    // 결제 경로와 상점 이름을 이어 적는 방식: "토스페이먼츠_그린핑거화원", "네이버페이(달빛문구)", "KG이니시스-알라딘"
    private val joint = Regex("[ _*:·()\\[\\]-]+")

    /** 상태와 같은 글자가 업종을 말하는 낱말에 붙어 있는 상호. "한도초과 새봄분식"처럼 띄어 쓴 상태는 아니다. */
    private fun isTradeName(name: String): Boolean = trade.containsMatchIn(name) && statusField.containsMatchIn(name) &&
        name.split(' ').all { word -> !statusField.containsMatchIn(word) || trade.containsMatchIn(word) && statusField.replace(word, "").length >= 2 }

    fun hasTrade(name: String): Boolean = trade.containsMatchIn(name)

    /** 사람에게 보낸 돈이 아니라고 볼 수 있는 이름. 아는 상점이거나 "교촌치킨 방배1호점"처럼 지점이다. */
    fun isPlace(name: String): Boolean = name.endsWith("점") && ' ' in name || knownShops.any { mentions(name, it, branches = true) }

    /** 상태나 금액으로 잘못 읽힐 글자가 든 상호. "승인이네분식", "100원야채가게" */
    fun isMisleading(name: String): Boolean = isTradeName(name) || trade.containsMatchIn(name) && pricedName.containsMatchIn(name)
    private val pricedName = Regex("[0-9] ?(?:원|엔|건|개월|P)")

    /** 저장해도 되는 결제처 이름이면 다듬어서, 아니면 null. [labelled]면 두 글자 상호도 받는다. */
    fun safe(raw: String, labelled: Boolean = false): String? {
        var name = raw.replace(corporation, " ").replace(Regex(" +"), " ").trim(' ', '.', ',', '-', '·', '_', '*', '/').replace(gateway, "")
        PaymentChannel.entries.flatMap { it.aliases.toList() }.sortedByDescending { it.length }.firstOrNull { alias ->
            name.startsWith(alias) && (name.length == alias.length || joint.matchesAt(name, alias.length))
        }?.let { alias ->
            val enclosed = name.getOrNull(alias.length) == '('
            name = name.substring(alias.length).trimStart(' ', '_', '*', ':', '·', '(', '-').let { if (enclosed) it.trimEnd(')') else it }.trim()
        }
        if (name in knownShops) return name
        val letters = shopKey(name)
        val plain = name.replace(number, "")
        val safe = letters.length >= (if (labelled) 2 else 3) && safeShop.matches(plain.ifEmpty { name }) && plain.count(Char::isDigit) <= 3 && name.any(Char::isLetter) &&
            name.count { it == ' ' } <= 4 && name.count { it == '(' } == name.count { it == ')' } && name.count { it == '[' } == name.count { it == ']' } &&
            !person.matches(letters) && !privateField.containsMatchIn(name) && !phrase.containsMatchIn(name) && !generic.matches(name) &&
            !cardProduct.matches(name) && (!statusField.containsMatchIn(name) || isTradeName(name) || labelled && !blocked.containsMatchIn(name)) &&
            PaymentChannel.entries.none { channel -> channel.aliases.any { mentions(name, it) } } &&
            // 상점 두 곳이 함께 적혀 있으면 어디에서 샀는지 알 수 없다.
            knownShops.count { mentions(name, it) } <= 1
        return name.takeIf { safe }
    }
    private val blocked = Regex("입금|출금|잔액|결제|승인|취소|환불|누적|금액|합계|한도|이체|거절|실패")

    private fun fieldAfter(text: String, match: MatchResult): String {
        val rest = text.substring(match.range.last + 1)
        return rest.substring(0, endField.find(rest)?.range?.first ?: rest.length).trim()
    }

    private fun tidy(text: String) = bullet.replace(text, "")

    /** 결제처라고 표시된 값. 표시가 두 개면 null. */
    fun labelled(text: String): Pair<Boolean, String?> {
        val tidy = tidy(text)
        val labels = shopLabel.findAll(tidy).take(2).toList()
        return labels.isNotEmpty() to labels.singleOrNull()?.let { fieldAfter(tidy, it) }
    }

    fun find(text: String): String? {
        val (labelled, field) = labelled(text)
        // 표시된 값이 사람 이름이나 번호라면 다른 자리에서 이름을 찾지 않는다.
        if (labelled) return field?.let { safe(it, labelled = true) }
        paidAt.findAll(text).take(2).toList().singleOrNull()?.let { return parts(it.groupValues[1]).singleOrNull()?.let { part -> safe(part.text) } }
        val parts = leftover(text)
        // 결제 경로만 남았다면 상점 이름은 알림에 없다.
        if (parts != null && parts.isEmpty()) return null
        return parts?.singleOrNull()?.let(::safe) ?: timed(text) ?: brand(text)
    }

    private class Part(val text: String, val afterCard: Boolean, val beforeAmount: Boolean, val beforeState: Boolean)

    private fun mark(text: String): String =
        noise.fold(separator.replace(bracket.replace(tidy(text)) { "$KNOWN${it.groupValues[1]}$KNOWN" }, KNOWN.toString())) { value, rule -> rule.erase(value) }

    /** 아는 요소 사이에 남은 글. 카드 상품이나 앱 이름, 뜻 없는 말, 숫자뿐인 조각은 뺀다. */
    private fun parts(text: String): List<Part> {
        val marked = mark(text)
        val edges = marked.indices.filter { marked[it] == '\n' || marked[it] in PAID..CARD }
        return (listOf(-1) + edges).zip(edges + marked.length).mapNotNull { (from, to) ->
            val part = marked.substring(from + 1, to).replace(corporation, " ").trim(' ', '.', ',', '/', '-', '·', '_', '*', '|', '(', ')', ':', '!', '~')
                .let { if (it.startsWith('[') && it.endsWith(']')) it.drop(1).dropLast(1).trim() else it }
                .let { if (it.count { c -> c == '(' } > it.count { c -> c == ')' }) "$it)" else it }.replace(leadingLabel, "")
            Part(part, marked.getOrNull(from) == CARD, marked.getOrNull(to) == PAID, marked.getOrNull(to) == STATE).takeIf {
                part in knownShops || part.count(Char::isLetter) > 1 && PaymentChannel.entries.none { route -> route.aliases.any { part == it || part.startsWith(it) && generic.matches(part.substring(it.length).trim()) } } && !generic.matches(part) && !cardProduct.matches(part)
            }
        }
    }

    private val issued = Regex("^$ISSUER ")
    private val latin = Regex("[A-Z0-9 +&:.'-]+")

    /**
     * 결제 내용에 이어 적은 인사만 지운다. "저희와 함께 좋은 하루 되세요"나 "고객센터 1588-1234 감사합니다"처럼
     * 결제 내용이 아닌 말이 남으면 이름으로 잘못 읽을 수 있어 줄을 그대로 둔다.
     */
    private fun ungreeted(line: String): String {
        val rest = greeting.replace(line, "").trim()
        if (rest == line || parts(rest).isEmpty() || shortcut.matches(rest) || rest.startsWith('[') && rest.endsWith(']')) return rest
        val marked = mark(rest)
        val isPayment = marked.any { it == PAID || it == STATE } && parts(marked.substring(marked.indexOfLast { it in PAID..CARD } + 1)).isEmpty()
        return if (isPayment) rest else line
    }

    /** "[새봄마트] 주문내역 바로가기"나, 날짜와 누적 사이에 적힌 "별보러가기"라는 상점. 다른 이름 후보가 하나도 없을 때만 본다. */
    private fun named(text: String, shortcuts: List<String>): List<String> {
        // 결제 대행 이름이 있으면 상점이 적히지 않은 글이다. 단추에 적힌 글로 채우지 않고 서비스를 고르게 한다.
        if (shortcuts.isEmpty() || PaymentChannel.entries.any { route -> route.aliases.any { mentions(text, it, routes = true) } }) return emptyList()
        return shortcuts.mapNotNull { receiptLink.find(it)?.value }.flatMap(::parts).map { it.text }.filterNot(menu::containsMatchIn).distinct()
            .ifEmpty { listOfNotNull(timed(text)) }
    }

    /** 아는 요소를 지우고 남은 이름 후보. 문장이 섞여 알 수 없으면 null. */
    private fun leftover(text: String): List<String>? {
        val (shortcuts, lines) = sentenceEnd.replace(text, "\n").split('\n').map { ungreeted(it.trim()) }
            .filterNot { courtesy.containsMatchIn(it) }.partition(shortcut::matches)
        // 문장에서는 어디까지가 이름인지 알 수 없다. 끝난 결제를 말하는 서술어를 지워도 문장이 남으면 포기한다.
        if (lines.any { line -> endings.any { it in line } && sentence.containsMatchIn(mark(line).trimEnd(' ', '.', PAID, KNOWN, CARD)) }) return null
        val all = parts(lines.joinToString("\n"))
        if (all.isEmpty()) return named(text, shortcuts)
        // "현대카드 BOUTIQUE"의 영문은 카드 상품일 수 있다. 바로 뒤에 금액이 오면 상점으로 본다.
        // "신한 미스터라이프"나 "현대카드 제로 승인"처럼 카드사 이름에 이어지면 업종이 드러나는 말만 상점으로 본다.
        val shops = all.filterNot { part ->
            (part.afterCard && !part.beforeAmount && (latin.matches(part.text) || part.beforeState) || issued.containsMatchIn(part.text)) &&
                !trade.containsMatchIn(part.text) && brand(part.text) == null && PaymentChannel.entries.none { route -> route.aliases.any(part.text::startsWith) }
        }
        // 제목이 "CGV"이고 본문이 "CGV 왕십리"면 자세한 쪽을 쓴다.
        // 배달 앱 이름과 음식점이 함께 있으면 음식점이 상점이다.
        val names = shops.map { it.text }.let { names -> names.filterNot { it in delivery }.ifEmpty { names } }.let { names -> names.filter { part -> names.none { it != part && shopKey(it).startsWith(shopKey(part)) } } }.distinctBy(::shopKey)
        if (names.size < 2 || !cardStatement.containsMatchIn(text)) return names
        // 카드사 문구에서 "새봄카페 4,500원 승인"과 영문 상품 이름만 남았다면 금액 앞의 한글이 상점이다.
        val beside = shops.filter { it.beforeAmount }.map { it.text }.distinct().singleOrNull()
        return if (beside != null && !latin.matches(beside) && names.all { it == beside || latin.matches(it) }) listOf(beside) else names
    }
    private val delivery = setOf("배달의민족", "쿠팡이츠", "요기요")
    private val cardStatement = Regex("일시불|누적")

    /** "12/22 10:11 새봄카페 누적..." 배열. 날짜와 시각이 한 번만 나올 때 바로 뒤의 한 칸만 읽는다. */
    private fun timed(text: String): String? {
        val time = afterTime.findAll(text).take(2).toList().singleOrNull() ?: return null
        val field = fieldAfter(text, time)
        if (courtesy.containsMatchIn(field)) return null
        // 다음 줄의 인사나 광고는 이름이 아니다. "어서오세요"라는 상점은 시각과 한 줄에 있거나 바로 뒤에 금액이 온다.
        if ((sentence.containsMatchIn(field) || shortcut.matches(field)) &&
            (' ' in field || '\n' in time.value && !statementTail.matchesAt(text, time.range.last + 1 + field.length))) return null
        return field.takeIf { parts(it).singleOrNull()?.text == it }?.let(::safe)
    }
    private val statementTail = Regex("[ \\n]*(?:누적|누계|잔액|일시불|$MONEY)")

    private fun brand(text: String) = knownShops.filter { mentions(text, it, branches = true) }.singleOrNull()

    private val branch = Regex("[가-힣A-Z0-9]{0,11}점(?![가-힣A-Z0-9])")

    private val particle = Regex("(?:에서|으로|로|가) ")

    fun mentions(text: String, name: String, branches: Boolean = false, routes: Boolean = false): Boolean {
        var start = text.indexOf(name)
        while (start >= 0) {
            val end = start + name.length
            val left = text.getOrNull(start - 1)?.isLetterOrDigit() != true
            val right = text.getOrNull(end)?.isLetterOrDigit() != true && !text.startsWith("'S", end) ||
                text.startsWith("승인", end) || text.startsWith("결제", end) ||
                // "스타벅스강남점"은 지점이지만 "쿠팡이츠"는 다른 상호다.
                branches && branch.matchesAt(text, end) || routes && particle.matchesAt(text, end)
            if (left && right) return true
            start = text.indexOf(name, end)
        }
        return false
    }

    /** 지점 이름을 뺀 상호. 아는 상점이 아니면 그대로 둔다. */
    fun brandOf(name: String): String = knownShops.filter { mentions(name.uppercase(), it, branches = true) }.maxByOrNull { it.length } ?: name
}
