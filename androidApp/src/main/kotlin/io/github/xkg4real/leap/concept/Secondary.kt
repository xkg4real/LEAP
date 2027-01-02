package io.github.xkg4real.leap.concept

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import io.github.xkg4real.leap.BuildConfig
import io.github.xkg4real.leap.assistant.ui.PressPlate
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.CollectionLab
import io.github.xkg4real.leap.outside.SentLog

@Composable
internal fun SecondaryScreen(c: Concept) {
    // 카드가 놓이는 화면은 제목 줄이나 첫 카드가 위 여백을 정한다.
    Gap(when (c.route.page) {
        Page.MORE -> 0
        Page.FIXED, Page.PERKS -> 6
        else -> 24
    })
    when (c.route.page) {
        Page.FIXED -> FixedCosts(c)
        Page.BILL -> BillDetails(c)
        Page.PERKS, Page.PERKS_INFO -> Perks(c)
        Page.BENEFIT -> BenefitDetails(c)
        Page.MORE -> More(c)
        Page.SCENARIOS -> Scenarios(c)
        Page.HELP -> Manual(c)
        Page.PREFS -> Preferences(c)
        Page.SOURCES -> Sources(c)
        Page.LOG -> ActivityLog(c)
        Page.PRIVACY -> Privacy(c)
        Page.POLICY -> PolicyScreen()
        Page.LICENSES -> LicenseScreen(c)
        Page.SENT -> SentScreen(c)
        else -> error("지원하지 않는 화면")
    }
    Gap(24)
}

@Composable
private fun FixedCosts(c: Concept) {
    val today = LocalDate.ofEpochDay(c.state.today)
    val bills = c.state.thisMonth.filter { it.fixed }.sortedBy { it.day }
    val others = c.state.notThisMonth.filter { it.fixed }
    if (!c.state.demo) {
        Panel(bottom = 20) {
            Section("${today.monthValue}월 고정비")
            Gap(8)
            if (bills.isEmpty()) {
                Note(if (others.isEmpty()) "통신비, 전기요금, 보험료를 등록하면 매월 결제 일정을 볼 수 있어요."
                    else "이번 달에 나가는 고정비가 없어요.")
            } else {
                HeroAmount(c.state.bills, c.state.book)
                ForeignTotal(bills.foreign(), c.state.book)
                Gap(12)
                Note("직접 등록한 일정이에요. 실제 납부 여부는 명세서에서 확인하세요.")
                Gap(8)
                for (bill in bills) {
                    LineItem(bill.title, bill.billNote(today), bill.price, bill.mark) {
                        c.open(Page.EXPENSE, bill.id)
                    }
                }
                Rule()
                val rest = bills.filter { it.day >= today.dayOfMonth }.sums()
                LineItem("오늘부터 남은 금액", value = rest.text(), accent = true)
                AverageNote(bills + others)
            }
            if (others.isNotEmpty()) {
                Gap(12)
                Rule()
                Gap(12)
                Note("이번 달에 나가지 않는 고정비")
                others.forEach { OtherRow(c, it) }
            }
        }
        Gap(16)
        Primary("정기지출 추가") { c.open(Page.EXPENSE) }
        return
    }
    Panel(bottom = 20) {
        Section("${today.monthValue}월 고정비")
        Gap(6)
        if (bills.isEmpty()) {
            Note("아직 등록된 고정비가 없어요. 일반 사용 시나리오에서 예시를 볼 수 있어요.")
            Gap(24)
            Secondary("체험 시나리오 보기") { c.open(Page.SCENARIOS) }
        } else {
            val previous = bills.sumOf { it.previous }
            HeroAmount(c.state.bills, c.state.book)
            Gap(6)
            Note(monthChange(c.state.bills, previous), color = changeColor(c.state.bills - previous))
            Gap(18)
            BillTrend(today, bills)
        }
    }
    if (bills.isEmpty()) return
    Gap(12)
    Panel(bottom = 4) {
        Section("납부 내역")
        Gap(8)
        for (bill in bills) {
            LineItem(bill.title, bill.billNote(today, demo = true), bill.price, bill.mark) {
                c.open(Page.BILL, bill.id)
            }
        }
        Gap(6)
        Rule()
        val planned = bills.filter { it.day > today.dayOfMonth }.sumOf { it.amount }
        LineItem("남은 고정비", value = won(planned), accent = true)
    }
}

