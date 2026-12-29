package io.github.xkg4real.leap.secretary

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job

/**
 * 비서가 보내는 길을 지킨다. 길을 열 때 [now]를 받아 두고 보내기 직전마다 [check]한다.
 * 연결이나 동의가 바뀌면 [revoke]가 앞의 길을 모두 닫고 돌던 요청을 끊는다. 이미 보낸 것은 되돌릴 수 없다.
 * 비서는 다른 스레드에서 보내므로 잠그고 본다.
 */
internal class Passes {
    private var pass = 0
    private val running = mutableSetOf<Job>()

    val now get() = synchronized(this) { pass }

    fun check(mine: Int) = synchronized(this) { if (mine != pass) throw CancellationException("연결이나 동의가 바뀌었어요") }

    suspend fun <T> send(mine: Int, work: suspend () -> T): T {
        val job = currentCoroutineContext().job
        synchronized(this) {
            check(mine)
            running += job
        }
        return try {
            work()
        } finally {
            synchronized(this) { running -= job }
        }
    }

    fun revoke() = synchronized(this) {
        pass++
        running.toList()
    }.forEach { it.cancel() }
}
