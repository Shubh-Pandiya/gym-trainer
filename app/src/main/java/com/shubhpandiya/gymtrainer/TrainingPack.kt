package com.shubhpandiya.gymtrainer

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class Ranking(val criteria: String, val ids: List<String>)
data class Tier(val gear: Set<String>, val limitations: String)
data class ProgressionGuide(val start: String, val rule: String, val stall: String)
data class Slot(val byTier: Map<String, String?>, val sets: Int)
data class TrainingDay(val day: Int, val name: String, val slots: List<Slot>)
data class Split(val id: String, val name: String, val progression: String, val days: List<TrainingDay>)
data class Reference(val title: String, val url: String)
data class Guide(val title: String, val steps: List<String>, val references: List<String>)
data class MealPattern(val title: String, val meals: List<Pair<String, String>>)
data class ActivityFactor(val label: String, val factor: Double)
data class NutritionGoal(val id: String, val adjustments: List<Int>, val protein: List<Double>, val fat: List<Double>, val note: String)
data class NutritionGuide(val factors: List<ActivityFactor>, val energyInstructions: List<String>,
    val goals: Map<String, NutritionGoal>, val macros: List<String>, val timing: List<String>,
    val meals: List<MealPattern>, val references: List<String>)
data class Guidance(val audience: String, val boundaries: List<String>, val references: Map<String, Reference>,
    val nutrition: NutritionGuide, val recovery: List<Guide>, val physique: List<Guide>)