@Composable
private fun changeColor(delta: Long) = when {
    delta > 0 -> danger
    delta < 0 -> mint
    else -> muted
}

@Composable
private fun BillDetails(c: Concept) {
    val item = c.state.expenses.firstOrNull { it.fixed && it.id == c.route.id }
    if (item == null) {
        Title("고정비 내역을 찾을 수 없어요")
        Gap(16)
        Secondary("돌아가기") { c.back() }
        return
    }
    val today = LocalDate.ofEpochDay(c.state.today)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Mark(item.mark)
        Gap(12)
        Title(item.title)
    }
    Gap(12)
    HeroAmount(item.amount, item.id)
    Gap(6)
    Note(monthChange(item.amount, item.previous), color = changeColor(item.amount - item.previous))
    item.autoDebit?.let { bank ->
        Gap(18)
        Row(Modifier.fillMaxWidth().background(wash, RoundedCornerShape(24.dp)).padding(horizontal = 14.dp)) {
            LineItem(bank.label, "자동이체 · 예시 출금 계좌", icon = "bank")
        }
    }
    Gap(24)
    Section("월별 비교")
    Gap(16)
    MonthBars(today, item.amount, item.previous)
    Gap(24)
    Section("납부 일정")
    Gap(8)
    val status = if (item.day <= today.dayOfMonth) "납부 완료" else "납부 예정"
    LineItem("${today.monthValue}월 ${item.day}일", status, value = won(item.amount), icon = "calendar")
    LineItem("${today.minusMonths(1).monthValue}월 ${item.day}일", "납부 완료", value = won(item.previous), icon = "check")
    if (item.amount > item.previous) {
        Gap(16)
        Note("금액이 오른 이유는 고지서에서 확인해 보세요. 지난달 사용량과 할인 내역을 비교하면 도움이 돼요.")
    }
}

/** 두 막대는 같은 기준을 쓴다. 색상을 구분하기 어려워도 월과 금액을 함께 읽을 수 있다. */
@Composable
private fun MonthBars(today: LocalDate, current: Long, previous: Long) {
    val scale = maxOf(current, previous, 1).toFloat()
    val shape = RoundedCornerShape(8.dp)
    val growth = rememberGrowth()
    listOf(today.minusMonths(1) to previous, today to current).forEachIndexed { index, (month, amount) ->
        if (index != 0) Gap(16)
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Note("${month.monthValue}월", Modifier.weight(1f))
                Text(won(amount), color = ink, style = MaterialTheme.typography.bodyMedium)
            }
            Gap(6)
            Box(growth.watched.fillMaxWidth().height(8.dp).background(wash, shape)) {
                Box(
                    Modifier.fillMaxWidth(amount.toFloat() / scale).fillMaxHeight().growing(growth, dx = -1)
                        .background(if (index == 0) muted else blue, shape),
                )
            }
        }
    }
}

private const val PERK = "대중교통비 지원"
private val documents = listOf("이용 내역서", "주소 확인서", "본인 명의 통장 사본")

