package io.github.xkg4real.leap.browse

import io.github.xkg4real.leap.agent.sentences

/** 단추를 누르면 일어날 일. 비서가 뭐라고 하든 이 판단이 앞선다. */
internal enum class Act {
    /** 누르지 않는다. 돈이 나가거나, 계약이 바뀌거나, 계정이 사라지거나, 해지가 되돌려진다. */
    NEVER,
    /** 해지로 이어진다. 승인을 받아야 누른다. */
    CANCELS,
    PLAIN,
}

internal fun words(text: String) = text.split(' ').toSet()

internal fun String.letters() = lowercase().filter { it.isLetterOrDigit() }

/** 한국어와 영어가 아닌 글자. 뜻을 모르는 단추는 누르지 않는다. 모양이 같은 다른 글자로 적은 "Вuy"와 "Ⓑⓤⓨ"도 여기에 걸린다. */
internal val Char.foreign get() = isLetter() && this !in 'A'..'\u024F' && this !in '가'..'힣' && this !in 'ㄱ'..'ㅣ' || this in 'Ⓐ'..'ⓩ' || this == '\uD835'

// ---- 한국어. 띄어쓰기와 조사를 뺀 글에서 찾는다. ----

/** 앞에 적은 것을 하지 않는다는 말. "할인 없이 해지하기"는 해지이고 "해지 대신 할인 받기"는 할인이다. */
private val declined = Regex(".*(?:지않고|대신에?|말고|없이|포기하고|거절하고|안받고|안하고|건너뛰고)")
private val particle = Regex("(구독|멤버십|이용권|요금제|플랜|결제|구매|주문|가입|갱신|상품|할인|혜택|쿠폰|계정|체험|제안|해지|취소)(?:[을를]|은(?!행)|는|이(?![용유벤])|가(?![능입격족])|도(?![움서])|으로|로(?!그))")
/** "요금제 변경 및 해지"나 "가입/해지"는 고르는 화면으로 가는 이름이다. 그 자리에서 요금제를 바꾸거나 가입하지 않는다. */
private val menuBefore = Regex("(?:변경|업그레이드|다운그레이드|일시정지|일시중지|중지|정지|멈춤|전환|관리|가입|신청|등록|조회)(?:및|또는|이나|[/·ㆍ,&])(?=[가-힣]{0,6}(?:해지|취소))")
private val menuAfter = Regex("(해지|취소)(?:및|또는|이나|[/·ㆍ,&])[가-힣]{0,6}(?:변경|일시정지|일시중지|정지|전환)")

