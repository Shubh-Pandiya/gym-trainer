package com.shubhpandiya.gymtrainer

internal data class GuidedStep(val exercise: Exercise, val set: Int, val sets: Int)

/** The next unlogged working set, derived from the saved draft so resuming never repeats a logged set. */
internal fun nextGuidedStep(work: List<Pair<Exercise, Int>>, draft: Map<String, List<SetEntry>>,
    skipped: Set<String> = emptySet()): GuidedStep? = work.firstNotNullOfOrNull { (exercise, sets) ->
    val done = draft[exercise.id].orEmpty().size
    if (exercise.id in skipped || done >= sets) null else GuidedStep(exercise, done + 1, sets)
}

internal fun guidedProgress(work: List<Pair<Exercise, Int>>, draft: Map<String, List<SetEntry>>): Pair<Int, Int> =
    work.sumOf { (e, sets) -> minOf(sets, draft[e.id].orEmpty().size) } to work.sumOf { it.second }

/** Seconds to count down for a timed set: the top of the range, doubled when each side is held in turn. */
internal fun holdSeconds(exercise: Exercise, target: Prescription) =
    if (!exercise.seconds) 0 else if (exercise.perSide) target.high * 2 else target.high

internal data class MobilityMove(val name: String, val seconds: Int, val cue: String)

private val lowerMuscles = setOf(Muscle.QUADS, Muscle.GLUTES, Muscle.HAMSTRINGS, Muscle.CALVES)

internal fun lowerBodyDay(exercises: List<Exercise>) = exercises.count { it.muscle in lowerMuscles } * 2 > exercises.size

internal fun warmUp(exercises: List<Exercise>): List<MobilityMove> = listOf(
    MobilityMove("Brisk march or easy cardio", 60, "Raise your breathing gently. You should still be able to talk."),
    MobilityMove("Arm circles", 30, "Small circles growing larger, forwards then backwards."),
) + if (lowerBodyDay(exercises)) listOf(
    MobilityMove("Bodyweight squats", 40, "Slow, comfortable depth. Let your knees track over your toes."),
    MobilityMove("Leg swings", 40, "Hold support. Swing each leg front to back, then side to side, 20 s each."),
    MobilityMove("Hip hinge reach", 30, "Soft knees, push hips back, then stand tall and squeeze your glutes."),
) else listOf(
    MobilityMove("Band or towel pull-aparts", 40, "Arms straight, pull outwards and squeeze your shoulder blades."),
    MobilityMove("Incline push-ups", 40, "Hands on a bench or wall. Smooth, easy reps."),
    MobilityMove("Thoracic rotations", 30, "On all fours, hand behind head, rotate your upper back. Switch sides halfway."),
) + MobilityMove("Practice set", 45, "Do a light set of your first exercise, well short of effort.")

internal fun coolDown(exercises: List<Exercise>): List<MobilityMove> = listOf(
    MobilityMove("Easy walk and slow breathing", 60, "Walk gently. Breathe in through your nose and out slowly."),
) + if (lowerBodyDay(exercises)) listOf(
    MobilityMove("Standing quad stretch", 40, "Hold a support. Switch legs halfway. Keep it comfortable."),
    MobilityMove("Hamstring stretch", 40, "Heel forward, hinge at the hips, back long. Switch halfway."),
    MobilityMove("Hip flexor lunge stretch", 40, "Half-kneel, tuck your pelvis and shift forward slightly. Switch halfway."),
) else listOf(
    MobilityMove("Doorway chest stretch", 40, "Forearm on a frame, step through gently. Switch halfway."),
    MobilityMove("Cross-body shoulder stretch", 40, "Draw one arm across your chest. Switch halfway."),
    MobilityMove("Child's pose", 40, "Sit back to your heels and reach forward. Relax your breathing."),
)

/** A short whole-body session needing no equipment. It is separate from the weekly plan. */
internal val quickSessionIds = listOf("split-squat", "pushup", "bridge", "prone-w", "plank")
internal const val QUICK_SESSION_NAME = "Quick home session"
internal const val QUICK_DAY = -1
