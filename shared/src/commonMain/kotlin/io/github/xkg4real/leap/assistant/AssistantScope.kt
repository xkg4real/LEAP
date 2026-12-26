package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.FollowUp

enum class AssistantScope(
    val label: String, val kinds: Set<BankKind> = emptySet(), val assets: Set<AssetKind> = emptySet(),
) {
    ALL("전체 재정", BankKind.entries.toSet(), AssetKind.entries.toSet()), EXPENSE("정기지출 공간"),
    BANK("수입·이체 공간", setOf(BankKind.SALARY, BankKind.DEPOSIT, BankKind.TRANSFER, BankKind.WITHDRAWAL)),
    SAVINGS("예·적금 공간", setOf(BankKind.SAVINGS), setOf(AssetKind.DEPOSIT, AssetKind.SAVINGS)),
    ASSET("자산 공간", setOf(BankKind.CMA), AssetKind.entries.toSet()),
    GOAL("목표"), UNAVAILABLE("확인할 수 없는 범위");

    companion object {
        fun from(key: String) = when (key) {
            "" -> ALL
            "expense" -> EXPENSE
            "bank" -> BANK
            "savings" -> SAVINGS
            "asset" -> ASSET
            else -> if (key.startsWith("goal:") && key.removePrefix("goal:").isNotBlank()) GOAL else UNAVAILABLE
        }
    }
}

/** Project the ledger before constructing the answer engine. A missing scope never widens access. */
class AssistantContext(
    val scope: AssistantScope,
    records: List<FollowUp>,
    samples: List<SampleCharge>?,
    signals: List<Signal>,
    access: DetectionAccess,
    hiddenSignals: List<Signal>,
    bankPlans: List<BankPlan>,
    goalContext: Pair<String, String>?,
    receipts: List<Payment> = emptyList(),
    assets: List<AssetBalance> = emptyList(),
) {
    private val expenses = scope == AssistantScope.ALL || scope == AssistantScope.EXPENSE
    val receipts = if (expenses) receipts else emptyList()
    val records = if (expenses) records else emptyList()
    val samples = samples.takeIf { expenses }
    val signals = if (expenses) signals else emptyList()
    val access = if (expenses) access else DetectionAccess.READY
    val hiddenSignals = if (expenses) hiddenSignals else emptyList()
    val plans = bankPlans.filter { it.kind in scope.kinds }
    val assets = assets.filter { it.kind in scope.assets }
    val goal = goalContext?.takeIf { scope == AssistantScope.GOAL && !PrivateInput.mayContainSecret(it.first) }
    val label = goal?.first?.let { "목표 · $it" } ?: scope.label
    val prompts = when (scope) {
        AssistantScope.ALL -> emptyList()
        AssistantScope.EXPENSE -> listOf("이번 달 정기지출 얼마야?", "다음 결제는 언제야?", YEAR_QUESTION, "지출을 줄이려면?") +
            if (receipts.isEmpty()) emptyList() else listOf(COMPARE_QUESTION, PREVIOUS_QUESTION, TOP_QUESTION)
        AssistantScope.BANK -> (listOf("이번 달 수입·이체 일정 알려줘") + bankPrompts(plans) +
            listOf("이번 달 월급 얼마야?", "정기이체 일정 알려줘")).distinct()
        AssistantScope.SAVINGS -> {
            val held = AssetKind.entries.filter { kind -> this.assets.any { it.kind == kind && it.amount > 0 } }.map { "${it.label} 얼마 있어?" }
            // 적은 예금은 있는데 납입 일정이 없으면 답할 수 있는 질문만 추천한다.
            (if (plans.isEmpty() && held.isNotEmpty()) emptyList() else listOf("이번 달 적금 납입액은 얼마야?", "적금 납입일 알려줘")) +
                held + assetPrompts.drop(2)
        }
        AssistantScope.ASSET -> assetPrompts + listOf("이번 달 CMA 이체 얼마야?", "CMA 이체일 알려줘")
        AssistantScope.GOAL -> listOf("목표 진행 상황 보여줘", "목표는 어떻게 계산해?")
        AssistantScope.UNAVAILABLE -> emptyList()
    }

    private val assetPrompts get() = if (assets.isEmpty()) emptyList() else
        listOfNotNull(ASSET_QUESTION, ASSET_CHANGE_QUESTION, MATURITY_QUESTION.takeIf { assets.any { it.maturity != null } })

    fun engine(today: Long, demo: Boolean) =
        Assistant(records, today, samples, demo, signals, access, hiddenSignals, plans, scope, goal, receipts, assets)
}

internal val goalProgress = Regex("(이|내)?목표(의)?(진행상황|달성률|현황|진척도)[을를은는]?(알려줘|보여줘|알려주세요|보여주세요)?")
// 목표액과 기한은 목표 화면의 계산만 사용한다. 여러 목표가 있을 때 하나를 임의로 고르지 않는다.
internal val goalPace = Regex(
    "(이|내)?목표(금액|액)?[을를]?(달성|이루|채우|모으|맞추)(하려면|려면|기위해|기위해서|하기위해|하기위해서)" +
        "((매월|매달|한달에|월)?얼마(나|를|씩)?|(매월|매달|한달에|월)얼마(나|를|씩)?)(저축|모아야|저금|넣어야)(해야|해)?(해|돼|하나요|되나요|할까|될까)?"
)
private val otherTopics = Regex("은행|수입|월급|급여|입출금|적금|예금|이체|입금|출금|cma|저축|자금계획|목표|잔액|자산|재산|만기")

/** Restricted contexts never fall through to a general query based on textual similarity. */
internal fun AssistantScope.scopedReply(
    text: String, today: LocalDate, plans: List<BankPlan>, goal: Pair<String, String>?,
    assets: List<AssetBalance> = emptyList(),
): Reply? {
    when (this) {
        AssistantScope.ALL -> return null
        AssistantScope.EXPENSE -> if (!otherTopics.containsMatchIn(text)) return null
        AssistantScope.BANK -> bankReply(text, today, plans, this)?.let { return it }
        AssistantScope.SAVINGS, AssistantScope.ASSET ->
            (assetReply(text, assets, today) ?: bankReply(text, today, plans, this))?.let { return it }
        AssistantScope.GOAL -> when {
            goal == null -> return Reply("목표를 찾을 수 없어요", "목표 목록에서 다시 선택해 주세요.")
            goalProgress.matches(text) || goalPace.matches(text) -> return Reply(goal.first, goal.second)
            text == "목표는어떻게계산해" -> return Reply("목표 종류에 따라 기준이 달라요",
                "저축은 연결한 일정에서 직접 확인한 금액을, 지출과 구독 상한은 이번 달 등록한 금액이나 개수를 비교해요.")
        }
        AssistantScope.UNAVAILABLE -> Unit
    }
    return Reply("선택한 범위에서 답하기 어려워요", "추천 질문을 선택하거나 위의 범위를 해제하고 전체 재정에서 물어보세요.")
}
