package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.assistant.QuestionIntent.*
import io.github.xkg4real.leap.followup.subscriptionServices
import kotlin.math.ln
import kotlin.math.sqrt

enum class QuestionIntent {
    TOTAL, PAID, UPCOMING, SUBSCRIPTIONS, FIXED, REVIEW, CANCEL, INQUIRY, SAVINGS, INSIGHTS, HELP, UNKNOWN,
}

/**
 * 한국어 합성 질문으로 구성한 기기 내 최근접 이웃 분류기. 처음 호출할 때만 문서 빈도와
 * TF-IDF 벡터를 학습한다. 사용자 입력은 학습·저장하지 않으며, 결과는 답변 주제만 뜻한다.
 */
object IntentModel {
    const val MAX_LENGTH = 200
    private const val MIN_SIMILARITY = 0.38
    private const val MIN_MARGIN = 0.05

    private val classifier by lazy { Index(examples()) }

    /** [names]는 사용자가 직접 붙인 항목 이름이다. 서비스 이름처럼 걷어내고 질문 주제만 본다. */
    fun predict(question: String, names: List<String> = emptyList()): QuestionIntent {
        if (question.length > MAX_LENGTH || question.isBlank()) return UNKNOWN
        val text = normalize(question, names)
        if (text.length < 2 || unsupported.any { it in text }) return UNKNOWN
        val nearest = classifier.nearest(text)
        // 어순에 따라 음절 유사도가 뒤집히는 세 경우만 낱말 조합으로 바로잡는다. 조회 대상은 supportsScope에서 따로 확인한다.
        return when {
            chargedAgain.containsMatchIn(text) && nearest in setOf(UNKNOWN, REVIEW, CANCEL, PAID, SUBSCRIPTIONS) -> INQUIRY
            priceRaised.containsMatchIn(text) && !chargedAgain.containsMatchIn(text) &&
                nearest in setOf(UNKNOWN, INQUIRY, SUBSCRIPTIONS) -> INSIGHTS
            nearest == TOTAL && alreadyPaid.containsMatchIn(text) -> PAID
            else -> nearest
        }
    }

    private val chargedAgain = Regex("(해지|취소|끊)[가-힣]{0,10}(또|다시|재)[가-힣]{0,6}(청구|결제|빠져|나갔|나간)")
    // 이미 낸 돈을 물었는데 이번 달 예정 합계를 답하면 틀린 답이다.
    private val alreadyPaid = Regex("지금까지|이미|벌써|여태")
    private val priceRaised = Regex("(가격|요금|구독료|구독비)[가-힣]{0,6}(올랐|올린|올렸|오른|인상|비싸)")

    // A similar sentence is enough to suggest a topic, never to infer "all merchants".
    // Require every part of a financial question to be understood, even without spaces.
    fun supportsScope(question: String, names: List<String> = emptyList()): Boolean {
        if (question.length > MAX_LENGTH) return false
        val text = normalize(question, names)
        val covered = BooleanArray(text.length + 1)
        covered[0] = true
        for (start in text.indices) {
            if (!covered[start]) continue
            for (word in scopeWords[text[start]].orEmpty()) {
                if (text.startsWith(word, start)) covered[start + word.length] = true
            }
        }
        return covered.last()
    }

    private val scopeWords by lazy {
        val words = examples().filterKeys { it != UNKNOWN && it != HELP }.values.flatten().flatMap { it.split(' ') }
        val variants = listOf(
            "은", "는", "이", "가", "을", "를", "에", "에서", "만", "의", "도", "랑", "과", "와", "요", "죠", "지",
            "지난달", "이달", "전체", "모든", "모두", "제가", "좀", "있을까", "있나요", "돼", "거야", "변동",
            "남았어", "취소하나요", "해야", "청구", "만들어줘", "전기요금", "얼마지", "얼마인가요", "알려줄래",
        )
        (words + variants + endings).distinct().groupBy { it.first() }
    }

