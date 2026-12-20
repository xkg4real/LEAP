package io.github.xkg4real.leap.collect

import android.content.Context
import io.github.xkg4real.leap.extract.AmountExtractor
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/** 화면에 보여 줄 기록 한 줄. */
data class RecordView(
    val kind: String,
    val atEpochMillis: Long,
    val app: String?,
    val title: String?,
    val body: String?,
    val amountsWon: List<Long>,
    val eventType: String?,
)

/**
 * 수집 기록과 앱별 설정을 기기 안에만 둔다.
 *
 * - 기록: 앱 전용 저장소의 `collect/records.jsonl`. 다른 앱은 읽을 수 없고, 사용자가
 *   "내보내기"를 눌러 직접 고른 위치로만 복사된다.
 * - 설정: 앱별 기록 방식과 보낸 곳 목록, 본 알림 수, 건너뛴 알림 수, 앱 이름.
 *   알림 수와 앱 이름은 앱 선택 화면에 쓰며, 내보내기에 들어가지 않는다.
 *
 * 수집 시험 단계라 파일을 따로 암호화하지 않는다. 암호화 저장소는 제품 단계에서 붙인다.
 *
 * 모든 호출은 메인 스레드에서 온다 (알림 접근 서비스의 콜백과 화면).
 */
class CollectStore private constructor(context: Context) {

    private val dir = File(context.filesDir, "collect")
    private val recordsFile = File(dir, "records.jsonl")
    private val prefs = context.getSharedPreferences("collect", Context.MODE_PRIVATE)

    private val listeners = mutableListOf<() -> Unit>()
    private val recentIds = ArrayDeque<String>()

    /** 기록 파일의 줄을 메모리에도 들고 있어, 화면을 그릴 때마다 파일을 다시 읽지 않는다. */
    private val lines: MutableList<String> = loadLines()

    // batch 안에서는 줄을 모아 두었다가 끝에서 한 번에 쓰고, 바뀜 알림도 한 번만 보낸다.
    private var batchDepth = 0
    private val pending = StringBuilder()
    private var changedInBatch = false

    init {
        // 앱이 다시 떴을 때 이미 적은 알림을 또 적지 않도록 최근 기록의 식별값을 불러온다.
        lines.takeLast(MAX_RECENT_IDS).forEach { line ->
            parseNotification(line)?.let { rememberId(idOf(it)) }
        }
    }

    // ---- 앱별 설정 ----

    fun modeOf(packageName: String): CollectMode? =
        CollectMode.fromCode(prefs.getString(KEY_MODE + packageName, null))

    fun setMode(packageName: String, mode: CollectMode?) {
        val editor = prefs.edit()
        if (mode == null) editor.remove(KEY_MODE + packageName) else editor.putString(KEY_MODE + packageName, mode.code)
        editor.apply()
        notifyChanged()
    }

    /** 앱의 기록 규칙. 고르지 않은 앱이면 null. */
    fun ruleOf(packageName: String): AppRule? {
        val mode = modeOf(packageName) ?: return null
        return AppRule(mode, sendersOf(packageName))
    }

    fun sendersOf(packageName: String): Set<String> =
        SenderMatch.parseList(prefs.getString(KEY_SENDERS + packageName, null) ?: "")

    fun setSenders(packageName: String, senders: Set<String>) {
        val editor = prefs.edit()
        if (senders.isEmpty()) {
            editor.remove(KEY_SENDERS + packageName)
        } else {
            editor.putString(KEY_SENDERS + packageName, senders.joinToString("\n"))
        }
        editor.apply()
        notifyChanged()
    }

    /** 알림에 실려 온 앱 정보에서 읽은 앱 이름. 앱 목록을 조회하지 않기 위해 이렇게 모은다. */
    fun labels(): Map<String, String> =
        prefs.all.entries.mapNotNull { (key, value) ->
            if (key.startsWith(KEY_LABEL) && value is String) key.removePrefix(KEY_LABEL) to value else null
        }.toMap()

    fun hasLabel(packageName: String): Boolean = prefs.getString(KEY_LABEL + packageName, null) != null

    fun setLabel(packageName: String, label: String) {
        if (prefs.getString(KEY_LABEL + packageName, null) == label) return
        prefs.edit().putString(KEY_LABEL + packageName, label).apply()
        notifyChanged()
    }

    fun modes(): Map<String, CollectMode> =
        prefs.all.entries.mapNotNull { (key, value) ->
            val mode = CollectMode.fromCode(value as? String)
            if (key.startsWith(KEY_MODE) && mode != null) key.removePrefix(KEY_MODE) to mode else null
        }.toMap()

    fun seenCounts(): Map<String, Int> = counts(KEY_SEEN)

    fun skippedCounts(): Map<String, Int> = counts(KEY_SKIPPED)

    /** 알림이 왔다는 사실만 센다. 내용은 건드리지 않는다. */
    fun noteSeen(packageName: String) = increment(KEY_SEEN + packageName)

    fun noteSkipped(packageName: String) = increment(KEY_SKIPPED + packageName)

    // ---- 기록 ----

    /** 알림 한 건을 적는다. 이미 적은 알림이면 적지 않고 false를 돌려준다. */
    fun appendNotification(notification: RawNotification, mode: CollectMode): Boolean {
        val id = idOf(notification)
        if (id in recentIds) return false
        appendLine(CollectRecord.notificationLine(notification, mode, System.currentTimeMillis()))
        rememberId(id)
        notifyChanged()
        return true
    }

    fun appendEvent(type: String) {
        appendLine(CollectRecord.eventLine(type, System.currentTimeMillis()))
        notifyChanged()
    }

    fun notificationCount(): Int = lines.count { it.contains(NOTIFICATION_MARK) }

