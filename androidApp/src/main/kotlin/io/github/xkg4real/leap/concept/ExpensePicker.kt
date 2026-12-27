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

/** 내고 있는 것을 고른다. 목록에 없으면 찾던 이름을 그대로 적는다. */
@Composable
internal fun ServicePicker(c: Concept, draft: ExpenseDraft, asking: Asking, pick: (service: String, typed: String) -> Unit) {
    var query by draft.query
    val typed = query.trim()
    val matches = searchExpenseOptions(typed)
    Search(query, asking) { query = it.take(40) }
    Gap(12)
    if (matches.isEmpty()) {
        Hint("일치하는 항목이 없어요.")
        Gap(8)
    }
    Box(Modifier.stepSurface(RoundedCornerShape(18.dp)).padding(horizontal = 14.dp)) {
        LineItem(if (matches.isEmpty()) "‘$typed’ 직접 입력" else "직접 입력", "목록에 없는 구독이나 고정비", icon = "receipt") {
            pick(CUSTOM_SERVICE, typed)
            asking.done()
        }
    }
    for (fixed in listOf(false, true)) {
        val choices = matches.filter { it.fixed == fixed }
        if (choices.isEmpty()) continue
        val mine = choices.associateWith { item -> c.state.expenses.filter { it.service == item.service } }
        Gap(24)
        Section(if (fixed) "고정비" else "구독")
        Gap(12)
        for (old in mine.values.flatten().filterNot { it.activeIn(c.state.currentMonth) }) {
            Box(Modifier.stepSurface(RoundedCornerShape(18.dp)).padding(horizontal = 14.dp)) {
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
        }, draft.service.value, asking, columns = 3) { pick(it, "") }
    }
}

@Composable
private fun Search(query: String, asking: Asking, change: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val style = MaterialTheme.typography.bodyLarge
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        BasicTextField(
            query, change, Modifier.fillMaxWidth().testTag("service-search").semantics { contentDescription = "서비스 이름 검색" },
            enabled = asking.enabled, singleLine = true, textStyle = style.copy(color = ink), cursorBrush = SolidColor(blue),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        ) { editor ->
            Box(Modifier.stepSurface(RoundedCornerShape(18.dp)).fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 18.dp, vertical = 14.dp),
                contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text("이름으로 찾기", Modifier.clearAndSetSemantics {}, color = muted, style = style)
                editor()
            }
        }
    }
}
