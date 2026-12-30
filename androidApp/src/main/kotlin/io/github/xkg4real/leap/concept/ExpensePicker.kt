package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.entry.searchExpenseOptions

/** 목록에서 고르지만 직접 적은 고정비로 저장하는 이름. 저장 형식과 결제처를 맞추는 규칙은 그대로다. */
internal val HOUSING = listOf("월세", "관리비")

/** 내고 있는 것을 고른다. 목록에 없으면 찾던 이름을 그대로 적는다. */
@Composable
internal fun ServicePicker(c: Concept, draft: ExpenseDraft, asking: Asking, pick: (service: String, typed: String, housing: Boolean) -> Unit) {
    var query by draft.query
    val typed = query.trim()
    val matches = searchExpenseOptions(typed)
    val housing = HOUSING.filter { typed in it }
    val none = matches.isEmpty() && housing.isEmpty()
    SearchField(query, "이름으로 찾기", "서비스 이름 검색", "service-search", asking.enabled) { query = it.take(40) }
    Gap(12)
    if (none) {
        Hint("일치하는 항목이 없어요.")
        Gap(8)
    }
    Column(Modifier.stepSurface(RoundedCornerShape(22.dp)).padding(horizontal = 14.dp)) {
        // 예시를 보는 동안에는 실제 문자를 붙여 넣게 하지 않는다. 이름을 찾는 동안에는 찾은 것이 먼저다.
        if (typed.isEmpty() && draft.steps.counting && !asking.editing && !c.state.demo) {
            LineItem("결제 문구 붙여 넣기", "카드 문자나 결제 알림을 복사해서", icon = "paste") { c.open(Page.PASTE) }
            Rule()
        }
        LineItem(if (none) "‘$typed’ 직접 입력" else "직접 입력", "목록에 없는 항목", icon = "receipt") {
            pick(CUSTOM_SERVICE, typed, false)
            asking.done()
        }
    }
    for (fixed in listOf(false, true)) {
        val choices = matches.filter { it.fixed == fixed }
        val named = if (fixed) housing else emptyList()
        if (choices.isEmpty() && named.isEmpty()) continue
        val mine = choices.associateWith { item -> c.state.expenses.filter { it.service == item.service } }
        Gap(24)
        Section(if (fixed) "고정비" else "구독")
        Gap(12)
        for (old in mine.values.flatten().filterNot { it.activeIn(c.state.currentMonth) }) {
            Box(Modifier.stepSurface(RoundedCornerShape(22.dp)).padding(horizontal = 14.dp)) {
                LineItem(old.title, "제외한 일정 · 복원 또는 삭제", icon = old.mark) {
                    draft.steps.open = null
                    c.open(Page.EXPENSE, old.id)
                }
            }
            Gap(10)
        }
        ChoiceTiles(choices.filter { item -> mine.getValue(item).let { all -> all.isEmpty() || all.any { it.activeIn(c.state.currentMonth) } } }.map { item ->
            val count = mine.getValue(item).count { it.activeIn(c.state.currentMonth) }
            Choice(item.service, item.name, item.mark, if (count > 0) "${count}개 등록됨" else null)
        } + named.map { name -> Choice(name, name, expenseMark(name), "등록됨".takeIf { c.state.expenses.any { it.title == name } }) },
            draft.name.value.takeIf { draft.service.value == CUSTOM_SERVICE && it in HOUSING } ?: draft.service.value, asking, columns = 3) {
            if (it in HOUSING) pick(CUSTOM_SERVICE, it, true) else pick(it, "", false)
        }
    }
}

/** 둥근 찾기 칸. [spoken]은 화면 읽기가 말할 이름이다. */
@Composable
internal fun SearchField(query: String, placeholder: String, spoken: String, tag: String, enabled: Boolean = true, change: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val style = MaterialTheme.typography.bodyLarge
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        BasicTextField(
            query, change, Modifier.fillMaxWidth().testTag(tag).semantics { contentDescription = spoken },
            enabled = enabled, singleLine = true, textStyle = style.copy(color = ink), cursorBrush = SolidColor(blue),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        ) { editor ->
            Box(Modifier.stepSurface(RoundedCornerShape(22.dp)).fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 18.dp, vertical = 14.dp),
                contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text(placeholder, Modifier.clearAndSetSemantics {}, color = muted, style = style)
                editor()
            }
        }
    }
}
