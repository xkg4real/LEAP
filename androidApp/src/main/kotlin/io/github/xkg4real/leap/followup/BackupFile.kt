package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.automation.DetectionState
import io.github.xkg4real.leap.automation.DetectionStore
import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** [detected]는 감지한 결제와 입출금, 숨긴 제안만 담는다. 감지를 켰는지와 고른 앱은 옮기지 않는다. */
internal data class Backup(val madeAt: Long, val ledger: Ledger, val detected: DetectionState? = null)

internal class BackupException(val problem: BackupProblem) : Exception()

/**
 * 사용자가 직접 고른 위치에 저장하는 백업 파일. 기기 키로 잠그면 다른 휴대폰에서 열 수 없으므로 비밀번호로 만든 키를 쓴다.
 * 형식: 표시 8바이트, 반복 횟수 4바이트, 솔트 16바이트, IV 12바이트, AES-256-GCM 암호문. 앞부분도 함께 인증한다.
 */
internal object BackupFile {
    const val MIN_PASSWORD = 8
    const val MAX_BYTES = 5 * 1024 * 1024
    private val MARK = "LEAPBK01".encodeToByteArray()
    private const val ITERATIONS = 600_000
    private const val SALT = 16
    private const val IV = 12
    private const val HEADER = 8 + 4 + SALT + IV

    fun isBackup(bytes: ByteArray) = bytes.size in HEADER + 16..MAX_BYTES && bytes.copyOf(MARK.size).contentEquals(MARK)

    private fun key(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        // 자판에 따라 한글이 다르게 조합되고, 기기마다 비밀번호의 문자 처리도 달라 같은 영문자로 바꿔 쓴다.
        val plain = Base64.getEncoder().encodeToString(Normalizer.normalize(password, Normalizer.Form.NFC).encodeToByteArray()).toCharArray()
        val spec = PBEKeySpec(plain, salt, iterations, 256)
        return try {
            SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
            plain.fill(' ')
        }
    }

    fun seal(backup: Backup, password: String): ByteArray {
        require(password.length >= MIN_PASSWORD)
        val random = SecureRandom()
        val salt = ByteArray(SALT).also(random::nextBytes)
        val iv = ByteArray(IV).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER).put(MARK).putInt(ITERATIONS).put(salt).put(iv).array()
        val detected = backup.detected?.let {
            DetectionStore.encode(DetectionState(payments = it.payments, bankEvents = it.bankEvents, dismissed = it.dismissed)).toString()
        }
        val content = BackupContent(backup.madeAt, backup.ledger, detected).encode()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, ITERATIONS), GCMParameterSpec(128, iv))
        cipher.updateAAD(header)
        return header + cipher.doFinal(content.encodeToByteArray())
    }

    fun open(bytes: ByteArray, password: String): Backup {
        if (!isBackup(bytes)) throw BackupException(BackupProblem.NOT_BACKUP)
        val header = ByteBuffer.wrap(bytes, MARK.size, HEADER - MARK.size)
        val iterations = header.getInt()
        // 꾸며 낸 파일이 휴대폰을 오래 붙잡지 못하게 한다.
        if (iterations !in 100_000..2_000_000) throw BackupException(BackupProblem.NOT_BACKUP)
        val salt = ByteArray(SALT).also { header.get(it) }
        val iv = ByteArray(IV).also { header.get(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
        cipher.updateAAD(bytes, 0, HEADER)
        val plain = try {
            cipher.doFinal(bytes, HEADER, bytes.size - HEADER)
        } catch (_: AEADBadTagException) {
            throw BackupException(BackupProblem.LOCKED)
        }
        // 여기까지 왔다면 비밀번호는 맞다. 읽지 못하는 까닭은 이 버전이 모르는 형식뿐이다.
        return try {
            val content = BackupContent.decode(plain.decodeToString(throwOnInvalidSequence = true))
            Backup(content.madeAt, content.ledger, content.detected?.let { DetectionStore.decode(JSONObject(it)) })
        } catch (_: Exception) {
            throw BackupException(BackupProblem.NEWER)
        }
    }
}
