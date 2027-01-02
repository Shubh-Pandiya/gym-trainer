package com.shubhpandiya.gymtrainer

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

class ProgressStatsTest {
    private val training = Training(TrainingPack.load { File("src/main/assets/training", it).readText() })
    private val monday = LocalDate.of(2027, 1, 4)

    @Test fun recordsCompareOnlyLikeSetsAndIgnoreFirstResults() {
        val history = recordOf(listOf(SetEntry(8, 60.0, 2), SetEntry(12, 0.0, null)), seconds = false)
        assertTrue(newRecords(Record(), SetEntry(5, 100.0, 1), false).isEmpty())
        assertEquals(listOf(RecordKind.ESTIMATED_MAX, RecordKind.HEAVIEST), newRecords(history, SetEntry(6, 65.0, 2), false))
        assertEquals(listOf(RecordKind.HEAVIEST), newRecords(history, SetEntry(9, 60.0, 2), false).filter { it == RecordKind.HEAVIEST })
        assertEquals(listOf(RecordKind.UNLOADED), newRecords(history, SetEntry(15, 0.0, null), false))
        assertTrue("lighter sets are not records", newRecords(history, SetEntry(8, 50.0, 2), false).isEmpty())
        val hold = recordOf(listOf(SetEntry(40, 0.0, null)), seconds = true)
        assertNull(hold.estimatedMax)
        assertEquals(listOf(RecordKind.UNLOADED), newRecords(hold, SetEntry(45, 0.0, null), true))
        assertEquals(80.0, estimatedOneRepMax(SetEntry(1, 80.0, 0), false)!!, 1e-9)
        assertNull("high-rep sets don't estimate a max", estimatedOneRepMax(SetEntry(20, 40.0, 2), false))
    }

    @Test fun plannedRestDaysKeepTheStreakButMissedTrainingDaysEndIt() {
        val plan = setOf(0, 2, 4) // Mon, Wed, Fri
        val friday = monday.plusDays(4)
        assertEquals(3, workoutStreak(listOf(monday, monday.plusDays(2), friday), plan, friday.plusDays(1)))
        assertEquals("missed Wednesday", 1, workoutStreak(listOf(monday, friday), plan, friday))
        assertEquals("today is not over yet", 1, workoutStreak(listOf(monday.plusDays(2)), plan, friday))
        assertEquals(0, workoutStreak(emptyList(), plan, friday))
    }

    @Test fun weeklySummaryUsesCompletedWorkoutsAndRecordEvents() {
        val timed = { id: String -> training.exercise(id).seconds }
        val old = Workout("A", monday.minusDays(7), mapOf("row" to listOf(SetEntry(10, 20.0, 2)), "plank" to listOf(SetEntry(30, 0.0, null))))
        val now = Workout("A", monday.plusDays(1), mapOf("row" to listOf(SetEntry(10, 22.5, 2), SetEntry(10, 22.5, 2)), "plank" to listOf(SetEntry(35, 0.0, null))))
        val events = recordEvents(listOf(now, old), timed)
        assertEquals(listOf(now.date to "row", now.date to "plank"), events)
        val summary = weekSummary(listOf(now, old), monday, monday.plusDays(2), timed, events)
        assertEquals(WeekSummary(1, 3, 450.0, 2), summary)
        assertEquals(mapOf(old.date to 2, now.date to 3), dailySets(listOf(old, now)))
    }

    @Test fun guidedStepsResumeFromTheDraftWithoutRepeatingSets() {
        val row = training.exercise("row"); val plank = training.exercise("plank")
        val work = listOf(row to 2, plank to 1)
        assertEquals(GuidedStep(row, 1, 2), nextGuidedStep(work, emptyMap()))
        assertEquals(GuidedStep(row, 2, 2), nextGuidedStep(work, mapOf("row" to listOf(SetEntry(10, 20.0, 2)))))
        val rowDone = mapOf("row" to List(2) { SetEntry(10, 20.0, 2) })
        assertEquals(GuidedStep(plank, 1, 1), nextGuidedStep(work, rowDone))
        assertNull(nextGuidedStep(work, rowDone, skipped = setOf("plank")))
        assertEquals(2 to 3, guidedProgress(work, rowDone + ("extra" to listOf(SetEntry(1, 0.0, null)))))
        val sidePlank = training.exercise("side-plank")
        val target = training.prescription(Profile(Goal.FITNESS, Experience.NEW, Equipment.BODY, 3, null), sidePlank)
        assertEquals(target.high * 2, holdSeconds(sidePlank, target))
        assertEquals(0, holdSeconds(row, training.prescription(Profile(Goal.MUSCLE, Experience.NEW, Equipment.GYM, 3, null), row)))
    }

    @Test fun quickSessionAndMobilityNeedNoEquipment() {
        quickSessionIds.map(training::exercise).forEach { assertTrue(it.id, it.gear.isEmpty()) }
        assertEquals(setOf(Muscle.QUADS, Muscle.CHEST, Muscle.GLUTES, Muscle.BACK, Muscle.CORE), quickSessionIds.map { training.exercise(it).muscle }.toSet())
        val legs = listOf("goblet", "rdl", "calf-db").map(training::exercise)
        assertTrue(lowerBodyDay(legs))
        assertNotEquals(warmUp(legs), warmUp(listOf(training.exercise("bench"))))
        assertTrue(coolDown(legs).all { it.seconds in 20..90 })
    }

    @Test fun remindersPickTheNextChosenDayAndTime() {
        val settings = ReminderSettings(true, setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY), 18, 30)
        assertEquals(monday.atTime(18, 30), nextReminder(settings, monday.atTime(9, 0)))
        assertEquals(monday.plusDays(3).atTime(18, 30), nextReminder(settings, monday.atTime(18, 30)))
        assertEquals(monday.plusDays(7).atTime(18, 30), nextReminder(settings.copy(days = setOf(DayOfWeek.MONDAY)), LocalDateTime.of(monday, java.time.LocalTime.of(19, 0))))
        assertNull(nextReminder(settings.copy(enabled = false), monday.atStartOfDay()))
        assertNull(nextReminder(settings.copy(days = emptySet()), monday.atStartOfDay()))
    }
}
