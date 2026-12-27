package io.github.xkg4real.leap.concept

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.entry.PastedPayment

/** 공용 판정이 "너무 길어요"라고 답할 수 있을 만큼만 담는다. */
private const val MAX_PASTE = 5_000

/**
 * 결제 문자 한 건을 읽어 정기지출 입력란을 채운다. 저장은 다음 화면에서 사용자가 한다.
 * 붙여 넣은 글은 이 화면을 닫을 때까지 메모리에만 있다. 채운 입력 화면에서 뒤로 오면 글을 고칠 수 있다.
 */
@Composable
internal fun PasteScreen(c: Concept) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val state = c.state
    var text by c.route.draft.paste
    var empty by remember { mutableStateOf(false) }
    val read = remember(text, state.expenses, state.records, state.today) {
        PastedPayment.read(text, state.expenses, state.records, state.today)
    }
    Gap(12)
    Title("받은 결제 문자를\n붙여 넣어 주세요", Modifier.padding(horizontal = 12.dp))
    Gap(10)
    Note("결제처와 금액, 날짜를 읽어 입력란을 채워요. 붙여 넣은 글은 저장하지 않고 기기 밖으로 보내지 않아요.", Modifier.padding(horizontal = 12.dp))
    Gap(18)
    Panel(bottom = 20) {
        Secondary("복사한 글 붙여 넣기") {
            focus.clearFocus()
            val copied = context.copiedText()
            empty = copied == null
            if (copied != null) text = copied
        }
        if (empty) {
            Gap(8)
            Note("복사한 글이 없어요. 문자를 길게 눌러 복사하거나 아래에 직접 적어 주세요.",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = danger)
        }
        Gap(12)
        OutlinedTextField(text, { text = it.take(MAX_PASTE); empty = false },
            Modifier.fillMaxWidth().heightIn(min = 112.dp).testTag("paste-text"),
            label = { Text("결제 문구") }, placeholder = { Text("예: 넷플릭스 17,000원 승인 12/05 09:12") },
            textStyle = MaterialTheme.typography.bodyLarge, shape = RoundedCornerShape(16.dp), maxLines = 8)
    }
    if (read == null) return
    Gap(12)
    val problem = read.problem
    Panel(bottom = if (problem == null) 12 else 20) {
        if (problem != null) {
            Note(problem, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = ink)
            Gap(14)
            Secondary("직접 입력하기", onClick = c::writeExpense)
            return@Panel
        }
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            LineItem(read.title, read.detail, read.price, read.mark)
        }
        for (note in read.notes) {
            Note(note)
            Gap(8)
        }
    }
    if (problem != null) return
    val draft = { service: String, item: Expense? -> ExpenseDraft(service, item, read.payment, state.today, read.day, read.every, pasted = true) }
    val review = read.review
    if (review != null) {
        Gap(12)
        Panel(bottom = 20) {
            Section("해지 기록이 있어요")
            Gap(6)
            Note(read.reviewNote.orEmpty(), color = ink)
        }
    }
    if (read.matches.isNotEmpty()) {
        Gap(12)
        Panel {
            Section("이미 적어 둔 항목")
            Gap(6)
            for (match in read.matches) LineItem(match.item.title, match.note, match.action, match.item.mark, accent = true) {
                c.open(Page.EXPENSE, match.item.id) {
                    if (match.changes) expense = draft(match.item.service, match.item)
                }
            }
        }
    }
    val write = {
        c.open(Page.EXPENSE) {
            // 결제 대행만 적힌 글이면 서비스를 비워 두고 고르게 한다.
            val known = read.name.isNotEmpty()
            expense = draft(if (known) read.payment?.merchantId ?: SHOP else "", null).apply { choosing.value = !known }
        }
    }
    FixedAction {
        if (review != null) {
            Primary("해지 기록 확인") { c.open(Page.REVIEW, review.id) }
            Gap(8)
        }
        read.actionNote?.let {
            Note(it)
            Gap(8)
        }
        // 이미 적어 둔 항목이 있으면 두 번 적지 않게 눈에 띄는 단추로 두지 않는다.
        if (review == null && read.matches.isEmpty()) Primary(read.action, onClick = write)
        else Secondary(read.action, onClick = write)
    }
}

/** 단추를 눌렀을 때만 부른다. 글이 아닌 것은 열지 않는다. 파일이나 주소를 글로 바꾸려면 다른 앱의 내용을 읽게 된다. */
private fun Context.copiedText(): String? {
    val clip = getSystemService(ClipboardManager::class.java)?.primaryClip ?: return null
    return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).text }.joinToString("\n").take(MAX_PASTE).takeIf { it.isNotBlank() }
}