@Composable
private fun Perks(c: Concept) {
    if (!c.state.demo) {
        Panel(bottom = 20) {
            Mark("gift", 50)
            Gap(14)
            Section("혜택 안내를 준비하고 있어요")
            Gap(8)
            Note("아직 실제 지원 자격을 조회할 수 없어요. 예시 모드에서 서류 준비와 신청 과정을 살펴보세요.")
            Gap(18)
            Secondary("체험 시나리오 보기") { c.open(Page.SCENARIOS) }
        }
        return
    }
    val checked = documents.count { it in c.state.documents }
    val status = when {
        c.state.applied -> "모의 신청 완료 · 결과 대기 중"
        checked == documents.size -> "서류 준비 완료 · 신청 가능"
        checked > 0 -> "서류 준비 중 · ${checked}개 확인"
        else -> "새로 발견한 혜택"
    }
    PageTitle("혜택")
    Panel(bottom = 20) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Mark(if (c.state.applied) "check" else "gift", 52)
            Gap(14)
            Column {
                Note(status, color = if (c.state.applied) mint else blue)
                Section(PERK)
            }
        }
        Gap(20)
        Note("한 달에 대중교통을 15회 이상 이용하면")
        Text("최대 10,000원을 돌려받아요", color = ink, style = MaterialTheme.typography.headlineSmall)
        Gap(18)
        val action = when {
            c.state.applied -> "신청 내역 보기"
            checked > 0 -> "신청 준비 이어가기"
            else -> "필요한 서류 확인하기"
        }
        Primary(action) { c.open(Page.BENEFIT) }
    }
    Gap(16)
    Note("체험용 가상 혜택이에요. 실제 서류를 올릴 필요 없이 준비한 항목을 체크해 신청 과정을 살펴보세요.",
        Modifier.padding(horizontal = 12.dp))
}

@Composable
private fun BenefitDetails(c: Concept) {
    val checked = documents.count { it in c.state.documents }
    val applied = c.state.applied
    Title(PERK)
    Gap(12)
    if (applied) {
        LineItem("모의 신청 완료", "${date(c.state.today, c.state.today)} 신청 · 결과 대기 중", icon = "check")
        Note("체험이 끝났어요. 실제로 제출한 서류나 신청 내역은 없어요.")
    } else {
        Note("교통비 지원을 신청하려면 아래 서류가 필요해요. 준비했다고 가정하고 하나씩 체크해 보세요.")
    }
    Gap(28)
    Section(if (applied) "확인한 서류" else "서류 준비")
    Gap(8)
    Note("${documents.size}개 중 ${checked}개 준비", color = blue)
    Gap(12)
    for (name in documents) {
        if (applied) {
            LineItem(name, icon = "check")
        } else {
            val ready = name in c.state.documents
            Row(
                Modifier.fillMaxWidth().toggleable(ready, null, PressPlate(), role = Role.Checkbox) {
                    c.vm.setDocument(name, it)
                }.heightIn(min = 56.dp).padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Checkbox(
                    checked = ready, onCheckedChange = null,
                    colors = CheckboxDefaults.colors(checkedColor = blue, uncheckedColor = muted, checkmarkColor = paper),
                )
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = ink)
            }
        }
    }
    Gap(20)
    if (applied) {
        Secondary("서류 준비로 돌아가기") {
            c.vm.setApplied(false)
            c.feedback("모의 신청을 취소했어요")
        }
    } else {
        Note("가상 신청으로 진행해요. 외부로 보내는 정보는 없어요.")
        Gap(16)
        Primary("모의 신청하기", enabled = checked == documents.size) {
            c.vm.setApplied(true)
            c.done("모의 신청을 마쳤어요")
        }
    }
}