    // 정보 안내 범위를 벗어나는 실행 요청과 투자 판단은 유사도가 높아도 답변하지 않는다.
    private val unsupported = listOf(
        "주식", "주가", "종목", "투자", "코인", "비트코인", "매매", "매수", "매도", "수익률", "증권",
        "대출", "송금", "이체해", "사줘", "팔아", "보내줘", "보내주세요", "전송해", "로그인해",
        "대신", "해지해줘", "해지해주", "해지해줄", "해지해봐", "해지해라", "해지좀해", "취소해줘", "취소해주", "취소해줄",
        "취소좀해", "환불해", "환불받아줘", "결제해줘", "결제해주", "내줘", "삭제해", "바꿔줘",
        "해지시켜", "취소시켜", "신청해줘", "비밀번호", "계좌번호", "잔액", "환율", "작년",
        "예금", "적금", "월급", "날씨", "자동해지해", "환불시켜", "환불신청해", "결제막아", "차단해줘",
        "켜줘", "꺼줘", "켜주세요", "꺼주세요", "활성화해", "중지해", "차단해주", "허용해줘",
    )

    fun compactQuery(raw: String) = raw.lowercase().replace("+", "플러스").filter { it.isLetterOrDigit() }

    private fun normalize(raw: String, names: List<String> = emptyList()): String {
        val compact = compactQuery(raw)
        val stem = endings.firstOrNull { compact.endsWith(it) && compact.length >= it.length + 2 }
            ?.let { compact.removeSuffix(it) } ?: compact
        // 서비스와 질문 주제를 분리한다. 예컨대 ‘넷플릭스’만 입력하면 의도를 추측하지 않는다.
        val known = if (names.isEmpty()) services else names.map(::compactQuery).sortedByDescending { it.length } + services
        return known.fold(stem) { text, name -> text.replace(name, "") }
    }

    private val endings = listOf(
        "알려주세요", "알려줄래", "알려줘", "보여주세요", "보여줄래", "보여줘", "궁금해요", "궁금해",
        "하고싶어요", "하고싶어", "도와줘",
    )
    val serviceAliases = subscriptionServices.associate { service ->
        service.id to service.aliases.map { alias -> compactQuery(alias) }.distinct()
    }
    private val services = serviceAliases.values.flatten().flatMap {
        listOf(it + "프리미엄", it + "premium", it)
    }.sortedByDescending { it.length }

    // 음절 2~3개 단위의 이진 TF. 같은 표현을 반복해도 그 단어의 가중치가 커지지 않는다.
    private fun features(text: String): Set<String> = buildSet {
        for (n in 2..3) for (start in 0..text.length - n) add(text.substring(start, start + n))
    }

    private class Index(training: Map<QuestionIntent, List<String>>) {
        private val documents: List<Pair<QuestionIntent, Map<String, Double>>>
        private val idf: Map<String, Double>

        init {
            val samples = training.flatMap { (intent, phrases) ->
                phrases.map { intent to features(normalize(it)) }
            }
            val counts = samples.flatMap { it.second }.groupingBy { it }.eachCount()
            idf = counts.mapValues { (_, count) -> ln((samples.size + 1.0) / (count + 1.0)) + 1.0 }
            documents = samples.map { (intent, terms) -> intent to vector(terms) }
        }

        private fun vector(terms: Set<String>): Map<String, Double> {
            // 미등록 표현도 길이에 반영해 알 수 없는 긴 문장 속 단어 하나에 과잉 반응하지 않는다.
            val weights = terms.associateWith { idf[it] ?: 3.0 }
            val length = sqrt(weights.values.sumOf { it * it })
            return weights.mapValues { it.value / length }
        }

        fun nearest(text: String): QuestionIntent {
            val query = vector(features(text))
            val scores = DoubleArray(QuestionIntent.entries.size)
            for ((intent, sample) in documents) {
                val similarity = sample.entries.sumOf { (term, weight) -> (query[term] ?: 0.0) * weight }
                scores[intent.ordinal] = maxOf(scores[intent.ordinal], similarity)
            }
            val best = QuestionIntent.entries.maxBy { scores[it.ordinal] }
            val runnerUp = QuestionIntent.entries.filter { it != best }.maxOf { scores[it.ordinal] }
            val top = scores[best.ordinal]
            return if (top >= MIN_SIMILARITY && top - runnerUp >= MIN_MARGIN) best else UNKNOWN
        }
    }