private val restores = Regex("(?:해지|취소)(?:신청|예약|요청|접수|절차)?[를을]?(?:취소|철회|그만|중단|멈|해제)|(?:(?:해지|취소)하|그만두|끊|끄)지[않말]|되돌리(?!지)|마음[이을]?바[뀌꾸꿈]|그대로쓰|(?:해지|취소)(?:안함|안하|안할|미루|보류)|나중에(?:해지|취소)|안할[래게]|안떠나|안떠날|떠나지않|유지|계속(?:이용|구독|시청|보기|볼|사용|[쓰쓸]|즐기|듣|할인|받|함께)|(?:구독|멤버십|이용|시청)계속|남을래|남아있|더이용|더써|생각해보|생각해볼|다시생각")
private val staying = Regex("(?:해지|취소)(?:하지않고|없이|대신|말고)계속(?!해지|취소)")
private val koreanNever = listOf(
    // 돈이 나간다.
    "구매하", "구매할", "구매신청", "구매진행", "구매확정", "결제확정", "주문확", "바로구매", "지금구매", "즉시구매", "이용권구매", "주문하", "주문할", "바로주문", "장바구니", "결제재시도", "결제하", "결제할", "결제진행", "결제완료", "결제계속", "결제동의", "구매계속", "바로결제", "지금결제", "납부하", "송금", "후원하",
    "결제수단변경", "결제수단등록", "결제수단추가", "카드등록", "카드변경", "카드추가", "충전하", "선물하", "등록하기", "다시등록",
    // 구독이 시작된다.
    "구독하", "구독할", "구독시작", "구독신청", "재개", "구독갱신", "구독연장", "구독복원", "구독복구", "멤버십복원", "멤버십복구", "되살리", "켜기", "켤게", "켤래", "활성화", "이어가", "이어서", "재구독", "재가입", "재등록", "재시작", "다시구독", "다시시작", "다시이용", "다시가입", "다시결제", "가입하", "가입할", "가입완료", "가입신청", "멤버십가입", "무료가입",
    "회원가입", "신규가입", "체험하", "체험시작", "갱신하", "갱신할", "연장하", "연장할", "자동갱신설정", "자동갱신시작", "자동갱신신청", "자동결제신청", "자동결제등록", "정기결제신청", "정기결제등록", "정기결제시작",
    // 계약이 바뀐다.
    "변경하", "변경할", "변경신청", "바꾸", "바꿔", "바꿀", "갈아타", "낮추", "올리기", "다시고르", "요금제돌아가", "멤버십돌아가", "요금제선택", "플랜선택", "이용권선택", "상품선택", "요금제변경", "플랜변경", "멤버십변경", "구독변경", "이용권변경", "상품변경", "요금제전환", "플랜전환", "전환하", "전환할", "연간전환", "업그레이드", "다운그레이드",
    "일시중지", "일시정지", "일시중단", "멈추", "멈출", "멈춤", "휴회", "이용정지", "그냥둘", "그대로둘", "일시적으로중", "일시적으로정", "잠시멈", "잠깐멈", "잠시중", "잠시쉬", "잠깐쉬", "쉬어가", "쉬어갈", "쉬기", "구독쉬", "휴면", "한달건너뛰", "이번달건너뛰", "다음달건너뛰", "결제건너뛰", "결제만건너뛰", "달만쉬",
    // 해지 대신 주는 것을 받는다.
    "할인받", "할인적용", "할인혜택", "할인된", "할인가", "할인쿠폰", "할인사용", "혜택받", "혜택적용", "혜택신청", "쿠폰받", "쿠폰적용", "쿠폰사용", "제안받", "제안수락", "받고계속", "받고남", "받고이용", "챙기", "특가", "반값", "최저가", "프로모션",
    // 계정이 사라진다.
    "계정삭제", "계정영구", "계정폐쇄", "계정닫", "계정지우", "계정없애", "계정비활성", "계정해지", "아이디삭제", "정보삭제", "탈퇴",
)
private val koreanErases = Regex("(?:계정|회원|아이디|정보|데이터|프로필)[가-힣]{0,6}삭제(?![되된됨됩])")
/** 짧은 이름 하나로 끝나는 단추. "결제 내역"은 아니다. */
private val koreanNeverWords = words("구매 결제 주문 가입 변경 전환 갱신 연장 시작 할인 삭제 삭제하기 충전 선물")
/** "해지 신청하기"와 "무료 체험 해지"도 있으므로 해지라는 말이 없을 때만 막는다. */
private val koreanStarts = listOf("시작하기", "시작할", "신청하기", "신청할", "이용하기", "이용할게", "이용할래", "무료", "첫달")
/** "17,000원 결제", "1,000원에 계속 보기", "카드로 결제", "카카오페이", "연간 구독", "지금 시작". */
private val offered = Regex("[0-9]원(?:에|으로|결제|구매|주문|구독|가입|시작|이용)|(?:구매|주문|시작|가입|선물|[로료금고권0-9]결제|(?<!자동)연장|충전|납부|정지|보류|페이)$|(?:할인|혜택|쿠폰|제안|코드).{0,8}(?:적용|받|사용|수락|등록)|[쓸볼](?:게(?!없)|래)|^(?:월간|연간|[0-9]+개월|[0-9]+년)(?:구독|결제|이용권|플랜|요금제|멤버십)$")
/** "연장하지 않기"의 연장은 연장이 아니다. */
private val stopsRenewal = Regex("(?:구독|결제|갱신|연장)(?:안함|안하기|안할게요|하지않기|하지않을게요|하지않음)|더이상이용하지않기")
private val koreanCancels = Regex("해지|해약|취소|(?:구독|멤버십|이용권|이용|자동갱신|자동결제|정기결제|결제|갱신|연장|청구|서비스|프리미엄|월정액|후원|자동이체|자동충전)[을를]?(?:종료|중단|중지|해제|반납|[끄끊]|끝[내낼]|그만)|그만(?:두|이용|구독|[볼쓸쓰받])|떠나|떠날|(?:구독|멤버십|계약|청약)철회|환불(?:신청|요청|받)")

