package com.shubhpandiya.gymtrainer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class Food(val name: String, val protein: Int?, val calories: Int?)
data class Recovery(val weight: Double?, val sleep: Double?, val energy: Int, val note: String)
data class Workout(val name: String, val date: LocalDate, val movements: Map<String, List<SetEntry>>)

class Journal(context: Context) {
    private val prefs = context.getSharedPreferences("journal", Context.MODE_PRIVATE)
    private val data get() = JSONObject(prefs.getString("data", "{}")!!)

    private fun edit(change: (JSONObject) -> Unit) {
        val updated = data
        change(updated)
        check(prefs.edit().putString("data", updated.toString()).commit()) { "Could not write the on-device journal." }
    }

    var profile: Profile?
        get() = data.optJSONObject("profile")?.let {
            Profile(Goal.valueOf(it.getString("goal")), Experience.valueOf(it.getString("experience")),
                Equipment.valueOf(it.getString("equipment")), it.getInt("days"),
                it.optString("focus").takeIf(String::isNotEmpty)?.let(Muscle::valueOf), it.optBoolean("usePreset"))
        }
        set(value) {
            requireNotNull(value)
            edit { root -> root.put("profile", JSONObject()
                .put("goal", value.goal.name).put("experience", value.experience.name)
                .put("equipment", value.equipment.name).put("days", value.days)
                .put("focus", value.focus?.name ?: "").put("usePreset", value.usePreset)) }
        }

    fun draft(session: String): Map<String, List<SetEntry>> = decode(data.optJSONObject("drafts")?.optJSONObject(session))

    fun recordSet(session: String, id: String, entry: SetEntry) = edit { root ->
        val drafts = root.optJSONObject("drafts") ?: JSONObject().also { root.put("drafts", it) }
        val sets = draft(session).toMutableMap()
        sets[id] = sets[id].orEmpty() + entry
        drafts.put(session, encode(sets))
    }

    fun undoSet(session: String, id: String) = edit { root ->
        val drafts = root.getJSONObject("drafts")
        val sets = draft(session).toMutableMap()
        val remaining = sets[id].orEmpty().dropLast(1)
        if (remaining.isEmpty()) sets.remove(id) else sets[id] = remaining
        drafts.put(session, encode(sets))
    }

    fun finish(session: String, name: String, date: LocalDate) {
        val sets = draft(session)
        require(sets.isNotEmpty())
        edit { root ->
            val workouts = root.optJSONArray("workouts") ?: JSONArray().also { root.put("workouts", it) }
            workouts.put(JSONObject().put("name", name).put("date", date.toString()).put("sets", encode(sets)))
            root.getJSONObject("drafts").remove(session)
        }
    }

    fun workouts(): List<Workout> = data.optJSONArray("workouts").objects().map {
        Workout(it.getString("name"), LocalDate.parse(it.getString("date")), decode(it.getJSONObject("sets")))
    }.asReversed()

    fun foods(date: LocalDate): List<Food> = data.optJSONObject("foods")?.optJSONArray(date.toString()).objects().map {
        Food(it.getString("name"), if (it.has("protein")) it.getInt("protein") else null,
            if (it.has("calories")) it.getInt("calories") else null)
    }

    fun saveFood(date: LocalDate, food: Food) {
        val entries = foods(date) + food
        writeFoods(date, entries)
    }

    fun removeFood(date: LocalDate, index: Int) = writeFoods(date, foods(date).filterIndexed { i, _ -> i != index })

    private fun writeFoods(date: LocalDate, entries: List<Food>) = edit { root ->
        val days = root.optJSONObject("foods") ?: JSONObject().also { root.put("foods", it) }
        if (entries.isEmpty()) days.remove(date.toString()) else days.put(date.toString(), JSONArray(entries.map {
            JSONObject().put("name", it.name).put("protein", it.protein).put("calories", it.calories)
        }))
    }

    fun recovery(date: LocalDate): Recovery? = data.optJSONObject("recovery")?.optJSONObject(date.toString())?.let(::checkin)
    fun checkins(): List<Pair<LocalDate, Recovery>> = data.optJSONObject("recovery")?.let { days ->
        days.keys().asSequence().map { LocalDate.parse(it) to checkin(days.getJSONObject(it)) }
            .sortedByDescending { it.first }.toList()
    }.orEmpty()
    fun saveRecovery(date: LocalDate, recovery: Recovery) = edit { root ->
        val days = root.optJSONObject("recovery") ?: JSONObject().also { root.put("recovery", it) }
        days.put(date.toString(), JSONObject().put("weight", recovery.weight).put("sleep", recovery.sleep)
            .put("energy", recovery.energy).put("note", recovery.note))
    }

    fun clear() { check(prefs.edit().clear().commit()) { "Could not clear the on-device journal." } }

    private fun checkin(value: JSONObject) = Recovery(
        if (value.has("weight")) value.getDouble("weight") else null,
        if (value.has("sleep")) value.getDouble("sleep") else null,
        value.getInt("energy"), value.getString("note"))

    private fun encode(sets: Map<String, List<SetEntry>>) = JSONObject().apply {
        sets.forEach { (id, entries) ->
            put(id, JSONArray(entries.map { JSONObject().put("n", it.quantity).put("kg", it.kg).put("rir", it.reserve) }))
        }
    }

    private fun decode(value: JSONObject?): Map<String, List<SetEntry>> = value?.let { movements ->
        movements.keys().asSequence().associateWith { id ->
            movements.getJSONArray(id).objects().map {
                SetEntry(it.getInt("n"), it.getDouble("kg"), if (it.isNull("rir")) null else it.getInt("rir"))
            }
        }
    }.orEmpty()

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else List(length(), ::getJSONObject)
}