class TrainingPack private constructor(
    val exercises: Map<String, Exercise>, val muscles: Map<String, String>, val gear: Map<String, String>,
    val rankings: Map<Muscle, Ranking>, val tiers: Map<String, Tier>, val progressions: Map<String, ProgressionGuide>,
    val splits: Map<String, Split>, val guidance: Guidance
) {
    companion object {
        private val goalIds = Goal.entries.mapNotNull { it.contentId }
        private fun group(value: String) = Muscle.valueOf(value.uppercase(Locale.ROOT))
        private fun JSONObject.list(name: String) = getJSONArray(name).let { values -> List(values.length(), values::getJSONObject) }
        private fun JSONObject.strings(name: String) = getJSONArray(name).strings()
        private fun JSONArray.strings() = List(length(), ::getString)
        private fun JSONArray.ints() = List(length(), ::getInt)
        private fun JSONArray.numbers() = List(length(), ::getDouble)
        private fun <K, V> List<JSONObject>.index(key: (JSONObject) -> K, value: (JSONObject) -> V): Map<K, V> =
            associate { key(it) to value(it) }.also { require(it.size == size) { "Duplicate content ID" } }
        private fun labels(root: JSONObject, name: String) =
            root.list(name).index({ it.getString("id") }, { it.getString("label") })

        fun load(read: (String) -> String): TrainingPack {
            fun file(name: String) = JSONObject(read("$name.v1.json")).also {
                require(it.getInt("schema_version") == 1) { "Unsupported $name schema version" }
            }
            val e = file("exercises")
            val p = file("programs")
            val g = file("guidance")
            val muscles = labels(e, "muscles")
            val gear = labels(e, "gear")
            val exercises = e.list("exercises").index({ it.getString("id") }) { x ->
                val unit = x.getString("unit")
                require(unit == "reps" || unit == "seconds")
                Exercise(x.getString("id"), x.getString("name"), group(x.getString("group")),
                    Pattern.valueOf(x.getString("pattern").uppercase(Locale.ROOT)), x.strings("gear"),
                    x.strings("primary_muscles"), x.strings("secondary_muscles"), x.strings("form"),
                    x.strings("mistakes"), x.getString("regression"), x.getString("progression"), x.strings("alternatives"),
                    unit == "seconds", x.getBoolean("per_side"), goalIds.associateWith { id ->
                        val data = x.getJSONObject("prescriptions").getJSONObject(id)
                        Prescription(data.getInt("sets"), data.getInt("low"), data.getInt("high"), data.getInt("rest_seconds"),
                            if (data.isNull("reserve")) null else data.getInt("reserve"),
                            if (data.isNull("tempo")) null else data.getJSONArray("tempo").ints()).also {
                            require(it.sets > 0 && it.low > 0 && it.high >= it.low && it.rest > 0 &&
                                (it.reserve == null) == (unit == "seconds") && (it.reserve == null || it.reserve in 0..10) &&
                                (it.tempo?.size ?: 4) == 4) { "Invalid prescription for ${x.getString("id")}" }
                        }
                    })
            }
            require(exercises.keys.containsAll(Training.legacyOrder.values.flatten() + "plank")) { "Legacy exercise missing" }
            exercises.values.forEach {
                require(gear.keys.containsAll(it.gear) && muscles.keys.containsAll(it.primary + it.secondary) &&
                    exercises.keys.containsAll(it.alternatives) && it.primary.isNotEmpty() && it.cues.isNotEmpty()) {
                    "Invalid exercise references for ${it.id}"
                }
            }
            val rankings = e.list("rankings").index({ group(it.getString("group")) }) {
                Ranking(it.getString("criteria"), it.strings("exercise_ids"))
            }
            require(rankings.keys == Muscle.entries.toSet() && rankings.values.all { it.ids.isNotEmpty() && exercises.keys.containsAll(it.ids) })
            val tiers = p.list("equipment_tiers").index({ it.getString("id") }) {
                Tier(it.strings("gear").toSet(), it.getString("limitations"))
            }
            require(tiers.keys == Equipment.entries.map { it.contentId }.toSet() && tiers.values.all { gear.keys.containsAll(it.gear) })
            require(tiers.values.all { tier -> Training.legacyOrder.values.all { ids ->
                ids.any { tier.gear.containsAll(exercises.getValue(it).gear) }
            } }) { "Custom schedule references unavailable gear" }
            val progressions = p.list("progressions").index({ it.getString("id") }) {
                ProgressionGuide(it.getString("start"), it.getString("rule"), it.getString("stall"))
            }
            require(progressions.keys.containsAll(listOf("maintain-in-deficit", "learn-reps", "strength-top-range", "double-progression")))
            val splits = p.list("splits").index({ it.getString("id") }) { s ->
                Split(s.getString("id"), s.getString("name"), s.getString("progression_id"), s.list("days").map { day ->
                    TrainingDay(day.getInt("day"), day.getString("name"), day.list("slots").map { slot ->
                        val ids = slot.getJSONObject("exercise_by_tier")
                        val role = slot.getString("role")
                        require(role in listOf("accessory", "main"))
                        Slot(tiers.mapValues { (tierId, tier) ->
                            require(ids.has(tierId))
                            if (ids.isNull(tierId)) { require(role == "accessory"); null }
                            else ids.getString(tierId).also { require(tier.gear.containsAll(exercises.getValue(it).gear)) }
                        }, slot.getInt("sets").also { require(it > 0) })
                    })
                }).also { split ->
                    require(split.id == "${s.getString("goal")}-${s.getString("level")}" &&
                        split.progression in progressions && split.days.size in 2..5 &&
                        split.days.map { it.day }.distinct().size == split.days.size && split.days.all { it.day in 0..6 })
                    require(split.days.all { day -> tiers.keys.all { tier ->
                        val ids = day.slots.mapNotNull { it.byTier.getValue(tier) }
                        ids.isNotEmpty() && ids.distinct().size == ids.size
                    } })
                }
            }
            require(splits.keys == goalIds.flatMap { goal -> Experience.entries.map { "$goal-${it.contentId}" } }.toSet())
            return TrainingPack(exercises, muscles, gear, rankings, tiers, progressions, splits, guidance(g))
        }

        private fun guidance(root: JSONObject): Guidance {
            val references = root.list("references").index({ it.getString("id") }) {
                Reference(it.getString("title"), it.getString("url").also { url ->
                    val uri = java.net.URI(url)
                    require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null)
                })
            }
            fun refs(value: JSONObject) = value.strings("references").also { require(references.keys.containsAll(it)) }
            fun guides(key: String) = root.list(key).map { Guide(it.getString("title"), it.strings("steps"), refs(it)) }
            val n = root.getJSONObject("nutrition")
            val energy = n.getJSONObject("energy")
            val nutrition = NutritionGuide(energy.list("activity_factors").map {
                ActivityFactor(it.getString("label"), it.getDouble("factor").also { factor -> require(factor in 1.0..2.5) })
            }, energy.strings("instructions"), n.list("goals").index({ it.getString("id") }) {
                NutritionGoal(it.getString("id"), it.getJSONArray("kcal_adjustment").ints(),
                    it.getJSONArray("protein_g_per_kg").numbers(), it.getJSONArray("fat_energy_fraction").numbers(),
                    it.getString("note"))
            }, n.getJSONObject("macros").strings("instructions"), n.strings("protein_timing"), n.list("meal_patterns").map {
                MealPattern(it.getString("title"), it.list("meals").map { meal -> meal.getString("name") to meal.getString("foods") })
            }, refs(n))
            require(nutrition.factors.isNotEmpty() && nutrition.goals.keys == goalIds.toSet() && nutrition.goals.values.all {
                it.adjustments.size == 2 && it.protein.size == 2 && it.fat.size == 2 &&
                    it.adjustments.first() <= it.adjustments.last() && it.protein.first() in 1.0..3.0 && it.fat.first() in 0.15..0.45
            })
            val audience = root.getJSONObject("audience")
            return Guidance(audience.getString("intended"), audience.strings("boundaries"), references, nutrition,
                guides("recovery"), guides("physique"))
        }
    }
}
