package io.github.xkg4real.leap.concept

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import io.github.xkg4real.leap.date.YearMonth
import java.io.InputStream
import kotlin.math.roundToInt

internal const val DOCUMENT_BYTES = 6 * 1024 * 1024
private const val TEXT_LIMIT = 60_000
private const val LONG_EDGE = 2000

/** 원문, 계좌, 상점명 등은 추출 결과에 남기지 않는다. 합계와 한 건의 구매는 구별한다. */
internal data class DocumentAmounts(
    val income: Long? = null, val spending: Long? = null, val purchase: Long? = null, val month: YearMonth? = null,
) {
    val monthly get() = income != null || spending != null
    val found get() = monthly || purchase != null
}

private val documentMonth = Regex("""(?<![0-9])(20[0-9]{2})(?:년\s*|[-./])(0?[1-9]|1[0-2])(?:월|(?=[-./\s]|$))""")
private val labelGaps = Regex("""(?<=[가-힣])\s+(?=[가-힣])""")
private val amountOnNextLine = Regex("""[₩0-9][0-9, ]{0,15}원""")
private val documentAmount = Regex(
    """^(입금합계|입금액합계|총입금액?|출금합계|출금액합계|총출금액?|이용금액합계|총이용금액|결제금액|승인금액|총결제금액|합계금액|합계|총액)""" +
        """\s*[:：]?\s*₩?\s*([0-9]{1,12}|[0-9]{1,3}(?:,[0-9]{3}){1,3})\s*원?$"""
)

/** 서로 다른 금액이 여러 번 등장해도 임의 선택하거나 합산하지 않는다. */
internal fun documentAmounts(text: String): DocumentAmounts {
    require(text.length <= TEXT_LIMIT)
    val upper = text.uppercase()
    if (listOf("취소", "환불", "승인거절", "USD", "JPY", "EUR", "달러", "$").any { it in upper }) return DocumentAmounts()
    val months = documentMonth.findAll(text).map {
        YearMonth.of(it.groupValues[1].toInt(), it.groupValues[2].toInt())
    }.distinct().take(2).toList()
    val incoming = mutableSetOf<Long>()
    val outgoing = mutableSetOf<Long>()
    val purchases = mutableSetOf<Long>()
    var previous = ""
    for (line in text.lineSequence()) {
        // 일부 PDF에서는 표의 이름과 금액이 두 줄이다. 아래 칸에 원 단위가 있어야 묶는다.
        val value = if (line.length > 128) "" else line.trim().replace(labelGaps, "")
        val candidate = if (amountOnNextLine.matches(value)) "$previous $value" else value
        previous = value
        val parts = documentAmount.matchEntire(candidate)?.groupValues ?: continue
        val amount = parts[2].replace(",", "").toLongOrNull() ?: continue
        when {
            "입금" in parts[1] -> incoming += amount
            "출금" in parts[1] || "이용" in parts[1] -> outgoing += amount
            else -> purchases += amount
        }
    }
    val monthly = incoming.isNotEmpty() || outgoing.isNotEmpty()
    if (monthly && months.size > 1) return DocumentAmounts()
    return DocumentAmounts(incoming.singleOrNull(), outgoing.singleOrNull(),
        if (monthly) null else purchases.singleOrNull()?.takeIf { it > 0 }, months.singleOrNull())
}

/** 화면에 있는 동안만 보관한다. 파일 경로나 원문을 내비게이션 및 저장 상태에 넣지 않는다. */
internal class FinancialDocument(val preview: Bitmap, val values: DocumentAmounts, val source: String)

internal fun readFinancialDocument(context: Context, uri: Uri, pdf: Boolean): FinancialDocument {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    val resolver = context.contentResolver
    if (!pdf) {
        val bitmap = requireNotNull(resolver.openInputStream(uri)).use { decodeDocumentImage(it) }
        return fromImage(context, bitmap, "이미지")
    }
    return requireNotNull(resolver.openFileDescriptor(uri, "r")).use { file ->
        require(file.statSize in 1L..DOCUMENT_BYTES.toLong())
        PdfRenderer(file).use { renderer ->
            val pages = renderer.pageCount
            require(pages in 1..8)
            val text = StringBuilder()
            var selected = 0
            var onPage = DocumentAmounts()
            if (Build.VERSION.SDK_INT >= 35) {
                for (number in 0 until pages) renderer.openPage(number).use { page ->
                    val start = text.length
                    for (item in page.textContents) {
                        require(item.text.length < TEXT_LIMIT - text.length)
                        text.append(item.text).append('\n')
                    }
                    val hint = documentAmounts(text.substring(start))
                    if (hint.found) {
                        selected = number
                        onPage = hint
                    }
                }
            }
            val values = documentAmounts(text.toString())
            // 스캔 파일을 모든 페이지에 걸쳐 자동 인식해 일부 금액만 합산하지 않는다.
            // 미리 보기 한 쪽에서 확인할 수 없는 다른 쪽의 값은 가져오지 않는다.
            require(pages == 1 || (values.found && values == onPage))
            val bitmap = renderer.openPage(selected).use { page ->
                require(page.width in 1..10_000 && page.height in 1..10_000)
                val scale = LONG_EDGE.toFloat() / maxOf(page.width, page.height)
                val image = Bitmap.createBitmap((page.width * scale).roundToInt().coerceAtLeast(1),
                    (page.height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                image.eraseColor(Color.WHITE)
                page.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                image
            }
            if (values.found) FinancialDocument(bitmap, values, "PDF 텍스트 · ${selected + 1}/${pages}쪽 미리보기")
            else fromImage(context, bitmap, "PDF 1쪽")
        }
    }
}

private fun fromImage(context: Context, bitmap: Bitmap, label: String): FinancialDocument {
    val amounts = try {
        documentAmounts(recognizeDocument(bitmap, context.applicationContext).orEmpty())
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        DocumentAmounts()
    }
    return FinancialDocument(bitmap, amounts, label)
}

internal fun decodeDocumentImage(input: InputStream): Bitmap {
    val buffer = ByteArray(DOCUMENT_BYTES + 1)
    try {
        var size = 0
        while (true) {
            val n = input.read(buffer, size, buffer.size - size)
            if (n == -1) break
            require(n > 0 && n <= DOCUMENT_BYTES - size)
            size += n
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
        BitmapFactory.decodeByteArray(buffer, 0, size, options)
        require(options.outMimeType in listOf("image/png", "image/jpeg"))
        require(options.outWidth in 1..12_000 && options.outHeight in 1..12_000)
        require(options.outWidth.toLong() * options.outHeight <= 40_000_000L)
        options.inJustDecodeBounds = false
        options.inPreferredConfig = Bitmap.Config.ARGB_8888
        while (maxOf(options.outWidth, options.outHeight) > LONG_EDGE * options.inSampleSize) {
            options.inSampleSize *= 2
        }
        return requireNotNull(BitmapFactory.decodeByteArray(buffer, 0, size, options))
    } finally {
        buffer.fill(0)
    }
}
