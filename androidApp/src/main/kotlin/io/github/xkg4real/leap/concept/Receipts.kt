package io.github.xkg4real.leap.concept

import android.content.ActivityNotFoundException
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.SampleCharge
import io.github.xkg4real.leap.assistant.SpendKind
import io.github.xkg4real.leap.assistant.spendKind
import io.github.xkg4real.leap.automation.*
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import kotlinx.coroutines.launch

internal enum class ReceiptPeriod(val label: String) { ALL("전체"), THIS_MONTH("이번 달"), LAST_MONTH("지난달") }

/** What the user is looking for. It lives with the page and never enters a saved Bundle. */
internal data class ReceiptFilter(
    val name: String = "",
    val period: ReceiptPeriod = ReceiptPeriod.ALL,
    val kind: SpendKind? = null,
    val app: String? = null,
    val min: Long? = null,
    val max: Long? = null,
) {
    /** Amount limits are typed in won, so foreign receipts are left out instead of being converted. */
    private fun priced(payment: Payment) = min == null && max == null ||
        payment.currency == Currency.KRW && payment.amount >= (min ?: 0) && payment.amount <= (max ?: Long.MAX_VALUE)

    fun matches(payment: Payment, charges: List<SampleCharge>, today: LocalDate): Boolean {
        val month = YearMonth.from(LocalDate.ofEpochDay(payment.day))
        val typed = shopKey(name)
        return (typed.isEmpty() || typed in shopKey(payment.displayMerchant)) && priced(payment) &&
            (kind == null || spendKind(payment, charges) == kind) && when (period) {
                ReceiptPeriod.ALL -> true
                ReceiptPeriod.THIS_MONTH -> month == YearMonth.from(today)
                ReceiptPeriod.LAST_MONTH -> month == YearMonth.from(today).minusMonths(1)
            }
    }
}

internal class ReceiptResult(val rows: List<Payment>, val count: Int, val sums: Map<Currency, Long>)

/** Rows are the notifications as received. The sum drops cancellations and the same payment seen by two apps. */
internal fun List<Payment>.search(filter: ReceiptFilter, charges: List<SampleCharge>, today: LocalDate): ReceiptResult {
    val scoped = if (filter.app == null) this else filter { it.source == filter.app }
    val settled = PaymentDetector.settled(scoped).filter { filter.matches(it, charges, today) }
    return ReceiptResult(scoped.filter { filter.matches(it, charges, today) }.sortedByDescending { it.atMillis },
        settled.size, settled.sumByCurrency({ it.currency }, { it.amount }))
}

internal val Payment.status get() = if (partial) "부분 취소" else if (cancelled) "취소" else "승인"

@Composable
internal fun <T> Choices(label: String, options: List<Pair<T, String>>, selected: T, select: (T) -> Unit) {
    Note(label)
    Gap(6)
    FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((value, text) in options) {
            val on = value == selected
            // The chip looks small, but the touch target stays at 48dp.
            Box(Modifier.clip(CircleShape).selectable(on, role = Role.RadioButton) { select(value) }.heightIn(min = 48.dp),
                contentAlignment = Alignment.Center) {
                Text(text, style = MaterialTheme.typography.titleSmall, color = if (on) blue else muted,
                    modifier = Modifier.background(if (on) sky else wash, CircleShape).padding(horizontal = 14.dp, vertical = 9.dp))
            }
        }
    }
}

