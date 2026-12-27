package io.github.xkg4real.leap.ownkey

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.followup.TestKeys
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 키는 기본으로 메모리에만 있고, 보관을 켰을 때만 암호화한 파일 하나로 남는다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class KeptKeyTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val file = File(context.noBackupFilesDir, "ai-key.v1")
    private val vendor = Vendor()
    private val model = spec.models[0]
    private val key = KEYS.getValue("luna")

    @Before fun setUp() = TestKeys.register()
    @After fun tearDown() { TestKeys.unregister(); file.deleteRecursively() }

    /** 앱을 다시 켠 것처럼 메모리가 빈 연결을 새로 만든다. */
    private fun restarted() = runBlocking { connection(vendor).also { it.restore() } }
    private fun allFiles() = context.dataDir.walkTopDown().filter { it.isFile }.toList()

    @Test fun aKeyIsForgottenOnRequestAndAfterTenMinutesAway() = runBlocking {
        var now = 0L
        val connection = connection(vendor) { now }
        connection.connect(model, key)
        connection.onLeave(); now += OwnKeyConnection.KEEP_MILLIS - 1; connection.onReturn()
        assertNotNull(connection.router)
        connection.draft = key
        connection.onLeave(); now += OwnKeyConnection.KEEP_MILLIS; connection.onReturn()
        assertNull(connection.router)
        assertEquals("", connection.draft)
        assertTrue(connection.expired)
        assertTrue(runCatching { connection.ask("넷플 저번에 얼마") }.exceptionOrNull() is VendorException)
        assertEquals(1, vendor.sent.size)
        // 새 키가 거절되면 전에 쓰던 연결도 남기지 않는다.
        connection.connect(model, key)
        assertFalse(connection.expired)
        vendor.status = 401
        assertTrue(runCatching { connection.connect(spec.models[1], KEYS.getValue("haiku")) }.isFailure)
        assertNull(connection.router)
        assertEquals(3, connection.requests)
        assertTrue("보관을 켜지 않으면 파일을 만들지 않는다", allFiles().none { it.name.startsWith("ai-key") })
        assertNull(restarted().router)
    }

    @Test fun aKeptKeyIsLockedAndReadyAfterARestartWithoutARequest() = runBlocking {
        val connection = connection(vendor)
        connection.setKeeps(true)
        // 회사가 받아들이지 않은 키는 보관하지 않는다.
        vendor.status = 401
        assertTrue(runCatching { connection.connect(model, "$key-wrong") }.isFailure)
        assertFalse(file.exists())
        vendor.status = 200
        connection.connect(model, key)
        assertTrue(file.exists() && connection.keeps)
        for (saved in allFiles()) assertFalse(saved.path, key in saved.readBytes().decodeToString())
        // Android 백업에서 빠지는 곳에만 있다.
        assertEquals(listOf(context.noBackupFilesDir), allFiles().filter { it.name.startsWith("ai-key") }.map { it.parentFile })
        val before = vendor.sent.size
        val again = restarted()
        assertEquals(model.id, again.model?.id)
        assertTrue(again.keeps && again.ready && !again.stuck)
        assertEquals("보관한 키를 꺼내면서 확인 요청을 보내지 않는다", before, vendor.sent.size)
        again.ask("넷플 저번에 얼마")
        assertEquals("Bearer $key", vendor.sent.last().getRequestProperty("Authorization"))
        // 보관한 키는 오래 비워 두어도 남는다.
        again.expire()
        assertNotNull(again.router)
    }

    @Test fun everyWayOfTurningItOffWipesTheKey() = runBlocking {
        suspend fun kept() = connection(vendor).also { it.connect(model, key); assertTrue(it.setKeeps(true)); assertTrue(file.exists()) }
        kept().let { connection ->
            assertTrue(connection.setKeeps(false))
            assertNotNull("보관만 끄면 지금 연결은 남는다", connection.router)
        }
        assertFalse(file.exists())
        assertNull(restarted().router)
        kept().let { connection ->
            assertTrue(connection.disconnect())
            assertNull(connection.router)
        }
        assertFalse(file.exists())
        kept().erase()
        assertFalse(file.exists())
        assertNull(restarted().router)
    }

    @Test fun anUnreadableFileCountsAsNoKeyAndCanBeCleared() = runBlocking {
        connection(vendor).let { it.connect(model, key); it.setKeeps(true) }
        file.writeText("읽을 수 없는 파일")
        val connection = restarted()
        assertTrue(connection.stuck && connection.ready)
        assertNull(connection.router)
        assertTrue(connection.wipe())
        assertFalse(connection.stuck || file.exists())
        // 지우지 않고 새 키를 보관해도 된다.
        file.writeText("읽을 수 없는 파일")
        val next = restarted()
        next.setKeeps(true)
        next.connect(model, key)
        assertTrue(next.keeps && !next.stuck)
        assertNotNull(restarted().router)
    }

    @Test fun aFileThatCannotBeRemovedIsReported() = runBlocking {
        val connection = connection(vendor)
        connection.connect(model, key)
        // 비어 있지 않은 폴더는 파일처럼 지울 수 없다.
        File(file, "inside").apply { parentFile!!.mkdirs() }.writeText("x")
        assertFalse(connection.setKeeps(true))
        assertFalse(connection.keeps)
        assertFalse(connection.disconnect())
        assertNull("파일을 지우지 못해도 더 보낼 수는 없다", connection.router)
        assertTrue(connection.stuck)
        assertTrue(runCatching { connection.erase() }.isFailure)
    }
}
