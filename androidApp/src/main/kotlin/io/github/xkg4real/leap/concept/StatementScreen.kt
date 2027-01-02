package io.github.xkg4real.leap.concept

import android.content.ContentResolver
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** 파일 앱의 크기 표시를 신뢰하지 않는다. 잘못된 문자도 대체해서 금액을 읽지 않는다. */
internal fun readStatement(input: InputStream): StatementAnalysis {
    val bytes = ByteArray(STATEMENT_LIMIT + 1)
    try {
        var length = 0
        while (true) {
            val count = input.read(bytes, length, bytes.size - length)
            if (count < 0) break
            require(count > 0 && count <= STATEMENT_LIMIT - length)
            length += count
        }
        fun decode(charset: Charset) = charset.newDecoder().decode(ByteBuffer.wrap(bytes, 0, length)).toString()
        val text = try {
            decode(Charsets.UTF_8)
        } catch (e: CharacterCodingException) {
            if (bytes[0] == 0xef.toByte() && bytes[1] == 0xbb.toByte() && bytes[2] == 0xbf.toByte()) throw e
            val korean = listOf("x-windows-949", "MS949", "EUC-KR").first { Charset.isSupported(it) }
            decode(Charset.forName(korean))
        }
        return parseStatement(text)
    } finally {
        bytes.fill(0)
    }
}

