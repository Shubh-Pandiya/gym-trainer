package com.shubhpandiya.gymtrainer

enum class Goal(val label: String, val contentId: String?) {
    MUSCLE("Build muscle", "hypertrophy"), STRENGTH("Get stronger", "strength"),
    FITNESS("General fitness", null), FAT_LOSS("Lose fat", "fat-loss")
}
enum class Experience(val label: String, val contentId: String) {
    NEW("Beginner", "beginner"), TRAINED("Intermediate", "intermediate"), ADVANCED("Advanced", "advanced")
}
enum class Equipment(val label: String, val contentId: String) {
    GYM("Full gym", "gym"), DUMBBELLS("Dumbbells", "dumbbells"), BODY("Bodyweight", "bodyweight")
}
enum class Muscle(val label: String) {
    CHEST("Chest"), BACK("Back"), SHOULDERS("Shoulders"), ARMS("Arms"),
    QUADS("Quads"), GLUTES("Glutes"), HAMSTRINGS("Hamstrings"), CALVES("Calves"), CORE("Core")
}
enum class Pattern { PRESS, PULL, DELT, ARM, SQUAT, HIP, HAMSTRING, CALF, CORE }

data class Profile(val goal: Goal, val experience: Experience, val equipment: Equipment, val days: Int,
    val focus: Muscle?, val usePreset: Boolean = false) {
    init { require(days in 2..5) }
}
data class Exercise(
    val id: String, val name: String, val muscle: Muscle, val pattern: Pattern,
    val gear: List<String>, val primary: List<String>, val secondary: List<String>,
    val cues: List<String>, val mistakes: List<String>, val easier: String, val harder: String,
    val alternatives: List<String>, val seconds: Boolean, val perSide: Boolean,
    val prescriptions: Map<String, Prescription>
)
data class Prescription(val sets: Int, val low: Int, val high: Int, val rest: Int, val reserve: Int?, val tempo: List<Int>? = null)
data class Session(val name: String, val day: Int, val exercises: List<Exercise>, val sets: Map<String, Int> = emptyMap())
data class SetEntry(val quantity: Int, val kg: Double, val reserve: Int?)

class Training(private val pack: TrainingPack) {
    val library get() = pack.exercises.values
    fun available(exercise: Exercise, equipment: Equipment) = pack.tiers.getValue(equipment.contentId).gear.containsAll(exercise.gear)
    fun limitations(equipment: Equipment) = pack.tiers.getValue(equipment.contentId).limitations
    fun gear(exercise: Exercise) = exercise.gear.joinToString(", ") { pack.gear.getValue(it) }.ifBlank { "No equipment" }
    fun muscleNames(ids: List<String>) = ids.joinToString(", ") { pack.muscles.getValue(it) }
    fun exercise(id: String) = pack.exercises.getValue(id)
    fun alternatives(exercise: Exercise, equipment: Equipment) =
        exercise.alternatives.map(::exercise).filter { available(it, equipment) }
    fun ranking(muscle: Muscle) = pack.rankings.getValue(muscle)

    fun preset(profile: Profile): Split? = pack.splits["${profile.goal.contentId}-${profile.experience.contentId}"]
    fun activePreset(profile: Profile) = preset(profile)?.takeIf { profile.usePreset && it.days.size == profile.days }
    fun progressionGuide(profile: Profile) = pack.progressions.getValue(activePreset(profile)?.progression
        ?: when {
            profile.goal == Goal.FAT_LOSS -> "maintain-in-deficit"
            profile.experience == Experience.NEW -> "learn-reps"
            profile.goal == Goal.STRENGTH -> "strength-top-range"
            else -> "double-progression"
        })

    fun prescription(profile: Profile, exercise: Exercise, session: Session? = null): Prescription {
        val compound = exercise.pattern in setOf(Pattern.PRESS, Pattern.PULL, Pattern.SQUAT, Pattern.HIP)
        val standard = exercise.prescriptions.getValue(profile.goal.contentId ?: "hypertrophy")
        val target = if (profile.goal == Goal.FITNESS && !exercise.seconds)
            standard.copy(low = 10, high = 15, rest = if (compound) 90 else 60, reserve = 3)
        else standard
        val sets = session?.sets?.get(exercise.id) ?: if (session == null && profile.goal != Goal.FITNESS) target.sets
            else if (profile.experience != Experience.NEW && (compound || profile.focus == exercise.muscle)) 3 else 2
        return target.copy(sets = sets, reserve = target.reserve?.let { if (profile.experience == Experience.NEW) maxOf(3, it) else it })
    }

