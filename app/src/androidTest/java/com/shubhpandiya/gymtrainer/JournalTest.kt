package com.shubhpandiya.gymtrainer

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JournalTest {
    private val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("instrumentation-$name", mode)
    }
    private val date = LocalDate.of(2027, 1, 1)
    private val set = SetEntry(12, 7.5, 3)

    @Before fun startEmpty() = Journal(context).clear()
    @After fun clearTestJournal() = Journal(context).clear()

    @Test fun finalizationMovesOnlyTheSelectedDraftToHistory() {
        val profile = Profile(Goal.STRENGTH, Experience.TRAINED, Equipment.DUMBBELLS, 4, Muscle.BACK)
        val journal = Journal(context)
        journal.profile = profile
        journal.recordSet("a", "row", set)
        journal.recordSet("a", "row", set.copy(quantity = 10))
        journal.recordSet("b", "plank", set.copy(kg = 0.0))

        val reopened = Journal(context)
        assertEquals(profile, reopened.profile)
        assertEquals(listOf(set, set.copy(quantity = 10)), reopened.draft("a")["row"])
        reopened.undoSet("a", "row")
        reopened.finish("a", "Session A", date)

        val finished = Journal(context)
        assertEquals(listOf(Workout("Session A", date, mapOf("row" to listOf(set)))), finished.workouts())
        assertTrue(finished.draft("a").isEmpty())
        assertEquals(listOf(set.copy(kg = 0.0)), finished.draft("b")["plank"])
    }

    @Test fun optionalValuesAndDatesSurviveAReopenAndMealRemoval() {
        val journal = Journal(context)
        val older = date.minusDays(1)
        val meal = Food("Dal", 0, null)
        val checkin = Recovery(null, 7.5, 3, "Easy day")
        journal.saveFood(date, Food("Rice", null, 200))
        journal.saveFood(date, meal)
        journal.saveFood(older, Food("Fruit", null, null))
        journal.saveRecovery(date, checkin)
        journal.saveRecovery(older, Recovery(71.5, null, 4, ""))
        Journal(context).removeFood(date, 0)

        val reopened = Journal(context)
        assertEquals(listOf(meal), reopened.foods(date))
        assertEquals(listOf(Food("Fruit", null, null)), reopened.foods(older))
        assertEquals(checkin, reopened.recovery(date))
        assertEquals(listOf(date, older), reopened.checkins().map { it.first })
    }

    @Test fun undoingTheLastSetRemovesTheMovementAndEmptyDraftsCannotFinish() {
        val journal = Journal(context)
        journal.recordSet("a", "row", set)
        journal.recordSet("a", "plank", set.copy(kg = 0.0, reserve = null))
        journal.undoSet("a", "row")

        val reopened = Journal(context)
        assertEquals(mapOf("plank" to listOf(set.copy(kg = 0.0, reserve = null))), reopened.draft("a"))
        reopened.undoSet("a", "plank")
        assertTrue(Journal(context).draft("a").isEmpty())
        assertThrows(IllegalArgumentException::class.java) { Journal(context).finish("a", "Empty", date) }
        assertTrue(Journal(context).workouts().isEmpty())
    }

    @Test fun legacyProfileWithBlankFocusAndNoPresetFlagLoadsAsCustomWeek() {
        val prefs = context.getSharedPreferences("journal", Context.MODE_PRIVATE)
        assertTrue(prefs.edit().putString("data", """
            {"profile":{"goal":"STRENGTH","experience":"TRAINED","equipment":"GYM","days":4,"focus":""},
             "workouts":[{"name":"Old","date":"$date","sets":{"row":[{"n":8,"kg":20,"rir":2}]}}]}
        """.trimIndent()).commit())

        val journal = Journal(context)
        assertEquals(Profile(Goal.STRENGTH, Experience.TRAINED, Equipment.GYM, 4, null, usePreset = false), journal.profile)
        assertEquals(listOf(Workout("Old", date, mapOf("row" to listOf(SetEntry(8, 20.0, 2))))), journal.workouts())
    }

    @Test fun olderJournalWithoutOptionalFieldsSurvivesSubsequentWrites() {
        val prefs = context.getSharedPreferences("journal", Context.MODE_PRIVATE)
        assertTrue(prefs.edit().putString("data", """
            {
              "profile":{"goal":"MUSCLE","experience":"NEW","equipment":"BODY","days":3},
              "foods":{"$date":[{"name":"Toast"}]},
              "recovery":{"$date":{"energy":3,"note":""}}
            }
        """.trimIndent()).commit())
        Journal(context).recordSet("a", "row", set)

        val reopened = Journal(context)
        assertEquals(Profile(Goal.MUSCLE, Experience.NEW, Equipment.BODY, 3, null), reopened.profile)
        assertEquals(listOf(Food("Toast", null, null)), reopened.foods(date))
        assertEquals(Recovery(null, null, 3, ""), reopened.recovery(date))
        assertEquals(listOf(set), reopened.draft("a")["row"])
    }

    @Test fun recoveryWeightsMigrateToTheBodyLogAndStaySingleSourced() {
        val prefs = context.getSharedPreferences("journal", Context.MODE_PRIVATE)
        assertTrue(prefs.edit().putString("data", """{"recovery":{"$date":{"weight":80.5,"sleep":7,"energy":4,"note":"ok"}}}""").commit())
        val journal = Journal(context)
        assertEquals(Recovery(80.5, 7.0, 4, "ok"), journal.recovery(date))
        assertEquals(listOf(date to BodyEntry(weight = 80.5)), journal.body())
        assertFalse(prefs.getString("data", "")!!.contains("\"recovery\":{\"$date\":{\"weight\""))

        journal.saveBody(date, BodyEntry(weight = 80.0, waist = 84.0))
        assertEquals(80.0, Journal(context).recovery(date)!!.weight!!, 0.0)
        journal.saveRecovery(date, Recovery(79.5, 7.0, 4, "ok"))
        assertEquals(BodyEntry(weight = 79.5, waist = 84.0), Journal(context).body(date))
    }

    @Test fun waterAndRemindersPersist() {
        val journal = Journal(context)
        journal.addWater(date, 500); journal.addWater(date, 250); journal.addWater(date, -1000)
        assertEquals(0, journal.water(date))
        journal.addWater(date, 750)
        journal.waterGoal = 3000
        journal.reminders = ReminderSettings(true, setOf(java.time.DayOfWeek.TUESDAY), 7, 15)
        val reopened = Journal(context)
        assertEquals(750, reopened.water(date))
        assertEquals(3000, reopened.waterGoal)
        assertEquals(ReminderSettings(true, setOf(java.time.DayOfWeek.TUESDAY), 7, 15), reopened.reminders)
    }
}
