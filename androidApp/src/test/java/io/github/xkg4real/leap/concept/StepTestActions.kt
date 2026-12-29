package io.github.xkg4real.leap.concept

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeTestRule
import io.github.xkg4real.leap.date.fullDate
import java.time.LocalDate
import java.time.YearMonth

/** 하나씩 묻는 화면에서 사람이 하는 일. 화면에 보이는 단추와 칸만 누른다. */
internal fun ComposeTestRule.press(matcher: SemanticsMatcher) {
    waitUntil(8_000) { onAllNodes(matcher and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
    // 아래에서 올라온 창은 화면보다 나중에 그려진다.
    val node = onAllNodes(matcher and hasClickAction()).onLast()
    if (!node.isDisplayed()) node.performScrollTo()
    node.assertIsEnabled().performClick()
    waitForIdle()
}

internal fun ComposeTestRule.press(label: String) = press(hasText(label))

/** 적는 질문에 답하고 다음으로 간다. */
internal fun ComposeTestRule.answer(tag: String, text: String, next: String = "다음") {
    waitUntil(8_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    onNodeWithTag(tag).performTextReplacement(text)
    press(next)
}

/** 저장하고 입력 화면이 닫힐 때까지 기다린다. 확인 화면에도 같은 이름이 있어 글자만 보고는 저장이 끝났는지 모른다. */
internal fun ComposeTestRule.save(label: String) {
    press(label)
    waitUntil(8_000) { onAllNodesWithText(label).fetchSemanticsNodes().isEmpty() }
}

/** 저장이 끝날 때까지 기다린다. 파일은 그보다 먼저 바뀌고, 저장하는 동안에는 화면이 누르는 것을 받지 않는다. */
internal fun ComposeTestRule.saved(model: ConceptModel) = waitUntil(8_000) {
    waitForIdle()
    !model.saving
}

/** 확인 화면의 한 줄을 열어 그것만 고친다. */
internal fun ComposeTestRule.fix(row: String, tag: String, text: String) {
    press(row)
    answer(tag, text, "바꾸기")
}

internal fun ComposeTestRule.pickDay(day: Int) = press(hasContentDescription("${day}일"))

/** 달력을 그 달까지 넘겨 날짜를 누른다. */
internal fun ComposeTestRule.pickDate(day: LocalDate) {
    val title = Regex("(\\d{4})년 (\\d{1,2})월")
    fun shown() = onAllNodes(hasClickAction() and SemanticsMatcher("달력 제목") { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.any { title.matches(it.text) } == true
    }).onLast().fetchSemanticsNode().config[SemanticsProperties.Text].firstNotNullOf { title.matchEntire(it.text) }
        .destructured.let { (year, month) -> YearMonth.of(year.toInt(), month.toInt()) }
    waitForIdle()
    while (shown() < YearMonth.from(day)) press(hasContentDescription("다음 달"))
    while (shown() > YearMonth.from(day)) press(hasContentDescription("이전 달"))
    press(hasContentDescription(fullDate(day.toEpochDay())) or hasContentDescription("${fullDate(day.toEpochDay())}, 오늘"))
}

/** 확인 화면의 한 줄에 적힌 답. */
internal fun ComposeTestRule.assertRow(row: String, answer: String) =
    onNode(hasText(row) and hasText(answer) and hasClickAction()).assertExists()

/** 저장한 뒤의 알림은 목록을 밀지 않고 그 위에 떠 있다. 누를 것을 덮고 있을 때만 사람처럼 아래로 밀어 치운다. */
internal fun ComposeTestRule.uncover(node: SemanticsNodeInteraction) {
    val toast = onAllNodesWithTag("toast").fetchSemanticsNodes().singleOrNull() ?: return
    if (node.fetchSemanticsNode().boundsInRoot.center !in toast.boundsInRoot) return
    onNodeWithTag("toast").performTouchInput { swipeDown() }
    waitForIdle()
    onNodeWithTag("toast").assertDoesNotExist()
}
