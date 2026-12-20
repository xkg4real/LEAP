package io.github.xkg4real.leap.followup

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

/** 소규모 수기 기록 전용. 수집 시험 파일이나 내보내기 경로와 공유하지 않는다. */
internal object FollowUpStore {
    private const val ALIAS = "leap.followup.v1"
    private const val PROVIDER = "AndroidKeyStore"
    private const val ALGORITHM = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12

    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "follow-ups.v1"))

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        val existing = store.getKey(ALIAS, null)
        if (existing is SecretKey) return existing
        // 이전 파일을 열지 못하더라도 새 키나 빈 목록으로 덮지 않는다.
        check(create)
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    @Synchronized
    fun load(context: Context): List<FollowUp> {
        val file = file(context)
        // 구형 Android에서는 중단된 쓰기를 복구할 때 .bak 파일만 남아 있을 수 있다.
        val bytes = try {
            file.readFully()
        } catch (e: FileNotFoundException) {
            if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) throw e
            return emptyList()
        }
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes, 0, IV_BYTES))
        val entries = JSONArray(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString())
        return List(entries.length()) { index ->
            val entry = entries.getJSONObject(index)
            FollowUp(
                id = entry.getString("id"),
                serviceId = entry.getString("service"),
                channel = BillingChannel.valueOf(entry.getString("channel")),
                requestedDay = entry.getLong("requested"),
                dueDay = entry.getLong("due"),
                remind = entry.getBoolean("remind"),
                outcome = Outcome.valueOf(entry.getString("outcome")),
                checkedDay = if (entry.has("checked")) entry.getLong("checked") else null,
            )
        }
    }

    @Synchronized
    fun save(context: Context, records: List<FollowUp>) {
        val entries = JSONArray()
        for (record in records) {
            entries.put(
                JSONObject().put("id", record.id)
                    .put("service", record.serviceId)
                    .put("channel", record.channel.name)
                    .put("requested", record.requestedDay)
                    .put("due", record.dueDay)
                    .put("remind", record.remind)
                    .put("outcome", record.outcome.name)
                    .put("checked", record.checkedDay),
            )
        }
        val file = file(context)
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, key(!file.baseFile.exists()))
        check(cipher.iv.size == IV_BYTES)
        val encrypted = cipher.iv + cipher.doFinal(entries.toString().encodeToByteArray())
        val output = file.startWrite()
        try {
            output.write(encrypted)
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
    }
}
