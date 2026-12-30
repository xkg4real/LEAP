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
import io.github.xkg4real.leap.entry.serviceList

/** 내고 있는 것을 고른다. 목록에 없으면 찾던 이름을 그대로 적는다. */
@Composable
internal fun ServicePicker(c: Concept, draft: ExpenseDraft, asking: Asking, pick: (service: String, typed: String, housing: Boolean) -> Unit) {
    var query by draft.query
    val list = serviceList(query, c.state.expenses, c.state.currentMonth)
    SearchField(query, "이름으로 찾기", "서비스 이름 검색", "service-search", asking.enabled) { query = it.take(40) }
    Gap(12)
    if (list.none) {
        Hint("일치하는 항목이 없어요.")
        Gap(8)
    }
    Column(Modifier.stepSurface(RoundedCornerShape(18.dp)).padding(horizontal = 14.dp)) {
        // 예시를 보는 동안에는 실제 문자를 붙여 넣게 하지 않는다. 이름을 찾는 동안에는 찾은 것이 먼저다.
        if (list.typed.isEmpty() && draft.steps.counting && !asking.editing && !c.state.demo) {
            LineItem("결제 문구 붙여 넣기", "카드 문자나 결제 알림을 복사해서", icon = "paste") { c.open(Page.PASTE) }
            Rule()
        }
        LineItem(list.custom, "목록에 없는 항목", icon = "receipt") {
            pick(CUSTOM_SERVICE, list.typed, false)
            asking.done()
        }
    }
    for (section in list.sections) {
        Gap(24)
        Section(section.title)
        Gap(12)
        for (old in section.excluded) {
            Box(Modifier.stepSurface(RoundedCornerShape(18.dp)).padding(horizontal = 14.dp)) {
                LineItem(old.title, "제외한 일정 · 복원 또는 삭제", icon = old.mark) {
                    draft.steps.open = null
                    c.open(Page.EXPENSE, old.id)
                }
            }
            Gap(10)
        }
        ChoiceTiles(section.tiles.map { Choice(it, it.name, it.mark, it.note) },
            section.tiles.find { it.service == draft.service.value && (!it.housing || it.name == draft.name.value) }, asking, columns = 3) {
            pick(it.service, if (it.housing) it.name else "", it.housing)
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
            Box(Modifier.stepSurface(RoundedCornerShape(18.dp)).fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 18.dp, vertical = 14.dp),
                contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text(placeholder, Modifier.clearAndSetSemantics {}, color = muted, style = style)
                editor()
            }
        }
    }
}
