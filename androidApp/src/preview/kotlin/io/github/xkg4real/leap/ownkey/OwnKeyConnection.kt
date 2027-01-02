package io.github.xkg4real.leap.ownkey

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.xkg4real.leap.agent.Share
import io.github.xkg4real.leap.assistant.QuestionRouter
import io.github.xkg4real.leap.assistant.Reach
import io.github.xkg4real.leap.assistant.RecordCode
import io.github.xkg4real.leap.assistant.RouteResult
import io.github.xkg4real.leap.secretary.AiConsent
import io.github.xkg4real.leap.secretary.KeptConsent
import io.github.xkg4real.leap.secretary.KeptReview
import io.github.xkg4real.leap.secretary.Passes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** 연결하기 전의 세 걸음. 무엇이 나가는지 먼저 알리고, 쓸 AI를 고른 다음 키를 받는다. */
internal enum class KeyStep { ABOUT, PICK, KEY }

/** The first request after a key is entered. It proves the key, the credit and the model at once. */
internal const val CHECK_QUESTION = "넷플에 저번에 얼마나 뜯긴 거려나"

/** 비서가 보내는 길. 키를 내주지 않는다. 길을 연 뒤로 연결이나 동의가 달라졌으면 보내지 않고 취소한다. */
internal interface AgentLine {
    val vendor: VendorModel
    val agent: AgentModel
    /** "Anthropic · Claude Haiku 5.5". */
    val provider: String get() = "${vendor.company} · ${agent.name}"
    val share: Share
    /** 같은 동의와 키로 꼼꼼한 모델을 쓰는 길. */
    fun careful(): AgentLine
    fun check()
    suspend fun send(body: ByteArray, millis: Long, kind: WorkKind = WorkKind.ASSIST): AgentReply
}

/**
 * The user's key and what it has cost since the app started. The key lives in memory only and is forgotten after ten minutes away,
 * unless the user asked to keep it on this phone.
 */
