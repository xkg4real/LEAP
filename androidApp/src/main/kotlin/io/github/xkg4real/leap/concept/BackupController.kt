package io.github.xkg4real.leap.concept

import android.app.ActivityManager
import android.app.Application
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.followup.Backup
import io.github.xkg4real.leap.followup.BackupException
import io.github.xkg4real.leap.followup.BackupFile
import io.github.xkg4real.leap.followup.BackupProblem
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.outside.OutsideAi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream

/** 백업 파일을 만들고 여는 동안의 상태. 비밀번호는 보관하지 않고, 잠근 내용만 위치를 고를 때까지 들고 있는다. */
internal class BackupController(private val app: Application?, private val scope: CoroutineScope?) {
    var busy by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
    /** 비밀번호를 기다리는 파일. */
    var file by mutableStateOf<ByteArray?>(null)
        private set
    /** 열어 본 백업. 사용자가 확인하기 전에는 아무것도 바꾸지 않는다. */
    var opened by mutableStateOf<Backup?>(null)
        private set
    private var sealed: ByteArray? = null

    fun reset() {
        if (busy) return
        problem = null
        file = null
        opened = null
        sealed = null
    }

    private fun work(failure: String, block: suspend (Application) -> Unit) {
        val context = app ?: return
        if (busy) return
        busy = true
        problem = null
        scope?.launch {
            try {
                block(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupException) {
                problem = e.problem.text
            } catch (_: Exception) {
                problem = failure
            } finally {
                busy = false
            }
        }
    }

    /** 화면에 보이는 값이 아니라 저장된 파일을 읽어 잠근다. */
    fun prepare(password: String, detected: Boolean, ready: () -> Unit) =
        work("백업을 만들지 못했어요. 기기 잠금과 저장 공간을 확인해 주세요.") { context ->
            sealed = withContext(Dispatchers.IO) {
                BackupFile.seal(Backup(System.currentTimeMillis(), FollowUpStore.read(context),
                    if (detected) DetectionStore.read(context) else null), password)
            }
            ready()
        }

    fun save(uri: Uri, done: () -> Unit) = work("파일을 저장하지 못했어요. 다른 위치를 골라 주세요.") { context ->
        val bytes = sealed
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            try {
                // 위치를 고르는 사이에 앱이 다시 시작되면 잠근 내용이 없다.
                checkNotNull(bytes)
                resolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
                check(resolver.openInputStream(uri)!!.use { it.limited() }.contentEquals(bytes))
            } catch (e: Exception) {
                // 쓰다 만 파일을 백업으로 믿지 않게 지운다.
                runCatching { DocumentsContract.deleteDocument(resolver, uri) }
                throw e
            }
        }
        sealed = null
        done()
    }

    fun pick(uri: Uri) = work("파일을 읽지 못했어요. 다른 위치에 옮긴 뒤 다시 골라 주세요.") { context ->
        file = null
        opened = null
        val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)!!.use { it.limited() } }
        if (!BackupFile.isBackup(bytes)) throw BackupException(BackupProblem.NOT_BACKUP)
        file = bytes
    }

    fun unlock(password: String) = work("백업을 열지 못했어요. 다시 시도해 주세요.") {
        val bytes = file ?: return@work
        opened = withContext(Dispatchers.Default) { BackupFile.open(bytes, password) }
    }

    /** 기록, 감지 내역, 설정, 암호 키와 예약한 알림을 모두 지운다. 성공하면 앱이 바로 닫힌다. */
    fun eraseEverything() {
        // 아래에서 앱의 파일이 통째로 지워진다. 그 일이 실패해도 요금이 나갈 수 있는 키와 기록을 보내는 동의는 남기지 않는다.
        runCatching { (app as? OutsideAi)?.erase() }
        val erased = runCatching { app!!.getSystemService(ActivityManager::class.java).clearApplicationUserData() }.getOrDefault(false)
        if (!erased) problem = "지우지 못했어요. 휴대폰 설정의 앱 정보 > LEAP > 저장공간에서 데이터를 삭제해 주세요."
    }

    /** 엉뚱하게 큰 파일을 골라도 메모리를 다 쓰지 않는다. */
    private fun InputStream.limited(): ByteArray {
        val bytes = ByteArray(BackupFile.MAX_BYTES + 1)
        var size = 0
        while (size < bytes.size) {
            val read = read(bytes, size, bytes.size - size)
            if (read < 0) break
            size += read
        }
        return bytes.copyOf(size)
    }
}
