package io.github.xkg4real.leap.concept

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import io.github.xkg4real.leap.entry.FormQuestion
import io.github.xkg4real.leap.entry.FormSteps
import io.github.xkg4real.leap.entry.StepKey

/** 질문 하나. 답은 화면의 초안에 두고, 여기에는 묻는 말과 답할 곳만 적는다. */
internal class Question(
    val key: String,
    val ask: String,
    /** 답한 줄과 확인 화면에서 답 앞에 적는 이름. */
    val name: String,
    /** 지금 답. 아직 없으면 null이다. */
    val answer: String?,
    val icon: String? = null,
    /** 넘어가도 되는 답인지. 누른 순간의 초안을 보고 정한다. */
    val ready: () -> Boolean = { true },
    /** 건너뛰면 비울 것. 꼭 답해야 하는 질문은 null이다. */
    val skip: (() -> Unit)? = null,
    /** 아래에 붙는 단추의 말. 고르면 바로 넘어가는 질문에는 단추가 없다. */
    val action: String? = null,
    val onAction: () -> Unit = {},
    /** 자판으로 적는 질문. 나타나면 바로 적을 수 있게 커서를 둔다. */
    val typing: Boolean = false,
    /** 고치다가 그냥 닫으면 되돌릴 값. */
    val holds: List<MutableState<*>> = emptyList(),
    /** 확인 화면에서 답 대신 그 자리에 둘 스위치. */
    val row: (@Composable () -> Unit)? = null,
    /** 차례에 넣어 묻는다. 아니면 확인 화면에만 줄로 있다. */
    val asked: Boolean = true,
    /** 확인 화면에 줄로 보인다. 그곳에서 스위치가 대신하는 질문은 묻기만 한다. */
    val listed: Boolean = true,
    val content: @Composable (Asking) -> Unit,
) {
    val missing get() = skip == null && !ready()
}

/** 확인 화면에 놓는 스위치 한 줄. */
internal fun switchRow(key: String, row: @Composable () -> Unit) = Question(key, "", "", null, skip = {}, row = row, asked = false) {}
internal fun FormQuestion.toStep(ready: () -> Boolean = { true }, skip: (() -> Unit)? = null, onAction: () -> Unit = {}, holds: List<MutableState<*>> = emptyList(), row: (@Composable () -> Unit)? = null, content: @Composable (Asking) -> Unit = {}) = Question(key, ask, name, answer, mark, ready, skip, action, onAction, typing, holds, row, asked, listed, content)

internal fun FormQuestion.toStep(
    ready: () -> Boolean = { true }, skip: (() -> Unit)? = null, onAction: () -> Unit = {}, holds: List<MutableState<*>> = emptyList(),
    row: (@Composable () -> Unit)? = null, content: @Composable (Asking) -> Unit = {},
) = Question(key, ask, name, answer, mark, ready, skip, action, onAction, typing, holds, row, asked, listed, content)

/** 질문이 놓인 자리. 화면 전체에서 물을 때와 아래에서 올라와 하나만 고칠 때가 다르다. */
internal class Asking(
    val enabled: Boolean,
    /** 이미 답한 적이 있다. 처음 묻는 질문에는 고른 표시를 하지 않는다. */
    val answered: Boolean,
    /** 있던 값을 고치는 중이다. */
    val editing: Boolean,
    val lively: Boolean,
    val field: FocusRequester,
    /** 답이 맞으면 다음으로 넘어간다. */
    val done: () -> Unit,
)

/** 하나를 고치는 동안 앞의 값을 기억한다. */
internal class OpenAnswer(val key: String, holds: List<MutableState<*>>) {
    private var undo = holds.map { it.keep() }
    /** 바꾸기로 했다. 창이 내려가는 동안 뒤로 가기를 눌러도 되돌리지 않는다. */
    fun settle() { undo = emptyList() }
    fun cancel() = undo.forEach { it() }
}

private fun <T> MutableState<T>.keep(): () -> Unit {
    val before = value
    return { value = before }
}

/**
 * 지금 어느 질문에 있는지. 초안과 함께 두므로 다른 화면에 다녀오거나 화면을 돌려도 같은 자리에서 이어 적는다.
 * [saved]는 저장해 둔 기록, [handed]는 대화나 알림에서 값이 넘어온 기록이다. 둘 다 적힌 것을 한 장으로 보여 준다.
 */
internal class Steps(saved: Boolean = false, val handed: Boolean = false, answered: Set<String> = emptySet()) {
    private var place by mutableStateOf(FormSteps(saved, handed, answered, emptyList()))
    var open by mutableStateOf<OpenAnswer?>(null)
    /** 마지막으로 보인 자리. 화면에 돌아왔을 때 같은 질문이 또 튀어나오지 않게 한다. */
    var seen: String? = null

    /** 차례대로 묻는 중인지. 적힌 것을 먼저 보여 주는 화면은 차례가 없다. */
    val counting get() = place.counting

    fun begin(questions: List<Question>) {
        if (place.trail.isEmpty()) place = place.begin(questions.keys)
    }

    /** 묻고 있는 질문. 모두 답했으면 null이다. */
    fun current(questions: List<Question>): Question? {
        val at = place.current(questions.keys)
        return questions.find { it.key == at }
    }

    fun passed(question: Question) = question.key in place.passed

    /** [questions]는 이 답으로 달라진 질문 목록이다. */
    fun pass(question: Question, questions: List<Question>) { place = place.pass(question.key, questions.keys) }

    fun answered(vararg keys: String) { place = place.answered(keys.toSet()) }
    /** 답한 것으로 두었던 질문을 다시 묻는다. */
    fun ask(vararg keys: String) { place = place.askAgain(keys.toSet()) }

    fun goTo(question: Question) { place = place.goTo(question.key) }

    fun canGoBack(questions: List<Question>) = place.canGoBack(questions.keys)
    fun back(questions: List<Question>) { place = place.back(questions.keys) }

    /** 여기서 바로 저장해도 되는지. */
    fun shortcut(question: Question, questions: List<Question>, savable: Boolean) =
        place.shortcut(question.key, questions.keys, savable, question.action != null)
}

private val List<Question>.keys get() = map { StepKey(it.key, it.ready(), it.skip != null, it.asked) }

/** 누른 순간의 초안으로 질문을 다시 만들어 답이 맞는지 본다. 답을 바꿔 사라진 질문은 더 답할 것이 없다. */
internal fun readyNow(key: String, facts: () -> List<FormQuestion>) = { facts().find { it.key == key }?.ready != false }

/** 확인 화면의 스위치. 말은 공용 코어의 질문에 있다. 앞줄이 사라져 그 자리로 올라와도 다른 스위치에서 이어 움직이지 않게 [key]로 가른다. */
internal fun FormQuestion.toSwitch(checked: Boolean, onChange: (Boolean) -> Unit) = toStep(skip = {}, row = {
    row?.let { key(key) { SwitchLine(it.title, it.note, checked, onChange) } }
})