    fun plan(profile: Profile): List<Session> {
        activePreset(profile)?.let { split ->
            return split.days.map { day ->
                val work = day.slots.mapNotNull { slot -> slot.byTier.getValue(profile.equipment.contentId)?.let { exercise(it) to slot.sets } }
                Session(day.name, day.day, work.map { it.first }, work.associate { (exercise, sets) -> exercise.id to sets })
            }
        }
        // Preserve custom weeks and their draft exercise IDs across upgrades.
        val upper = listOf(Pattern.PRESS, Pattern.PULL, Pattern.DELT, Pattern.ARM)
        val lower = listOf(Pattern.SQUAT, Pattern.HIP, Pattern.HAMSTRING, Pattern.CALF, Pattern.CORE)
        val fullA = listOf(Pattern.SQUAT, Pattern.PRESS, Pattern.PULL, Pattern.HAMSTRING, Pattern.CORE)
        val fullB = listOf(Pattern.HIP, Pattern.PULL, Pattern.PRESS, Pattern.DELT, Pattern.CALF)
        val fullC = listOf(Pattern.SQUAT, Pattern.PRESS, Pattern.PULL, Pattern.ARM, Pattern.CORE)
        val layouts = when (profile.days) {
            2 -> listOf(0 to ("Full body A" to (fullA + Pattern.ARM)), 3 to ("Full body B" to fullB))
            3 -> listOf(0 to ("Full body A" to fullA), 2 to ("Full body B" to fullB), 4 to ("Full body C" to fullC))
            4 -> listOf(0 to ("Upper A" to upper), 1 to ("Lower A" to lower), 3 to ("Upper B" to upper), 4 to ("Lower B" to lower))
            else -> listOf(0 to ("Upper A" to upper), 1 to ("Lower A" to lower), 3 to ("Upper B" to upper),
                4 to ("Lower B" to lower), 6 to ("Technique & core" to listOf(Pattern.CORE, Pattern.CALF)))
        }
        return layouts.map { (day, block) ->
            val (name, patterns) = block
            val movements = patterns.map { pattern ->
                legacyOrder.getValue(pattern).map(::exercise).first { available(it, profile.equipment) }
            }
            Session(name, day, movements.sortedBy { if (it.muscle == profile.focus) 0 else 1 })
        }
    }

    fun progression(target: Prescription, sets: List<SetEntry>, exercise: Exercise,
        previous: List<SetEntry>, profile: Profile): String {
        if (sets.size < target.sets) return "Build consistency: complete the planned sets with clean form."
        val reserve = target.reserve
        fun quality(entry: SetEntry) = reserve == null || (entry.reserve ?: -1) >= reserve
        fun ready(entries: List<SetEntry>) = entries.size >= target.sets &&
            entries.all { it.quantity >= target.high && quality(it) } && entries.map { it.kg }.distinct().size == 1
        if (sets.any { !quality(it) || it.quantity < target.low })
            return "Keep the load steady or use an easier variation. Stop before form breaks down."
        if (exercise.seconds) return if (ready(sets)) "If position and breathing stayed steady, try a slightly harder hold."
            else "Keep the same variation. Add up to five seconds within the range only if position and breathing stay steady."
        if (ready(sets)) {
            if (profile.goal == Goal.FAT_LOSS) return "Maintaining performance is enough. Consider a small increase only if recovery is good."
            if (profile.experience == Experience.NEW && (!ready(previous) || previous.first().kg != sets.first().kg))
                return "Repeat these clean top-range sets at the same load once more before increasing."
            return if (sets.first().kg == 0.0) "If this still feels easy next time, try a slightly harder variation."
            else "If form stays clean, try the smallest available weight increase next time and start near the low end."
        }
        return "Keep the load steady. Add a clean rep to a set only if you still have enough in reserve."
    }

    companion object {
        val legacyOrder = mapOf(
            Pattern.PRESS to listOf("bench", "floor-press", "pushup"),
            Pattern.PULL to listOf("pulldown", "row", "prone-w"),
            Pattern.DELT to listOf("cable-raise", "lateral-raise", "pike"),
            Pattern.ARM to listOf("cable-extension", "curl", "close-pushup"),
            Pattern.SQUAT to listOf("leg-press", "goblet", "chair-squat"),
            Pattern.HIP to listOf("hip-thrust", "loaded-bridge", "bridge"),
            Pattern.HAMSTRING to listOf("ham-curl", "rdl", "ham-walk"),
            Pattern.CALF to listOf("calf-machine", "calf-db", "calf"),
            Pattern.CORE to listOf("deadbug", "plank")
        )
    }
}
