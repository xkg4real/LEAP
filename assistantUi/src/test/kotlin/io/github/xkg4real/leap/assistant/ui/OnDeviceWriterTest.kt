package io.github.xkg4real.leap.assistant.ui

import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Outcome
import io.github.xkg4real.leap.followup.subscriptionServices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class OnDeviceWriterTest {
    private val first = "구독 해지 처리 상태와 이번 결제의 이용 기간을 확인해 주시기 바랍니다."
    private val second = "취소 또는 환불이 가능한 경우, 해당 절차를 안내해 주시면 감사하겠습니다."

    private fun draft(serviceId: String = "chatgpt"): String {
        val day = LocalDate.of(2026, 12, 5).toEpochDay()
        val dateFormat = DateTimeFormatter.ofPattern("yyyy년 M월 d일", Locale.KOREAN)
        return FollowUp("example", serviceId, BillingChannel.WEB, day, day + 10, false)
            .recordResult(Outcome.CHARGED, day + 10)
            .inquiry { LocalDate.ofEpochDay(it).format(dateFormat) }
    }

    @Test
    fun preservesEveryDateAndServiceInTheSharedDraft() {
        for (service in subscriptionServices) {
            val inquiry = requireNotNull(InquiryRewrite.from(draft(service.id)))
            assertEquals(
                "안녕하세요. 2026년 12월 5일에 ${service.name} 구독 해지를 신청했습니다. " +
                    "다음 결제 예정일은 2026년 12월 15일입니다. 명세서에 추가 결제 내역이 보입니다. " +
                    "$first $second",
                inquiry.accept("$first\n\n$second"),
            )
        }
    }

    @Test
    fun acceptsPoliteQuestionsOnlyWithAConditionalRefundRequest() {
        val example = draft()
        val inquiry = requireNotNull(InquiryRewrite.from(example))
        val questions = "해지 처리 여부와 해당 결제 건의 이용 기간을 확인해 주시겠어요? " +
            "또한, 취소나 환불이 가능하다면 관련 절차도 안내해 주실 수 있을까요?"
        assertEquals(example.substringBefore("해지 처리 상태") + questions, inquiry.accept(questions))
        assertNull(inquiry.accept(questions.replace("취소나 환불이 가능하다면 ", "")))
    }

    @Test
    fun rejectsUnrecognizedDraftsAndInvalidDates() {
        val example = draft()
        assertNull(InquiryRewrite.from("평문 질문"))
        assertNull(InquiryRewrite.from(example + " 임의 문장"))
        assertNull(InquiryRewrite.from(example.replace("ChatGPT", "이름")))
        assertNull(InquiryRewrite.from(example.replace("12월 5일", "13월 5일")))
        assertNull(InquiryRewrite.from(example.replace("12월 5일", "12월 16일")))
        assertNull(InquiryRewrite.from(example.replace("보입니다.", "보입니다. 500원")))
    }

    @Test
    fun rejectsAddedClaimsNumbersLinksAndUnsafeWording() {
        val inquiry = requireNotNull(InquiryRewrite.from(draft()))
        for (bad in listOf(
            "자동으로 해지가 완료됐습니다.", "환불해 드립니다.", "환불이 확정되었습니다.",
            "https://example.org", "contact@example.org", "내일", "₩500", "오만 원", "2027년 2월 6일",
        )) {
            assertNull(inquiry.accept("$first $bad $second"))
        }
        assertNull(inquiry.accept("$first 환불 절차를 바로 진행해 주세요."))
        assertNull(inquiry.accept("$first " + second.replace("환불이 가능한 경우", "환불이 완료되면")))
        assertNull(inquiry.accept("$first " + second.replace("주시면 감사하겠습니다", "줘")))
        assertNull(inquiry.accept("결제 기간을 확인해 주세요. $second"))
    }

    @Test
    fun rejectsIncompleteOrUnchangedOutput() {
        val inquiry = requireNotNull(InquiryRewrite.from(draft()))
        assertNull(inquiry.accept(""))
        assertNull(inquiry.accept(first))
        assertNull(inquiry.accept("긴 문장".repeat(100)))
        assertNull(inquiry.accept(draft().substringAfter("보입니다. ")))
    }
}
