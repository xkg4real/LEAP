package io.github.xkg4real.leap.followup

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 소규모 수기 기록 전용. 수집 시험 파일과 공유하지 않는다. 밖으로 나가는 길은 사용자가 비밀번호로 잠가 만드는 [BackupFile]뿐이다. */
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

    fun load(context: Context): List<FollowUp> = read(context).records

    @Synchronized
    fun read(context: Context): Ledger {
        val file = file(context)
        // 구형 Android에서는 중단된 쓰기를 복구할 때 .bak 파일만 남아 있을 수 있다.
        val bytes = try {
            file.readFully()
        } catch (e: FileNotFoundException) {
            if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) throw e
            return Ledger(emptyList(), emptyList())
        }
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes, 0, IV_BYTES))
        return LedgerFormat.decode(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString())
    }

    @Synchronized
    fun save(context: Context, records: List<FollowUp>) {
        write(context, read(context).copy(records = records))
    }

    // 두 창에서 편집하거나 파일이 손상돼도 예전 화면이 새 원장을 덮어쓰지 않게 한다.
    @Synchronized
    fun writeIfCurrent(context: Context, expected: Ledger, next: Ledger): Boolean {
        if (read(context) != expected) return false
        write(context, next)
        return true
    }

    /** 사용자가 백업 내용을 확인한 뒤에만 부른다. 지금 파일을 열 수 없을 때만 파일과 키를 새로 만든다. */
    @Synchronized
    fun replace(context: Context, ledger: Ledger) {
        if (runCatching { read(context) }.isFailure) {
            val file = file(context)
            file.delete()
            check(!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists())
            KeyStore.getInstance(PROVIDER).apply { load(null) }.deleteEntry(ALIAS)
        }
        write(context, ledger)
        check(read(context) == ledger)
    }

    @Synchronized
    fun write(context: Context, ledger: Ledger) {
        val file = file(context)
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, key(!file.baseFile.exists()))
        check(cipher.iv.size == IV_BYTES)
        val encrypted = cipher.iv + cipher.doFinal(LedgerFormat.encode(ledger).encodeToByteArray())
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
