package io.github.xkg4real.leap.automation

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class DetectionState(
    val enabled: Boolean = false,
    val sources: Set<String> = emptySet(),
    val payments: List<Payment> = emptyList(),
    val dismissed: Set<String> = emptySet(),
    val bankApps: Set<String> = emptySet(),
    val bankEvents: List<BankEvent> = emptyList(),
    val includeShops: Boolean = false,
    val misses: List<Miss> = emptyList(),
)

/** How many payment messages from one app could not be read in one month. Nothing about any single message. */
internal data class Miss(val month: String, val source: String, val reason: MissReason, val count: Int)

/** 수기 원장과 키·파일을 분리한다. 감지를 초기화해도 수기 기록은 유지된다. */
internal object DetectionStore {
    private const val ALIAS = "leap.detection.v1"
    private const val PROVIDER = "AndroidKeyStore"
    private const val ALGORITHM = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private val revision = MutableStateFlow(0L)
    val changes: StateFlow<Long> = revision.asStateFlow()

    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "detection.v1"))

    // The listener runs in this process. Close the gate on the caller's thread,
    // before waiting for either the IO dispatcher or an in-flight journal write.
    @Volatile
    var pauseRequested = false
        private set

    fun requestPause() { pauseRequested = true }

    // A positive permit can be removed even on a full disk. An old enabled
    // journal alone must never restart intake after an interrupted opt-out.
    private fun permit(context: Context) = File(context.noBackupFilesDir, "detection.allowed")

    fun missingPermit(context: Context, state: DetectionState) =
        state.enabled && !permit(context).isFile

    private fun grant(context: Context) {
        val marker = permit(context)
        check(marker.createNewFile() || marker.isFile)
    }

    // Still try the encrypted opt-out if the marker cannot be removed.
    private fun revoke(context: Context): Boolean = try {
        val marker = permit(context)
        marker.delete() || !marker.exists()
    } catch (_: SecurityException) {
        false
    }

    @Synchronized
    fun restrict(context: Context, transform: (DetectionState) -> DetectionState) {
        requestPause()
        val revoked = revoke(context)
        val state = update(context, transform)
        check(revoked)
        // Removing one of several sources may leave other sources enabled.
        if (state.enabled) grant(context)
        // On any failure stay paused until the user retries the actual operation.
        pauseRequested = false
    }

    private fun keyStore() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun key(create: Boolean): SecretKey {
        val existing = keyStore().getKey(ALIAS, null)
        if (existing is SecretKey) return existing
        check(create && existing == null)
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    @Synchronized
    fun read(context: Context): DetectionState {
        val file = file(context)
        val bytes = try {
            file.readFully()
        } catch (e: FileNotFoundException) {
            // 구형 Android에서는 중단된 쓰기를 복구할 때 백업 파일만 남을 수 있다.
            if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) throw e
            return DetectionState()
        }
        require(bytes.size >= IV_BYTES + 16)
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes, 0, IV_BYTES))
        val raw = cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES)
        return decode(JSONObject(raw.decodeToString(throwOnInvalidSequence = true)))
    }

    // 수신 서비스와 화면이 같은 잠금 안에서 최신 상태를 읽고 변경한다.
    @Synchronized
    fun update(context: Context, transform: (DetectionState) -> DetectionState): DetectionState {
        val before = read(context)
        val after = transform(before)
        if (before == after) return before

        val file = file(context)
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, key(!file.baseFile.exists()))
        check(cipher.iv.size == IV_BYTES)
        val encrypted = cipher.iv + cipher.doFinal(encode(after).toString().encodeToByteArray())
        val output = file.startWrite()
        try {
            output.write(encrypted)
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
        // 일부 기기에서는 최종 파일 교체 실패가 로그에만 남는다.
        check(file.readFully().contentEquals(encrypted))
        if (!before.enabled && after.enabled && !pauseRequested) grant(context)
        revision.value++
        return after
    }

    /** 사용자가 삭제를 확인한 뒤에만 호출한다. 손상된 파일도 복호화 없이 지울 수 있다. */
    @Synchronized
    fun clear(context: Context) {
        requestPause()
        val revoked = revoke(context)
        val file = file(context)
        file.delete()
        check(!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists() &&
            !File(file.baseFile.path + ".new").exists())
        try {
            val store = keyStore()
            if (store.containsAlias(ALIAS)) store.deleteEntry(ALIAS)
        } finally {
            // 키 보관소가 일시적으로 잠겨도 화면은 삭제된 상태를 반영한다.
            revision.value++
        }
        check(revoked)
        pauseRequested = false
    }

    // 알림 객체, 원문, 발신자, 알림 키는 저장하지 않는다.
    private fun encode(state: DetectionState): JSONObject {
        val payments = JSONArray()
        for (item in state.payments) {
            payments.put(
                JSONObject().put("id", item.id)
                    .put("merchant", item.merchantId)
                    .put("amount", item.amount)
                    .put("day", item.day)
                    .put("at", item.atMillis)
                    .put("cancelled", item.cancelled)
                    .put("channel", item.channel?.name)
                    .put("source", item.source)
                    .put("shop", item.shop)
                    .put("currency", item.currency.name.takeIf { item.currency != Currency.KRW })
                    .put("partial", true.takeIf { item.partial }),
            )
        }
        val bankEvents = JSONArray()
        for (event in state.bankEvents) {
            bankEvents.put(
                JSONObject().put("id", event.id)
                    .put("source", event.source)
                    .put("kind", event.kind.name)
                    .put("amount", event.amount)
                    .put("day", event.day)
                    .put("at", event.atMillis)
                    .put("incoming", event.incoming),
            )
        }
        val misses = JSONArray()
        for (miss in state.misses) {
            misses.put(JSONObject().put("month", miss.month).put("source", miss.source)
                .put("reason", miss.reason.name).put("count", miss.count))
        }
        // An optional field keeps version 3 readable by the previous release, which ignores it.
        // Version 4 marks a foreign amount. An older reader must stop instead of reading cents as won.
        // Version 5 marks a partial refund or a payment route added later. An older reader would drop the whole charge or fail on the name.
        val version = if (state.payments.any { it.partial || (it.channel?.ordinal ?: 0) > PaymentChannel.TOSS_PG.ordinal }) 5 else if (state.payments.any { it.currency != Currency.KRW }) 4 else 3
        return JSONObject().put("version", version)
            .put("misses", misses)
            .put("includeShops", state.includeShops)
            .put("enabled", state.enabled)
            .put("sources", JSONArray(state.sources))
            .put("payments", payments)
            .put("dismissed", JSONArray(state.dismissed))
            .put("bankApps", JSONArray(state.bankApps))
            .put("bankEvents", bankEvents)
    }

    private fun decode(data: JSONObject): DetectionState {
        val version = data.getInt("version")
        require(version in 1..5)
        fun strings(name: String): Set<String> {
            val values = data.getJSONArray(name)
            return buildSet { for (index in 0 until values.length()) add(values.getString(index)) }
        }
        val payments = data.getJSONArray("payments")
        val misses = data.optJSONArray("misses") ?: JSONArray()
        // A v1 payment selection never grants access to account activity,
        // even if the same package supports both kinds of notifications.
        val bankEvents = if (version >= 2) data.getJSONArray("bankEvents") else JSONArray()
        return DetectionState(
            enabled = data.getBoolean("enabled"),
            includeShops = version >= 3 && data.getBoolean("includeShops"),
            sources = strings("sources"),
            payments = List(payments.length()) { index ->
                val entry = payments.getJSONObject(index)
                Payment(
                    id = entry.getString("id"),
                    merchantId = entry.getString("merchant"),
                    amount = entry.getLong("amount"),
                    day = entry.getLong("day"),
                    atMillis = entry.getLong("at"),
                    cancelled = entry.getBoolean("cancelled"),
                    channel = entry.optString("channel").takeIf { it.isNotEmpty() }?.let(PaymentChannel::valueOf),
                    source = entry.optString("source").takeIf { it in paymentSources.values },
                    shop = entry.optString("shop").takeIf { it.isNotBlank() },
                    currency = if (entry.has("currency")) Currency.valueOf(entry.getString("currency")) else Currency.KRW,
                    partial = entry.has("partial") && entry.getBoolean("partial"),
                )
            },
            dismissed = strings("dismissed"),
            // Counts are only a hint. Skip a reason added by a newer release instead of locking the journal.
            misses = (0 until misses.length()).mapNotNull { index ->
                val entry = misses.getJSONObject(index)
                val reason = MissReason.entries.find { it.name == entry.getString("reason") } ?: return@mapNotNull null
                Miss(entry.getString("month"), entry.getString("source"), reason, entry.getInt("count"))
            },
            bankApps = if (version >= 2) strings("bankApps") else emptySet(),
            bankEvents = List(bankEvents.length()) { index ->
                val entry = bankEvents.getJSONObject(index)
                BankEvent(
                    id = entry.getString("id"),
                    source = entry.getString("source"),
                    kind = BankKind.valueOf(entry.getString("kind")),
                    amount = entry.getLong("amount"),
                    day = entry.getLong("day"),
                    atMillis = entry.getLong("at"),
                    incoming = entry.getBoolean("incoming"),
                )
            },
        )
    }
}