internal class OwnKeyConnection(
    private val models: () -> List<VendorModel>, private val client: () -> VendorClient, private val post: () -> AgentPost,
    private val kept: KeptKey, private val consent: KeptConsent, private val review: KeptReview, private val clock: () -> Long,
    /** 비서 동의에 기대는 다른 동의도 함께 거둔다. 파일을 지우므로 화면 밖의 스레드에서 부른다. */
    private val onWithdraw: () -> Unit = {},
    private val log: (QuestionRouter) -> QuestionRouter = { it },
) {
    private inner class Access(val model: VendorModel, val key: String) {
        val router = log(Router(model))
    }

    private var access by mutableStateOf<Access?>(null)
    private var left: Long? = null
    private var restoring = false
    /** False until the kept key has been looked up. */
    var ready by mutableStateOf(false)
        private set
    /** The switch. While connected it is on only when the key really is on the phone. */
    var keeps by mutableStateOf(false)
        private set
    /** A kept key that can be neither used nor wiped. It counts as no key. */
    var stuck by mutableStateOf(false)
        private set
    /** The key was forgotten because nobody came back in time. */
    var expired by mutableStateOf(false)
        private set
    var spending by mutableStateOf<Map<WorkKind, TaskSpend>>(emptyMap())
        private set

    var requests by mutableIntStateOf(0)
        private set
    /** 답이 늦거나 끊겨서 요금을 알 수 없는 요청의 수. */
    var unpriced by mutableIntStateOf(0)
        private set
    /** USD since the app started. */
    var cost by mutableDoubleStateOf(0.0)
        private set
    val model get() = access?.model
    val router get() = access?.router
    /** The text field before it is connected. It is forgotten together with the key. */
    var draft by mutableStateOf("")
    /** Where the user is on the way to a key. Making one means leaving for a browser and coming back. */
    var step by mutableStateOf(KeyStep.ABOUT)
    var choice by mutableStateOf<VendorModel?>(null)
    var check by mutableStateOf<VendorAnswer<RouteResult.Found>?>(null)
        private set
    /** 비서에 한 동의. 연결이 끊겨 있으면 다음에 같은 회사를 연결할 때까지 기다린다. */
    var agreed by mutableStateOf<AiConsent?>(null)
        private set
    /** 전에 한 동의가 글이 바뀌어 없는 것이 됐다. 다시 동의하거나 거둘 때까지 알린다. */
    var lapsed by mutableStateOf(false)
        private set
    /** 동의를 묻는 중이면 지금까지 고른 것. */
    var asking by mutableStateOf<AiConsent?>(null)
    /** 연결과 동의가 모두 있을 때만 있고, 하나라도 달라지면 새 길로 바뀐다. */
    var line by mutableStateOf<AgentLine?>(null)
        private set
    private val passes = Passes()

    private inner class Line(override val vendor: VendorModel, private val key: String, private val consent: AiConsent, private val mine: Int) : AgentLine {
        override val agent = vendor.agents[if (consent.careful) 1 else 0]
        override val share = Share(shops = consent.shops)
        override fun careful() = Line(vendor, key, consent.copy(careful = true), mine)

        override fun check() = passes.check(mine)

        override suspend fun send(body: ByteArray, millis: Long, kind: WorkKind): AgentReply = passes.send(mine) { counted(kind, AgentReply::cost) { post().send(vendor, agent, key, body, millis) } }
    }

    /** 열어 둔 길을 닫고 돌던 요청을 끊는다. 이미 보낸 것은 되돌릴 수 없다. */
    private fun revoke() {
        line = null
        passes.revoke()
    }

    private fun renew() {
        val now = access ?: return
        line = agreed?.let { Line(now.model, now.key, it, passes.now) }
    }

    /** A key that was kept is ready again without any request. */
    suspend fun restore() {
        if (restoring) return
        restoring = true
        val found = onDisk { kept.read()?.let { saved -> models().first { it.id == saved.model } to saved.key } }
        stuck = found.isFailure
        found.getOrNull()?.let { (model, key) ->
            access = Access(model, key)
            keeps = true
        }
        // 못 읽은 동의는 없는 동의다. 글이나 회사가 바뀌어 없는 것이 된 동의는 지운다. 두면 글이 되돌아갔을 때 묻지 않고 되살아난다.
        agreed = onDisk { consent.read() }.getOrNull()?.takeIf { it.company == (model?.company ?: it.company) }
        if (agreed == null) lapsed = onDisk(consent::lapse).getOrDefault(false)
        renew()
        // 동의가 없어졌으면 그 동의로 살펴본 글도 두지 않는다.
        if (agreed?.daily != true) onDisk(review::clear)
        ready = true
    }

    /** Use the key only after the vendor has accepted it. */
    suspend fun connect(model: VendorModel, key: String): VendorAnswer<RouteResult.Found> {
        revoke()
        access = null
        expired = false
        val answer = counted(WorkKind.CHECK, { it.cost }) { client().ask(model, key, CHECK_QUESTION) }
        withContext(NonCancellable) {
            access = Access(model, key)
            check = answer
            draft = ""
            if (keeps) keeps = keep(model, key)
            if (agreed?.company != model.company) withdraw()
            if (agreed == null) asking = AiConsent(model.company)
            renew()
            dropDaily()
        }
        return answer
    }

    /**
     * 동의와 거기서 고른 것을 적는다. 바꾸는 동안에는 보내지 않는다.
     * 적지 못하면 동의가 없는 것이고, 키를 보관하지 못하면 매일 먼저 살펴보기만 켜지 않는다.
     */
    suspend fun agree(next: AiConsent): Boolean = withContext(NonCancellable) {
        revoke()
        val now = access
        if (next.daily && !keeps && now != null) keeps = keep(now.model, now.key)
        val given = next.copy(daily = next.daily && keeps)
        val saved = onDisk { consent.write(given) }.isSuccess
        if (saved) {
            // 결제한 곳까지 보내기를 끈 뒤에는 켰을 때 살펴본 글도 앞말로 보내지 않는다.
            if (!given.daily || agreed?.shops == true && !given.shops) onDisk(review::clear)
            agreed = given
            lapsed = false
            asking = null
            renew()
        } else withdraw()
        saved
    }

    /** 파일을 지우지 못해도 잠근 열쇠는 사라지므로 동의가 되살아나지 않는다. */
    suspend fun withdraw() {
        revoke()
        agreed = null
        lapsed = false
        // 나누면 그 사이에 화면을 떠났을 때 오늘 살펴본 글이나 기대는 동의가 남는다.
        onDisk { clear(consent::clear, review::clear, onWithdraw) }
    }

    /** 키를 보관하지 않으면 다음 날 살펴볼 수 없다. */
    private suspend fun dropDaily() {
        agreed?.takeIf { it.daily && !keeps }?.let { agree(it.copy(daily = false)) }
    }

    /** False when the phone could not do what the switch says. */
    suspend fun setKeeps(on: Boolean): Boolean = withContext(NonCancellable) {
        val now = access
        val done = when {
            now == null -> true
            on -> keep(now.model, now.key)
            else -> wipe()
        }
        if (done) keeps = on
        dropDaily()
        done
    }

    /** The key in memory goes first, so nothing can be sent even when the file cannot be wiped. 누르자마자 화면을 떠나도 끝까지 지운다. */
    suspend fun disconnect(): Boolean = withContext(NonCancellable) {
        forget()
        step = KeyStep.ABOUT
        choice = null
        keeps = false
        withdraw()
        wipe()
    }

    /** For erasing the whole app, which ends the process right after. Throws when the file stays. */
    fun erase() {
        forget()
        keeps = false
        agreed = null
        lapsed = false
        clear(consent::clear, review::clear, onWithdraw, kept::clear)
    }

    /** [stuck] stays true until the file is really gone. */
    suspend fun wipe(): Boolean = onDisk { kept.clear() }.isSuccess.also { stuck = !it }

    private suspend fun keep(model: VendorModel, key: String): Boolean =
        onDisk { kept.write(KeptKey.Saved(model.id, key)) }.isSuccess.also { if (it) stuck = false }

    /** 하나를 지우지 못해도 나머지는 지운다. */
    private fun clear(vararg files: () -> Unit) = files.map { runCatching(it) }.forEach { it.getOrThrow() }

    private suspend fun <T> onDisk(work: () -> T): Result<T> = withContext(NonCancellable + Dispatchers.IO) { runCatching(work) }

    suspend fun ask(question: String) = connected().let { counted(WorkKind.CLASSIFY, { it.cost }) { client().ask(it.model, it.key, question) } }
    suspend fun record(masked: String): VendorAnswer<List<RecordCode>> = connected().let { counted(WorkKind.RECORD, { it.cost }) { client().record(it.model, it.key, masked) } }

    private fun connected() = access ?: throw VendorException("연결이 끊겼어요. 내 정보의 ‘실제 AI 연결’에서 키를 다시 넣어 주세요.")

    private suspend fun <T> counted(kind: WorkKind, price: (T) -> Double?, send: suspend () -> T): T {
        var paid: Double? = null
        return try {
            send().also { paid = price(it) }
        } catch (e: VendorException) {
            if (!e.billed) paid = 0.0
            throw e
        } finally {
            synchronized(this) {
                requests++
                val known = paid?.takeIf { it.isFinite() && it >= 0.0 }
                spending = spending + (kind to (spending[kind] ?: TaskSpend()).record(known))
                if (known == null) unpriced++ else cost += known
            }
        }
    }

    private fun forget() {
        revoke()
        access = null
        check = null
        asking = null
        draft = ""
    }

    // Copying a key from another app must not end the connection, but a phone left alone should not hold it.
    fun onLeave() { left = clock() }
    fun onReturn() {
        left?.let { if (clock() - it >= KEEP_MILLIS) expire() }
        left = null
    }

    /** A kept key stays. The text field and an unkept key do not. */
    fun expire() {
        draft = ""
        if (access == null || keeps) return
        forget()
        expired = true
    }

    private inner class Router(private val model: VendorModel) : QuestionRouter {
        override val provider get() = model.company
        override val reach get() = Reach.BOTH
        override val ownKey get() = true
        override val terms get() = listOf(
            "보내는 정보" to "위 문장과 LEAP이 미리 정한 분류 안내문, 본인 API 키를 보내요. 인터넷 주소처럼 연결에 필요한 정보도 ${model.company}가 알 수 있어요. 이 문장을 보낼 때 결제 알림과 저장한 기록, 앞의 대화는 함께 보내지 않아요.",
            "받는 곳" to "${model.company}(미국), ${model.name}. LEAP 서버를 거치지 않아요.",
            "보관" to "본인 계정에 적용되는 ${model.company}의 API 정책을 따라요. 사람 이름이나 연락처가 있으면 보내지 마세요.",
        )

        override val takesRecords get() = true

        override suspend fun route(question: String) = answer { ask(question).value }
        override suspend fun record(masked: String) = answer { this@OwnKeyConnection.record(masked).value?.let(RouteResult::Records) }

        private suspend fun answer(send: suspend () -> RouteResult?): RouteResult = try {
            send() ?: RouteResult.Failed("AI의 답이 정해진 형식과 달라 쓰지 않았어요.")
        } catch (e: VendorException) {
            RouteResult.Failed(e.message)
        }
    }

    companion object { const val KEEP_MILLIS = 10 * 60_000L }
}