@Composable
internal fun ReceiptSearch(c: Concept, modifier: Modifier) {
    var filter by c.route.draft.receipts
    val payments = c.vm.payments
    val today = LocalDate.ofEpochDay(c.state.today)
    val charges = remember(c.state.expenses, today) { c.state.expenses.map { it.charge(today) } }
    val result = remember(payments, filter, charges, today) { payments.search(filter, charges, today) }
    val apps = remember(payments) { payments.mapNotNull { it.source }.distinct() }
    LazyColumn(modifier.testTag("receipt-search"), contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)) {
        item(key = "filter") {
            Panel(top = 12, bottom = 20) {
                CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                    OutlinedTextField(filter.name, { filter = filter.copy(name = it.take(40)) }, singleLine = true,
                        label = { Text("결제처 이름") }, shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        modifier = Modifier.fillMaxWidth().testTag("receipt-name"))
                }
                Gap(14)
                Choices("기간", ReceiptPeriod.entries.map { it to it.label }, filter.period) { filter = filter.copy(period = it) }
                Gap(8)
                Choices("분류", listOf(null to "전체") + SpendKind.entries.map { it to it.label }, filter.kind) { filter = filter.copy(kind = it) }
                if (apps.size > 1) {
                    Gap(8)
                    Choices("알림을 보낸 앱", listOf(null to "전체") + apps.map { it to it }, filter.app) { filter = filter.copy(app = it) }
                }
                Gap(8)
                CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                    val least: @Composable (Modifier) -> Unit = { Limit("최소 금액", "receipt-min", filter.min, it) { filter = filter.copy(min = it) } }
                    val most: @Composable (Modifier) -> Unit = { Limit("최대 금액", "receipt-max", filter.max, it) { filter = filter.copy(max = it) } }
                    if (compact) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { least(Modifier.fillMaxWidth()); most(Modifier.fillMaxWidth()) }
                    else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { least(Modifier.weight(1f)); most(Modifier.weight(1f)) }
                }
                if (filter != ReceiptFilter()) {
                    Gap(4)
                    TextAction("조건 지우기", flush = true) { filter = ReceiptFilter() }
                }
            }
        }
        item(key = "sum") {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                Section(if (result.rows.isEmpty()) "조건에 맞는 결제 알림이 없어요" else "결제 ${result.count}건 · ${result.sums.text()}")
                Gap(6)
                Note(if (result.rows.isEmpty()) "최근 90일 동안 저장한 알림에서만 찾아요. 그 전 결제는 카드 명세서에서 확인하세요."
                    else "취소한 금액과 여러 앱에 겹쳐 온 알림은 빼고 더했어요. 실제 청구액은 카드 명세서에서 확인하세요.")
                if (filter.min != null || filter.max != null) Note("금액 조건을 넣으면 외화 결제는 나오지 않아요.")
            }
        }
        items(result.rows, key = { it.id + it.cancelled }) { ReceiptRow(c, it) }
    }
}

@Composable
private fun Limit(label: String, tag: String, value: Long?, modifier: Modifier, change: (Long?) -> Unit) =
    OutlinedTextField(value?.toString().orEmpty(), { text -> change(text.filter(Char::isDigit).take(9).toLongOrNull()) }, singleLine = true,
        label = { Text(label) }, suffix = { Text("원") }, shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        modifier = modifier.testTag(tag))

@Composable
internal fun ReceiptRow(c: Concept, payment: Payment) {
    Box(Modifier.testTag("receipt-${payment.id}").padding(bottom = 8.dp)) {
        Panel(top = 0, bottom = 0) {
            LineItem(payment.displayMerchant, "${receivedAt(payment.atMillis)} · ${payment.status}",
                value = payment.price, icon = payment.mark, valueColor = if (payment.cancelled) muted else ink) {
                c.open(Page.RECEIPT, payment.id)
            }
        }
    }
}

/** Registered items this payment belongs to. Several accounts of one service cannot be told apart here. */
internal fun ConceptUiState.itemsFor(payment: Payment) = activeExpenses.filter {
    if (payment.merchantId == SHOP) it.custom && sameShop(it.merchant.ifEmpty { it.name }, payment.shop) else it.service == payment.merchantId
}

