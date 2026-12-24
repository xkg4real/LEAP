package io.github.xkg4real.leap.outside

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal enum class SentResult(val label: String) {
    /** 답이 오기 전이거나 끝내 오지 않았다. 문장이 전달됐는지 휴대폰은 알 수 없다. */
    UNKNOWN("답을 받지 못했어요"),
    READ("뜻을 해석해 받았어요"),
    LIMIT("하루 횟수를 넘어 해석하지 않았어요"),
}

internal data class SentSentence(val id: Long, val at: Long, val text: String, val provider: String, val result: SentResult)

/** 외부 AI에 보낸 문장의 목록. 결제 기록과 키와 파일을 따로 쓰고, 이 휴대폰 밖으로 나가지 않는다. */
internal class SentLog(private val context: Context) {
    private fun file() = AtomicFile(File(context.noBackupFilesDir, "sent.v1"))

    @Synchronized
    fun read(now: Long): List<SentSentence> {
        val entries = load()
        // 기한이 지난 문장은 화면에서만 숨기지 않고 파일에서도 지운다.
        return entries.filter { it.recent(now) }.also { if (it.size < entries.size) save(it) }
    }

    @Synchronized
    fun start(text: String, provider: String, now: Long): Long {
        val kept = load().filter { it.recent(now) }
        val id = (kept.maxOfOrNull { it.id } ?: 0) + 1
        save((kept + SentSentence(id, now, text, provider, SentResult.UNKNOWN)).takeLast(MAX_COUNT))
        return id
    }

    /** 기다리는 동안 기록을 지웠으면 되살리지 않는다. */
    @Synchronized
    fun finish(id: Long, result: SentResult) {
        val entries = load()
        if (entries.any { it.id == id }) save(entries.map { if (it.id == id) it.copy(result = result) else it })
    }

    /** 읽을 수 없게 된 파일도 지울 수 있어야 하므로 내용을 확인하지 않는다. */
    @Synchronized
    fun clear() {
        val file = file()
        file.delete()
        KeyStore.getInstance(PROVIDER).apply { load(null) }.deleteEntry(ALIAS)
        check(!file.baseFile.exists())
    }

    // 시계를 뒤로 돌려도 기록이 사라지지 않게 미래의 시각은 남긴다.
    private fun SentSentence.recent(now: Long) = now - at <= MAX_DAYS * 86_400_000L

    private fun key(create: Boolean): SecretKey {
        val existing = KeyStore.getInstance(PROVIDER).apply { load(null) }.getKey(ALIAS, null)
        if (existing is SecretKey) return existing
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }

    private fun load(): List<SentSentence> {
        val file = file()
        val bytes = try {
            file.readFully()
        } catch (e: FileNotFoundException) {
            // 구형 Android에서는 중단된 쓰기를 복구할 때 백업 파일만 남을 수 있다.
            if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) throw e
            return emptyList()
        }
        require(bytes.size >= IV_BYTES + 16)
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes, 0, IV_BYTES))
        val entries = JSONArray(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString(throwOnInvalidSequence = true))
        return List(entries.length()) {
            val entry = entries.getJSONObject(it)
            SentSentence(entry.getLong("id"), entry.getLong("at"), entry.getString("text"), entry.getString("provider"),
                SentResult.valueOf(entry.getString("result")))
        }
    }

    private fun save(entries: List<SentSentence>) {
        val json = JSONArray()
        for (entry in entries) json.put(JSONObject().put("id", entry.id).put("at", entry.at).put("text", entry.text)
            .put("provider", entry.provider).put("result", entry.result.name))
        val file = file()
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, key(!file.baseFile.exists()))
        check(cipher.iv.size == IV_BYTES)
        val encrypted = cipher.iv + cipher.doFinal(json.toString().encodeToByteArray())
        val output = file.startWrite()
        try {
            output.write(encrypted)
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
        // 일부 기기에서는 최종 파일 교체 실패가 로그에만 남는다.
        check(file.readFully().contentEquals(encrypted))
    }

    companion object {
        const val MAX_COUNT = 100
        const val MAX_DAYS = 90
        private const val ALIAS = "leap.sent.v1"
        private const val PROVIDER = "AndroidKeyStore"
        private const val ALGORITHM = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
    }
}