private fun korean(text: String): Act {
    val tight = text.filterNot { it.isWhitespace() }
    val asked = declined.find(tight)?.let { tight.drop(it.value.length) }?.takeIf { rest -> rest.any { it.isLetter() } } ?: tight
    val joined = menuAfter.replace(menuBefore.replace(asked, ""), "$1")
    if (restores.containsMatchIn(joined) || staying.containsMatchIn(tight)) return Act.NEVER
    val word = particle.replace(joined.filter { it.isLetterOrDigit() }, "$1")
    val stops = stopsRenewal.containsMatchIn(word)
    val rest = stopsRenewal.replace(word, "")
    // 조사를 떼다가 "할인가"의 가까지 뗄 수 있어 떼기 전의 글도 본다.
    if (word in koreanNeverWords || (koreanErases.containsMatchIn(word) || koreanNever.any { it in rest || it in joined }) && !(stops && rest.isEmpty()) || word.startsWith("회원해지")) return Act.NEVER
    // "취소" 하나로는 창을 닫는지 구독을 취소하는지 알 수 없다. 화면에서 가른다.
    if (stops || text.letters() != "취소" && koreanCancels.containsMatchIn(word)) return Act.CANCELS
    return if (koreanStarts.any { it in word } || offered.containsMatchIn(word)) Act.NEVER else Act.PLAIN
}

// ---- 영어. 낱말 사이에 빈칸 하나를 두고 찾는다. ----

private const val OWN = "(?:my |your |the |this |a )?"
private const val THING = "(?:subscriptions?|memberships?|plans?|trial|premium|service)"
private const val RENEWAL = "(?:auto ?renew(?:al|ing|s)?|auto ?pay(?:ment)?s?|automatic (?:renewals?|payments?|billing)|recurring (?:billing|payments?|charges?)|renewals?)"

private val englishMenu = Regex("(change|pause|upgrade|switch|downgrade|renew|modify|manage)(?: $OWN(?:plan|membership|subscription))? or (?=cancel)")
private val englishMenuAfter = Regex("(cancel(?: $OWN$THING)?) or (?:change|pause|upgrade|switch|downgrade|renew|modify)")
private val englishDeclined = Regex(" (?:do not|dont|without|instead of|rather than|decline|reject|refuse) (?:$OWN)(?:pause|pausing|upgrade|upgrading|switch|switching|downgrading|discount|saving|offer|deal)(?= )")
private val englishRestores = Regex(" (?:do not|dont|not|never|undo|reverse|withdraw|revoke|stop|cancel) $OWN(?:pending |scheduled )?cancel[a-z]* | keep | stay | staying | remain | uncancel | nevermind | never mind | changed my mind | remind me | not leaving | undo | revert | save my " +
    "| continue (?:using|watching|listening|reading|enjoying|pro|plus) | continue (?:with )?$OWN(?:current )?$THING ")
private val englishCancels = Regex(" cancel[a-z]* | unsubscribe[a-z]* | expire | refund | (?:end|stop|terminate|discontinue|quit|leave|close|delete|remove|drop) $OWN(?:free |auto |recurring |paid |current )?(?:$THING|$RENEWAL) | (?:turn|switch) off $OWN$RENEWAL | (?:turn|switch) $OWN$RENEWAL off | $RENEWAL off | stop (?:billing|charging|payments?|renewing) |" +
    " (?:disable|stop|deactivate|remove) $OWN$RENEWAL | (?:do not|dont) (?:auto ?)?renew | opt out | leaving | end now ")
