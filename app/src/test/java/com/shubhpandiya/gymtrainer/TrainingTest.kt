package com.shubhpandiya.gymtrainer

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class TrainingTest {
    private val pack = TrainingPack.load { File("src/main/assets/training", it).readText() }
    private val training = Training(pack)
    private val profile = Profile(Goal.MUSCLE, Experience.NEW, Equipment.DUMBBELLS, 3, null)

    @Test fun scheduleCoversAllMusclesWithoutRequiringUnavailableEquipment() {
        for (equipment in Equipment.entries) for (days in 2..5) {
            val sessions = training.plan(profile.copy(equipment = equipment, days = days))
            assertEquals(days, sessions.size)
            assertEquals(days, sessions.map { it.day }.distinct().size)
            val exercises = sessions.flatMap { it.exercises }
            assertEquals(Muscle.entries.toSet(), exercises.map { it.muscle }.toSet())
            assertTrue(exercises.all { training.available(it, equipment) })
        }
    }

    @Test fun focusMovesMatchingWorkForwardWithoutDroppingOtherMuscles() {
        val default = training.plan(profile)
        val focus = training.plan(profile.copy(focus = Muscle.BACK))
        default.zip(focus).forEach { (original, changed) ->
            assertEquals(original.exercises.toSet(), changed.exercises.toSet())
            assertEquals(Muscle.BACK, changed.exercises.first().muscle)
        }
    }

    @Test fun fitnessIsDistinctAndTimedMovesHaveNoReserve() {
        val stronger = profile.copy(goal = Goal.STRENGTH, experience = Experience.TRAINED)
        assertTrue(training.prescription(stronger, exercise("floor-press")).low <
            training.prescription(stronger.copy(goal = Goal.FITNESS), exercise("floor-press")).low)
        assertNull(training.prescription(stronger, exercise("plank")).reserve)
        assertNull(training.preset(stronger.copy(goal = Goal.FITNESS, usePreset = true)))
        assertNotNull(training.preset(stronger.copy(goal = Goal.FAT_LOSS, usePreset = true)))
    }

    @Test fun loadOnlyIncreasesAfterEnoughQualityConsistentSets() {
        val press = exercise("floor-press")
        val target = training.prescription(profile, press, training.plan(profile).first())
        val clean = SetEntry(target.high, 12.0, target.reserve)
        fun progression(sets: List<SetEntry>, previous: List<SetEntry> = emptyList()) =
            training.progression(target, sets, press, previous, profile)
        assertTrue(progression(listOf(clean)).startsWith("Build consistency"))
        assertTrue(progression(listOf(clean, clean.copy(reserve = 1))).startsWith("Keep the load steady"))
        assertTrue(progression(listOf(clean, clean.copy(kg = 10.0))).startsWith("Keep the load steady"))
        assertTrue(progression(listOf(clean, clean)).startsWith("Repeat"))
        assertTrue(progression(listOf(clean, clean), listOf(clean, clean)).contains("smallest available weight increase"))
    }

    @Test fun presetsAreOptInAndPreserveTierAndSlotSets() {
        assertNull(training.activePreset(profile.copy(days = 2)))
        val intermediate = profile.copy(experience = Experience.TRAINED, days = 4, usePreset = true)
        assertEquals("hypertrophy-intermediate", training.activePreset(intermediate)?.id)
        for (goal in Goal.entries.filter { it.contentId != null }) for (level in Experience.entries) for (gear in Equipment.entries) {
            val candidate = profile.copy(goal = goal, experience = level, equipment = gear, usePreset = true)
            val split = requireNotNull(training.preset(candidate))
            val selected = candidate.copy(days = split.days.size)
            assertEquals(split.days.size, training.plan(selected).size)
            training.plan(selected).zip(split.days).forEach { (session, day) ->
                val expected = day.slots.mapNotNull { slot -> slot.byTier.getValue(gear.contentId)?.let { it to slot.sets } }
                assertEquals(expected, session.exercises.map { it.id to training.prescription(selected, it, session).sets })
            }
        }
    }

    @Test fun calorieAndMacroEstimateUsesTypedEnergyArithmetic() {
        val goal = pack.guidance.nutrition.goals.getValue("hypertrophy")
        val activity = pack.guidance.nutrition.factors.first { it.factor == 1.4 }
        val result = estimateNutrition(30, 175.0, 75.0, EnergyEquation.MALE, activity, goal, 150, 1.8, .25)
        assertEquals(2378.25, result.maintenance, .001)
        assertEquals(2528.25, result.target, .001)
        assertEquals(135.0, result.protein, .001)
        assertEquals(result.target, 4 * result.carbs + 4 * result.protein + 9 * result.fat, .001)
        assertThrows(IllegalArgumentException::class.java) {
            estimateNutrition(17, 175.0, 75.0, EnergyEquation.MALE, activity, goal, 150, 1.8, .25)
        }
    }

    @Test fun malformedPackCannotLoadPartially() {
        assertThrows(IllegalArgumentException::class.java) {
            TrainingPack.load { if (it == "exercises.v1.json") """{"schema_version":2}""" else File("src/main/assets/training", it).readText() }
        }
    }

    @Test fun equipmentSelectsTheAppropriateSquatAndPullForTheSameSlot() {
        val expected = mapOf(Equipment.GYM to listOf("leg-press", "pulldown"),
            Equipment.DUMBBELLS to listOf("goblet", "row"),
            Equipment.BODY to listOf("chair-squat", "prone-w"))
        for ((equipment, ids) in expected) {
            val movements = training.plan(profile.copy(equipment = equipment)).first().exercises
            assertEquals(ids, movements.filter { it.pattern in setOf(Pattern.SQUAT, Pattern.PULL) }.map { it.id })
        }
    }

    @Test fun goalAndExperienceChangePrescriptionWithoutChangingTheMovement() {
        val squat = exercise("goblet")
        val session = training.plan(profile).first()
        val beginner = training.prescription(profile, squat, session)
        assertEquals(2, beginner.sets)
        assertTrue(requireNotNull(beginner.reserve) >= 3)
        val trained = profile.copy(experience = Experience.TRAINED)
        val hypertrophy = training.prescription(trained, squat, session)
        val strength = training.prescription(trained.copy(goal = Goal.STRENGTH), squat, session)
        val fitness = training.prescription(trained.copy(goal = Goal.FITNESS), squat, session)
        assertEquals(3, hypertrophy.sets)
        assertTrue(strength.low < hypertrophy.low && strength.rest >= hypertrophy.rest)
        assertEquals(10..15, fitness.low..fitness.high)
    }

    @Test fun timedAndUnloadedMovementsProgressWithoutRecommendingAddedWeight() {
        for ((id, expected) in listOf("plank" to "harder hold", "pushup" to "harder variation")) {
            val movement = exercise(id)
            val target = training.prescription(profile, movement)
            val clean = SetEntry(target.high, 0.0, target.reserve)
            val top = List(target.sets) { clean }
            assertTrue(training.progression(target, top, movement, top, profile).contains(expected))
            val short = List(target.sets) { clean.copy(quantity = target.low - 1) }
            assertTrue(training.progression(target, short, movement, emptyList(), profile).contains("easier variation"))
        }
    }

    @Test fun customWeekLayoutsMatchTheSelectedDayCount() {
        val expected = mapOf(
            2 to listOf(0 to "Full body A", 3 to "Full body B"),
            3 to listOf(0 to "Full body A", 2 to "Full body B", 4 to "Full body C"),
            4 to listOf(0 to "Upper A", 1 to "Lower A", 3 to "Upper B", 4 to "Lower B"),
            5 to listOf(0 to "Upper A", 1 to "Lower A", 3 to "Upper B", 4 to "Lower B", 6 to "Technique & core"))
        for ((days, layout) in expected)
            assertEquals(layout, training.plan(profile.copy(days = days)).map { it.day to it.name })
        val preset = profile.copy(experience = Experience.TRAINED, usePreset = true)
        val split = requireNotNull(training.preset(preset))
        assertNull(training.activePreset(preset.copy(days = if (split.days.size == 2) 3 else 2)))
        assertEquals(split.days.map { it.name }, training.plan(preset.copy(days = split.days.size)).map { it.name })
    }

    @Test fun fitnessRestAndSetsDependOnMovementTypeAndFocus() {
        val trained = profile.copy(goal = Goal.FITNESS, experience = Experience.TRAINED)
        val curl = exercise("curl")
        val squat = exercise("goblet")
        assertEquals(60, training.prescription(trained, curl).rest)
        assertEquals(90, training.prescription(trained, squat).rest)
        assertEquals(2, training.prescription(trained, curl).sets)
        assertEquals(3, training.prescription(trained.copy(focus = Muscle.ARMS), curl).sets)
        assertEquals(2, training.prescription(trained.copy(experience = Experience.NEW), squat).sets)
        val plank = training.prescription(trained, exercise("plank"))
        assertEquals(training.prescription(trained.copy(goal = Goal.MUSCLE), exercise("plank")).rest, plank.rest)
        assertNull(plank.reserve)
    }

    @Test fun progressionGuideFollowsGoalExperienceAndPreset() {
        val trained = profile.copy(experience = Experience.TRAINED)
        val guide = { p: Profile -> training.progressionGuide(p) }
        assertEquals(pack.progressions.getValue("learn-reps"), guide(profile.copy(goal = Goal.STRENGTH)))
        assertEquals(pack.progressions.getValue("maintain-in-deficit"), guide(profile.copy(goal = Goal.FAT_LOSS)))
        assertEquals(pack.progressions.getValue("strength-top-range"), guide(trained.copy(goal = Goal.STRENGTH)))
        assertEquals(pack.progressions.getValue("double-progression"), guide(trained))
        val preset = trained.copy(goal = Goal.FAT_LOSS, usePreset = true)
        val split = requireNotNull(training.preset(preset))
        assertEquals(pack.progressions.getValue(split.progression), guide(preset.copy(days = split.days.size)))
    }

    @Test fun progressionAddsRepsBeforeLoadAndHoldsLoadInADeficit() {
        val press = exercise("floor-press")
        val trained = profile.copy(experience = Experience.TRAINED)
        val target = training.prescription(trained, press)
        val top = SetEntry(target.high, 20.0, target.reserve)
        val sets = List(target.sets) { top }
        assertTrue(training.progression(target, sets.dropLast(1) + top.copy(quantity = target.low), press, sets, trained)
            .contains("Add a clean rep"))
        assertTrue(training.progression(target, sets, press, sets, trained.copy(goal = Goal.FAT_LOSS))
            .startsWith("Maintaining performance"))
        assertTrue(training.progression(target, sets, press, sets, trained).contains("smallest available weight increase"))
    }

    @Test fun alternativesOnlyOfferMovesTheEquipmentAllows() {
        for (equipment in Equipment.entries) for (movement in training.library) {
            val options = training.alternatives(movement, equipment)
            assertTrue(options.all { training.available(it, equipment) && it.id != movement.id })
        }
        assertTrue(training.library.filter { training.available(it, Equipment.BODY) }
            .all { training.available(it, Equipment.GYM) })
    }

    @Test fun versionOrderingUsesBuildCodeRatherThanDisplayVersion() {
        val newer = requireNotNull(UpdateTag.parse("v0.0.0-build.100"))
        assertTrue(newer.isNewerThan(99))
        assertFalse(newer.isNewerThan(100))
        assertFalse(requireNotNull(UpdateTag.parse("v999999.0.0-build.98")).isNewerThan(99))
        assertNull(UpdateTag.parse("v1000000.0.0-build.100"))
        assertNull(UpdateTag.parse("v1.0.0-build.9999999999"))
    }

    @Test fun versionParserMatchesReleaseContractAndCapsAndroidVersionCode() {
        assertEquals(UpdateTag("1.0.6", 42), UpdateTag.parse("v1.0.6-build.42"))
        assertEquals("gym-trainer-42.apk", UpdateTag.parse("v1.0.6-build.42")!!.assetName)
        assertEquals(2_100_000_000, UpdateTag.parse("v0.1.0-build.2100000000")?.code)
        listOf("v1.0.6", "v1.0.0-build.0", "v1.0.0-build.01", "v1.0.0-build.2100000001",
            "v1.0.0-build.1-beta", "v01.0.0-build.1", "v1.0.0-build.1\n").forEach {
            assertNull(it, UpdateTag.parse(it))
        }
    }

    private fun exercise(id: String) = training.exercise(id)
}
