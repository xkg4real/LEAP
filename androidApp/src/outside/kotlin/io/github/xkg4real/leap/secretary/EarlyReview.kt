package io.github.xkg4real.leap.secretary

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.AgentOutcome
import io.github.xkg4real.leap.agent.Checked
import io.github.xkg4real.leap.agent.Noticed
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.agent.TodayItem
import io.github.xkg4real.leap.agent.noticed
import io.github.xkg4real.leap.assistant.AssistantLink
import io.github.xkg4real.leap.followup.LedgerView
import io.github.xkg4real.leap.outside.DailyReview
import io.github.xkg4real.leap.outside.LockedFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 하루치 결과. [turn]은 살펴보기 시작했을 때의 [KeptReview.turn]이고 [noticed]는 그때 알림에서 읽은 것이다. */
internal data class Look(val day: Long, val provider: String, val found: AgentOutcome.Reviewed, val turn: Int, val noticed: Noticed?)

/** 오늘 살펴본 글, 확인한 기록과 그 글에서 가린 이름을 잠가 둔 파일. 제안 카드는 담지 않는다. LEAP의 백업에도 Android 백업에도 들어가지 않는다. */
internal class KeptReview(context: Context) {
    private val file = LockedFile(context, "daily.v1", "leap.daily.v1")
    /** 마지막으로 보낸 날. 글을 지워도 남겨, 껐다 켜거나 다시 연결해도 하루에 두 번 보내지 않는다. */
    private val mark = File(context.noBackupFilesDir, "daily.day")
    /** 지울 때마다 늘어난다. 지우기 전에 보낸 요청의 답은 뒤늦게 와도 적거나 보이지 않는다. */
    var turn by mutableIntStateOf(0)
        private set

    @Synchronized
    fun used(): Long? = if (mark.exists()) mark.readText().toLongOrNull() else null
    @Synchronized
    fun use(day: Long) = mark.writeText("$day")
    @Synchronized
    fun release() = check(mark.delete())

    /** 어제 것이나 열 수 없는 것은 지운다. */
    @Synchronized
    fun read(today: Long): Look? = runCatching { file.read()?.let(::decode) }.getOrNull()?.takeIf { it.day == today } ?: null.also { file.clear() }

    @Synchronized
    fun write(look: Look) {
        if (look.turn == turn) file.write(encode(look).toString().encodeToByteArray())
    }

    @Synchronized
    fun clear() {
        turn++
        file.clear()
    }

    private fun encode(look: Look) = JSONObject().put("day", look.day).put("provider", look.provider)
        .put("items", JSONArray(look.found.items.map { item ->
            val suggestion = item.link as? AssistantLink.Suggestion
            JSONObject().put("title", item.title).put("reason", item.reason).put("idea", item.ideaKey)
                .put("suggestion", suggestion?.id).put("name", suggestion?.title).put("screen", item.link?.toString()?.takeIf { suggestion == null })
        }))
        .put("checked", JSONArray(look.found.checked.map { JSONObject().put("title", it.title).put("lines", JSONArray(it.lines)) }))
        .put("restored", look.found.restored?.let(::JSONArray))
        .put("payments", look.noticed?.payments).put("veiled", look.noticed?.veiled?.let(::JSONArray))

    private fun decode(bytes: ByteArray): Look {
        val json = JSONObject(bytes.decodeToString(throwOnInvalidSequence = true))
        fun JSONObject.text(name: String) = if (has(name)) getString(name) else null
        val items = json.getJSONArray("items").objects().map { item ->
            val link = item.text("suggestion")?.let { AssistantLink.Suggestion(it, item.getString("name")) } ?: screens[item.text("screen")]
            TodayItem(item.getString("title"), item.getString("reason"), link, item.text("idea"))
        }
        val checked = json.getJSONArray("checked").objects().map { part ->
            Checked(part.getString("title"), part.getJSONArray("lines").let { lines -> List(lines.length(), lines::getString) })
        }
        // 이 칸이 없던 앱에서 쓴 글은 그때 무엇을 보았는지 모른다.
        val noticed = if (json.has("veiled")) Noticed(json.getInt("payments"), json.getJSONArray("veiled").let { names -> List(names.length(), names::getString) }.toSet()) else null
        val restored = json.optJSONArray("restored")?.let { names -> List(names.length(), names::getString) }
        return Look(json.getLong("day"), json.getString("provider"), AgentOutcome.Reviewed(items, emptyList(), checked, restored), turn, noticed)
    }

    private companion object {
        /** 비서가 오늘 할 일에 붙일 수 있는 화면. */
        val screens = listOf(AssistantLink.Monthly, AssistantLink.Subscriptions, AssistantLink.Fixed, AssistantLink.BankPlans, AssistantLink.Assets,
            AssistantLink.Goals, AssistantLink.Tasks, AssistantLink.Records, AssistantLink.Compare, AssistantLink.Insights).associateBy { it.toString() }
    }
}

