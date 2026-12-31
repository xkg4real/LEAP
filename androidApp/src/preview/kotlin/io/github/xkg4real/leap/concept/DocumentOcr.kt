package io.github.xkg4real.leap.concept

import android.content.Context
import android.graphics.Bitmap
import android.system.Os
import android.system.OsConstants
import android.util.AtomicFile
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

/** 파일로 쓰는 것은 앱에 동봉한 한국어 인식 모델뿐이다. 입력과 인식 문구는 메모리에서만 다룬다. */
@Synchronized
internal fun recognizeDocument(bitmap: Bitmap, context: Context): String? {
    if (Os.sysconf(OsConstants._SC_PAGESIZE) != 4096L || bitmap.config != Bitmap.Config.ARGB_8888) return null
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
            api.getUTF8Text()?.takeIf { it.length <= 60_000 && api.meanConfidence() >= 55 }
        } finally {
            api.end()
        }
    } catch (_: LinkageError) {
        null
    }
}
