package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.CustomSpace
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.PlanSnapshot
import io.github.xkg4real.leap.date.YearMonth
import org.json.JSONArray
import org.json.JSONObject

// Part of the encrypted ledger. No assistant transcript, notification text or bank credentials.
internal fun JSONObject.putPlanning(ledger: Ledger): JSONObject {
    put("tasks", JSONArray(ledger.tasks.map { task ->
        JSONObject().put("id", task.id).put("title", task.title)
            .put("dueDay", task.dueDay).put("monthly", task.monthly)
            .put("remind", task.remind).put("goalId", task.goalId)
            .put("anchorDay", task.anchorDay).put("completedDays", JSONArray(task.completedDays))
            .put("ideaKey", task.ideaKey)
    }))
    put("spaces", JSONArray(ledger.spaces.map { space ->
        JSONObject().put("id", space.id).put("title", space.title)
            .put("goalIds", JSONArray(space.goalIds)).put("planIds", JSONArray(space.planIds))
            .put("snapshots", JSONArray(space.snapshots.map { plan ->
                JSONObject().put("day", plan.day).put("salary", plan.salary)
                    .put("expenses", plan.expenses).put("savings", plan.savings).put("cma", plan.cma)
            }))
    }))
    put("ideaPauses", JSONObject(ledger.ideaPauses))
    if (ledger.holdings.isNotEmpty()) put("assets", JSONArray(ledger.holdings.map { item ->
        JSONObject().put("id", item.id).put("kind", item.kind.name).put("name", item.name)
            .put("history", JSONObject(item.history.entries.associate { it.key.toString() to it.value }))
            .put("checkedDay", item.checkedDay).put("maturity", item.maturity).put("remind", item.remind)
    }))
    return this
}

private fun JSONArray.ids(): Set<String> = List(length()) { getString(it) }.toSet().also {
    require(it.size == length())
}

internal fun JSONObject.readPlanning(base: Ledger): Ledger {
    val tasks = getJSONArray("tasks")
    val spaces = getJSONArray("spaces")
    val pauses = getJSONObject("ideaPauses")
    return base.copy(
        tasks = List(tasks.length()) { i ->
            val item = tasks.getJSONObject(i)
            val history = item.getJSONArray("completedDays")
            CheckTask(
                id = item.getString("id"), title = item.getString("title"), dueDay = item.getLong("dueDay"),
                monthly = item.getBoolean("monthly"), remind = item.getBoolean("remind"),
                goalId = if (item.has("goalId")) item.getString("goalId") else null,
                anchorDay = item.getInt("anchorDay"), completedDays = List(history.length()) { history.getLong(it) },
                ideaKey = if (item.has("ideaKey")) item.getString("ideaKey") else null,
            )
        },
        spaces = List(spaces.length()) { i ->
            val item = spaces.getJSONObject(i)
            val plans = item.getJSONArray("snapshots")
            CustomSpace(
                id = item.getString("id"), title = item.getString("title"),
                goalIds = item.getJSONArray("goalIds").ids(), planIds = item.getJSONArray("planIds").ids(),
                snapshots = List(plans.length()) { j ->
                    val plan = plans.getJSONObject(j)
                    PlanSnapshot(day = plan.getLong("day"), salary = plan.getLong("salary"),
                        expenses = plan.getLong("expenses"),
                        savings = if (plan.has("savings")) plan.getLong("savings") else null,
                        cma = if (plan.has("cma")) plan.getLong("cma") else null)
                },
            )
        },
        holdings = if (!has("assets")) emptyList() else getJSONArray("assets").let { assets ->
            List(assets.length()) { i ->
                val item = assets.getJSONObject(i)
                val history = item.getJSONObject("history")
                Holding(
                    id = item.getString("id"), kind = AssetKind.valueOf(item.getString("kind")), name = item.getString("name"),
                    history = history.keys().asSequence().associate { YearMonth.parse(it) to history.getLong(it) },
                    checkedDay = item.getLong("checkedDay"), remind = item.getBoolean("remind"),
                    maturity = if (item.has("maturity")) item.getLong("maturity") else null,
                )
            }
        },
        ideaPauses = pauses.keys().asSequence().associateWith { pauses.getLong(it) },
    )
}