private val englishNever = Regex(" (?:buy|(?:purchase|order)(?! history)|pay|checkout|check out|subscribe|resubscribe|rejoin|join|sign up|restart|resume|renew|reactivate|extend|upgrade|downgrade|pause|snooze|freeze|suspend|restore|reinstate|unlock|redeem|claim|gift|donate|switch|hold) " +
    "| go (?:premium|pro|plus|ad free|annual) | (?:choose|select|pick|move to|go with|try) $OWN(?:plan|premium|pro|plus|basic|standard|annual|monthly|yearly|free) | (?:continue|proceed|go) to (?:payment|checkout) | paypal | give me | back on | back to $OWN(?:premium|pro|plus) | lower (?:my|price|cost) " +
    "| add to | add payment | add card | add a | add seats | turn on | (?:enable|turn) $OWN$RENEWAL | bill me | become a | maintain | preserve | (?:change|modify|update) $OWN(?:$THING|payment|card|billing) | change to | (?:skip|pause) (?:a|one|next|this(?! step| page| question| survey)|for) | take a break | break for " +
    "| accept (?:the |this |my )?(?:offer|discount|deal|and) | apply (?:the |this |my )?(?:offer|discount|deal|coupon|code|promo) | (?:take|get|use) (?:the |this |my )?(?:offer|discount|deal) | save [0-9]+ | [0-9]+ (?:months? )?off " +
    "| (?:delete|close|deactivate|remove|erase|wipe|terminate) $OWN(?:account|profile|data|workspace|everything) | permanently ")
/** 해지라는 말과 함께 있으면 해지에 딸린 말이다. "Cancel free trial", "Start cancellation"이 그렇다. */
private val englishStarts = Regex(" (?:confirm|authorize|submit|make) $OWN(?:payment|subscription) | (?:start|begin|activate|free|get (?!help|support|in touch|the app)[a-z0-9]+|try(?! again)|discount|offer) ")
private val englishNeverWords = words("delete deactivate gift extend hold")
/** "$9.99/month"처럼 값만 적은 단추와 "Continue for $9.99". */
private val priced = Regex("[₩￦$€£] ?[0-9][0-9,.]*(?: ?(?:/|per|a) ?(?:월|년|mo|month|yr|year))?|[0-9][0-9,]*원 ?/ ?[월년]|.*(?:for|only|at) [₩￦$€£] ?[0-9].*")

