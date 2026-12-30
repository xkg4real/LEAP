package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.outside.OutsideAi
import io.github.xkg4real.leap.outside.SentLog
import io.github.xkg4real.leap.outside.SentSentence
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val SENT_TITLE = "외부 AI에 보낸 내역"
private val clock = DateTimeFormatter.ofPattern("M월 d일 a h:mm", Locale.KOREA)

/** 무엇이 밖으로 나갔는지 사용자가 직접 확인하는 화면. 인터넷을 쓰지 않는 앱에는 들어오는 길이 없다. */
@Composable
internal fun SentScreen(c: Concept) {
    val sent = (LocalContext.current.applicationContext as? OutsideAi)?.sent
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var asking by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    // 읽는 동안에는 빈 목록으로 오해하지 않게 아무 말도 하지 않는다.
    val entries by produceState<Result<List<SentSentence>>?>(null, sent, version) {
        value = withContext(Dispatchers.IO) { runCatching { sent?.read(System.currentTimeMillis()).orEmpty() } }
    }
    Title(SENT_TITLE)
    Gap(12)
    Note("외부 AI에 무엇을 보냈는지 적어 둔 목록이에요. 휴대폰에만 암호화해 최근 ${SentLog.MAX_COUNT}개, ${SentLog.MAX_DAYS}일까지 보관해요.")
    Gap(20)
    val loaded = entries ?: return
    val list = loaded.getOrNull()
    when {
        list == null -> Note("목록을 열 수 없어요. 지우기 전에는 외부 AI에 아무것도 보내지 않아요.", color = danger)
        list.isEmpty() -> Note("아직 보낸 것이 없어요.")
        else -> for (entry in list.asReversed()) {
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp).semantics(mergeDescendants = true) {}) {
                Text(entry.text, color = ink, style = MaterialTheme.typography.bodyLarge)
                Gap(4)
                Note("${clock.format(Instant.ofEpochMilli(entry.at).atZone(ZoneId.systemDefault()))} · ${entry.provider}")
                entry.along?.let { Note(it) }
                Note(entry.result.label)
            }
            Rule()
        }
    }
    if (list != null && list.isEmpty()) return
    if (failed) {
        Gap(12)
        Note("지우지 못했어요. 저장 공간을 확인하고 다시 시도해 주세요.",
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, danger)
    }
    Gap(8)
    TextAction("목록 지우기", danger = true, flush = true) { asking = true }
    if (asking) AlertDialog(onDismissRequest = { asking = false }, containerColor = paper,
        title = { Section("보낸 내역을 지울까요?") },
        text = { Note("휴대폰에 남긴 목록만 지워요. 이미 보낸 것은 되돌릴 수 없어요.") },
        confirmButton = {
            TextAction("삭제", danger = true) {
                asking = false
                scope.launch {
                    failed = withContext(Dispatchers.IO) { runCatching { sent?.clear() }.isFailure }
                    version++
                    if (!failed) c.feedback("보낸 내역을 지웠어요")
                }
            }
        },
        dismissButton = { TextAction("취소") { asking = false } })
}
