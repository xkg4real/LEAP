package io.github.xkg4real.leap.assistant

/** 동의를 받은 비서가 처리할 업무 범위. 이 판정 자체는 동의나 실행 권한을 부여하지 않는다. */
enum class RelayTask { DEVICE, ANALYSIS, BUDGET }

private val noRelay = Regex(
    """(?:기기|휴대폰|폰|단말|앱|로컬)(?:내|안)?(?:에서|으로|로)?만|오프라인|""" +
        """(?:서버|온라인|외부|클라우드|ai|전송|공유|업로드|보내).{0,16}?(?:없이|말고|말아|쓰지|보내지|하지마|하지않|금지|거부|안돼|안해|안쓰|빼고|싫어)|""" +
        """(?:서버|온라인|외부|클라우드|ai).{0,12}?(?:안보내|안올리|안넘기|안쓰|안사용|안부르|안거치|사용하지|이용하지|거치지|빼줘)|""" +
        """(?:보내|전송하|공유하|올리|호출하|넘기|업로드하)지(?:는)?(?:마|말|않)""",
)
private val budgetRequest = Regex("초안|입력화면|조건정리|조건채워|조건을채워|입력해|화면준비")
private val budgetSubject = Regex("예측|시뮬레이션|구매|저축")
private val advice = Regex("뭐부터|무엇부터|어떻게줄|줄이려|줄이면|줄여|아끼|아낄|절약|아껴|괜찮을까|많은편|좋을까|좋겠|어떨까|추천|조언|대안|우선순위|조정|재설정|다시짜|계획세|계획을?짜|점검도|미리확인")
private val analyticalWork = Regex("분석|비교|시뮬레이션|예측|진단|계획|전망|최적화|정리해|변경|바꿔|바꾸|수정|점검|차이|검토|한꺼번에|일괄|분류|재조정|나눠|줄일|중복찾|조합|재계산")
private val moneyContext = Regex("구독|생활비|예산|거래|소득|월급|급여|소비|저축|적금|이체|카드|잔액|계좌|고정비|지출|할부|보험|구매|입금|출금|납입|해지|환불|재청구|결제|청구|현금|대출|비용|얼마나쓴|쓴돈|썼|자산|월세|통신비|원씩|[0-9만천백]원")
private val chained = Regex("하고|한다음|그리고|한뒤|면서|해주고|바꾸고|한번에|각각|동시에|함께|까지도")
private val followUp = Regex("^(그럼|그러면|그대로|그게|그곳|거기|그거|이건|또|다른데|아까|방금|그중|정정|아니)")
private val relatedDetail = Regex("살펴|몇번|얼마|다음달|지난달|저번달|이번달|정정|다른데|유지|그대로|바꿔")
private val explicitReview = Regex("(?:비서|외부ai|클라우드)(?:에게|한테|로|가|에게도)?(?:맡|물어|분석|검토|봐|확인)")

/** 사용자가 특정 질문을 기기에서만 처리해 달라고 하면 초안과 후속 질문도 보내지 않는다. */
fun deviceOnlyRequest(question: String) = noRelay.containsMatchIn(normalized(question))

private fun normalized(question: String) = question.lowercase().filterNot { it.isWhitespace() }

/** 기기에서 먼저 판별한다. 실제 전송 전에 비밀값, 동의, 한도와 도구 권한을 따로 검사한다. */
fun relayTask(question: String, followsAssistant: Boolean = false): RelayTask {
    val key = normalized(question)
    if (noRelay.containsMatchIn(key) || ruleRequest(question)) return RelayTask.DEVICE
    if (budgetRequest.containsMatchIn(key) && budgetSubject.containsMatchIn(key) &&
        '원' in key && key.any { it.isDigit() }) return RelayTask.BUDGET
    val financial = moneyContext.containsMatchIn(key)
    val adviceRequested = advice.containsMatchIn(key)
    val relates = followsAssistant && followUp.containsMatchIn(key) &&
        (financial || adviceRequested || relatedDetail.containsMatchIn(key))
    val compound = financial && (analyticalWork.containsMatchIn(key) || adviceRequested || chained.containsMatchIn(key))
    return if (explicitReview.containsMatchIn(key) || relates || compound) RelayTask.ANALYSIS else RelayTask.DEVICE
}
