package io.github.xkg4real.leap.followup

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.CustomSpace
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.MAX_EXPENSES
import io.github.xkg4real.leap.concept.MAX_HOLDINGS
import io.github.xkg4real.leap.concept.MAX_PRICE
import io.github.xkg4real.leap.date.YearMonth
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val bankMonth = Regex("[0-9]{4}-(0[1-9]|1[0-2])")

internal data class Ledger(
    val records: List<FollowUp>,
    val expenses: List<Expense>,
    val bankPlans: List<BankPlan> = emptyList(),
    val goals: List<Goal> = emptyList(),
    val tasks: List<CheckTask> = emptyList(),
    val spaces: List<CustomSpace> = emptyList(),
    val ideaPauses: Map<String, Long> = emptyMap(),
    val holdings: List<Holding> = emptyList(),
) {
    init {
        require(records.distinctBy { it.id }.size == records.size)
        require(expenses.distinctBy { it.id }.size == expenses.size)
        require(expenses.size <= MAX_EXPENSES && expenses.all { it.amount in 0..MAX_PRICE && it.day in 1..31 })
        require(holdings.size <= MAX_HOLDINGS && holdings.distinctBy { it.id }.size == holdings.size)
        val goalIds = goals.map { it.id }.toSet()
        require(goalIds.size == goals.size)
        require(tasks.distinctBy { it.id }.size == tasks.size)
        require(tasks.all { it.goalId == null || it.goalId in goalIds })
        require(spaces.distinctBy { it.id }.size == spaces.size)
        val byId = bankPlans.associateBy { it.id }
        require(spaces.all { goalIds.containsAll(it.goalIds) && byId.keys.containsAll(it.planIds) })
        for (goal in goals) {
            require(goal.planIds.all { byId[it]?.let(goal.kind::accepts) == true })
        }
        val ids = mutableSetOf<String>()
        val events = mutableSetOf<String>()
        for (plan in bankPlans) {
            require(ids.add(plan.id))
            plan.eventId?.let { require(it.isNotBlank() && events.add(it)) }
            plan.checkedMonth?.let { require(bankMonth.matches(it)) }
        }
    }
}