@Composable
private fun More(c: Concept) {
    val own = ownKey
    PageTitle("내 정보와 설정")
    Panel(top = 8, bottom = 8) {
        if (c.state.demo) {
            LineItem("내 기록으로 돌아가기", "예시 모드 종료", icon = "storage", accent = true) { c.resumeLive() }
        }
        if (!c.state.demo) LineItem("사용법", "하고 싶은 일마다 누를 곳", icon = "guide") { c.open(Page.HELP) }
        LineItem("체험 시나리오", if (c.state.demo) c.state.scenario.label else "예시 내역으로 둘러보기",
            icon = "sample") { c.open(Page.SCENARIOS) }
        LineItem("AI에게 묻기", "구독료와 다음 결제일 확인", icon = "chat") { c.open(Page.ASSISTANT) }
        if (own != null) {
            LineItem("실제 AI 연결", if (own.router == null) "본인 API 키로, 보내기를 누른 말만" else "${own.router?.provider}에 연결됨${if (own.secretary == null) "" else ", 비서 켜짐"}", icon = "pay-ai") { c.open(Page.AI_CONNECT) }
        }
        if (own == null) SecretaryLine(c)
        if (!c.state.demo || c.state.scenario == Scenario.DETECTION) {
            LineItem("결제 자동 감지", detectionSummary(c), icon = "detect") { c.open(Page.INSIGHTS) }
        }
        LineItem("혜택", "예시로만 체험할 수 있어요", icon = "gift") {
            c.open(if (c.state.demo) Page.PERKS else Page.PERKS_INFO)
        }
        if (!c.state.demo && LocalContext.current.applicationContext is CollectionLab) {
            LineItem("수집 시험", "개발자용", icon = "detect") { c.open(Page.LAB) }
        }
        LineItem("활동 기록", icon = "history") { c.open(Page.LOG) }
    }
    Gap(12)
    Panel(bottom = 8) {
        Section("설정")
        Gap(6)
        // 앱에서 켰어도 휴대폰에서 막혀 있으면 울리지 않는다.
        val blocked = c.state.reminders && !c.state.demo && !c.vm.notificationAllowed
        val muffled = c.state.morning && !c.state.demo && !c.vm.morningAllowed
        LineItem("결제 알림", if (blocked || muffled) "휴대폰에서 LEAP 알림이 꺼져 있어요" else if (c.state.morning) "아침 살펴보기를 켰어요" else null,
            value = if (c.state.reminders && !blocked) "켬" else "끔", icon = "bell") { c.open(Page.PREFS) }
        if (c.state.demo) {
            val sourceCount = c.state.sources.size
            LineItem("감지 범위", value = if (sourceCount == 0) "끔" else "${sourceCount}곳", icon = "detect") {
                c.open(Page.SOURCES)
            }
        }
        if (!c.state.demo) LineItem("데이터 관리", "백업, 되살리기, 모두 지우기", icon = "storage") { c.open(Page.DATA) }
        LineItem("개인정보 보호", icon = "lock") { c.open(Page.PRIVACY) }
    }
    Gap(12)
    Panel {
        Section("화면 모드")
        Gap(4)
        Column(Modifier.selectableGroup()) {
            for (mode in DisplayMode.entries) {
                Choice(mode.label, c.state.mode == mode) { c.vm.setMode(mode) }
            }
        }
    }
    Gap(12)
    Panel(bottom = 20) {
        Section("앱 정보")
        Gap(6)
        LineItem("오픈소스 라이선스") { c.open(Page.LICENSES) }
        // 문의할 때 알려 줄 수 있어야 한다.
        LineItem("버전", value = BuildConfig.VERSION_NAME)
        Gap(8)
        // 이름이나 허락받은 로고를 써도 제휴로 보이지 않게 한다. 근거는 docs/brand-services.md에 있다.
        Note("앱에 나오는 서비스 이름과 상표는 각 회사의 것이에요. LEAP은 이 회사들과 제휴하지 않았어요.")
    }
}

@Composable
internal fun Choice(label: String, chosen: Boolean, description: String? = null, select: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(chosen, null, PressPlate(), role = Role.RadioButton, onClick = select)
            .heightIn(min = 52.dp).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = ink, style = MaterialTheme.typography.titleMedium)
            if (description != null) {
                Gap(4)
                Note(description)
            }
        }
        // 고르지 않은 줄에는 아무것도 두지 않는다. 자리는 남겨 글자의 줄바꿈이 달라지지 않게 한다.
        CheckMark(chosen, ring = false)
    }
}