/**
 * 하루 한 번 먼저 살펴보기. 화면이 아니라 [scope]에서 돌아 화면을 돌리거나 떠나도 이어지고, 연결이나 동의가 바뀌면 비서의 길이 닫히면서 멈춘다.
 * [secretary]는 부를 수 있을 때만 있고, 없을 때 ‘다시 살펴보기’를 누르면 [gone]을 보인다. 메인 스레드에서만 부른다.
 */
internal class EarlyReview(
    private val kept: KeptReview, private val scope: CoroutineScope, private val gone: String,
    /** 오늘은 다시 불러도 답하지 않는다. */ private val spent: () -> Boolean = { false },
    private val secretary: () -> Secretary?,
) : DailyReview {
    private val opening = Mutex()
    /** 지금 화면의 날. 파일을 읽기 전에는 없다. */
    private var day by mutableStateOf<Long?>(null)
    private var used by mutableStateOf<Long?>(null)
    private var look by mutableStateOf<Look?>(null)
    private var reason by mutableStateOf<String?>(null)
    override var doing by mutableStateOf<String?>(null)
        private set
    private var job: Job? = null
    /** 화면에 있는 기록과, 카드를 만들 때의 기록. */
    private var latest: List<Any?>? = null
    private var asked: List<Any?>? = null

    private val shown get() = look?.takeIf { it.day == day && it.turn == kept.turn }
    override val provider get() = shown?.provider ?: secretary()?.provider.orEmpty()
    override val today get() = shown?.found
    override val noticed get() = shown?.noticed
    override val problem get() = if (doing != null || shown != null) null else reason ?: LOST.takeIf { day != null && used == day }

    override val over get() = spent()

    override suspend fun open(book: AgentBook) {
        val today = book.today.toEpochDay()
        latest = book.ledger.written()
        opening.withLock { if (day != today) turnTo(today) }
        if (reason == gone && secretary() != null) reason = null
        look?.let { if (it.found.cards.isNotEmpty() && asked != latest) look = it.copy(found = it.found.copy(cards = emptyList())) }
        if (used != today) ask(book) else job?.join()
    }

    override suspend fun again(book: AgentBook) {
        if (secretary() == null) reason = gone
        else ask(book)
    }

    /** 살펴보는 중이면 그 답도 버린다. 오늘 보낸 것으로 남아 다시 보내지 않는다. */
    override fun forget() = kept.clear()

    private suspend fun turnTo(today: Long) {
        // 어제 시작한 요청이 끝나야 오늘 것을 부를 수 있다.
        job?.join()
        val (mark, saved) = withContext(Dispatchers.IO) { runCatching { kept.used() }.getOrNull() to runCatching { kept.read(today) }.getOrNull() }
        used = mark
        look = saved
        reason = null
        day = today
    }

    private suspend fun ask(book: AgentBook) {
        val secretary = secretary() ?: return
        if (job?.isActive != true) job = scope.launch { review(secretary, book) }
        job?.join()
    }

    private suspend fun review(secretary: Secretary, book: AgentBook) {
        val today = book.today.toEpochDay()
        val turn = kept.turn
        reason = null
        doing = "기록을 확인하고 있어요"
        try {
            if (!onDisk { kept.use(today) }) {
                reason = "오늘 살펴봤다고 적지 못해 보내지 않았어요. 저장 공간을 확인해 주세요."
                return
            }
            if (secretary() !== secretary) {
                // 적는 사이 연결이나 동의가 바뀌어 보내지 않는다. 오늘은 아직 쓰지 않은 것이다.
                if (used != today) onDisk { kept.release() }
                return
            }
            used = today
            when (val outcome = withContext(Dispatchers.Default) { secretary.review(book) { doing = it } }) {
                is AgentOutcome.Reviewed -> {
                    asked = book.ledger.written()
                    val words = outcome.items.flatMap { listOf(it.title, it.reason) } + outcome.cards.flatMap { card -> card.rows.map { it.second } + card.title }
                    val next = Look(today, secretary.provider, if (asked == latest) outcome else outcome.copy(cards = emptyList()), turn, book.noticed().about(words.joinToString("\n")))
                    look = next
                    onDisk { kept.write(next) }
                }
                is AgentOutcome.Failed -> {
                    reason = outcome.reason
                    // 아무것도 나가지 않았으면 오늘 보냈다고 적어 두지 않는다. 앱을 다시 켜면 다시 살펴본다. 켜 둔 동안에는 단추로만 다시 한다.
                    if (!outcome.sent) onDisk { kept.release() }
                }
                is AgentOutcome.Answered -> Unit
            }
        } finally {
            doing = null
        }
    }

    private suspend fun onDisk(work: () -> Unit) = withContext(Dispatchers.IO) { runCatching(work).isSuccess }

    private companion object {
        const val LOST = "오늘 한 번 보냈지만 결과가 남아 있지 않아요."
    }
}

private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

/** 사용자가 적은 기록. 화면에 관한 값과 숨긴 제안은 바뀌어도 카드를 저장할 수 있다. */
private fun LedgerView.written() = listOf(records, expenses, bankPlans, goals, tasks, spaces, holdings)