@Composable
internal fun StatementScreen(c: Concept) {
    if (c.state.demo) return
    val context = LocalContext.current.applicationContext
    val resolver = context.contentResolver
    var document by remember(c.route) { mutableStateOf<FinancialDocument?>(null) }
    val scope = rememberCoroutineScope()
    var result by remember(c.route) { mutableStateOf<StatementAnalysis?>(null) }
    var busy by remember(c.route) { mutableStateOf(false) }
    var error by remember(c.route) { mutableStateOf<String?>(null) }
    fun inspect(uri: android.net.Uri?, pdf: Boolean) {
        if (uri == null || !c.showing || busy) return
        error = null
        busy = true
        scope.launch {
            try {
                document = withContext(Dispatchers.IO) { readFinancialDocument(context, uri, pdf) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = if (pdf) "PDF를 열 수 없어요. 잠금과 크기를 확인하거나 필요한 한 쪽만 이미지로 골라 주세요."
                    else "이미지를 열 수 없어요. 가로·세로 12,000픽셀 이하, 4천만 화소 이하의 JPG나 PNG를 골라 주세요."
            } finally {
                busy = false
            }
        }
    }
    val pdf = rememberLauncherForActivityResult(OpenDocument()) { inspect(it, true) }
    val image = rememberLauncherForActivityResult(OpenDocument()) { inspect(it, false) }
    fun pickDocument(isPdf: Boolean) {
        if (!c.showing || busy) return
        try {
            if (isPdf) pdf.launch(arrayOf("application/pdf"))
            else image.launch(arrayOf("image/jpeg", "image/png"))
        } catch (_: Exception) {
            error = "파일을 고르는 앱을 열 수 없어요."
        }
    }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null && c.showing && !busy) {
            error = null
            result = null
            busy = true
            scope.launch {
                try {
                    result = withContext(Dispatchers.IO) {
                        require(uri.scheme == ContentResolver.SCHEME_CONTENT)
                        requireNotNull(resolver.openInputStream(uri)).use { readStatement(it) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    error = "내역을 읽지 못했어요. 파일을 열 수 있는지, 아래 조건에 맞는지 확인해 주세요."
                } finally {
                    busy = false
                }
            }
        }
    }

    Gap(12)
    val report = result
    val selected = document
    if (selected != null) {
        DocumentReview(c, selected) { document = null }
    } else if (report == null) {
        Panel {
            Section("은행·카드 내역을 월별로 볼 수 있어요")
            Gap(8)
            Note("선택한 파일 하나만 기기에서 분석해요. 원본과 계좌번호는 저장하거나 전송하지 않아요.")
            Gap(12)
            error?.let {
                Note(it, color = danger)
                Gap(8)
            }
            Primary(if (busy) "분석하고 있어요" else "CSV 파일 고르기", enabled = !busy) {
                if (c.showing) try {
                    picker.launch(arrayOf("text/csv", "text/comma-separated-values", "application/csv", "text/plain",
                        "application/vnd.ms-excel", "application/octet-stream"))
                } catch (_: Exception) {
                    error = "파일을 고르는 앱을 열 수 없어요."
                }
            }
        }
        Gap(12)
        Panel {
            Section("명세서와 영수증")
            Gap(8)
            Note("원화 합계나 결제금액을 찾아요. 금액이 보이지 않으면 원본을 보면서 직접 입력할 수 있어요.")
            Gap(8)
            Note("최대 6MB · JPG, PNG, 잠금 없는 PDF 1쪽. Android 15 이상에서 합계가 적힌 텍스트 PDF는 8쪽까지 읽어요.")
            Gap(12)
            Secondary("영수증·화면 이미지 고르기", enabled = !busy) { pickDocument(false) }
            Gap(8)
            Secondary("PDF 고르기", enabled = !busy) { pickDocument(true) }
        }
        Gap(12)
        Panel {
            Section("가져올 수 있는 CSV 파일")
            Gap(8)
            Note("거래일과 입금·출금 열이 있는 원화 내역을 골라 주세요. 거래금액이 한 열이면 입출금 구분이나 +, − 부호가 필요해요.")
            Gap(8)
            Note("카드는 이용일과 이용금액 또는 승인금액이 필요해요. 취소·환불은 따로 제외하고 원래 이용액에서 빼지 않아요.")
            Gap(8)
            Note("쉼표로 구분한 CSV · UTF-8 또는 지원 기기의 CP949 · 최대 2MB, 1만 행")
        }
    } else {
        StatementSummary(c, report) { result = null }
    }
}

@Composable
private fun StatementSummary(c: Concept, report: StatementAnalysis, clear: () -> Unit) {
    var index by remember(report) { mutableIntStateOf(0) }
    val group = report.months[index]
    var include by remember(group) { mutableStateOf(false) }
    val totals = if (include) group.all else group.unique
    val month = group.month
    Panel {
        Section("${month.year}년 ${month.monthValue}월 · ${totals.rows}건", "결과 지우기", onAction = clear)
        if (report.months.size > 1) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                if (index < report.months.lastIndex) TextAction("이전 내역") { index = (index + 1).coerceAtMost(report.months.lastIndex) }
                if (index > 0) TextAction("다음 내역") { index = (index - 1).coerceAtLeast(0) }
            }
        }
        Gap(8)
        LineItem("입금 합계", value = bankWon(totals.income))
        LineItem("출금·이용 합계", value = bankWon(totals.spending))
        if (group.duplicates > 0) {
            SwitchLine("같은 행도 모두 포함", "모든 열이 같은 ${group.duplicates}건은 반복 거래일 수 있어요. 끄면 한 번만 세요.", include) { include = it }
        }
        if (report.skipped > 0 || report.reversals > 0) {
            Gap(8)
            Note("파일 전체에서 읽기 어려운 ${report.skipped}건과 취소·환불 등 ${report.reversals}건을 뺐어요. 원거래 금액은 그대로예요.", color = danger)
        }
    }
    if (totals.categories.isNotEmpty()) {
        Gap(12)
        Panel {
            Section("출금·이용 내역의 추정 분류")
            for ((name, amount) in totals.categories.entries.sortedByDescending { it.value }) {
                LineItem(name, value = bankWon(amount))
            }
        }
    }
    Gap(12)
    Panel {
        val valid = totals.income <= FORECAST_MAX && totals.spending <= FORECAST_MAX
        Note("선택한 달의 합계만 예측 화면으로 가져가요. 기존 감지 내역에 더하지 않아요.", color = ink)
        Gap(8)
        Note("이체·카드 대금과 정기지출이 겹칠 수 있어요. 예측 화면에서 실제 입금액과 생활비를 확인해 주세요.")
        if (!valid) Note("예측할 수 있는 월 합계를 초과했어요.", color = danger)
        Gap(12)
        Primary("선택한 달로 예측하기", enabled = valid) {
            c.open(Page.FORECAST) {
                statementMonth = month.toString()
                statementIncome = totals.income
                statementSpending = totals.spending
            }
        }
    }
}
