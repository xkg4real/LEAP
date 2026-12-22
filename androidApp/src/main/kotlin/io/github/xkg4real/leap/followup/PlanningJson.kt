package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.CustomSpace
import io.github.xkg4real.leap.concept.PlanSnapshot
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
        ideaPauses = pauses.keys().asSequence().associateWith { pauses.getLong(it) },
    )
}