    /** 직접 작성한 예시. 같은 말투로 주제만 바꾼 질문과 범위 밖 반례를 함께 둔다. */
    private fun examples() = mapOf(
        TOTAL to listOf(
            "이번 달 정기지출 합계", "이번 달 총 지출 얼마야", "한 달에 총 얼마 나가", "이번 달 얼마나 써",
            "이번 달 얼마야", "월 지출 내역", "정기 지출은 얼마", "총 얼마야", "매달 나가는 돈",
            "정기지출", "총액", "이번 달 총액은", "다 합쳐서 얼마", "전체 합계",
            "이번 달에 얼마가 자동으로 빠져나가", "자동으로 빠져나가는 돈 얼마야", "매달 자동이체되는 돈 합계", "이번 달 자동결제 합계",
            "이번 달 나갈 돈이랑 쓴 돈", "한 달 지출 요약", "구독료랑 고정비 합치면 얼마", "이번 달 지출 보여줘",
        ),
        PAID to listOf(
            "지금까지 얼마나 썼어", "이번 달에 쓴 돈", "이미 낸 금액", "이미 낸 돈 얼마야", "결제 완료",
            "이미 결제된 금액", "결제한 내역 보여줘", "얼마 결제했어", "이번 달 빠져나간 돈",
            "벌써 낸 돈", "결제한 금액은", "이번 달 얼마 냈어", "이미 얼마 냈지", "납부한 금액",
            "지금까지 결제한 돈", "이미 나간 돈이 얼마",
        ),
        UPCOMING to listOf(
            "다음 결제일은 언제", "다음 결제는 뭐야", "앞으로 나갈 돈", "앞으로 얼마 나갈까",
            "다음에 뭐가 빠져나가", "이번 달 남은 결제", "결제 예정 금액", "이번 달 더 내야 할 돈",
            "납부 예정 내역", "남은 지출 얼마야", "다음 출금일", "결제일이 언제", "가장 가까운 결제는",
            "언제 결제돼", "이번 달에 뭐가 결제돼", "자동결제 언제야",
            "돈 언제 나가", "결제 일정 알려줘", "언제 돈 빠져나가", "다음 결제는 언제",
        ),
        SUBSCRIPTIONS to listOf(
            "구독 목록 보여줘", "구독료 합계", "월 구독료가 얼마야", "구독료 얼마", "이번 달 구독료",
            "구독 중인 서비스", "뭘 구독하고 있어", "내 구독 내역", "정기구독 몇 개야", "구독료는 얼마",
            "구독료", "구독비 얼마", "구독하는 서비스", "구독비 알려줘", "이용 중인 구독", "내 구독", "구독에 쓰는 돈",
        ),
        FIXED to listOf(
            "고정비", "이번 달 고정비 얼마야", "고정지출 내역", "고정비 왜 올랐어", "고정비 늘어난 이유",
            "이번 달 고정비가 늘었어", "고정비 비교", "지난달보다 고정비가 얼마나 늘었어",
            "통신비 얼마 내", "전기요금이 왜 올랐어", "보험료 얼마야", "고정비 목록 보여줘",
        ),
        REVIEW to listOf(
            "오늘 확인할 내역", "오늘 확인할 구독이 있어", "확인할 구독", "해지 신청 기록",
            "내 해지 기록", "해지 내역 보여줘", "해지한 구독 확인", "해지 확인일이 언제야",
            "해지한 서비스", "해지한 게 있어", "해지 기록", "오늘 할 일", "명세서 볼 게 있어", "결제 확인할 것", "해지 진행 상황",
        ),
        CANCEL to listOf(
            "해지 방법", "구독 해지 방법 알려줘", "어떻게 해지해요", "해지하려면", "구독 취소하는 방법",
            "어디서 취소하지", "취소하려면 어떻게 해", "구독 끊는 법", "구독을 끊고 싶어", "멤버십을 취소",
            "해지하는 방법", "취소하는 방법", "해지하는 법", "어떻게 취소해", "해지 어떻게 해", "해지하는 곳", "정기결제 중지 방법", "해지 안내", "취소 방법", "구독 해지", "해지",
        ),
        INQUIRY to listOf(
            "이중 결제 됐어", "중복으로 결제됐어", "두 번 청구됐어", "재결제 문의", "문의 문구 써줘",
            "고객센터에 뭐라고 해", "해지했는데 또 결제됐어", "해지 후 추가 결제", "또 돈이 나갔어",
            "또 결제된 내역", "중복 결제", "결제가 두 번 됐어요", "다시 청구됐어", "문의 문장",
            "환불 문의 초안", "해지했는데 결제가 됐어", "결제 문의 문구", "문의 초안 보여줘",
            "중복 결제가 있어", "중복 결제 감지", "이중 결제", "중복 청구 내역", "두 번 결제됐어",
            "해지 후 재청구", "해지 후 재결제", "해지 뒤에 또 결제됐어", "재청구된 구독 있어", "재청구 내역",
            "해지했는데 다시 청구된 서비스가 있어", "해지했는데 또 결제된 거 있어", "취소했는데 또 청구된 구독", "끊은 구독이 또 결제됐어",
            "재청구 문의 문구", "중복 결제 문의 문구", "해지했는데 또 돈이 나갔어",
        ),
        INSIGHTS to listOf(
            "가격 인상", "요금 인상", "구독료 인상", "가격이 올랐어", "구독료가 올랐어", "가격 오른 구독",
            "요금이 오른 서비스", "인상된 구독료", "더 비싸진 구독", "결제 금액이 늘었어",
            "어떤 구독이 가격을 인상했어", "가격을 올린 서비스", "어떤 구독료가 올랐어", "요금을 인상한 구독",
            "감지 내역", "자동 감지 내역", "감지한 결제 알림", "결제 알림 분석", "감지된 결제",
            "정기결제 감지", "정기 결제 후보", "반복 결제", "매달 결제되는 항목", "새로 발견한 정기결제",
            "정기결제가 감지됐어", "자동으로 찾은 구독", "구독 감지 내역", "정기결제 감지 내역",
        ),
        SAVINGS to listOf(
            "지출 줄이는 법", "돈을 아끼고 싶어", "구독료 절약 방법", "고정비 줄이기", "절약하려면",
            "어떻게 아낄 수 있어", "아낄 수 있는 돈", "매달 지출을 줄이려면", "구독비 줄이는 방법",
            "절약", "절약 방법", "지출을 줄이려면", "절약할 만한 구독", "어떻게 줄일까", "지출을 줄여 보려면", "구독료를 줄이고 싶어요", "고정비를 줄이는 방법",
            "절약할 수 있는 구독은", "줄일 수 있는 지출", "아낄 수 있는 구독료",
            "이번 달에는 무엇을 줄이는 것이 효과적이야", "뭘 줄이면 좋을까", "무엇부터 줄여야 해", "어떤 지출부터 줄일까",
            "돈을 절약하려면", "절약하는 방법", "아낄까", "정기지출 절약", "정기지출을 줄이는 법",
            "구독료 절약하려면", "비용 줄이기", "절약 팁", "돈 아끼는 방법",
        ),
        HELP to listOf(
            "안녕", "안녕하세요", "도움말", "뭘 할 수 있어", "할 수 있는 일이 뭐야", "어떻게 사용해",
            "어떤 질문을 할 수 있나요", "사용법 알려줘", "무슨 기능이 있어", "반가워", "도와줘", "help",
        ),
        UNKNOWN to listOf(
            "얼마야", "오늘 뭐야", "언제야", "알려줘", "보여줘", "취소", "방법 알려줘", "내일 일정", "교통비 얼마야",
            "잔고 얼마야", "이번 달 월급 얼마야", "지난달 지출 얼마", "이번 달 내 카드값", "추천해줘",
            "내역", "일정", "하는 방법", "질문", "무슨 뜻이야", "결제 취소 방법", "카드 결제한 거 취소",
            "전부 삭제해줘", "해지했어", "결제", "이번 달",
        ),
    )
}
