package com.shubhpandiya.gymtrainer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class Food(val name: String, val protein: Int?, val calories: Int?)
data class Recovery(val weight: Double?, val sleep: Double?, val energy: Int, val note: String)
data class Workout(val name: String, val date: LocalDate, val movements: Map<String, List<SetEntry>>)
data class BodyEntry(val weight: Double? = null, val waist: Double? = null, val chest: Double? = null,
    val arm: Double? = null, val hips: Double? = null, val thigh: Double? = null) {
    val isEmpty get() = listOf(weight, waist, chest, arm, hips, thigh).all { it == null }
    companion object { val fields = listOf("weight", "waist", "chest", "arm", "hips", "thigh") }
    fun value(field: String) = when (field) {
        "weight" -> weight; "waist" -> waist; "chest" -> chest; "arm" -> arm; "hips" -> hips; "thigh" -> thigh
        else -> error(field)
    }
}

class Journal(context: Context) {
    private val prefs = context.getSharedPreferences("journal", Context.MODE_PRIVATE)
    private val data get() = JSONObject(prefs.getString("data", "{}")!!)

    init { migrateRecoveryWeights() }

    /** Body weight lived in recovery check-ins before 1.2.0; it now belongs to the body log. */
    private fun migrateRecoveryWeights() {
        val days = data.optJSONObject("recovery") ?: return
        if (days.keys().asSequence().none { days.getJSONObject(it).has("weight") }) return
        edit { root ->
            val recovery = root.getJSONObject("recovery")
            val body = root.optJSONObject("body") ?: JSONObject().also { root.put("body", it) }
            recovery.keys().asSequence().toList().forEach { day ->
                val entry = recovery.getJSONObject(day)
                if (!entry.has("weight")) return@forEach
                val target = body.optJSONObject(day) ?: JSONObject().also { body.put(day, it) }
                if (!target.has("weight")) target.put("weight", entry.getDouble("weight"))
                entry.remove("weight")
            }
        }
    }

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

    fun recovery(date: LocalDate): Recovery? = data.let { root ->
        root.optJSONObject("recovery")?.optJSONObject(date.toString())?.let { checkin(it, weightOn(root, date.toString())) }
    }
    fun checkins(): List<Pair<LocalDate, Recovery>> = data.let { root ->
        root.optJSONObject("recovery")?.let { days ->
            days.keys().asSequence().map { LocalDate.parse(it) to checkin(days.getJSONObject(it), weightOn(root, it)) }
                .sortedByDescending { it.first }.toList()
        }.orEmpty()
    }
    fun saveRecovery(date: LocalDate, recovery: Recovery) = edit { root ->
        val days = root.optJSONObject("recovery") ?: JSONObject().also { root.put("recovery", it) }
        days.put(date.toString(), JSONObject().put("sleep", recovery.sleep)
            .put("energy", recovery.energy).put("note", recovery.note))
        writeBody(root, date, (bodyOn(root, date.toString()) ?: BodyEntry()).copy(weight = recovery.weight))
    }

    fun body(): List<Pair<LocalDate, BodyEntry>> = data.optJSONObject("body")?.let { days ->
        days.keys().asSequence().map { LocalDate.parse(it) to body(days.getJSONObject(it)) }
            .filterNot { it.second.isEmpty }.sortedBy { it.first }.toList()
    }.orEmpty()
    fun body(date: LocalDate): BodyEntry? = bodyOn(data, date.toString())
    fun saveBody(date: LocalDate, entry: BodyEntry) = edit { root -> writeBody(root, date, entry) }

    fun water(date: LocalDate): Int = data.optJSONObject("water")?.optInt(date.toString()) ?: 0
    fun addWater(date: LocalDate, ml: Int) = edit { root ->
        val days = root.optJSONObject("water") ?: JSONObject().also { root.put("water", it) }
        val total = (days.optInt(date.toString()) + ml).coerceIn(0, 20_000)
        if (total == 0) days.remove(date.toString()) else days.put(date.toString(), total)
    }
    var waterGoal: Int
        get() = data.optJSONObject("settings")?.optInt("waterGoal", 2500) ?: 2500
        set(value) { require(value in 500..8000); setting { it.put("waterGoal", value) } }
    var voiceCues: Boolean
        get() = data.optJSONObject("settings")?.optBoolean("voice") ?: false
        set(value) { setting { it.put("voice", value) } }

    var reminders: ReminderSettings
        get() = data.optJSONObject("reminders")?.let { r ->
            ReminderSettings(r.optBoolean("enabled"),
                r.optJSONArray("days").let { a -> if (a == null) emptySet() else List(a.length()) { java.time.DayOfWeek.of(a.getInt(it)) }.toSet() },
                r.optInt("hour", 18), r.optInt("minute", 0))
        } ?: ReminderSettings()
        set(value) = edit { root ->
            root.put("reminders", JSONObject().put("enabled", value.enabled).put("hour", value.hour).put("minute", value.minute)
                .put("days", JSONArray(value.days.map { it.value }.sorted())))
        }

    private fun setting(change: (JSONObject) -> Unit) = edit { root ->
        change(root.optJSONObject("settings") ?: JSONObject().also { root.put("settings", it) })
    }
    private fun bodyOn(root: JSONObject, day: String) = root.optJSONObject("body")?.optJSONObject(day)?.let(::body)
    private fun weightOn(root: JSONObject, day: String) = bodyOn(root, day)?.weight
    private fun body(value: JSONObject): BodyEntry {
        fun d(key: String) = if (value.has(key)) value.getDouble(key) else null
        return BodyEntry(d("weight"), d("waist"), d("chest"), d("arm"), d("hips"), d("thigh"))
    }
    private fun writeBody(root: JSONObject, date: LocalDate, entry: BodyEntry) {
        val days = root.optJSONObject("body") ?: JSONObject().also { root.put("body", it) }
        if (entry.isEmpty) days.remove(date.toString())
        else days.put(date.toString(), JSONObject().apply { BodyEntry.fields.forEach { put(it, entry.value(it)) } })
    }

    fun clear() { check(prefs.edit().clear().commit()) { "Could not clear the on-device journal." } }

    private fun checkin(value: JSONObject, weight: Double?) = Recovery(
        weight ?: if (value.has("weight")) value.getDouble("weight") else null,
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
