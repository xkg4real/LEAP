package io.github.xkg4real.leap.online

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.StandardIntegrityManager
import com.google.android.play.core.integrity.StandardIntegrityManager.PrepareIntegrityTokenRequest
import com.google.android.play.core.integrity.StandardIntegrityManager.StandardIntegrityTokenProvider
import com.google.android.play.core.integrity.StandardIntegrityManager.StandardIntegrityTokenRequest
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

/** Google Play에서 정상 앱 확인 토큰을 받는다. 질문이나 기록은 이 과정에 쓰지 않는다. 부른 스레드를 막는다. */
internal class PlayAttest(private val project: Long, private val manager: StandardIntegrityManager) {
    constructor(context: Context, project: Long) : this(project, IntegrityManagerFactory.createStandard(context))

    private var provider: StandardIntegrityTokenProvider? = null

    /** 처음에는 몇 초 걸릴 수 있어 보내기 카드를 보여 줄 때 미리 부른다. */
    @Synchronized
    fun prepare() {
        if (provider == null) provider = Tasks.await(
            manager.prepareIntegrityToken(PrepareIntegrityTokenRequest.builder().setCloudProjectNumber(project).build()), 15, TimeUnit.SECONDS)
    }

    @Synchronized
    fun token(requestHash: String): String {
        val reused = provider != null
        prepare()
        return try {
            request(requestHash)
        } catch (e: ExecutionException) {
            // 오래 쓴 준비 상태는 만료된다. 새로 준비해서 한 번만 다시 요청한다.
            provider = null
            if (!reused) throw e
            prepare()
            request(requestHash)
        }
    }

    private fun request(hash: String) = Tasks.await(
        checkNotNull(provider).request(StandardIntegrityTokenRequest.builder().setRequestHash(hash).build()), 10, TimeUnit.SECONDS).token()
}
