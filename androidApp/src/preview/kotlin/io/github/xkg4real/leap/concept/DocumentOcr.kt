package io.github.xkg4real.leap.concept

import android.content.Context
import android.graphics.Bitmap
import android.util.AtomicFile
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

// 한국어 모델이 천 단위 쉼표를 ′(U+2032)로 읽을 때만 원화 금액의 구분 기호를 복구한다.
// 숫자 자체는 바꾸지 않고, 금액의 용도와 문서 유효성은 기존 documentAmounts가 판단한다.
private val groupedOcrWon = Regex(
    """(?<![^가-힣₩：: \t\r\n])[1-9][0-9]{0,2}(?:′[0-9]{3}){1,3}(?=[ \t]*원[ \t]*\r?$)""",
    RegexOption.MULTILINE,
)

internal fun normalizeOcrWon(text: String) = groupedOcrWon.replace(text) { it.value.replace('′', ',') }

/** 파일로 쓰는 것은 앱에 동봉한 한국어 인식 모델뿐이다. 입력과 인식 문구는 메모리에서만 다룬다. */
@Synchronized
internal fun recognizeDocument(bitmap: Bitmap, context: Context): String? {
    if (bitmap.config != Bitmap.Config.ARGB_8888) return null
    val directory = File(context.noBackupFilesDir, "ocr-kor-304")
    val model = File(directory, "tessdata/kor.traineddata")
    if (model.length() != 13_309_831L) {
        check(model.parentFile!!.mkdirs() || model.parentFile!!.isDirectory)
        val file = AtomicFile(model)
        val output = file.startWrite()
        try {
            context.assets.open("kor.traineddata").use { input -> check(input.copyTo(output) == 13_309_831L) }
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
    }
    return try {
        val api = TessBaseAPI()
        try {
            if (!api.init(directory.absolutePath + "/", "kor")) return null
            api.pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK
            api.setImage(bitmap)
            api.getUTF8Text()?.takeIf { it.length <= 60_000 && api.meanConfidence() >= 55 }?.let(::normalizeOcrWon)
        } finally {
            api.end()
        }
    } catch (_: LinkageError) {
        null
    }
}
