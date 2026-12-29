package io.github.xkg4real.leap.outside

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

/**
 * Android Keystore의 키로 잠근 파일 하나. Android 백업에서 빠지는 곳에 두고, 파일마다 다른 키를 쓴다.
 * 여러 곳에서 함께 부르면 부르는 쪽이 차례를 지킨다.
 */
internal class LockedFile(private val context: Context, private val name: String, private val alias: String) {
    private fun file() = AtomicFile(File(context.noBackupFilesDir, name))

    /** 파일이 없으면 null이다. 있는데 열지 못하면 예외를 던진다. */
    fun read(): ByteArray? {
        val file = file()
        val bytes = try {
            file.readFully()
        } catch (e: FileNotFoundException) {
            // 구형 Android에서는 중단된 쓰기를 복구할 때 백업 파일만 남을 수 있다.
            if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) throw e
            return null
        }
        require(bytes.size >= IV_BYTES + 16)
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes, 0, IV_BYTES))
        return cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES)
    }

    fun write(content: ByteArray) {
        val file = file()
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, key(!file.baseFile.exists()))
        check(cipher.iv.size == IV_BYTES)
        val encrypted = cipher.iv + cipher.doFinal(content)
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

    /** 읽을 수 없게 된 파일도 지울 수 있어야 하므로 내용을 확인하지 않는다. */
    fun clear() {
        val file = file()
        file.delete()
        KeyStore.getInstance(PROVIDER).apply { load(null) }.deleteEntry(alias)
        check(!file.baseFile.exists())
    }

    private fun key(create: Boolean): SecretKey {
        val existing = KeyStore.getInstance(PROVIDER).apply { load(null) }.getKey(alias, null)
        if (existing is SecretKey) return existing
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALGORITHM = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
