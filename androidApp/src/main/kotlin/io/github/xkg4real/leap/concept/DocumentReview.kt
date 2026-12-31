package io.github.xkg4real.leap.concept

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.date.YearMonth

@Composable
internal fun DocumentReview(c: Concept, document: FinancialDocument, clear: () -> Unit) {
    val values = document.values
    var monthly by remember(document) { mutableStateOf(values.monthly) }
    var purchase by remember(document) { mutableStateOf(values.purchase?.toString().orEmpty()) }
    var income by remember(document) { mutableStateOf(values.income?.toString().orEmpty()) }
    var spending by remember(document) { mutableStateOf(values.spending?.toString().orEmpty()) }
    var month by remember(document) { mutableStateOf(values.month?.toString()?.replace("-", "").orEmpty()) }
    var expanded by remember(document) { mutableStateOf(false) }
    Panel {
        Section("원본과 대조해 주세요", "지우기", onAction = clear)
        Gap(8)
        Note(if (values.found) "잘못 읽은 숫자와 빠진 항목을 확인해 주세요. 자동으로 저장하지 않아요."
            else "금액을 확실히 읽지 못했어요. 아래 원본을 보고 직접 입력해 주세요.", color = ink)
        Gap(8)
        Image(document.preview.asImageBitmap(), document.source,
            modifier = Modifier.fillMaxWidth().heightIn(max = if (expanded) 1500.dp else 212.dp))
        TextAction(if (expanded) "원본 줄이기" else "원본 크게 보기", flush = true) { expanded = !expanded }
        Note(document.source)
    }
    Gap(12)
    Panel {
        PillTabs(listOf(false to "구매 한 건", true to "월별 합계"), monthly) { monthly = it }
        Gap(12)
        if (monthly) {
            val selected = remember(month) {
                if (month.length != 6 || !month.startsWith("20")) null
                else runCatching { YearMonth.of(month.take(4).toInt(), month.takeLast(2).toInt()) }.getOrNull()
            }
            OutlinedTextField(month, { next ->
                if (next.length <= 6 && next.all { it in '0'..'9' }) month = next
            }, modifier = Modifier.fillMaxWidth().testTag("documentMonth"), singleLine = true,
                label = { Text("대상 연월 6자리 (202604)") }, isError = month.length == 6 && selected == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Gap(10)
            ForecastAmount("월 입금 합계 (선택)", "documentIncome", income) { income = it }
            Gap(10)
            ForecastAmount("월 출금 합계", "documentSpending", spending) { spending = it }
            Gap(8)
            Note("입출금 내역을 더하지 않아요. 한 달 합계인지 확인하고 예측 화면에서 이체와 정기지출을 빼 주세요.")
            Gap(12)
            val total = spending.toLongOrNull()
            Primary("확인한 합계로 예측하기", enabled = selected != null && total != null) {
                if (selected != null && total != null) c.open(Page.FORECAST) {
                    statementMonth = selected.toString()
                    statementIncome = income.toLongOrNull()
                    statementSpending = total
                }
            }
        } else {
            ForecastAmount("구매 금액", "documentPurchase", purchase) { purchase = it }
            Gap(8)
            Note("같은 금액을 다시 쓴다고 가정해 구매 시점을 비교해요. 결제하거나 기존 내역에 더하지 않아요.")
            Gap(12)
            val amount = purchase.toLongOrNull()
            Primary("확인한 금액으로 구매 시점 비교", enabled = amount != null && amount > 0L) {
                if (amount != null && amount > 0L) c.open(Page.PURCHASE) { purchaseAmount = amount }
            }
        }
    }
}
