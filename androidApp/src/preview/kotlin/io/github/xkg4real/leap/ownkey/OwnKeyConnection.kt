package io.github.xkg4real.leap.ownkey

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.xkg4real.leap.assistant.QuestionRouter
import io.github.xkg4real.leap.assistant.Reach
import io.github.xkg4real.leap.assistant.RecordCode
import io.github.xkg4real.leap.assistant.RouteResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** 연결하기 전의 세 걸음. 무엇이 나가는지 먼저 알리고, 쓸 AI를 고른 다음 키를 받는다. */
internal enum class KeyStep { ABOUT, PICK, KEY }

/** The first request after a key is entered. It proves the key, the credit and the model at once. */
internal const val CHECK_QUESTION = "넷플에 저번에 얼마나 뜯긴 거려나"

/**
 * The user's key and what it has cost since the app started. The key lives in memory only and is forgotten after ten minutes away,
 * unless the user asked to keep it on this phone.
 */
internal class OwnKeyConnection(
    private val models: () -> List<VendorModel>, private val client: () -> VendorClient, private val kept: KeptKey,
    private val clock: () -> Long,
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
    var requests by mutableIntStateOf(0)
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
        ready = true
    }

    /** Use the key only after the vendor has accepted it. */
    suspend fun connect(model: VendorModel, key: String): VendorAnswer<RouteResult.Found> {
        access = null
        expired = false
        return counted { client().ask(model, key, CHECK_QUESTION) }.also {
            access = Access(model, key)
            check = it
            draft = ""
            if (keeps) keeps = keep(model, key)
        }
    }

    /** False when the phone could not do what the switch says. */
    suspend fun setKeeps(on: Boolean): Boolean {
        val now = access
        val done = when {
            now == null -> true
            on -> keep(now.model, now.key)
            else -> wipe()
        }
        if (done) keeps = on
        return done
    }

    /** The key in memory goes first, so nothing can be sent even when the file cannot be wiped. */
    suspend fun disconnect(): Boolean {
        forget()
        step = KeyStep.ABOUT
        choice = null
        keeps = false
        return wipe()
    }

    /** For erasing the whole app, which ends the process right after. Throws when the file stays. */
    fun erase() {
        forget()
        keeps = false
        kept.clear()
    }

    /** [stuck] stays true until the file is really gone. */
    suspend fun wipe(): Boolean = onDisk { kept.clear() }.isSuccess.also { stuck = !it }

    private suspend fun keep(model: VendorModel, key: String): Boolean =
        onDisk { kept.write(KeptKey.Saved(model.id, key)) }.isSuccess.also { if (it) stuck = false }

    private suspend fun <T> onDisk(work: () -> T): Result<T> = withContext(NonCancellable + Dispatchers.IO) { runCatching(work) }

    suspend fun ask(question: String) = connected().let { counted { client().ask(it.model, it.key, question) } }
    suspend fun record(masked: String): VendorAnswer<List<RecordCode>> = connected().let { counted { client().record(it.model, it.key, masked) } }

    private fun connected() = access ?: throw VendorException("연결이 끊겼어요. 내 정보의 ‘실제 AI 연결’에서 키를 다시 넣어 주세요.")

    private suspend fun <T> counted(send: suspend () -> VendorAnswer<T>): VendorAnswer<T> = try {
        send().also { cost += it.cost }
    } finally {
        requests++
    }

    private fun forget() {
        access = null
        check = null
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
            "보내는 정보" to "위 문장과 LEAP이 미리 정한 분류 안내문, 본인 API 키를 보내요. 인터넷 주소처럼 연결에 필요한 정보도 ${model.company}가 알 수 있어요. 결제 알림과 저장한 기록, 앞의 대화는 보내지 않아요.",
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