@Composable
private fun Scenarios(c: Concept) {
    val demo = c.state.demo
    // 내 기록을 쓰는 중에는 본 적 없는 예시를 고른 것처럼 두지 않는다.
    var chosen by rememberSaveable(c.state.scenario, demo) { mutableStateOf(c.state.scenario.takeIf { demo }) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    Title("어떤 예시로 둘러볼까요?")
    Gap(12)
    if (c.state.demo) {
        Secondary("내 기록으로 돌아가기") { c.resumeLive() }
        Gap(14)
    }
    Note("예시 내역과 내 기록은 따로 관리해요. 체험 중 바꾼 내용은 저장되지 않으며 내 기록과 실제 알림은 그대로 유지돼요.")
    Gap(16)
    Column(Modifier.selectableGroup()) {
        for (scenario in Scenario.entries) {
            Choice(scenario.label, chosen == scenario, scenario.detail) { chosen = scenario }
        }
    }
    Gap(20)
    Primary(if (demo && chosen == c.state.scenario) "처음부터 다시 체험하기" else "선택한 상황 체험하기", enabled = chosen != null) { confirm = true }
    val picked = chosen
    if (confirm && picked != null) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = paper,
            title = { Section(if (demo) "다시 시작할까요?" else "예시로 둘러볼까요?") },
            text = { Note("‘${picked.label}’ 예시로 시작해요. 직접 저장한 기록은 그대로 유지돼요.") },
            confirmButton = {
                TextAction(if (demo) "다시 시작" else "둘러보기") {
                    confirm = false
                    c.reset(picked)
                }
            },
            dismissButton = { TextAction("취소") { confirm = false } },
        )
    }
}

@Composable
private fun Preferences(c: Concept) {
    Title("언제 알려드릴까요?")
    Gap(16)
    val requestPermission = rememberNotificationRequest(c)
    ToggleRow("결제일 알림", if (c.state.demo) "확인할 결제 내역을 알림 목록에 표시해요."
        else "알림을 켠 점검 일정과 정기지출, 입출금, 해지 확인일에 알려드려요.", c.state.reminders) {
        c.vm.setReminders(it)
        if (it) requestPermission()
    }
    ToggleRow("아침 살펴보기", "오전 9시 무렵, 새로 챙길 일이 생겼을 때만 몇 가지인지 알려드려요. AI와 인터넷은 쓰지 않아요.", c.state.morning) {
        c.vm.setMorning(it)
        if (it) requestPermission()
    }
    if (c.state.reminders || c.state.morning) NotificationAccess(c,
        allowed = (!c.state.reminders || c.vm.notificationAllowed) && (!c.state.morning || c.vm.morningAllowed))
    Gap(16)
    Rule()
    Gap(24)
    if (c.state.reminders) {
        LineItem("알림 목록 보기", icon = "bell") { c.open(Page.ACTIVITY) }
    } else {
        Note("결제일 알림을 꺼도 해지 기록은 그대로 남아요.")
    }
    Gap(12)
    Note(if (c.state.demo) "체험 앱 안에서만 바뀌는 설정이에요. 휴대폰 알림은 보내지 않아요."
        else "알림은 오전 9시 무렵에 와요. 이미 확인일이 된 해지 기록과 오늘의 정기지출은 결제일 알림을 켜면 바로 알려드릴 수 있어요.")
}

private val sourceDescriptions = listOf(
    "카드사 앱" to "카드 승인과 취소 알림",
    "문자" to "카드사에서 보낸 결제 문자",
    "메신저" to "지정한 채널의 결제 알림톡",
)

@Composable
private fun Sources(c: Concept) {
    Title("어떤 알림에서 찾을까요?")
    Gap(12)
    Note("새 구독을 찾을 때 참고할 예시 알림을 골라 보세요. 휴대폰에 도착한 알림은 읽지 않아요.")
    Gap(16)
    for ((name, description) in sourceDescriptions) {
        ToggleRow(name, description, name in c.state.sources) { c.vm.setSource(name, it) }
    }
    Gap(16)
    Rule()
    Gap(20)
    if (c.state.sources.isEmpty()) {
        Note("새 구독 감지를 쉬고 있어요. 이전에 찾은 후보와 추적 중인 항목은 그대로 남아요.")
    } else {
        Note("선택을 바꿔도 이미 찾은 후보와 추적 중인 항목은 유지돼요.")
    }
}