@Composable
internal fun ReceiptDetail(c: Concept) {
    val payment = c.vm.payments.find { it.id == c.route.id }
    Gap(20)
    if (payment == null) {
        Title("알림 기록이 없어졌어요")
        Gap(8)
        Note("결제 알림은 최대 90일·500건까지만 보관해요. 그 전 결제는 카드 명세서에서 확인하세요.")
        Gap(16)
        Secondary("돌아가기", onClick = c::back)
        return
    }
    val original = c.vm.journal.payments.find { it.id == payment.id } ?: payment
    val items = c.state.itemsFor(payment)
    val shop = original.shop.takeIf { original.merchantId == SHOP }
    var linking by remember { mutableStateOf(false) }
    Mark(payment.mark, 52)
    Gap(14)
    Title(payment.displayMerchant, Modifier.joinName())
    Gap(6)
    HeroAmount(payment.amount, currency = payment.currency)
    if (payment.cancelled) {
        Gap(4)
        Note(if (payment.partial) "결제한 금액 가운데 일부를 돌려받았어요." else "취소된 결제예요.", color = blue)
    }
    Gap(20)
    Rule()
    Gap(14)
    InfoRow("상태", payment.status)
    InfoRow("받은 시각", receivedAt(payment.atMillis))
    InfoRow("결제 경로", payment.channel?.label ?: "알림에 없음")
    InfoRow("알림을 보낸 앱", payment.source ?: "알 수 없음")
    if (original.displayMerchant != payment.displayMerchant) InfoRow("알림에 적힌 이름", original.displayMerchant)
    if (shop == null && payment.merchantId == SHOP) {
        Gap(12)
        Note("알림에 결제 경로만 있어요. 어디에서 샀는지는 카드 앱이나 영수증에서 확인하세요.")
    }
    if (items.isNotEmpty()) {
        Gap(18)
        Section("등록한 항목")
        items.forEach { item -> LineItem(item.title, item.cycle, if (item.included) null else item.price, item.mark) { c.open(Page.EXPENSE, item.id) } }
    } else if (!payment.cancelled && !(c.state.demo && c.state.scenario != Scenario.DETECTION)) {
        Gap(20)
        Secondary("정기지출로 등록") { c.open(Page.EXPENSE, RECEIPT_ROUTE + payment.id) }
        if (shop != null && c.state.activeExpenses.isNotEmpty()) {
            Gap(10)
            Secondary("이미 등록한 항목에 연결") { linking = true }
        }
    }
    val source = paymentSources.entries.find { it.value == payment.source }?.key
    if (source != null && !c.state.demo) {
        val context = LocalContext.current
        Gap(10)
        Secondary("${payment.source} 열기") {
            if (!openFinanceApp(context, source)) c.feedback("앱을 열 수 없어요. 휴대폰에 설치돼 있는지 확인해 주세요.")
        }
        Gap(8)
        Note("금액이나 이용 내역이 다르면 카드 앱의 이용 내역에서 확인하세요.")
    }
    Gap(24)
    if (linking && shop != null) LinkSheet(c, shop) { linking = false }
}

internal const val RECEIPT_ROUTE = "receipt:"

/** Looks up one package the user is viewing. The installed app list is never read. */
internal fun openFinanceApp(context: Context, source: String): Boolean {
    val intent = context.packageManager.getLaunchIntentForPackage(source) ?: return false
    return try { context.startActivity(intent); true }
    catch (_: ActivityNotFoundException) { false }
    catch (_: SecurityException) { false }
}

/** Card companies often print a company or gateway name the user would not recognise. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LinkSheet(c: Concept, shop: String, dismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = dismiss, sheetState = sheet, containerColor = paper,
        modifier = Modifier.semantics { paneTitle = "연결할 항목 선택" },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 20.dp)) {
            Section("‘$shop’은 어떤 항목인가요?")
            Gap(8)
            Note("앞으로 이 이름으로 오는 결제를 고른 항목의 결제로 봐요. 항목의 수정 화면에서 연결을 해제할 수 있어요.")
            Gap(12)
            c.state.activeExpenses.forEach { item ->
                LineItem(item.title, item.cycle, if (item.included) null else item.price, item.mark) {
                    scope.launch {
                        sheet.hide()
                        dismiss()
                        c.vm.linkShop(item.id, shop) { c.feedback("‘$shop’ 결제를 ${item.title}에 연결했어요.") }
                    }
                }
            }
        }
    }
}