/** 소규모 수기 기록 전용. 수집 시험 파일과 공유하지 않는다. 밖으로 나가는 길은 사용자가 비밀번호로 잠가 만드는 [BackupFile]뿐이다. */
internal object FollowUpStore {
    private const val ALIAS = "leap.followup.v1"
    private const val PROVIDER = "AndroidKeyStore"
    private const val ALGORITHM = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12

    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "follow-ups.v1"))

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        val existing = store.getKey(ALIAS, null)
        if (existing is SecretKey) return existing
        // 이전 파일을 열지 못하더라도 새 키나 빈 목록으로 덮지 않는다.
        check(create)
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

    fun load(context: Context): List<FollowUp> = read(context).records

    @Synchronized
    fun read(context: Context): Ledger {
        val file = file(context)
        // 구형 Android에서는 중단된 쓰기를 복구할 때 .bak 파일만 남아 있을 수 있다.
        val bytes = try {
            file.readFully()
        } catch (e: FileNotFoundException) {
            if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) throw e
            return Ledger(emptyList(), emptyList())
        }
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes, 0, IV_BYTES))
        return decode(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString())
    }

    /** 파일과 백업이 함께 쓰는 형식. */
    fun decode(raw: String): Ledger {
        // 이전 원장은 읽을 때 다시 쓰지 않는다. v3에서 입출금 일정, v4에서 목표, v5에서 점검·공간·제안 보류를 추가했다.
        // v6은 v5에 계정별 구독, 직접 추가한 항목, 외화를 더한 형식이다. 이 가운데 하나라도 있을 때만 v6으로 쓴다.
        // v7은 v6에 결제 주기, 무료 체험, 다른 요금에 포함된 구독, 연결한 상점 이름, 자산 금액을 더한 형식이다. 쓸 때만 v7이 된다.
        val data = if (raw.startsWith("[")) null else JSONObject(raw).also { require(it.getInt("version") in 2..7) }
        val entries = data?.getJSONArray("records") ?: JSONArray(raw)
        val costs = data?.getJSONArray("expenses") ?: JSONArray()
        val plans = if (data != null && data.getInt("version") >= 3) data.getJSONArray("bankPlans") else JSONArray()
        val bankPlans = List(plans.length()) { index ->
            val entry = plans.getJSONObject(index)
            BankPlan(
                id = entry.getString("id"),
                kind = BankKind.valueOf(entry.getString("kind")),
                label = entry.getString("label"),
                amount = entry.getLong("amount"),
                day = entry.getInt("day"),
                remind = entry.getBoolean("remind"),
                eventId = if (entry.has("eventId")) entry.getString("eventId") else null,
                checkedMonth = if (entry.has("checkedMonth")) entry.getString("checkedMonth") else null,
            )
        }
        val expenses = List(costs.length()) { index ->
            val entry = costs.getJSONObject(index)
            val id = entry.getString("id")
            Expense(id, entry.getString("name"), entry.getLong("amount"),
                entry.getInt("day"), entry.getBoolean("fixed"), remind = entry.optBoolean("remind", false),
                excludedFrom = if (entry.has("excludedFrom")) YearMonth.parse(entry.getString("excludedFrom")) else null,
                service = if (entry.has("service")) entry.getString("service") else id,
                label = if (entry.has("label")) entry.getString("label") else "",
                currency = if (entry.has("currency")) Currency.valueOf(entry.getString("currency")) else Currency.KRW,
                merchant = if (entry.has("merchant")) entry.getString("merchant") else "",
                every = if (entry.has("every")) entry.getInt("every") else 1,
                first = if (entry.has("first")) entry.getLong("first") else null,
                trial = entry.has("trial") && entry.getBoolean("trial"),
                aliases = if (entry.has("aliases")) entry.getJSONArray("aliases").let { names -> List(names.length()) { names.getString(it) }.toSet() }
                    else emptySet())
        }
        val records = List(entries.length()) { index ->
            val entry = entries.getJSONObject(index)
            FollowUp(
                id = entry.getString("id"),
                serviceId = entry.getString("service"),
                channel = BillingChannel.valueOf(entry.getString("channel")),
                requestedDay = entry.getLong("requested"),
                dueDay = entry.getLong("due"),
                remind = entry.getBoolean("remind"),
                outcome = Outcome.valueOf(entry.getString("outcome")),
                checkedDay = if (entry.has("checked")) entry.getLong("checked") else null,
                checkedAtMillis = if (entry.has("checkedAt")) entry.getLong("checkedAt") else null,
            )
        }
        val goals = if (data != null && data.getInt("version") >= 4) data.getJSONArray("goals") else JSONArray()
        val base = Ledger(records, expenses, bankPlans, List(goals.length()) { index ->
            val entry = goals.getJSONObject(index)
            val links = entry.getJSONArray("planIds")
            val ids = List(links.length()) { links.getString(it) }.toSet()
            require(ids.size == links.length())
            val months = entry.getJSONObject("history")
            Goal(
                id = entry.getString("id"), title = entry.getString("title"),
                kind = GoalKind.valueOf(entry.getString("kind")), target = entry.getLong("target"),
                start = YearMonth.parse(entry.getString("start")), deadline = YearMonth.parse(entry.getString("deadline")),
                planIds = ids, history = months.keys().asSequence().associate { YearMonth.parse(it) to months.getLong(it) },
            )
        })
        return if (data != null && data.getInt("version") >= 5) data.readPlanning(base) else base
    }

    @Synchronized
    fun save(context: Context, records: List<FollowUp>) {
        write(context, read(context).copy(records = records))
    }

    // 두 창에서 편집하거나 파일이 손상돼도 예전 화면이 새 원장을 덮어쓰지 않게 한다.
    @Synchronized
    fun writeIfCurrent(context: Context, expected: Ledger, next: Ledger): Boolean {
        if (read(context) != expected) return false
        write(context, next)
        return true
    }

    /** 사용자가 백업 내용을 확인한 뒤에만 부른다. 지금 파일을 열 수 없을 때만 파일과 키를 새로 만든다. */
    @Synchronized
    fun replace(context: Context, ledger: Ledger) {
        if (runCatching { read(context) }.isFailure) {
            val file = file(context)
            file.delete()
            check(!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists())
            KeyStore.getInstance(PROVIDER).apply { load(null) }.deleteEntry(ALIAS)
        }
        write(context, ledger)
        check(read(context) == ledger)
    }

    fun encode(ledger: Ledger): String {
        val entries = JSONArray()
        for (record in ledger.records) {
            entries.put(
                JSONObject().put("id", record.id)
                    .put("service", record.serviceId)
                    .put("channel", record.channel.name)
                    .put("requested", record.requestedDay)
                    .put("due", record.dueDay)
                    .put("remind", record.remind)
                    .put("outcome", record.outcome.name)
                    .put("checked", record.checkedDay)
                    .put("checkedAt", record.checkedAtMillis),
            )
        }
        val costs = JSONArray()
        for (item in ledger.expenses) {
            costs.put(JSONObject().put("id", item.id).put("name", item.name).put("amount", item.amount)
                .put("day", item.day).put("fixed", item.fixed).put("remind", item.remind)
                .put("excludedFrom", item.excludedFrom?.toString())
                .put("service", item.service.takeIf { it != item.id })
                .put("label", item.label.ifEmpty { null }).put("merchant", item.merchant.ifEmpty { null })
                .put("currency", item.currency.name.takeIf { item.currency != Currency.KRW })
                .put("every", item.every.takeIf { it != 1 }).put("first", item.first).put("trial", true.takeIf { item.trial })
                .put("aliases", item.aliases.takeIf { it.isNotEmpty() }?.let(::JSONArray)))
        }
        val plans = JSONArray()
        for (plan in ledger.bankPlans) {
            plans.put(
                JSONObject().put("id", plan.id).put("kind", plan.kind.name).put("label", plan.label)
                    .put("amount", plan.amount).put("day", plan.day).put("remind", plan.remind)
                    .put("eventId", plan.eventId).put("checkedMonth", plan.checkedMonth),
            )
        }
        val goals = JSONArray()
        for (goal in ledger.goals) {
            val history = JSONObject()
            goal.history.forEach { (month, amount) -> history.put(month.toString(), amount) }
            goals.put(JSONObject().put("id", goal.id).put("title", goal.title).put("kind", goal.kind.name)
                .put("target", goal.target).put("start", goal.start.toString()).put("deadline", goal.deadline.toString())
                .put("planIds", JSONArray(goal.planIds)).put("history", history))
        }
        val extended = ledger.expenses.any { it.service != it.id || it.label.isNotEmpty() || it.currency != Currency.KRW }
        val scheduled = ledger.expenses.any { it.every != 1 || it.first != null || it.included || it.aliases.isNotEmpty() } ||
            ledger.holdings.isNotEmpty()
        return when {
            scheduled || extended -> JSONObject().put("version", if (scheduled) 7 else 6).put("records", entries).put("expenses", costs)
                .put("bankPlans", plans).put("goals", goals).putPlanning(ledger).toString()
            ledger.tasks.isNotEmpty() || ledger.spaces.isNotEmpty() || ledger.ideaPauses.isNotEmpty() ->
                JSONObject().put("version", 5).put("records", entries).put("expenses", costs)
                    .put("bankPlans", plans).put("goals", goals).putPlanning(ledger).toString()
            ledger.goals.isNotEmpty() -> JSONObject().put("version", 4).put("records", entries)
                .put("expenses", costs).put("bankPlans", plans).put("goals", goals).toString()
            ledger.bankPlans.isNotEmpty() -> JSONObject().put("version", 3).put("records", entries)
                .put("expenses", costs).put("bankPlans", plans).toString()
            ledger.expenses.isNotEmpty() -> JSONObject().put("version", 2)
                .put("records", entries).put("expenses", costs).toString()
            else -> entries.toString()
        }
    }

    @Synchronized
    fun write(context: Context, ledger: Ledger) {
        val file = file(context)
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, key(!file.baseFile.exists()))
        check(cipher.iv.size == IV_BYTES)
        val encrypted = cipher.iv + cipher.doFinal(encode(ledger).encodeToByteArray())
        val output = file.startWrite()
        try {
            output.write(encrypted)
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
    }
}
