package io.github.xkg4real.leap.followup

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.LocalDate

/** 디버그 앱에서만 구현한다. */
internal interface CollectionLab {
    @Composable fun Screen(resumeCount: Int)
}

private enum class Page { HOME, RECORDS, GUIDE, FORM, DETAIL, LAB }

@Composable
internal fun FollowUpApp(
    tracker: Tracker,
    resumeCount: Int,
    reminderOpened: Int,
    lab: CollectionLab?,
) {
    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    var serviceId by rememberSaveable { mutableStateOf(subscriptionServices.first().id) }
    var channel by rememberSaveable { mutableStateOf<BillingChannel?>(null) }
    var recordId by rememberSaveable { mutableStateOf<String?>(null) }
    var today by remember { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    val service = subscriptionServices.first { it.id == serviceId }
    val record = tracker.records?.find { it.id == recordId }
    val top = page == Page.HOME || page == Page.RECORDS

    LaunchedEffect(resumeCount) {
        if (tracker.records != null) tracker.syncReminders()
        while (true) {
            today = LocalDate.now().toEpochDay()
            delay(60_000)
        }
    }
    LaunchedEffect(reminderOpened) {
        if (reminderOpened > 0 && page != Page.FORM) page = Page.RECORDS
    }
    LaunchedEffect(tracker.saved) {
        tracker.saved?.let { id ->
            recordId = id.ifEmpty { null }
            page = if (id.isEmpty()) Page.RECORDS else Page.DETAIL
            tracker.saved = null
        }
    }

    fun back() {
        if (tracker.saving) return
        page = when (page) {
            Page.GUIDE -> if (recordId == null) Page.HOME else Page.DETAIL
            Page.FORM -> if (recordId == null) Page.GUIDE else Page.DETAIL
            Page.DETAIL -> Page.RECORDS
            else -> Page.HOME
        }
    }
    BackHandler(page != Page.HOME) { back() }
    MaterialTheme(colorScheme = Theme) {
        val records = tracker.records
        Surface(color = Pale, modifier = Modifier.fillMaxSize()) {
            Column(
                Modifier.safeDrawingPadding().imePadding().widthIn(max = 600.dp).fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (top) {
                    BrandBar(if (lab != null) ({ page = Page.LAB }) else null)
                } else {
                    val title = when (page) {
                        Page.GUIDE -> "해지 방법"
                        Page.FORM -> if (recordId == null) "해지 신청 기록" else "일정 수정"
                        Page.LAB -> "수집 시험"
                        else -> "기록 상세"
                    }
                    Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = ::back, modifier = Modifier.semantics { contentDescription = "뒤로" }) {
                            Glyph(Symbol.BACK, Ink)
                        }
                        Text(title, style = Label)
                    }
                }
                if (page == Page.LAB && lab != null) {
                    MaterialTheme { lab.Screen(resumeCount) }
                    return@Column
                }
                if (tracker.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    key(page, recordId) {
                        if (tracker.loadFailed && page !in listOf(Page.HOME, Page.GUIDE)) {
                            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                                Panel {
                                    Text("기록을 열 수 없어요", style = Label)
                                    Text("기존 파일은 그대로 보존했어요. 기기 잠금과 저장 공간을 확인한 뒤 다시 시도하세요.", style = Body)
                                    Action("다시 시도") { tracker.retry() }
                                }
                            }
                        } else if (page == Page.RECORDS && records != null) {
                            Records(records, today, tracker.remindersUnavailable, { page = Page.HOME }) {
                                recordId = it.id
                                serviceId = it.serviceId
                                channel = it.channel
                                page = Page.DETAIL
                            }
                        } else {
                            Column(
                                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                                    .padding(start = 20.dp, end = 20.dp, bottom = 24.dp, top = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                when (page) {
                                    Page.HOME -> Home(records.orEmpty(), today, { page = Page.RECORDS }) {
                                        recordId = null
                                        serviceId = it.id
                                        channel = null
                                        page = Page.GUIDE
                                    }
                                    Page.GUIDE -> Guide(service, channel, { channel = it }, recordId == null) {
                                        page = Page.FORM
                                    }
                                    Page.FORM -> if (records != null && channel != null) {
                                        RecordForm(service, channel!!, record, today, resumeCount, tracker)
                                    } else Loading()
                                    Page.DETAIL -> when {
                                        records == null -> Loading()
                                        record == null -> TextButton(onClick = ::back) { Text("기록 목록 보기") }
                                        else -> Detail(record, today, tracker, onEdit = { page = Page.FORM },
                                            onGuide = { channel = record.channel; page = Page.GUIDE })
                                    }
                                    else -> Loading()
                                }
                            }
                        }
                    }
                }
                if (top) Tabs(page == Page.RECORDS, records.orEmpty().count { it.stage(today) == Stage.DUE }) {
                    page = if (it) Page.RECORDS else Page.HOME
                }
            }
        }
        tracker.error?.let { message ->
            AlertDialog(
                onDismissRequest = { tracker.error = null },
                title = { Text("기록 확인") }, text = { Text(message) },
                confirmButton = { TextButton(onClick = { tracker.error = null }) { Text("확인") } },
            )
        }
    }
}

@Composable
private fun Loading() {
    LinearProgressIndicator(Modifier.fillMaxWidth())
}

@Composable
private fun BrandBar(onLab: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(start = 22.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Glyph(Symbol.LOGO, Color.White, 28.dp)
        Spacer(Modifier.width(8.dp))
        Text("LEAP", fontSize = 22.sp, color = Ink, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp)
        Spacer(Modifier.weight(1f))
        if (onLab != null) {
            TextButton(onClick = onLab) {
                Glyph(Symbol.LAB, Slate, 17.dp)
                Spacer(Modifier.width(4.dp))
                Text("수집 시험", style = Caption)
            }
        }
    }
}

@Composable
private fun Tabs(showRecords: Boolean, due: Int, select: (Boolean) -> Unit) {
    HorizontalDivider(color = Line)
    Row(Modifier.fillMaxWidth().background(Color.White)) {
        for (isRecords in listOf(false, true)) {
            val selected = isRecords == showRecords
            val tint = if (selected) Blue else Slate
            Column(
                Modifier.weight(1f).selectable(selected, role = Role.Tab) { select(isRecords) }.padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Glyph(if (isRecords) Symbol.RECORDS else Symbol.GRID, tint, 22.dp)
                Text(
                    if (!isRecords) "해지 안내" else if (due > 0) "내 기록 · $due" else "내 기록",
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 13.sp, color = tint,
                )
            }
        }
    }
}

internal fun Context.openExternal(intent: Intent) {
    runCatching { startActivity(intent) }.onFailure {
        Toast.makeText(this, "열 수 있는 앱이 없어요. 기기 설정을 확인하세요.", Toast.LENGTH_LONG).show()
    }
}

@Composable
internal fun NotificationSettings() {
    val context = LocalContext.current
    TextButton(onClick = {
        context.openExternal(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }) { Text("알림 설정 열기") }
}
