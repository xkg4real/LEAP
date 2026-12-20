package io.github.xkg4real.leap.assistant.ui

import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Candidate
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import io.github.xkg4real.leap.followup.subscriptionServices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

// 날짜와 서비스명은 기기 모델에도 보내지 않는다. 공용 초안의 요청 두 문장만 다듬는다.
private const val REQUEST = "해지 처리 상태와 이번 결제의 이용 기간을 확인해 주세요. 취소나 환불이 가능하다면 절차도 안내 부탁드립니다."
private const val PROMPT = "다음 고객 문의를 정중하고 자연스러운 한국어 두 문장으로 바꿔 주세요. " +
    "첫 문장은 해지 처리 상태와 이번 결제의 이용 기간 확인을 부탁하고, " +
    "두 번째는 취소나 환불이 가능할 경우에만 절차 안내를 부탁하세요. " +
    "인사, 답변, 제목, 설명 없이 두 요청문만 출력하세요.\n\n" + REQUEST

/** 사용자가 다듬기를 선택했을 때만 호출한다. 모델이 없거나 결과를 검증할 수 없으면 원문을 유지한다. */
internal suspend fun rephraseOnDevice(draft: String): String? {
    currentCoroutineContext().ensureActive()
    val inquiry = InquiryRewrite.from(draft) ?: return null
    return withTimeoutOrNull(10_000L) {
        withContext(Dispatchers.Default) {
            try {
                val model = Generation.getClient()
                try {
                    if (model.checkStatus() != FeatureStatus.AVAILABLE) return@withContext null
                    val request = generateContentRequest(TextPart(PROMPT)) {
                        temperature = 0.2f
                        maxOutputTokens = 160
                    }
                    val candidate = model.generateContent(request).candidates.singleOrNull() ?: return@withContext null
                    val reason = candidate.finishReason
                    if (reason != null && reason != Candidate.FinishReason.STOP) return@withContext null
                    if (candidate.functionCalls.isNotEmpty()) return@withContext null
                    inquiry.accept(candidate.text)
                } finally {
                    model.close()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                null
            } catch (_: LinkageError) {
                // 일부 기기에서는 시스템 AI 구성 요소를 로드할 수 없다.
                null
            }
        }
    }
}

/** 모델이 사실 문장을 바꾸거나 새 결제 금액, 주소, 처리 결과를 보탤 수 없도록 두 요청의 문형만 허용한다. */
internal class InquiryRewrite private constructor(private val facts: String) {
    fun accept(response: String): String? {
        if (response.length !in 1..200) return null
        val text = response.trim().replace(spaces, " ")
        if (text == REQUEST || !politeRequests.matches(text)) return null
        return facts + text
    }

    companion object {
        private const val DATE = "([0-9]{4}년 [0-9]{1,2}월 [0-9]{1,2}일)"
        private val header = Regex(
            """안녕하세요\. ${DATE}에 ([가-힣A-Za-z ]{1,32}) 구독 해지를 신청했습니다\. """ +
                """다음 결제 예정일은 ${DATE}입니다\. 명세서에 추가 결제 내역이 보입니다\. """,
        )
        private val dateFormat = DateTimeFormatter.ofPattern("uuuu년 M월 d일", Locale.KOREAN)
            .withResolverStyle(ResolverStyle.STRICT)

        // 범위를 닫아 둔다. 모델이 다른 문체나 설명을 덧붙이면 사용자에게 보여 주지 않는다.
        private val spaces = Regex("[ \\n\\r]+")
        private const val PLEASE = "(?:(?:해 ?주세요|해 ?주시기 바랍니다|해 ?주시면 감사하겠습니다|" +
            "해 ?주시길 부탁드립니다| 부탁드립니다| 부탁드리겠습니다)\\.|" +
            "해 ?(?:주시겠습니까|주시겠어요|주실 수 있을까요)\\?)"
        private val politeRequests = Regex(
            "(?:구독 )?해지 (?:처리 )?(?:상태|여부|현황)(?:와| 및) " +
                "(?:이번|해당) 결제(?: 건)?(?:의|에 대한|에 해당하는)? (?:서비스 )?이용 기간(?:을|에 대해)? 확인$PLEASE " +
                "(?:또한,? |아울러,? |그리고 )?취소(?:나| 또는| 및) 환불이 (?:가능하다면|가능한 경우),? " +
                "(?:해당 |관련 |그 )?절차(?:도|를|에 대해|에 대해서도)? 안내$PLEASE",
        )

        fun from(draft: String): InquiryRewrite? {
            if (draft.length > 300 || !draft.endsWith(REQUEST)) return null
            val facts = draft.removeSuffix(REQUEST)
            val (requested, service, due) = header.matchEntire(facts)?.destructured ?: return null
            if (subscriptionServices.none { it.name == service }) return null
            return try {
                if (LocalDate.parse(requested, dateFormat) > LocalDate.parse(due, dateFormat)) null
                else InquiryRewrite(facts)
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }
}
