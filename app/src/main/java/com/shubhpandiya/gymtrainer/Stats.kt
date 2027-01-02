package com.shubhpandiya.gymtrainer

import java.time.LocalDate

/** Best results for one exercise. Loaded, unloaded and timed sets are compared only with their own kind. */
internal data class Record(val estimatedMax: Double? = null, val heaviest: SetEntry? = null, val bestUnloaded: Int? = null)

internal fun estimatedOneRepMax(entry: SetEntry, seconds: Boolean): Double? = when {
    seconds || entry.kg <= 0.0 || entry.quantity !in 1..12 -> null
    entry.quantity == 1 -> entry.kg
    else -> entry.kg * (1 + entry.quantity / 30.0)
}

internal fun Record.with(entry: SetEntry, seconds: Boolean): Record {
    val max = listOfNotNull(estimatedMax, estimatedOneRepMax(entry, seconds)).maxOrNull()
    val heavy = if (seconds || entry.kg <= 0.0) heaviest
        else if (heaviest == null || entry.kg > heaviest.kg || (entry.kg == heaviest.kg && entry.quantity > heaviest.quantity)) entry
        else heaviest
    val unloaded = if (entry.kg == 0.0) maxOf(bestUnloaded ?: 0, entry.quantity) else bestUnloaded
    return Record(max, heavy, unloaded)
}

internal fun recordOf(entries: Iterable<SetEntry>, seconds: Boolean) = entries.fold(Record()) { r, e -> r.with(e, seconds) }

internal enum class RecordKind { ESTIMATED_MAX, HEAVIEST, UNLOADED }

/** Which records [entry] beats. A first-ever result is not a record: there is nothing yet to beat. */
internal fun newRecords(before: Record, entry: SetEntry, seconds: Boolean): List<RecordKind> = buildList {
    val after = before.with(entry, seconds)
    if (before.estimatedMax != null && after.estimatedMax!! > before.estimatedMax + 1e-9) add(RecordKind.ESTIMATED_MAX)
    if (before.heaviest != null && after.heaviest !== before.heaviest) add(RecordKind.HEAVIEST)
    if (before.bestUnloaded != null && after.bestUnloaded!! > before.bestUnloaded) add(RecordKind.UNLOADED)
}

/** Dates and exercise IDs of record-setting sets, oldest first; one event per exercise per workout. */
internal fun recordEvents(workouts: List<Workout>, timed: (String) -> Boolean): List<Pair<LocalDate, String>> {
    val best = mutableMapOf<String, Record>()
    val events = mutableListOf<Pair<LocalDate, String>>()
    workouts.sortedBy { it.date }.forEach { workout ->
        workout.movements.forEach { (id, entries) ->
            val seconds = timed(id)
            var record = best[id] ?: Record()
            var hit = false
            entries.forEach { entry ->
                if (newRecords(record, entry, seconds).isNotEmpty()) hit = true
                record = record.with(entry, seconds)
            }
            best[id] = record
            if (hit) events += workout.date to id
        }
    }
    return events
}

/**
 * Completed workouts in a row. Walks back from today; a missed planned training day ends the streak,
 * while rest days (and today, which is not over yet) do not.
 */
internal fun workoutStreak(dates: Collection<LocalDate>, trainingDays: Set<Int>, today: LocalDate): Int {
    if (dates.isEmpty()) return 0
    val done = dates.groupingBy { it }.eachCount()
    val first = done.keys.min()
    var day = today
    var streak = 0
    while (day >= first) {
        val count = done[day]
        if (count != null) streak += count
        else if (day != today && (day.dayOfWeek.value - 1) in trainingDays) break
        day = day.minusDays(1)
    }
    return streak
}

internal data class WeekSummary(val sessions: Int, val sets: Int, val volumeKg: Double, val records: Int)

internal fun weekSummary(workouts: List<Workout>, weekStart: LocalDate, today: LocalDate,
    timed: (String) -> Boolean, events: List<Pair<LocalDate, String>>): WeekSummary {
    val range = weekStart..today
    val week = workouts.filter { it.date in range }
    val volume = week.sumOf { w ->
        w.movements.entries.sumOf { (id, sets) -> if (timed(id)) 0.0 else sets.sumOf { it.kg * it.quantity } }
    }
    return WeekSummary(week.size, week.sumOf { w -> w.movements.values.sumOf { it.size } }, volume, events.count { it.first in range })
}

internal fun dailySets(workouts: List<Workout>): Map<LocalDate, Int> =
    workouts.groupBy { it.date }.mapValues { (_, list) -> list.sumOf { w -> w.movements.values.sumOf { it.size } } }
