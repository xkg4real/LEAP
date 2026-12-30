package io.github.xkg4real.leap.entry

/** 입력 화면의 질문 하나. 묻는 말과 지금 답만 담는다. 답할 곳을 그리고 값을 고치는 일은 각 앱이 한다. */
data class FormQuestion(
    val key: String,
    val ask: String = "",
    /** 답한 줄과 확인 화면에서 답 앞에 적는 이름. */
    val name: String = "",
    /** 지금 답. 아직 없으면 null이다. */
    val answer: String? = null,
    /** 답 옆에 두는 그림의 이름. */
    val mark: String? = null,
    /** 넘어가도 되는 답인지. */
    val ready: Boolean = true,
    /** 건너뛸 수 있다. 무엇을 비울지는 화면이 정한다. */
    val skips: Boolean = false,
    /** 아래에 붙는 단추의 말. 고르면 바로 넘어가는 질문에는 없다. */
    val action: String? = null,
    /** 자판으로 적는 질문. */
    val typing: Boolean = false,
    /** 답할 곳 아래의 한 줄. 문제, 읽은 값, 도움말 순으로 하나만 보인다. */
    val problem: String? = null,
    val reading: String? = null,
    val hint: String? = null,
    /** 비었을 때의 본보기. */
    val placeholder: String = "",
    /** 확인 화면에서 답 대신 그 자리에 둘 스위치. */
    val row: SwitchText? = null,
    /** 차례에 넣어 묻는다. 아니면 확인 화면에만 줄로 있다. */
    val asked: Boolean = true,
    /** 확인 화면에 줄로 보인다. 그곳에서 스위치가 대신하는 질문은 묻기만 한다. */
    val listed: Boolean = true,
)

data class SwitchText(val title: String, val note: String)

/** 확인 화면에 놓는 스위치 한 줄. */
internal fun switchRow(key: String, title: String, note: String) =
    FormQuestion(key, skips = true, row = SwitchText(title, note), asked = false)

/** 차례를 정하는 데 필요한 것만 담는다. */
data class StepKey(val key: String, val ready: Boolean, val skips: Boolean, val asked: Boolean) {
    /** 답이 없으면 저장할 수 없다. */
    val missing get() = !skips && !ready
}

/** 적은 것을 한 장으로 보여 주는 마지막 자리. */
const val REVIEW = ""

/**
 * 지금 어느 질문에 있는지. 두 앱이 같은 규칙을 쓴다. 답이 바뀌면 다음 질문도 달라지므로 질문 목록은 부를 때마다 새로 받는다.
 * [saved]는 저장해 둔 기록, [handed]는 대화나 붙여 넣기에서 값이 넘어온 기록이다. 둘 다 적힌 것을 한 장으로 보여 준다.
 * [passed]는 답한 질문이고 [trail]은 지나온 자리다. 뒤로 가면 하나씩 되돌아간다.
 */
data class FormSteps(val saved: Boolean, val handed: Boolean, val passed: Set<String>, val trail: List<String>) {
    /** 차례대로 묻는 중인지. 적힌 것을 먼저 보여 주는 화면은 차례가 없다. */
    val counting get() = !saved && !handed

    fun begin(questions: List<StepKey>): FormSteps {
        if (trail.isNotEmpty()) return this
        val known = if (counting) passed else passed + questions.filterNot { it.missing }.map { it.key }
        // 저장해 둔 기록에 고칠 것이 있어도 한 장이 먼저다. 기한이 지난 목표도 그대로 지울 수 있어야 한다.
        return copy(passed = known, trail = listOf(if (saved && !handed) REVIEW else next(questions, known)))
    }

    /** 묻고 있는 질문. 모두 답했으면 [REVIEW]다. */
    fun current(questions: List<StepKey>): String = walked(questions).lastOrNull() ?: next(questions, passed)

    /** [questions]는 이 답으로 달라진 질문 목록이다. */
    fun pass(key: String, questions: List<StepKey>): FormSteps {
        val known = passed + key
        val to = next(questions, known)
        // 화면이 바뀌기 전에 두 번 눌려도 한 번만 넘어간다.
        return copy(passed = known, trail = if (trail.lastOrNull() == to) trail else trail + to)
    }

    fun answered(keys: Set<String>) = copy(passed = passed + keys)
    /** 답한 것으로 두었던 질문을 다시 묻는다. */
    fun askAgain(keys: Set<String>) = copy(passed = passed - keys)

    fun goTo(key: String) = copy(trail = if (key in trail) trail.take(trail.indexOf(key) + 1) else trail + key)

    fun canGoBack(questions: List<StepKey>) = walked(questions).size > 1
    fun back(questions: List<StepKey>) = copy(trail = walked(questions).dropLast(1))

    /** 남은 질문이 모두 건너뛸 수 있는 것이면 여기서 바로 저장해도 된다. [savable]은 지금 저장할 수 있는지다. */
    fun shortcut(key: String, questions: List<StepKey>, savable: Boolean, hasAction: Boolean): Boolean {
        val at = questions.indexOfFirst { it.key == key }
        if (at < 0 || !savable || !hasAction || questions[at].skips) return false
        val rest = questions.drop(at + 1).filter { it.asked }
        return rest.isNotEmpty() && rest.all { it.skips || (it.key in passed && !it.missing) }
    }

    /** 종류를 바꿔 사라진 질문은 지나온 자리에서 뺀다. */
    private fun walked(questions: List<StepKey>) = trail.filter { at -> at == REVIEW || questions.any { it.key == at } }

    private fun next(questions: List<StepKey>, known: Set<String>) =
        questions.firstOrNull { it.missing || (it.asked && it.key !in known) }?.key ?: REVIEW
}

/** 확인 화면의 제목. 새로 적은 것, 넘어온 값으로 고칠 것, 고치려고 연 것이 다르다. */
fun reviewTitle(adding: Boolean, handed: Boolean) =
    if (adding) "이대로 저장할까요?" else if (handed) "이렇게 고칠까요?" else "무엇을 고칠까요?"

/** 진행 줄을 화면 읽기로 읽는 말. [at]은 0부터 센 자리다. */
fun stepProgress(at: Int, count: Int) = if (at < count) "질문 ${count}개 중 ${at + 1}번째" else "마지막 확인"

const val STEP_NEXT = "다음"
const val STEP_SKIP = "건너뛰기"
const val STEP_SAVE_NOW = "바로 저장"
const val STEP_CHANGE = "바꾸기"
const val STEP_CLEAR = "지우기"
const val STEP_ALARM = "알림 받기"
/** 답이 없을 때 그 자리에 적는 말. 비워도 되는 질문과 꼭 답해야 하는 질문이 다르다. */
const val STEP_NOTHING = "없음"
const val STEP_NEEDED = "적어 주세요"
const val ALARMS_OFF_ASKING = "전체 알림이 꺼져 있어요. 받으려면 내 정보에서 결제 알림도 켜세요."
const val MONTH_END_DAYS = "29~31일이 없는 달에는 그달 마지막 날로 봐요."