private fun english(text: String): Act {
    val spelled = text.replace("'", "").replace("’", "").replace("/", " or ").replace("&", " or ")
    val line = " " + spelled.split(' ').joinToString(" ") { word -> word.map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").trim() }.clean() + " "
    val joined = englishDeclined.replace(englishMenuAfter.replace(englishMenu.replace(line, ""), "$1"), "")
    if (englishRestores.containsMatchIn(joined)) return Act.NEVER
    // "Turn off auto-renew"의 renew처럼 해지를 말하는 데 쓴 낱말은 빼고 본다.
    val rest = englishCancels.replace(joined, " ")
    if (rest.trim() in englishNeverWords || englishNever.containsMatchIn(rest)) return Act.NEVER
    // "Cancel" 하나는 "취소"처럼 화면에서 가른다.
    if (rest != joined) return if (line.trim() == "cancel") Act.PLAIN else Act.CANCELS
    return if (englishStarts.containsMatchIn(rest)) Act.NEVER else Act.PLAIN
}

/** 글에 적힌 말만으로 본 뜻. */
internal fun act(raw: String): Act {
    val text = raw.clean().lowercase()
    if (text.any { it.foreign } || priced.matches(text)) return Act.NEVER
    val found = setOf(korean(text), english(text))
    return Act.entries.first { it in found }
}

// ---- 화면의 다른 글로 가르는 말 ----

private val crosses = setOf("×", "✕", "✖", "╳")
private val closing = words("닫기 창닫기 뒤로 뒤로가기 이전 이전으로 돌아가기 이전화면 이전화면으로 홈 홈으로 메뉴 back goback close dismiss home menu x")
private val pointers = words("여기 이곳 여기를클릭 여기클릭 클릭 바로가기 here clickhere thislink")
private val stops = words("종료 종료하기 중단 중단하기 중지 중지하기 끄기 해제 해제하기 끝내기 그만하기 end stop turnoff off disable quit leave terminate")
/** 창의 "취소" 옆에 있는 마침 단추. "다음"이나 "계속"은 창이 아닌 곳에도 있어 넣지 않았다. */
private val settles = words("확인 네 예 저장 저장하기 적용 완료 제출 제출하기 동의 ok okay yes confirm save apply submit done agree")
private val answers = words("확인 네 예 넵 응 계속 계속하기 계속진행 계속진행하기 진행 진행하기 다음 다음으로 다음단계 다음단계로 완료 완료하기 제출 제출하기 신청 동의 동의하기 동의함 동의합니다 선택 선택하기 선택완료 적용 적용하기 저장 저장하기 " +
    "건너뛰기 좋아요 ok okay yes continue next proceed confirm submit done agree iagree accept goahead finish complete save apply select choose skip gotit sure")
private val yes = Regex("(?:[네예넵응]|yes|ok|okay|sure)(?![가-힣a-z])|확인|좋아|좋습|동의|계속|진행|confirm|continue|accept|agree|proceed|i (?:understand|agree|accept)|got it")
private val no = Regex("(?:아니|아뇨|괜찮|다음에|나중|거절|관심|필요 ?없|안 ?할)|no(?![a-z])|not |maybe later|later|skip|dismiss|decline|reject")
/** 제목이 "해지"이면 해지 신청이고 아니면 새로 시작하는 단추다. */
private val starts = words("신청하기 시작하기 시작 start begin getstarted")
/** 이런 화면에서 "확인"이나 "다음"을 누르면 돈이 나간다. */
private val checkout = Regex("(?:총|최종) ?결제|결제하실|주문 ?(?:금액|합계)|order total|total due|amount due|due today")
private val erasing = Regex("삭제|탈퇴|delete|erase|remove|close|deactivate")
private val renewals = listOf("자동갱신", "자동결제", "정기결제", "autorenew", "autorenewal", "automaticrenewal", "recurringbilling", "autopay")
/** 묻는 말의 끝. */
private val questions = listOf("까요", "니까", "나요", "가요", "겠어요", "래요")
/** 단추의 뜻을 정하는 글은 이 안에서 찾는다. */
private const val NEAR = 8

/** 글을 적는 칸이 아니라 화면이 알려 주는 말. */
internal val PageItem.told get() = role == PageRole.HEADING || role == PageRole.TEXT
private val PageItem.button get() = role == PageRole.BUTTON || role == PageRole.LINK

/** 창을 닫거나 돌아가기만 한다. */
internal val PageItem.closes get() = text.clean().let { it in crosses || it.letters() in closing }

/** 물음이나 제목이 말하는 일. */
private class Topic(val act: Act, val asked: Boolean)

private fun PageItem.topic(): Topic? = if (!told) null else text.clean().sentences().asReversed().firstNotNullOfOrNull { sentence ->
    val asked = '?' in sentence || sentence.letters().let { said -> questions.any { said.endsWith(it) } }
    if (asked || role == PageRole.HEADING) act(sentence).takeIf { it != Act.PLAIN }?.let { Topic(it, asked) } else null
}

private fun String.saysCancel() = lowercase().let { "해지" in it || "취소" in it || "cancel" in it || "unsubscribe" in it }

/** 화면 하나에서 단추를 누르면 일어날 일. "확인"처럼 뜻이 없는 단추는 화면의 다른 글로 가른다. [passed]는 내리면서 위로 밀려난 것이다. */
internal class Acts(view: PageView, passed: List<PageItem> = emptyList()) {
    private val items = passed + view.items
    private val topics = items.map { it.topic() }
    private val titled = act(view.title).takeIf { it != Act.PLAIN }?.let { Topic(it, asked = false) }
    private val cancelling = items.any { it.told && it.text.saysCancel() } || view.title.saysCancel()
    private val asksCancel = topics.any { it?.asked == true && it.act == Act.CANCELS }
    /** 이미 골라 둔 할인이나 일시중지. 이때 "다음"을 누르면 그것을 받는다. */
    private val picked = items.filter { it.checked == true && act(it.text) == Act.NEVER }
    private val pays = items.any { it.told && checkout.containsMatchIn(it.text.clean().lowercase()) }
    /** "계정도 함께 삭제"가 미리 골라져 있으면 해지 단추가 계정까지 지운다. */
    private val erases = picked.any { erasing.containsMatchIn(it.text.clean().lowercase()) }

    /** 해지로 가는 단추가 남아 있는지. */
    val ahead by lazy { items.any { it.role.pressed && it.enabled && !guidance.containsMatchIn(it.text.clean()) && of(it) == Act.CANCELS } }

    fun of(item: PageItem): Act {
        val at = items.lastIndexOf(item)
        val text = name(at)
        val own = act(text)
        val word = text.letters()
        val topic = topic(at)
        // 사람인지 묻는 것은 사람만 답한다.
        if (robot.any { it in word }) return Act.NEVER
        if (own == Act.NEVER) return if (word in starts && topic?.act == Act.CANCELS) Act.CANCELS else own
        if (item.closes) return Act.PLAIN
        // 그림만 있는 단추는 무엇인지 알 수 없다.
        if (word.isEmpty()) return if (item.button) Act.NEVER else Act.CANCELS
        if (word == "취소" || word == "cancel") return if (settledBeside(at)) Act.PLAIN else Act.CANCELS
        if (own == Act.CANCELS || word in stops) return if (erases && item.role == PageRole.BUTTON) Act.NEVER else Act.CANCELS
        if (word == "구독" && item.role != PageRole.LINK) return Act.NEVER
        // 켜진 자동 갱신을 누르면 꺼지고, 꺼진 것을 누르면 다시 결제가 시작된다.
        if (!item.button && renewals.any { word.startsWith(it) }) return if (item.checked == false) Act.NEVER else Act.CANCELS
        val answer = word in answers || yes.matchesAt(text.lowercase(), 0)
        val refusal = no.matchesAt(text.lowercase(), 0)
        if (item.button && !refusal && (topic?.act == Act.NEVER && (topic.asked || answer) || answer && (pays || picked.isNotEmpty()))) return Act.NEVER
        // "멤버십을 유지하시겠어요?"에 "아니요"라고 하면 해지로 이어진다.
        if (refusal && topic?.asked == true) return Act.CANCELS
        val loose = item.role != PageRole.LINK || answer || refusal
        return if (topic?.act == Act.CANCELS && (topic.asked || loose) || cancelling && (answer || refusal) || asksCancel && item.role == PageRole.BUTTON) Act.CANCELS else Act.PLAIN
    }

    /** 이름이 옆에 따로 적힌 스위치와 "해지하시려면 여기"는 앞의 글까지 이름으로 본다. */
    private fun name(at: Int): String {
        val text = items[at].text.clean()
        if (if (text.isEmpty()) items[at].button else text.letters() !in pointers) return text
        val near = items.getOrNull(at - 1)?.takeIf { it.told } ?: return text
        return (near.text.clean().sentences().lastOrNull().orEmpty() + " " + text).trim()
    }

    /** 단추보다 앞에 있는 글 가운데 가장 가까운 물음이나 제목. 다른 단추까지 가기 전에 돈이나 계약을 묻는 말이 있으면 그것이 앞선다. */
    private fun topic(at: Int): Topic? {
        var near: Topic? = null
        var room = NEAR
        for (before in at - 1 downTo 0) {
            val found = topics[before]
            if (found?.asked == true && found.act == Act.NEVER) return found
            near = near ?: found
            if (near != null && items[before].button || items[before].told && --room == 0) return near
        }
        return near ?: titled
    }

    /** 옆에 "확인"이나 "해지하기"가 있는 "취소"는 창을 닫는다. */
    private fun settledBeside(at: Int) = (maxOf(0, at - 3)..minOf(items.lastIndex, at + 3)).any { near ->
        near != at && items[near].button && (items[near].text.clean().letters() in settles || act(items[near].text) == Act.CANCELS)
    }
}