@Composable
private fun ActivityLog(c: Concept) {
    Title("앱을 켠 뒤에 한 일이에요")
    Gap(12)
    if (!c.state.demo) {
        Note("앱을 닫으면 이 목록은 비워지고, 저장한 기록은 그대로 남아요.")
        Gap(12)
    }
    if (c.state.log.isEmpty()) {
        Note(if (c.state.demo) "아직 활동이 없어요. 해지 신청을 기록하거나 혜택 서류를 체크하면 여기에 표시돼요."
            else "아직 활동이 없어요. 정기지출을 등록하거나 해지 신청을 기록하면 여기에 표시돼요.")
        return
    }
    Note("최근 활동부터 보여 드려요.")
    Gap(16)
    for (entry in c.state.log) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.padding(top = 8.dp).size(7.dp).background(blue, RoundedCornerShape(4.dp)))
            Text(entry, color = ink, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** 키 없이 동의만으로 비서를 켜는 앱에서 켜고 거두는 화면으로 가는 줄. */
@Composable
private fun SecretaryLine(c: Concept) {
    val app = outsideAi?.takeIf { it.setup != null } ?: return
    LineItem("비서", if (app.lapsed) "안내가 바뀌어 꺼 두었어요. 읽고 다시 켜 주세요" else if (app.secretary == null) "꺼져 있어요. 동의하면 답하고, 계획하고, 정리해 드려요" else "켜져 있어요. 맡길 것을 바꾸거나 거둘 수 있어요", icon = "pay-ai") { c.open(Page.SECRETARY) }
}

@Composable
private fun Privacy(c: Concept) {
    Title("내 기록은 이렇게 지켜요")
    val own = ownKey
    val app = outsideAi
    val outside = app != null
    val secretary = app?.secretary
    if (secretary != null) {
        Gap(24)
        Section("비서가 찾아본 기록을 ${secretary.company}에 보내요")
        Gap(8)
        Note("비서에게 물으면 질문과 앞의 대화, 비서가 찾아본 기록의 이름과 금액, 날짜를 ${if (secretary.relayed) "LEAP 서버를 거쳐" else "바로"} 보내요. ${if (secretary.relayed) RELAY_HISTORY else HISTORY_SENT} ${secretary.share.fromNotices}" +
            if (app.daily == null) "" else app.unasked + " 살펴본 글은 암호화해 두고, 다음 날 앱을 열거나 감지 내역을 지우면 지워요.")
        Gap(8)
        if (secretary.relayed) {
            Note("알림 원문과 계좌번호, 카드번호, 비밀번호는 보내지 않아요. LEAP 서버는 질문과 기록, 답을 저장하지 않아요. 횟수와 처리 기록처럼 잠시 두는 것은 처리방침에 적었어요. 동의는 언제든 거둘 수 있어요.")
            SecretaryLine(c)
        } else Note("알림 원문과 계좌번호, 카드번호, 비밀번호는 보내지 않아요. 키는 보관을 켰을 때만 이 휴대폰에 암호화해 저장해요. 비서 동의는 내 정보의 ‘실제 AI 연결’에서 언제든 거둘 수 있어요.")
    } else if (own != null) {
        Gap(24)
        Section("외부 AI에는 직접 보낸 문장만 전달해요")
        Gap(8)
        Note("내 정보의 ‘실제 AI 연결’에서 본인 API 키를 넣었을 때만 써요. LEAP이 못 알아들었거나 잘못 읽은 말은 보내기를 누르면 그 문장 하나만 고른 회사에 바로 보내요. 기록하는 말은 금액과 날짜, 직접 지은 이름을 번호로 바꿔요. 묻는 말에 금액이나 날짜, 직접 지은 이름, 알림에서 읽은 가맹점이 있으면 보내지 않아요.")
        Gap(8)
        Note("결제 알림과 저장한 기록, 앞의 대화는 보내지 않아요. 키는 보관을 켰을 때만 이 휴대폰에 암호화해 저장해요.")
    } else if (outside) {
        Gap(24)
        Section("외부 AI에는 직접 보낸 문장만 전달해요")
        Gap(8)
        Note("LEAP이 못 알아들었거나 잘못 읽은 질문은 보내기를 누를 때만 그 문장 하나를 전달해요. 금액과 결제 기록, 알림에서 읽은 내용은 보내지 않아요.")
        SecretaryLine(c)
    }
    if (outside) {
        Gap(8)
        Note((if (secretary == null) "보낸 문장은" else "보낸 질문과 함께 보낸 기록의 종류, 건수는") + " 다시 볼 수 있게 이 휴대폰에만 암호화해 적어 둬요. 최근 ${SentLog.MAX_COUNT}건, 최대 ${SentLog.MAX_DAYS}일이에요.")
        Gap(8)
        LineItem(SENT_TITLE, "언제, 어디로 보냈는지 확인", icon = "history") { c.open(Page.SENT) }
    }
    Gap(24)
    if (!c.state.demo) {
        Section(if (secretary == null) "저장한 내역은 이 기기에서만 사용해요" else "저장한 내역은 이 휴대폰에 암호화해 둬요")
        Gap(8)
        Note("직접 입력한 정기지출과 입출금 일정, 목표와 해지 기록, 점검, 공간과 보관한 계획은 암호화해 저장해요. 계좌를 연결하거나 실제 결제를 조회하지 않아요.")
        Gap(20)
        Section("결제 자동 감지는 직접 켤 수 있어요")
        Gap(8)
        Note("선택한 금융 앱의 결제 알림에서 서비스, 금액, 시각, 결제 경로, 알림 앱과 취소 여부를 읽어요. 일반 결제처 기록을 켜면 가맹점명도 저장할 수 있어요. 입출금은 별도로 선택한 앱에서만 종류, 입출금 방향, 금액과 시각, 앱 구분을 읽어요. 알림 원문, 계좌번호와 거래 상대 이름은 저장하지 않아요.")
        LineItem("감지 설정", icon = "detect") { c.open(Page.DETECTION_SETTINGS) }
        Gap(20)
        Section("붙여 넣은 결제 문구는 저장하지 않아요")
        Gap(8)
        Note("결제처와 금액, 날짜와 주기를 읽는 데만 쓰고, 확인해서 저장한 항목만 남겨요. 클립보드는 붙여 넣기 단추를 누를 때만 읽어요.")
        Gap(20)
        Section("AI 대화는 저장하지 않아요")
        Gap(8)
        Note((if (secretary == null) "기기에서 질문의 주제를 이어서 해석해요. ${if (outside) "외부 AI에 보낸 문장만 따로 적어 둬요. " else ""}"
            else "앱을 닫으면 대화가 사라져요. 비서에게 한 질문만 보낸 내역에 적어 둬요. ") + "직접 보관한 계산 요약과 기준일은 공간에서 지울 수 있어요. 문의 초안은 정해진 두 문안 중에서 선택해요. 복사한 초안과 해지 요청 문구는 클립보드에 남거나 다른 기기에 동기화될 수 있어요.")
        Gap(20)
        Section("기록 삭제")
        Gap(8)
        Note("기록을 열어 하나씩 지우거나 한 번에 모두 지울 수 있어요. 앱을 삭제하면 직접 만든 백업 파일이 없는 한 되살릴 수 없어요.")
        LineItem("데이터 관리", icon = "storage") { c.open(Page.DATA) }
        Gap(20)
        LineItem("개인정보 처리방침", icon = "lock") { c.open(Page.POLICY) }
        return
    }
    Section("예시 데이터로 체험해요")
    Gap(8)
    Note("구독과 결제 내역은 모두 예시예요. 은행이나 카드 계정을 연결하지 않고 문자나 메신저도 읽지 않아요.")
    Gap(24)
    Section(if (own != null) "체험 기록은 저장하지 않아요" else "기기 안에서만 처리해요")
    Gap(8)
    Note("체험 기록과 설정은 앱을 실행하는 동안만 유지돼요. 앱이 완전히 종료되면 사라져요.")
    Gap(24)
    Section("직접 열거나 복사할 때")
    Gap(8)
    Note("공식 링크는 실제 사이트로 연결돼요. 복사한 문의 문구와 해지 요청 문구는 휴대폰 클립보드에 남고 기기 설정에 따라 동기화될 수 있어요.")
    Gap(24)
    Section("직접 초기화할 수 있어요")
    Gap(8)
    Note("체험 시나리오를 다시 시작하면 화면 모드를 제외하고 모든 체험 기록과 설정을 초기화해요.")
    Gap(20)
    Secondary("시나리오 선택하기") { c.open(Page.SCENARIOS) }
}