    /** 최근 기록을 새것부터 돌려준다. */
    fun recent(limit: Int): List<RecordView> =
        lines.takeLast(limit).asReversed().mapNotNull { toView(it) }

    /** 수집 서비스가 마지막으로 남긴 연결, 끊김 사건. */
    fun lastEvent(): RecordView? =
        lines.lastOrNull { it.contains(EVENT_MARK) }?.let { toView(it) }

    /** 사용자가 고른 위치로 기록 파일을 복사한다. */
    fun exportTo(output: OutputStream) {
        if (recordsFile.exists()) recordsFile.inputStream().use { it.copyTo(output) }
    }

    fun clearRecords() {
        recordsFile.delete()
        lines.clear()
        recentIds.clear()
        notifyChanged()
    }

    /**
     * 여러 건을 이어서 적을 때 쓴다. 파일 쓰기와 바뀜 알림을 끝에 한 번만 한다.
     * 서비스가 다시 연결돼 떠 있는 알림을 한꺼번에 훑을 때 메인 스레드를 오래 잡지 않기 위해서다.
     */
    fun batch(block: () -> Unit) {
        batchDepth++
        try {
            block()
        } finally {
            batchDepth--
            if (batchDepth == 0) {
                if (pending.isNotEmpty()) {
                    write(pending.toString())
                    pending.setLength(0)
                }
                if (changedInBatch) {
                    changedInBatch = false
                    notifyChanged()
                }
            }
        }
    }

    // ---- 바뀜 알림 ----

    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    private fun notifyChanged() {
        if (batchDepth > 0) {
            changedInBatch = true
            return
        }
        listeners.toList().forEach { it() }
    }

    // ---- 내부 ----

    private fun appendLine(line: String) {
        if (batchDepth > 0) pending.append(line).append('\n') else write(line + "\n")
        lines += line
    }

    private fun write(text: String) {
        dir.mkdirs()
        FileOutputStream(recordsFile, true).use { stream ->
            stream.write(text.toByteArray(Charsets.UTF_8))
            stream.fd.sync()
        }
    }

    private fun loadLines(): MutableList<String> =
        if (recordsFile.exists()) {
            recordsFile.readLines(Charsets.UTF_8).filter { it.isNotBlank() }.toMutableList()
        } else {
            mutableListOf()
        }

    private fun counts(prefix: String): Map<String, Int> =
        prefs.all.entries.mapNotNull { (key, value) ->
            if (key.startsWith(prefix) && value is Int) key.removePrefix(prefix) to value else null
        }.toMap()

    private fun increment(key: String) {
        prefs.edit().putInt(key, prefs.getInt(key, 0) + 1).apply()
        notifyChanged()
    }

    private fun rememberId(id: String) {
        recentIds.addLast(id)
        while (recentIds.size > MAX_RECENT_IDS) recentIds.removeFirst()
    }

    /** 같은 알림이 다시 전달된 것인지 가리는 값. 내용이 바뀐 갱신은 다른 알림으로 본다. */
    private fun idOf(notification: RawNotification): String =
        notification.key + "|" + notification.postedAtEpochMillis + "|" + notification.searchableText().hashCode()

    private fun parseNotification(line: String): RawNotification? {
        val json = parse(line) ?: return null
        if (json.optString("kind") != CollectRecord.KIND_NOTIFICATION) return null
        return RawNotification(
            platform = Platform.ANDROID,
            sourceApp = json.optString("app"),
            postedAtEpochMillis = json.optLong("postedAt"),
            title = json.stringOrNull("title"),
            text = json.stringOrNull("text"),
            bigText = json.stringOrNull("bigText"),
            subText = json.stringOrNull("subText"),
            channelId = json.stringOrNull("channel"),
            key = json.stringOrNull("key"),
        )
    }

    private fun toView(line: String): RecordView? {
        val json = parse(line) ?: return null
        if (json.optString("kind") == CollectRecord.KIND_EVENT) {
            return RecordView(
                kind = CollectRecord.KIND_EVENT,
                atEpochMillis = json.optLong("at"),
                app = null,
                title = null,
                body = null,
                amountsWon = emptyList(),
                eventType = json.stringOrNull("type"),
            )
        }
        val notification = parseNotification(line) ?: return null
        return RecordView(
            kind = CollectRecord.KIND_NOTIFICATION,
            atEpochMillis = notification.postedAtEpochMillis,
            app = notification.sourceApp,
            title = notification.title,
            body = notification.bigText ?: notification.text,
            amountsWon = AmountExtractor.candidates(notification.searchableText()).map { it.amountWon },
            eventType = null,
        )
    }

    private fun parse(line: String): JSONObject? =
        try {
            JSONObject(line)
        } catch (e: JSONException) {
            null
        }

    private fun JSONObject.stringOrNull(name: String): String? =
        if (has(name) && !isNull(name)) getString(name) else null

    companion object {
        const val EVENT_CONNECTED = "listener_connected"
        const val EVENT_DISCONNECTED = "listener_disconnected"
        const val EVENT_SWEEP_FAILED = "active_sweep_failed"

        private const val KEY_MODE = "mode/"
        private const val KEY_SENDERS = "senders/"
        private const val KEY_LABEL = "label/"
        private const val KEY_SEEN = "seen/"
        private const val KEY_SKIPPED = "skipped/"
        private const val MAX_RECENT_IDS = 300

        private const val NOTIFICATION_MARK = "\"kind\":\"" + CollectRecord.KIND_NOTIFICATION + "\""
        private const val EVENT_MARK = "\"kind\":\"" + CollectRecord.KIND_EVENT + "\""

        private var instance: CollectStore? = null

        fun get(context: Context): CollectStore =
            instance ?: CollectStore(context.applicationContext).also { instance = it }
    }
}
