package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import java.time.LocalDate

internal const val BANK_QUESTION = "이번 달 입출금 일정 알려줘"

// Only accept complete read-only questions. Never guess a bank, account, payee or time range.
internal enum class BankTopic(val kind: BankKind, val title: String, val prompt: String, subject: String) {
    SALARY(BankKind.SALARY, "월급", "이번 달 월급 얼마야?", "(월급|급여)(입금|지급)?"),
    SAVINGS(BankKind.SAVINGS, "적금 납입", "적금 납입일 알려줘", "적금(납입|납부|이체)?"),
    CMA(BankKind.CMA, "CMA 이체", "CMA 이체 얼마야?", "cma(정기이체|이체)?"),
    TRANSFER(BankKind.TRANSFER, "정기이체", "정기이체 일정 알려줘", "(정기|자동)이체"),
    DEPOSIT(BankKind.DEPOSIT, "기타 입금", "기타 입금 일정 알려줘", "기타입금"),
    WITHDRAWAL(BankKind.WITHDRAWAL, "기타 출금", "기타 출금 일정 알려줘", "기타출금");

    private val prefix = Regex("^(이번달|이달|매월)?(내)?$subject[은는이가의]?")

    fun matches(text: String): Boolean {
        val subject = prefix.find(text) ?: return false
        val rest = text.removePrefix(subject.value)
        return rest.isNotEmpty() && readQuestion.matches(rest)
    }
}

private val topics = BankTopic.entries.associateBy { it.kind }
private val readQuestion = Regex(
    "((예정일|예정금액|예정액|일정|날짜|합계|금액|액|일|날)[은는이가을를]?)?" +
        "((얼마|언제|며칠)(야|인가요|예요|죠|지)?)?" +
        "(알려줘|알려주세요|보여줘|보여주세요)?"
)
private val overview = Regex("(이번달|이달)?(내)?(은행|입출금)일정[을은]?(알려줘|알려주세요|보여줘|보여주세요)?")

internal fun bankPrompts(plans: List<BankPlan>) =
    plans.mapNotNull { topics[it.kind]?.prompt }.distinct()

private val planQuestion = Regex("[은는이가의]?(이번달|이달|매월|매달)?((납입|이체|입금)?(일정|날짜|금액|액|일|날)[은는이가]?)?((얼마|언제|며칠)(야|인가요|예요|죠|지|씩넣어|넣어|나가|들어와)?)?(알려줘|알려주세요|보여줘|보여주세요)?")

/** 직접 지은 이름으로 묻는 일정. "여행 적금 얼마야?" */
internal fun namedPlanReply(text: String, today: LocalDate, plans: List<BankPlan>): Reply? {
    // 이름을 "적금"이라고만 적었으면 적금 전체를 묻는 말과 구별되지 않는다.
    if (BankTopic.entries.any { it.matches(text) }) return null
    val named = plans.filterNot { PrivateInput.mayContainSecret(it.label) }.filter { plan ->
        IntentModel.compactQuery(plan.label).let { key ->
            key.length >= 2 && text.removePrefix("내").let { it.startsWith(key) && it != key && planQuestion.matches(it.removePrefix(key)) }
        }
    }
    val plan = named.singleOrNull() ?: return null
    val checked = plan.checkedMonth == "${today.year}-${today.monthValue.toString().padStart(2, '0')}"
    return Reply("${plan.label} ${won(plan.amount)}", (if (plan.day == 31) "매월 말일" else "매월 ${plan.day}일") + " · " +
        (if (checked) "이번 달은 확인했다고 적었어요." else "이번 달은 아직 확인하지 않았어요.") +
        "\n등록한 월별 일정이에요. 실제 입출금은 은행에서 확인해 주세요.", AssistantLink.BankPlans)
}

/** Only user-confirmed monthly plans. Notification events and account balances are not inputs. */
internal fun bankReply(text: String, today: LocalDate, plans: List<BankPlan>): Reply? {
    val topic = BankTopic.entries.firstOrNull { it.matches(text) }
    if (topic == null && !overview.matches(text)) return null
    val title = topic?.title ?: "입출금"
    val selected = plans.filter { topic == null || it.kind == topic.kind }
        .sortedBy { it.day }
    if (selected.isEmpty()) return Reply("등록한 $title 일정이 없어요",
        "입출금에서 매달 확인할 날짜와 금액을 등록해 주세요.", AssistantLink.BankPlans)

    val month = "${today.monthValue}월"
    // Salary and transfers serve different purposes. Only total a single requested kind.
    val heading = if (topic == null) "$month $title 일정 ${selected.size}건"
        else "$month $title 예정 ${won(selected.sumOf { it.amount })}"
    val lines = selected.take(5).joinToString("\n") {
        val day = it.day.coerceAtMost(today.lengthOfMonth())
        val name = if (topic == null || PrivateInput.mayContainSecret(it.label)) topics.getValue(it.kind).title else it.label
        "${day}일  $name · ${won(it.amount)}"
    }
    val more = if (selected.size > 5) "\n외 ${selected.size - 5}건" else ""
    return Reply(heading, "$lines$more\n등록한 월별 일정이에요. 실제 입출금은 은행에서 확인해 주세요.",
        AssistantLink.BankPlans)
}
