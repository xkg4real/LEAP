package io.github.xkg4real.leap.online

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.agent.Share
import io.github.xkg4real.leap.secretary.AiConsent
import io.github.xkg4real.leap.secretary.KeptConsent
import io.github.xkg4real.leap.secretary.KeptReview
import io.github.xkg4real.leap.secretary.Passes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * 비서를 켜고 끄는 일. 동의가 있는 동안에만 [secretary]가 있고, 고른 것이 바뀌면 새 비서가 된다.
 * 바뀔 때마다 앞의 길을 닫으므로 돌던 요청은 끊기고 다음 걸음은 나가지 않는다. 메인 스레드에서 부른다.
 */
internal class SecretaryDesk(
    val terms: GateTerms, val companies: String, private val consent: KeptConsent, private val review: KeptReview, private val passes: Passes,
    /** 비서가 켜지면 부른다. 정상 앱 확인을 미리 준비해 첫 질문을 빨리 보낸다. 기록은 쓰지 않는다. */
    private val warmUp: () -> Unit,
    private val make: (Share, pass: Int) -> Secretary,
) {
    private var restoring = false
    /** 적어 둔 동의를 다 읽었다. 그 전에는 켜라고도, 켜져 있다고도 하지 않는다. */
    var ready by mutableStateOf(false)
        private set
    var agreed by mutableStateOf<AiConsent?>(null)
        private set
    var secretary by mutableStateOf<Secretary?>(null)
        private set
    /** 전에 한 동의가 글이나 회사가 바뀌어 없는 것이 됐다. */
    var lapsed by mutableStateOf(false)
        private set

    /** 아직 고르지 않은 동의. 선택 항목은 꺼져 있다. 체험판과 같이, 더 보내는 것은 사용자가 직접 켜게 한다. */
    fun blank() = AiConsent(companies, terms.text)

    suspend fun restore() {
        if (restoring) return
        restoring = true
        // 못 읽은 동의는 없는 동의다. 글이나 회사가 바뀌어 없는 것이 된 동의는 지운다. 두면 글이 되돌아갔을 때 묻지 않고 되살아난다.
        agreed = onDisk { consent.read() }.getOrNull()
        if (agreed == null) lapsed = onDisk(consent::lapse).getOrDefault(false)
        renew()
        // 동의가 없어졌으면 그 동의로 살펴본 글도 두지 않는다.
        if (agreed?.daily != true) onDisk(review::clear)
        ready = true
    }

    /** 동의와 거기서 고른 것을 적는다. 바꾸는 동안에는 보내지 않고, 적지 못하면 동의가 없는 것이다. */
    suspend fun agree(next: AiConsent): Boolean = withContext(NonCancellable) {
        close()
        val saved = onDisk { consent.write(next) }.isSuccess
        if (saved) {
            // 결제한 곳까지 보내기를 끈 뒤에는 켰을 때 살펴본 글도 앞말로 보내지 않는다.
            if (!next.daily || agreed?.shops == true && !next.shops) onDisk(review::clear)
            agreed = next
            lapsed = false
            renew()
        } else withdraw()
        saved
    }

    /** 파일을 지우지 못해도 잠근 열쇠는 사라지므로 동의가 되살아나지 않는다. 누르자마자 화면을 떠나도 끝까지 지운다. */
    suspend fun withdraw() {
        close()
        agreed = null
        lapsed = false
        onDisk(::clear)
    }

    /** 모든 기록을 지울 때 부른다. 바로 뒤에 앱이 닫힌다. */
    fun erase() {
        close()
        agreed = null
        lapsed = false
        clear()
    }

    private fun close() {
        secretary = null
        passes.revoke()
    }

    private fun renew() {
        val given = agreed ?: return
        secretary = make(Share(shops = given.shops && terms.notices, notices = terms.notices), passes.now)
        warmUp()
    }

    /** 하나를 지우지 못해도 나머지는 지운다. */
    private fun clear() = listOf(consent::clear, review::clear).map { runCatching(it) }.forEach { it.getOrThrow() }

    private suspend fun <T> onDisk(work: () -> T): Result<T> = withContext(NonCancellable + Dispatchers.IO) { runCatching(work) }
}
