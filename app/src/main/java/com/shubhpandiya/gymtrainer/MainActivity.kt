package com.shubhpandiya.gymtrainer

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import android.speech.tts.TextToSpeech
import android.view.View
import android.view.WindowInsets
import android.widget.*
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedDispatcher
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@android.annotation.SuppressLint("SetTextI18n") // The interface is built in code with English copy.
class MainActivity : Activity() {
    companion object {
        private val contentReader = java.util.concurrent.Executors.newSingleThreadExecutor()
        private var cachedPack: TrainingPack? = null // Accessed only by contentReader.
    }
    private val bg = Color.rgb(14, 20, 18)
    private val surface = Color.rgb(25, 35, 30)
    private val border = Color.rgb(51, 69, 59)
    private val bright = Color.rgb(242, 248, 239)
    private val muted = Color.rgb(175, 194, 183)
    private val lime = Color.rgb(196, 246, 120)
    private val darkInk = Color.rgb(23, 37, 15)
    private val locale get() = resources.configuration.locales[0] ?: Locale.getDefault()
    private lateinit var journal: Journal
    private lateinit var updater: Updater
    private lateinit var training: Training
    private lateinit var guidance: Guidance
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private var backRegistered = false
    private val backCallback = object : OnBackAnimationCallback {
        override fun onBackProgressed(backEvent: BackEvent) {
            val direction = if (backEvent.swipeEdge == BackEvent.EDGE_LEFT) 1 else -1
            content.translationX = direction * dp(26) * backEvent.progress
            content.alpha = 1f - .14f * backEvent.progress
        }
        override fun onBackCancelled() {
            content.animate().translationX(0f).alpha(1f).setDuration(160).start()
        }
        override fun onBackInvoked() = goBack()
    }
    private enum class Tab(val title: String, val mark: String) {
        TODAY("Today", "01"), PLAN("Train", "02"), LIBRARY("Library", "03"), FOOD("Fuel", "04"), HISTORY("Progress", "05")
    }
    private var tab = Tab.TODAY
    private var screen = ""
    private var workoutDay = 0
    private var workoutLogId = ""
    private var exerciseId = ""
    private var filter: Muscle? = null
    private var rankedMuscle = Muscle.CHEST
    private var rankedEquipment = Equipment.GYM
    private var ownEquipment = true
    private var returnToWorkout = false
    private var returnToRankings = false
    private var restUntil = 0L
    private var restStarted = 0L
    private var workoutEntryTab = Tab.PLAN
    private var historyIndex = 0
    private var foodOffset = 0
    private val today get() = LocalDate.now()
    private val week get() = today.minusDays((today.dayOfWeek.value - 1).toLong())
    private val profile get() = journal.profile
    private var updateInProgress = false
    // Guided follow-along state. Working sets are derived from the saved draft; only timers live here.
    private var guidedPart = ""
    private var guidedPhase = ""
    private var phaseEnds = 0L
    private var phaseLength = 0L
    private var pausedLeft = 0L
    private var mobilityIndex = 0
    private var skipped = emptySet<String>()
    private var spokenSecond = -1L
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        journal = Journal(this)
        updater = Updater(this)
        if (state != null) {
            tab = Tab.valueOf(state.getString("tab", Tab.TODAY.name))
            screen = state.getString("screen").orEmpty()
            workoutDay = state.getInt("workoutDay")
            workoutLogId = state.getString("workoutLogId").orEmpty()
            workoutEntryTab = Tab.valueOf(state.getString("workoutEntryTab", Tab.PLAN.name))
            exerciseId = state.getString("exerciseId").orEmpty()
            filter = state.getString("filter")?.let(Muscle::valueOf)
            rankedMuscle = Muscle.valueOf(state.getString("rankedMuscle", Muscle.CHEST.name))
            rankedEquipment = Equipment.valueOf(state.getString("rankedEquipment", Equipment.GYM.name))
            ownEquipment = state.getBoolean("ownEquipment", true)
            returnToWorkout = state.getBoolean("returnToWorkout")
            returnToRankings = state.getBoolean("returnToRankings")
            restUntil = state.getLong("restUntil")
            restStarted = state.getLong("restStarted")
            historyIndex = state.getInt("historyIndex")
            foodOffset = state.getInt("foodOffset")
            guidedPart = state.getString("guidedPart").orEmpty()
            guidedPhase = state.getString("guidedPhase").orEmpty()
            phaseEnds = state.getLong("phaseEnds")
            phaseLength = state.getLong("phaseLength")
            pausedLeft = state.getLong("pausedLeft")
            mobilityIndex = state.getInt("mobilityIndex")
            skipped = state.getStringArray("skipped")?.toSet().orEmpty()
        }
        Reminders.schedule(this)
        setContentView(label("Loading offline training guides…", 17).apply {
            setBackgroundColor(bg); gravity = Gravity.CENTER
        })
        val assets = applicationContext.assets
        contentReader.execute {
            val result = runCatching {
                cachedPack ?: TrainingPack.load { name ->
                    assets.open("training/$name").bufferedReader(Charsets.UTF_8).use { it.readText() }
                }.also { cachedPack = it }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess {
                    guidance = it.guidance
                    training = Training(it)
                    render()
                    if (screen == "profile") {
                        state?.getSparseParcelableArray("profileViews", android.os.Parcelable::class.java)
                            ?.let(content::restoreHierarchyState)
                    }
                }.onFailure {
                    android.util.Log.e("GymTrainer", "Could not load training assets", it)
                    setContentView(label("Offline guides could not be loaded. Reinstall the official APK over this copy to keep your journal.", 17).apply {
                        setBackgroundColor(bg); gravity = Gravity.CENTER; setPadding(dp(24), dp(24), dp(24), dp(24))
                    })
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (screen == "profile" && ::content.isInitialized) {
            val views = android.util.SparseArray<android.os.Parcelable>()
            content.saveHierarchyState(views)
            outState.putSparseParcelableArray("profileViews", views)
        }
        outState.putString("tab", tab.name)
        outState.putString("screen", screen)
        outState.putInt("workoutDay", workoutDay)
        outState.putString("workoutLogId", workoutLogId)
        outState.putString("workoutEntryTab", workoutEntryTab.name)
        outState.putString("exerciseId", exerciseId)
        outState.putString("filter", filter?.name)
        outState.putString("rankedMuscle", rankedMuscle.name)
        outState.putString("rankedEquipment", rankedEquipment.name)
        outState.putBoolean("ownEquipment", ownEquipment)
        outState.putBoolean("returnToWorkout", returnToWorkout)
        outState.putBoolean("returnToRankings", returnToRankings)
        outState.putLong("restUntil", restUntil)
        outState.putLong("restStarted", restStarted)
        outState.putInt("historyIndex", historyIndex)
        outState.putInt("foodOffset", foodOffset)
        outState.putString("guidedPart", guidedPart)
        outState.putString("guidedPhase", guidedPhase)
        outState.putLong("phaseEnds", phaseEnds)
        outState.putLong("phaseLength", phaseLength)
        outState.putLong("pausedLeft", pausedLeft)
        outState.putInt("mobilityIndex", mobilityIndex)
        outState.putStringArray("skipped", skipped.toTypedArray())
    }

    private fun goBack() {
        when {
            screen == "exercise" && returnToWorkout -> { screen = "workout"; render() }
            screen == "exercise" && returnToRankings -> { screen = "rankings"; render() }
            screen == "guided" -> exitGuided()
            screen == "workout" -> { screen = ""; tab = workoutEntryTab; render() }
            screen.isNotEmpty() -> { screen = ""; render() }
            tab != Tab.TODAY -> { tab = Tab.TODAY; render() }
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun shape(color: Int, radius: Int = 16, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }
    private fun tapShape(color: Int, stroke: Int? = null) =
        RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), shape(color, stroke = stroke), shape(Color.WHITE))
    private fun label(value: CharSequence, size: Int, color: Int = bright, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value; textSize = size.toFloat(); setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setLineSpacing(dp(2).toFloat(), 1f)
        }
    private fun LinearLayout.gap(height: Int) { addView(View(this@MainActivity), 1, dp(height)) }
    private fun LinearLayout.text(value: CharSequence, size: Int = 15, color: Int = muted, bold: Boolean = false) =
        label(value, size, color, bold).also { addView(it) }
    private fun action(title: String, primary: Boolean = false, onTap: () -> Unit): TextView =
        label(title, 14, if (primary) darkInk else bright, true).apply {
            gravity = Gravity.CENTER; minHeight = dp(48); setPadding(dp(9), dp(6), dp(9), dp(6))
            background = tapShape(if (primary) lime else bg, if (primary) null else border)
            setOnClickListener { onTap() }
        }
    private fun LinearLayout.button(title: String, primary: Boolean = false, onTap: () -> Unit) { addView(action(title, primary, onTap)) }
    private fun LinearLayout.section(title: String, caption: String? = null) {
        gap(22); text(title, 21, bright, true)
        caption?.let { gap(3); text(it, 14) }
        gap(10)
    }
    private fun LinearLayout.panel(hero: Boolean = false, block: LinearLayout.() -> Unit) {
        addView(column().apply {
            background = if (hero) GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(41, 67, 46), Color.rgb(23, 35, 29))).apply {
                cornerRadius = dp(22).toFloat(); setStroke(dp(1), Color.rgb(75, 111, 80))
            } else shape(surface, 18, border)
            val pad = dp(if (hero) 20 else 15)
            setPadding(pad, pad, pad, pad)
            block()
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }
    private fun heading(kicker: String, title: String, subtitle: String) {
        if (screen.isNotEmpty()) {
            body.addView(action("‹  Back") { goBack() }, LinearLayout.LayoutParams(-2, -2))
            body.gap(16)
        }
        body.text(kicker, 12, lime, true).letterSpacing = .14f
        body.gap(4); body.text(title, 36, bright, true)
        body.gap(4); body.text(subtitle, 15)
        body.gap(18)
    }
    private fun render(preserveScroll: Boolean = false) {
        val oldY = if (preserveScroll && ::scroll.isInitialized) scroll.scrollY else 0
        val root = column().apply { setBackgroundColor(bg) }
        content = root
        root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        scroll = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false }
        body = column().apply { setPadding(dp(20), dp(16), dp(20), dp(20)) }
        scroll.addView(body, FrameLayout.LayoutParams(-1, -2))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        if (screen == "workout" && restUntil > SystemClock.elapsedRealtime()) root.addView(restBar())
        if (screen == "guided") window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (screen != "guided") root.addView(row().apply {
            setPadding(dp(6), dp(7), dp(6), dp(8))
            setBackgroundColor(surface)
            Tab.entries.forEach { item ->
                val active = tab == item
                addView(column().apply {
                    gravity = Gravity.CENTER; minimumHeight = dp(52)
                    background = tapShape(if (active) Color.rgb(42, 60, 44) else surface)
                    text(item.mark, 10, if (active) lime else muted, true).gravity = Gravity.CENTER
                    text(item.title, 12, if (active) lime else bright, true).gravity = Gravity.CENTER
                    contentDescription = item.title; isSelected = active; isFocusable = true
                    setOnClickListener { tab = item; screen = ""; render() }
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
            }
        })
        setContentView(root)
        val canGoBack = screen.isNotEmpty() || tab != Tab.TODAY
        if (canGoBack != backRegistered) {
            if (canGoBack) onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback)
            else onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCallback)
            backRegistered = canGoBack
        }
        root.requestApplyInsets()
        when (screen) {
            "profile" -> showProfile()
            "workout" -> showWorkout()
            "guided" -> showGuided()
            "reminders" -> showReminders()
            "exercise" -> showExercise()
            "history-detail" -> showHistoryDetail()
            "settings" -> showSettings()
            "rankings" -> showRankings()
            "nutrition" -> showNutrition()
            "recovery" -> showGuides(recovery = true)
            "physique" -> showGuides(recovery = false)
            else -> when (tab) {
                Tab.TODAY -> showToday()
                Tab.PLAN -> showPlan()
                Tab.LIBRARY -> showLibrary()
                Tab.FOOD -> showFood()
                Tab.HISTORY -> showHistory()
            }
        }
        if (oldY > 0) scroll.post { scroll.scrollTo(0, oldY) }
    }

    override fun onDestroy() {
        if (backRegistered) onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCallback)
        tts?.shutdown()
        super.onDestroy()
    }

    private fun date(value: LocalDate) = value.format(DateTimeFormatter.ofPattern("EEE, d MMM", locale))
    private fun count(value: Int, singular: String) = "$value $singular${if (value == 1) "" else "s"}"
    private fun number(value: Double) = java.text.NumberFormat.getNumberInstance(locale).apply {
        maximumFractionDigits = 2; isGroupingUsed = false
    }.format(value)
    private fun ask(title: String, message: String, positive: String, act: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message).setNegativeButton("Cancel", null)
            .setPositiveButton(positive) { _, _ -> act() }.show()
    }
    private fun save(act: () -> Unit): Boolean = try {
        act(); true
    } catch (e: IllegalStateException) {
        android.util.Log.e("GymTrainer", "Could not save journal", e)
        AlertDialog.Builder(this).setTitle("Could not save").setMessage(e.message).setPositiveButton("OK", null).show()
        false
    }
    private fun open(name: String) { screen = name; render() }
    private fun start(session: Session, anchor: LocalDate = week) {
        workoutDay = session.day
        val key = journalKey(anchor, session)
        if (workoutLogId != key) clearRest()
        workoutLogId = key
        workoutEntryTab = tab
        open("workout")
    }
    private fun quickSession() = Session(QUICK_SESSION_NAME, QUICK_DAY, quickSessionIds.map(training::exercise), quickSessionIds.associateWith { 2 })
    private fun activeSession(): Session? = if (workoutDay == QUICK_DAY) quickSession()
        else profile?.let { p -> training.plan(p).firstOrNull { it.day == workoutDay } }
    /** Quick home sessions use general-fitness targets whatever the plan goal, and never change the plan. */
    private fun profileFor(session: Session?): Profile {
        val p = profile ?: Profile(Goal.FITNESS, Experience.NEW, Equipment.BODY, 3, null)
        return if (session?.day == QUICK_DAY) p.copy(goal = Goal.FITNESS, usePreset = false) else p
    }
    private fun journalKey(anchor: LocalDate, session: Session): String {
        if (session.day == QUICK_DAY) return "quick/$today"
        val p = requireNotNull(profile)
        val legacy = "$anchor/${session.day}/${p.goal.name}-${p.experience.name}-${p.equipment.name}-${p.days}"
        return training.activePreset(p)?.let { "$legacy/${it.id}" } ?: legacy
    }
    private fun targetLine(exercise: Exercise, target: Prescription): String =
        "${target.sets} sets  \u2022  ${target.low}\u2013${target.high} ${if (exercise.seconds) "sec" else "reps"}" +
            (if (exercise.perSide) " / side" else "") + "  \u2022  ${target.rest}s rest"

    private fun showToday() {
        heading("GYM TRAINER   /   ${date(today).uppercase(locale)}", "Today", "Train with intent. Recover well. Repeat.")
        val p = profile
        val sessions = p?.let(training::plan).orEmpty()
        val planned = sessions.firstOrNull { it.day == today.dayOfWeek.value - 1 }
        val lastToday = journal.workouts().firstOrNull { it.date == today }
        val next = (1L..7L).firstNotNullOfOrNull { delta ->
            val day = today.plusDays(delta)
            sessions.firstOrNull { it.day == day.dayOfWeek.value - 1 }?.let { day to it }
        }
        body.panel(hero = true) {
            text(if (p == null) "START HERE" else if (lastToday != null) "SESSION LOGGED" else if (planned != null) "ON THE PLAN" else "RECOVERY DAY",
                12, lime, true).letterSpacing = .12f
            gap(5); text(when {
                p == null -> "Build your plan"
                lastToday != null -> "Good work today"
                planned != null -> planned.name
                else -> "Make room to recover"
            }, 27, bright, true)
            gap(6); text(when {
                p == null -> "Choose your goal, equipment and schedule. Get a week you can actually stick to."
                lastToday != null -> "${lastToday.name} is in your training history."
                planned != null -> "${planned.exercises.size} movements  \u00b7  ${p.goal.label}"
                next != null -> "Next up: ${next.second.name} on ${date(next.first)}. An easy walk is optional."
                else -> "Leave room for rest between sessions."
            })
            gap(16)
            when {
                p == null -> button("Set up my plan", true) { open("profile") }
                lastToday != null -> button("View progress", true) { tab = Tab.HISTORY; render() }
                planned != null -> button(if (journal.draft(journalKey(week, planned)).isEmpty()) "Start workout" else "Resume workout", true) { start(planned) }
                else -> button("See training week", true) { tab = Tab.PLAN; render() }
            }
        }
        body.panel {
            text("QUICK HOME SESSION", 11, lime, true).letterSpacing = .12f
            gap(4); text("15 minutes, no equipment", 19, bright, true)
            gap(4); text("A short whole-body routine for days away from the gym. It goes into your history and leaves your plan unchanged.")
            gap(10); button(if (journal.draft("quick/$today").isEmpty()) "Start quick session" else "Resume quick session") { start(quickSession()) }
        }
        weeklySummary()
        val recovery = journal.recovery(today)
        val foods = journal.foods(today)
        body.section("Daily check-in", "Small habits support your training.")
        waterPanel()
        body.panel {
            text("Fuel", 19, bright, true); gap(4)
            text(if (foods.isEmpty()) "Plan a meal with a protein food, carbs and something colorful."
                else "${foods.size} logged ${if (foods.size == 1) "meal" else "meals"} today.")
            gap(10); button("Open fuel log") { tab = Tab.FOOD; foodOffset = 0; render() }
        }
        body.panel {
            text("Recovery", 19, bright, true); gap(4)
            text(recovery?.let { "Energy: ${it.energy}/5" + (it.sleep?.let { h -> "  \u00b7  ${number(h)} h sleep" } ?: "") }
                ?: "Log energy, sleep and optionally body weight.")
            gap(10); button(if (recovery == null) "Add check-in" else "Edit check-in") { checkinDialog() }
            gap(6); button("Recovery guide") { open("recovery") }
        }
        body.button("Settings & updates") { open("settings") }
    }

    private fun weeklySummary() {
        val workouts = journal.workouts()
        val events = recordEvents(workouts) { training.exercise(it).seconds }
        val summary = weekSummary(workouts, week, today, { training.exercise(it).seconds }, events)
        val streak = workoutStreak(workouts.map { it.date }, profile?.let(training::plan).orEmpty().map { it.day }.toSet(), today)
        body.panel {
            text("THIS WEEK", 11, lime, true).letterSpacing = .12f
            gap(6); addView(row().apply {
                listOf("${summary.sessions}" to "sessions", "${summary.sets}" to "sets",
                    "${number(Math.round(summary.volumeKg).toDouble())}" to "kg volume", "${summary.records}" to "PRs", "$streak" to "streak").forEach { (value, name) ->
                    addView(column().apply {
                        gravity = Gravity.CENTER
                        text(value, 20, bright, true).gravity = Gravity.CENTER
                        text(name, 11).gravity = Gravity.CENTER
                        contentDescription = "$value $name"
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                }
            })
            gap(6); text("Volume counts loaded sets as kg \u00d7 reps. The streak counts workouts in a row; planned rest days don't break it.", 12)
        }
    }

    private fun waterPanel() {
        val ml = journal.water(today)
        val goal = journal.waterGoal
        body.panel {
            text("Water", 19, bright, true); gap(4)
            text("${number(ml / 1000.0)} of ${number(goal / 1000.0)} L today" + if (ml >= goal) "  \u00b7  goal reached" else "")
            gap(8); addView(ProgressBar(this@MainActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = goal; progress = ml.coerceAtMost(goal); progressTintList = ColorStateList.valueOf(lime)
                contentDescription = "Water ${ml} of ${goal} millilitres"
            }, -1, dp(10))
            gap(10); addView(row().apply {
                listOf(250, 500).forEach { amount ->
                    addView(action("+$amount ml", amount == 250) { if (save { journal.addWater(today, amount) }) render(true) },
                        LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
                }
                addView(action("\u2212250") { if (save { journal.addWater(today, -250) }) render(true) }.apply { contentDescription = "Remove 250 ml" },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
                addView(action("Goal") { waterGoalDialog() }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            gap(6); text("Needs vary with body size, heat and activity. Drink more when you sweat more.", 12)
        }
    }

    private fun waterGoalDialog() {
        val form = form()
        val goal = form.field("Daily goal (ml, 500 to 8000)", journal.waterGoal.toString(), InputType.TYPE_CLASS_NUMBER)
        dialog("Water goal", form) {
            val value = goal.raw().toIntOrNull()?.takeIf { it in 500..8000 }
            if (value == null) { goal.error = "Enter 500 to 8000 ml"; false }
            else save { journal.waterGoal = value }.also { if (it) render(true) }
        }
    }

    private fun showPlan() {
        val p = profile
        heading("PROGRAM / WEEKLY SPLIT", "Your plan", "Start easy enough to repeat. Move days when life gets in the way.")
        if (p == null) {
            body.panel { text("No plan yet", 22, bright, true); gap(10); button("Set up my plan", true) { open("profile") } }
            body.button("Physique guides") { open("physique") }
            return
        }
        body.panel(true) {
            text("${p.goal.label}  /  ${p.days} days", 22, bright, true)
            val preset = training.activePreset(p)
            gap(4); text("${p.experience.label}  \u00b7  ${p.equipment.label}" +
                (if (preset == null) p.focus?.let { "  \u00b7  ${it.label} first" }.orEmpty() else "  \u00b7  ${preset.name}"))
            gap(5); text(training.limitations(p.equipment), 13)
            gap(10); button("Edit plan") { open("profile") }
        }
        val progression = training.progressionGuide(p)
        body.panel {
            text("How to progress", 19, bright, true); gap(5); text(progression.start)
            gap(5); text(progression.rule); gap(5); text(progression.stall)
            gap(8); button("Physique guides") { open("physique") }
        }
        body.section("Training week", "Days shown are suggestions, not deadlines.")
        training.plan(p).forEach { session ->
            body.panel {
                val day = DayOfWeek.of(session.day + 1).getDisplayName(TextStyle.FULL, locale)
                text(day.uppercase(locale), 11, lime, true).letterSpacing = .12f
                gap(3); text(session.name, 21, bright, true)
                gap(4); text(session.exercises.joinToString(" \u00b7 ") { it.muscle.label })
                gap(10); button(if (journal.draft(journalKey(week, session)).isEmpty()) "View workout" else "Resume workout") { start(session) }
                if (journal.draft(journalKey(week.minusWeeks(1), session)).isNotEmpty()) {
                    gap(6); button("Resume last week's draft") { start(session, week.minusWeeks(1)) }
                }
            }
        }
    }

    private fun <T> LinearLayout.select(title: String, options: List<T>, current: T, viewId: Int = View.NO_ID, display: (T) -> String): () -> T {
        text(title, 14, bright, true); gap(4)
        val spinner = Spinner(this@MainActivity, Spinner.MODE_DROPDOWN).apply {
            id = viewId
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, options.map(display))
            setSelection(options.indexOf(current).coerceAtLeast(0))
            contentDescription = title; minimumHeight = dp(48)
        }
        addView(spinner, -1, dp(48)); gap(9)
        return { options[spinner.selectedItemPosition] }
    }

    private fun showProfile() {
        val p = profile
        heading("SETUP / TRAINING PROFILE", "Train your way", "Choose what fits your week. Change it any time without deleting history.")
        body.panel {
            val goal = select("Primary goal", Goal.entries, p?.goal ?: Goal.MUSCLE, R.id.profile_goal) { it.label }
            val experience = select("Training experience", Experience.entries, p?.experience ?: Experience.NEW, R.id.profile_experience) { it.label }
            val equipment = select("Equipment", Equipment.entries, p?.equipment ?: Equipment.GYM, R.id.profile_equipment) { it.label }
            val days = select("Training days per week", (2..5).toList(), p?.days ?: 3, R.id.profile_days) { "$it days" }
            val focus = select("Muscle focus (optional)", listOf(null) + Muscle.entries, p?.focus, R.id.profile_focus) { it?.label ?: "Balanced" }
            val preset = CheckBox(this@MainActivity).apply {
                id = R.id.profile_preset
                text = getString(R.string.use_program_preset); isChecked = p?.usePreset == true
            }
            addView(preset)
            text("Preset days match the program, not the custom days above. Muscle focus applies only to custom weeks.", 14)
            gap(12); button("Save training plan", true) {
                val selection = Profile(goal(), experience(), equipment(), days(), focus())
                val program = training.preset(selection)
                if (preset.isChecked && program == null) {
                    message("Choose a custom week", "General fitness has no goal-specific preset. Uncheck the preset option to keep it separate from fat loss.")
                    return@button
                }
                val result = if (preset.isChecked && program != null) selection.copy(days = program.days.size, usePreset = true) else selection
                val persist: () -> Unit = {
                    if (save { journal.profile = result }) {
                        tab = Tab.TODAY; screen = ""; render()
                    }
                }
                if (result.usePreset && program != null) ask("Use ${program.name}?",
                    "${program.days.size} days per week. Your custom workout drafts are still available if you switch back.",
                    "Use preset", persist)
                else persist()
            }
        }
    }

    private fun showWorkout() {
        val session = activeSession() ?: return
        val p = profileFor(session)
        val sets = journal.draft(workoutLogId)
        heading("TRAIN / SESSION", session.name, if (session.day == QUICK_DAY)
            "No equipment needed. This is logged to your history and leaves your weekly plan unchanged."
            else "Warm up with easy movement and lighter practice sets before logging your working sets.")
        body.panel(true) {
            text("${count(sets.values.sumOf { it.size }, "working set")} logged", 21, bright, true)
            gap(5); text("Match the plan to how you feel. Stop a set before form breaks down; stop if you feel sharp or unusual pain.")
            gap(12); button(if (sets.isEmpty()) "Start guided workout" else "Resume guided workout", true) { offerWarmUp(session) }
            gap(6); addView(row().apply {
                addView(action("Warm-up") { startGuided("warmup") }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
                addView(action("Cool-down") { startGuided("cooldown") }, LinearLayout.LayoutParams(0, -2, 1f))
            })
        }
        val workouts = journal.workouts()
        session.exercises.forEachIndexed { index, exercise ->
            val target = training.prescription(p, exercise, session)
            val history = sets[exercise.id].orEmpty()
            val previous = workouts.firstNotNullOfOrNull { it.movements[exercise.id] }.orEmpty()
            val last = previous.lastOrNull()
            body.panel {
                text("${(index + 1).toString().padStart(2, '0')}  /  ${exercise.muscle.label.uppercase(locale)}", 11, lime, true)
                gap(4); text(exercise.name, 21, bright, true)
                gap(4); text(targetLine(exercise, target))
                text(target.reserve?.let { "Aim for $it reps in reserve (RIR)." } ?: "Stop before position or steady breathing fails.", 13)
                if (last != null) text("Last workout: ${setLine(exercise, last)}", 13)
                if (history.isNotEmpty()) {
                    gap(8); text(history.mapIndexed { i, entry -> "${i + 1}. ${setLine(exercise, entry)}" }.joinToString("\n"), 13, bright)
                    gap(5); text(training.progression(target, history, exercise, previous, p), 13)
                }
                gap(10)
                addView(row().apply {
                    addView(action("Form guide") { exerciseId = exercise.id; returnToWorkout = true; returnToRankings = false; open("exercise") },
                        LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
                    addView(action("Log set", true) { setDialog(exercise, target, history.lastOrNull() ?: last) },
                        LinearLayout.LayoutParams(0, -2, 1f))
                })
                if (history.isNotEmpty()) {
                    gap(6); button("Undo last set") { if (save { journal.undoSet(workoutLogId, exercise.id) }) render(true) }
                }
            }
        }
        if (sets.isNotEmpty()) body.button("Finish & save workout", true) { finishWorkout(session) }
    }

    private fun finishWorkout(session: Session) {
        ask("Finish workout?", "The working sets you logged will be saved to Progress. Unlogged sets are not added.", "Finish workout") {
            if (save { journal.finish(workoutLogId, session.name, today) }) {
                clearRest(); RestNotification.endSession(this)
                AlertDialog.Builder(this).setTitle("Workout saved")
                    .setMessage("Cool down for about 3 minutes? Easy walking and gentle stretches help you settle after training.")
                    .setNegativeButton("Skip") { _, _ -> guidedPart = ""; tab = Tab.HISTORY; screen = ""; render() }
                    .setPositiveButton("Cool down") { _, _ -> startGuided("cooldown") }
                    .setCancelable(false).show()
            }
        }
    }

    private fun workList(session: Session, p: Profile) = session.exercises.map { it to training.prescription(p, it, session).sets }

    private fun offerWarmUp(session: Session) {
        if (journal.draft(workoutLogId).isNotEmpty()) { startGuided("work"); return }
        val minutes = (warmUp(session.exercises).sumOf { it.seconds } + 59) / 60
        AlertDialog.Builder(this).setTitle("Warm up first?")
            .setMessage("A $minutes-minute follow-along warm-up gets your joints and muscles ready. It is not logged as working sets.")
            .setNegativeButton("Skip warm-up") { _, _ -> startGuided("work") }
            .setPositiveButton("Warm up") { _, _ -> startGuided("warmup") }.show()
    }

    private fun startGuided(part: String) {
        guidedPart = part; mobilityIndex = 0; pausedLeft = 0; spokenSecond = -1
        if (part == "warmup") skipped = emptySet()
        if (journal.voiceCues) ensureTts()
        screen = "guided"
        if (part == "work") enterReady() else beginMove()
        render()
    }

    private fun exitGuided() {
        val cooledDown = guidedPart == "cooldown" && journal.draft(workoutLogId).isEmpty()
        guidedPart = ""; guidedPhase = ""; pausedLeft = 0
        RestNotification.endSession(this)
        if (restUntil > SystemClock.elapsedRealtime()) RestNotification.show(this, restStarted, restUntil)
        if (cooledDown) { tab = Tab.HISTORY; screen = "" } else screen = "workout"
        render()
    }

    private fun timer(millis: Long) {
        phaseLength = millis; phaseEnds = SystemClock.elapsedRealtime() + millis; pausedLeft = 0; spokenSecond = -1
    }
    private fun moves(session: Session) = if (guidedPart == "warmup") warmUp(session.exercises) else coolDown(session.exercises)
    private fun beginMove() {
        val move = moves(activeSession() ?: return).getOrNull(mobilityIndex) ?: return
        guidedPhase = "move"; timer(move.seconds * 1000L)
        speak(move.name)
    }
    private fun nextMove() {
        val session = activeSession() ?: return
        mobilityIndex++
        if (mobilityIndex < moves(session).size) { cue(); beginMove(); return }
        if (guidedPart == "warmup") {
            speak("Warm-up complete"); cue()
            guidedPart = "work"; enterReady()
        } else {
            speak("Cool-down complete. Well done."); cue()
            exitGuided(); return
        }
    }
    private fun guidedStep(): Pair<GuidedStep, Prescription>? {
        val session = activeSession() ?: return null
        val p = profileFor(session)
        val step = nextGuidedStep(workList(session, p), journal.draft(workoutLogId), skipped) ?: return null
        return step to training.prescription(p, step.exercise, session)
    }
    private fun enterReady() {
        guidedPhase = if (guidedStep() == null) "done" else "ready"
        pausedLeft = 0
    }
    private fun beginLead() { guidedPhase = "lead"; timer(3_000) }
    private fun beginWork() {
        val (step, target) = guidedStep() ?: run { enterReady(); return }
        guidedPhase = "work"
        val hold = holdSeconds(step.exercise, target)
        if (hold > 0) timer(hold * 1000L) else { phaseEnds = SystemClock.elapsedRealtime(); phaseLength = 0; pausedLeft = 0 }
        speak("Go"); cue()
    }
    /** Logs a timed set; [elapsed] is the total time held across both sides. */
    private fun logHold(elapsed: Long) {
        val (step, target) = guidedStep() ?: return
        val perSide = if (step.exercise.perSide) elapsed / 2 else elapsed
        val seconds = (perSide / 1000).toInt().coerceIn(1, 1800)
        val last = journal.draft(workoutLogId)[step.exercise.id]?.lastOrNull()
            ?: journal.workouts().firstNotNullOfOrNull { it.movements[step.exercise.id] }?.lastOrNull()
        if (logSet(step.exercise, target, SetEntry(seconds, last?.kg ?: 0.0, null))) startRestPhase() else enterReady()
    }
    private fun startRestPhase() {
        val next = guidedStep()
        if (next == null) {
            clearRest(); guidedPhase = "done"; speak("All planned sets are done. Great work."); cue()
        } else {
            guidedPhase = "rest"; phaseEnds = restUntil; phaseLength = restUntil - restStarted; pausedLeft = 0; spokenSecond = -1
            speak("Rest. Next up: ${next.first.exercise.name}")
        }
        render()
    }
    private fun afterRest() { clearRest(); beginLead(); render() }
    private fun phaseFinished() {
        when (guidedPhase) {
            "move" -> { nextMove(); render() }
            "lead" -> { beginWork(); render() }
            "work" -> logHold(phaseLength)
            "rest" -> afterRest()
        }
    }
    private fun togglePause() {
        val now = SystemClock.elapsedRealtime()
        if (pausedLeft > 0) {
            phaseEnds = now + pausedLeft; pausedLeft = 0
            if (guidedPhase == "rest") {
                restUntil = phaseEnds; restStarted = phaseEnds - phaseLength
                RestNotification.show(this, restStarted, restUntil)
            }
        } else {
            pausedLeft = (phaseEnds - now).coerceAtLeast(1)
            if (guidedPhase == "rest") RestNotification.clear(this)
        }
        render()
    }
    private fun ensureTts() {
        if (tts == null) tts = TextToSpeech(applicationContext) { ttsReady = it == TextToSpeech.SUCCESS }
    }
    private fun speak(text: String) {
        if (ttsReady && journal.voiceCues) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "cue")
    }
    private fun cue(strong: Boolean = true) {
        if (::content.isInitialized) content.performHapticFeedback(if (strong) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun showGuided() {
        val session = activeSession() ?: run { guidedPart = ""; screen = ""; showToday(); return }
        val p = profileFor(session)
        val work = workList(session, p)
        val draft = journal.draft(workoutLogId)
        val (done, total) = guidedProgress(work, draft)
        val mobility = guidedPart != "work"
        body.addView(row().apply {
            addView(action("\u2039  Exit") { goBack() }, LinearLayout.LayoutParams(-2, -2))
            addView(View(this@MainActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(CheckBox(this@MainActivity).apply {
                text = "Voice"; setTextColor(bright); isChecked = journal.voiceCues
                contentDescription = getString(R.string.voice_cues)
                setOnCheckedChangeListener { _, on -> if (save { journal.voiceCues = on } && on) ensureTts() }
            })
        })
        body.gap(14)
        val kicker = body.text("", 12, lime, true).apply { letterSpacing = .14f }
        body.gap(4)
        val title = body.text("", 30, bright, true)
        body.gap(4)
        val detail = body.text("", 15)
        val clock = label("", 72, lime, true).apply { gravity = Gravity.CENTER; contentDescription = "Timer" }
        body.gap(10); body.addView(clock, -1, -2)
        var countdown = false
        var countUp = false
        var notice = ""
        if (mobility) {
            val list = moves(session)
            val move = list[mobilityIndex.coerceIn(0, list.lastIndex)]
            kicker.text = "${if (guidedPart == "warmup") "WARM-UP" else "COOL-DOWN"}   /   ${mobilityIndex + 1} OF ${list.size}"
            title.text = move.name; detail.text = move.cue
            countdown = true; notice = move.name
            list.getOrNull(mobilityIndex + 1)?.let { body.gap(6); body.text("Next: ${it.name}", 14, bright).gravity = Gravity.CENTER }
            body.gap(16)
            body.button(if (pausedLeft > 0) "Resume" else "Pause", true) { togglePause() }
            body.gap(6); body.button("Next move") { nextMove(); render() }
            body.gap(6); body.button(if (guidedPart == "warmup") "Skip warm-up" else "End cool-down") {
                if (guidedPart == "warmup") { guidedPart = "work"; enterReady(); render() } else exitGuided()
            }
        } else {
            val next = guidedStep()
            kicker.text = "GUIDED   /   $done OF $total SETS LOGGED"
            if (next == null || guidedPhase == "done") {
                guidedPhase = "done"
                title.text = "All planned sets done"
                detail.text = if (draft.isEmpty()) "No sets were logged. You can go back and pick up any exercise."
                    else "Save the session to Progress, then cool down."
                notice = "All sets done"
                body.gap(12)
                if (draft.isNotEmpty()) { body.button("Finish & save workout", true) { finishWorkout(session) }; body.gap(6) }
                body.button("Back to session") { exitGuided() }
            } else {
                val (step, target) = next
                val ex = step.exercise
                val hold = holdSeconds(ex, target)
                val unit = if (ex.seconds) "sec" else "reps"
                val goal = "${target.low}\u2013${target.high} $unit${if (ex.perSide) " / side" else ""}"
                when (guidedPhase) {
                    "rest" -> {
                        title.text = "Rest"; countdown = true; notice = "Rest"
                        detail.text = "Breathe and reset. The next set starts automatically."
                        body.gap(10)
                        body.panel {
                            text("NEXT UP  /  SET ${step.set} OF ${step.sets}", 11, lime, true)
                            gap(4); text(ex.name, 19, bright, true); text(goal, 14)
                            gap(8); addView(demo(ex.id, small = true))
                        }
                        body.button(if (pausedLeft > 0) "Resume" else "Pause") { togglePause() }
                        body.gap(6); body.addView(row().apply {
                            addView(action("+15 s") {
                                restUntil += 15_000; phaseEnds = restUntil; phaseLength += 15_000
                                if (pausedLeft > 0) pausedLeft += 15_000 else RestNotification.show(this@MainActivity, restStarted, restUntil)
                                render()
                            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
                            addView(action("Skip rest", true) { afterRest() }, LinearLayout.LayoutParams(0, -2, 1f))
                        })
                    }
                    else -> {
                        title.text = ex.name
                        detail.text = "Set ${step.set} of ${step.sets}  \u00b7  $goal" +
                            (target.reserve?.let { "  \u00b7  stop with $it in reserve" } ?: "")
                        notice = "${ex.name}: set ${step.set} of ${step.sets}"
                        body.gap(10); body.addView(demo(ex.id))
                        body.gap(8); body.text(ex.cues.first(), 14, bright)
                        body.gap(12)
                        when (guidedPhase) {
                            "lead" -> { countdown = true; kicker.text = "GET READY" }
                            "work" -> if (hold > 0) {
                                countdown = true
                                if (ex.perSide) body.text("Switch sides halfway.", 14)
                                body.button("End hold early", true) { logHold(SystemClock.elapsedRealtime() - (phaseEnds - phaseLength)) }
                            } else {
                                countUp = true
                                body.button("Log this set", true) {
                                    val previous = draft[ex.id]?.lastOrNull() ?: journal.workouts().firstNotNullOfOrNull { it.movements[ex.id] }?.lastOrNull()
                                    setDialog(ex, target, previous) { startRestPhase() }
                                }
                            }
                            else -> {
                                guidedPhase = "ready"
                                clock.text = if (hold > 0) "${hold}s" else "${target.high}"
                                body.button("Start set", true) { beginLead(); render() }
                            }
                        }
                        if (countdown) { body.gap(6); body.button(if (pausedLeft > 0) "Resume" else "Pause") { togglePause() } }
                        body.gap(6); body.button("Skip exercise") { skipped = skipped + ex.id; clearRest(); enterReady(); render() }
                    }
                }
            }
        }
        body.gap(14)
        body.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = if (mobility) moves(session).size else total.coerceAtLeast(1)
            progress = if (mobility) mobilityIndex else done
            progressTintList = ColorStateList.valueOf(lime)
            contentDescription = if (mobility) "Move ${mobilityIndex + 1} of ${moves(session).size}" else "$done of $total sets logged"
        }, -1, dp(10))
        if (guidedPhase != "rest" && notice.isNotEmpty()) RestNotification.showSession(this,
            if (mobility) RestNotification.SessionProgress(if (guidedPart == "warmup") "Warm-up" else "Cool-down", mobilityIndex, moves(session).size)
            else RestNotification.SessionProgress(session.name, done, total), notice)
        if (!countdown && !countUp) return
        clock.post(object : Runnable {
            override fun run() {
                if (!clock.isAttachedToWindow || screen != "guided") return
                val now = SystemClock.elapsedRealtime()
                if (countUp) {
                    val secs = (now - phaseEnds) / 1000
                    clock.text = "${secs / 60}:${(secs % 60).toString().padStart(2, '0')}"
                    clock.postDelayed(this, 250); return
                }
                val left = if (pausedLeft > 0) pausedLeft else phaseEnds - now
                if (pausedLeft == 0L && left <= 0) { phaseFinished(); return }
                val secs = (left + 999) / 1000
                clock.text = if (pausedLeft > 0) "Paused" else if (secs >= 60) "${secs / 60}:${(secs % 60).toString().padStart(2, '0')}" else "$secs"
                if (pausedLeft == 0L && secs != spokenSecond) {
                    spokenSecond = secs
                    val half = (phaseLength / 2 + 999) / 1000
                    when {
                        guidedPhase == "lead" -> { cue(false); speak("$secs") }
                        secs <= 3 -> cue(false)
                        guidedPhase == "work" && guidedStep()?.first?.exercise?.perSide == true && secs == half -> { cue(); speak("Switch sides") }
                    }
                }
                clock.postDelayed(this, 200)
            }
        })
    }

    /** Looping form demo from assets/demos/<id>.webp. Tap to pause; stays still when system animations are off. */
    private fun demo(id: String, small: Boolean = false): View {
        val width = if (small) dp(160) else resources.displayMetrics.widthPixels - dp(40)
        val frame = FrameLayout(this).apply {
            background = shape(Color.rgb(238, 243, 234), 16); clipToOutline = true
            contentDescription = getString(R.string.form_demo)
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        }
        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        frame.addView(image, FrameLayout.LayoutParams(width, width * 208 / 320))
        val assets = applicationContext.assets
        contentReader.execute {
            val drawable = runCatching {
                android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(assets, "demos/$id.webp"))
            }.getOrNull()
            runOnUiThread {
                if (drawable == null) {
                    frame.removeAllViews()
                    frame.addView(label("Demo coming soon. Follow the form steps below.", 14, darkInk).apply {
                        gravity = Gravity.CENTER; setPadding(dp(12), dp(12), dp(12), dp(12))
                    }, FrameLayout.LayoutParams(width, if (small) -2 else width * 208 / 320))
                    return@runOnUiThread
                }
                image.setImageDrawable(drawable)
                val animated = drawable as? android.graphics.drawable.AnimatedImageDrawable ?: return@runOnUiThread
                if (android.animation.ValueAnimator.areAnimatorsEnabled() && image.isAttachedToWindow) animated.start()
                image.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) { if (android.animation.ValueAnimator.areAnimatorsEnabled()) animated.start() }
                    override fun onViewDetachedFromWindow(v: View) = animated.stop()
                })
                frame.setOnClickListener { if (animated.isRunning) animated.stop() else animated.start() }
            }
        }
        return frame
    }

    private fun restBar() = row().apply {
        setBackgroundColor(bg); setPadding(dp(16), dp(3), dp(8), dp(3))
        val countdown = label("Rest timer", 15, lime, true)
        addView(countdown, LinearLayout.LayoutParams(0, -2, 1f))
        if (!RestNotification.hasPermission(this@MainActivity)) addView(action("Notify") {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 62)
        })
        addView(action("Dismiss") { clearRest(); render(true) })
        countdown.post(object : Runnable {
            override fun run() {
                if (!countdown.isAttachedToWindow) return
                val seconds = restSecondsRemaining(restUntil, SystemClock.elapsedRealtime())
                countdown.text = if (seconds == 0L) "Rest timer complete" else "Rest timer: ${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
                if (seconds > 0) countdown.postDelayed(this, 250)
            }
        })
    }

    private fun clearRest() {
        restUntil = 0L
        RestNotification.clear(this)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 63) render(true)
        if (requestCode == 62 && RestNotification.hasPermission(this)) {
            RestNotification.show(this, restStarted, restUntil)
            render(true)
        }
    }

    private fun setLine(exercise: Exercise, entry: SetEntry) =
        "${entry.quantity} ${if (exercise.seconds) if (exercise.perSide) "sec/side" else "sec" else if (exercise.perSide) "reps/side" else "reps"}  \u00b7  " +
            (if (entry.kg == 0.0) "no added load" else "${number(entry.kg)} kg") +
            (entry.reserve?.takeUnless { exercise.seconds }?.let { "  \u00b7  $it RIR" }.orEmpty())

    private fun LinearLayout.field(title: String, initial: String = "", input: Int = InputType.TYPE_CLASS_TEXT): EditText {
        val field = EditText(this@MainActivity).apply {
            id = View.generateViewId(); inputType = input; setSingleLine(true)
            setText(initial); setSelectAllOnFocus(true); setPadding(dp(8), dp(9), dp(8), dp(9))
        }
        text(title, 13, bright, true).labelFor = field.id
        addView(field, -1, -2); gap(5)
        return field
    }
    private fun form() = column().apply { setPadding(dp(20), dp(8), dp(20), dp(8)) }
    private fun dialog(title: String, form: LinearLayout, positive: String = "Save", submit: () -> Boolean) {
        val scroller = ScrollView(this).apply { addView(form) }
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(scroller).setNegativeButton("Cancel", null)
            .setPositiveButton(positive, null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (submit()) dialog.dismiss() }
        }
        dialog.show()
    }
    private fun EditText.raw() = text.toString().trim()
    private fun EditText.decimal(): Double? {
        val input = raw().replace(',', '.')
        input.toDoubleOrNull()?.let { return it }
        val position = java.text.ParsePosition(0)
        val parsed = java.text.NumberFormat.getNumberInstance(locale).parse(raw(), position)
        return parsed?.toDouble()?.takeIf { position.index == raw().length }
    }
    private val decimal = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
    /** Records a completed set, starts rest and celebrates any new personal record. */
    private fun logSet(exercise: Exercise, target: Prescription, entry: SetEntry): Boolean {
        val history = journal.workouts().mapNotNull { it.movements[exercise.id] }.flatten() +
            journal.draft(workoutLogId)[exercise.id].orEmpty()
        val records = newRecords(recordOf(history, exercise.seconds), entry, exercise.seconds)
        if (!save { journal.recordSet(workoutLogId, exercise.id, entry) }) return false
        restStarted = SystemClock.elapsedRealtime()
        restUntil = restStarted + target.rest * 1000L
        RestNotification.show(this, restStarted, restUntil)
        if (records.isNotEmpty()) celebrate(exercise, entry, records)
        return true
    }

    private fun celebrate(exercise: Exercise, entry: SetEntry, records: List<RecordKind>) {
        content.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        speak("New personal record")
        val lines = records.map {
            when (it) {
                RecordKind.ESTIMATED_MAX -> "Estimated one-rep max: ${number(estimatedOneRepMax(entry, false)!!)} kg"
                RecordKind.HEAVIEST -> "Best loaded set: ${number(entry.kg)} kg \u00d7 ${entry.quantity}"
                RecordKind.UNLOADED -> if (exercise.seconds) "Longest hold: ${entry.quantity} s" else "Most bodyweight reps: ${entry.quantity}"
            }
        }
        AlertDialog.Builder(this).setTitle("\ud83c\udfc6  New personal record")
            .setMessage("${exercise.name}\n\n${lines.joinToString("\n")}\n\nNice work. Keep the next sets just as clean.")
            .setPositiveButton("Keep going", null).show()
    }

    private fun setDialog(exercise: Exercise, target: Prescription, previous: SetEntry?, after: () -> Unit = { render(true) }) {
        val form = form()
        val quantity = form.field(if (exercise.seconds) if (exercise.perSide) "Seconds per side" else "Seconds" else if (exercise.perSide) "Reps per side" else "Reps",
            (previous?.quantity ?: target.low).toString(), InputType.TYPE_CLASS_NUMBER)
        val load = form.field("Added kg (per dumbbell if using two)", previous?.kg?.let(::number) ?: "0", decimal)
        val rir = target.reserve?.let { form.field("Reps in reserve (0 to 10)", it.toString(), InputType.TYPE_CLASS_NUMBER) }
        form.text("Use 0 kg for bodyweight." + when {
            exercise.perSide -> " Complete both sides for one working set."
            exercise.seconds -> " Stop before your position or breathing fails."
            else -> ""
        }, 13)
        dialog("Log ${exercise.name}", form) {
            val q = quantity.raw().toIntOrNull()?.takeIf { it in 1..if (exercise.seconds) 1800 else 200 }
            val kg = load.decimal()?.takeIf { it in 0.0..1000.0 }
            val r = rir?.raw()?.toIntOrNull()?.takeIf { it in 0..10 }
            when {
                q == null -> { quantity.error = if (exercise.seconds) "Enter 1 to 1800 seconds" else "Enter 1 to 200 reps"; false }
                kg == null -> { load.error = "Enter a weight between 0 and 1000 kg"; false }
                rir != null && r == null -> { rir.error = "Enter a number from 0 to 10"; false }
                else -> logSet(exercise, target, SetEntry(q, kg, r)).also { if (it) after() }
            }
        }
    }

    private fun showLibrary() {
        heading("MOVEMENTS / TECHNIQUE", "Exercise library", "Find a movement for the muscle you want to train.")
        val p = profile
        body.button("Best exercises by body part", true) {
            rankedMuscle = filter ?: Muscle.CHEST; rankedEquipment = p?.equipment ?: Equipment.GYM; open("rankings")
        }
        body.gap(10)
        body.panel {
            select("Target muscle", listOf(null) + Muscle.entries, filter) { it?.label ?: "All muscles" }.also { selection ->
                if (p != null) addView(CheckBox(this@MainActivity).apply {
                    text = getString(R.string.equipment_filter, p.equipment.label); isChecked = ownEquipment
                    setOnCheckedChangeListener { _, checked -> ownEquipment = checked }
                })
                button("Apply filters", true) { filter = selection(); render() }
            }
        }
        val results = training.library.filter {
            (filter == null || it.muscle == filter) && (p == null || !ownEquipment || training.available(it, p.equipment))
        }
        body.section("${results.size} movements")
        results.forEach { ex ->
            body.panel {
                text("${ex.muscle.label.uppercase(locale)}  /  ${training.gear(ex)}", 11, lime, true)
                gap(4); text(ex.name, 20, bright, true); gap(8)
                button("Technique & alternatives") { exerciseId = ex.id; returnToWorkout = false; returnToRankings = false; open("exercise") }
            }
        }
    }

    private fun showRankings() {
        heading("LIBRARY / MUSCLE RANKINGS", "Best by body part",
            "Ranked starting points, not a universal best exercise. Choose what you can load and perform comfortably.")
        body.panel(true) {
            val muscle = select("Body part", Muscle.entries, rankedMuscle) { it.label }
            val equipment = select("Available equipment", Equipment.entries, rankedEquipment) { it.label }
            button("Show recommendations", true) { rankedMuscle = muscle(); rankedEquipment = equipment(); render() }
        }
        val ranking = training.ranking(rankedMuscle)
        body.section(rankedMuscle.label, ranking.criteria)
        val ranked = ranking.ids.map(training::exercise).filter { training.available(it, rankedEquipment) }
        if (ranked.isEmpty()) body.panel { text("No ranked movement matches this equipment. View the equipment notes or choose a different body part.") }
        ranked.forEachIndexed { index, exercise ->
            body.panel {
                text("#${index + 1}  /  ${training.gear(exercise)}", 12, lime, true)
                gap(4); text(exercise.name, 20, bright, true)
                gap(3); text(training.muscleNames(exercise.primary))
                gap(8); button("View technique") {
                    exerciseId = exercise.id; returnToWorkout = false; returnToRankings = true; open("exercise")
                }
            }
        }
        body.text(training.limitations(rankedEquipment), 13)
    }

    private fun showExercise() {
        val ex = training.exercise(exerciseId)
        val session = if (returnToWorkout) activeSession() else null
        val p = if (session != null) profileFor(session) else profile ?: Profile(Goal.MUSCLE, Experience.NEW, Equipment.GYM, 3, null)
        val target = training.prescription(p, ex, session)
        heading("${ex.muscle.label.uppercase(locale)} / FORM GUIDE", ex.name, training.gear(ex))
        body.addView(demo(ex.id)); body.gap(4)
        body.text("Tap the demo to pause or play. It follows your system animation setting.", 12); body.gap(12)
        body.panel(true) {
            text("Working sets", 21, bright, true); gap(5); text(targetLine(ex, target), 16, lime, true)
            gap(5); text("Primary: ${training.muscleNames(ex.primary)}")
            if (ex.secondary.isNotEmpty()) text("Secondary: ${training.muscleNames(ex.secondary)}")
            target.tempo?.let { text("Tempo: ${it.joinToString(" / ")} sec (lower, pause, lift, pause)", 13) }
        }
        body.panel { text("How to do it", 21, bright, true); bullets(ex.cues) }
        body.panel { text("Common mistakes", 21, bright, true); bullets(ex.mistakes) }
        body.panel { text("Make it easier or harder", 20, bright, true); bullets(listOf(ex.easier, ex.harder)) }
        val gear = if (returnToRankings) rankedEquipment else p.equipment
        body.section("Alternatives", "Fits ${gear.label.lowercase(locale)} gear. Substitutes may train different muscles.")
        val alternatives = training.alternatives(ex, gear)
        if (alternatives.isEmpty()) body.panel { text("No listed alternatives match this equipment.") }
        alternatives.forEach { alt ->
            body.panel {
                text(alt.name, 17, bright, true)
                gap(4); text(training.gear(alt), 13)
                gap(5); text(alt.cues.first())
            }
        }
    }

    private fun showFood() {
        val day = today.plusDays(foodOffset.toLong())
        val foods = journal.foods(day)
        heading("NUTRITION / DAILY LOG", "Fuel & food", "Use the log to spot habits, not to judge a meal.")
        body.button("Diet calculator & meal ideas") { open("nutrition") }
        body.gap(10)
        body.panel(true) {
            text(if (foodOffset == 0) "Today's food" else date(day), 23, bright, true)
            gap(5); text("${count(foods.size, "meal")} logged", 15, bright)
            val protein = foods.nutrientTotal(Food::protein)
            val calories = foods.nutrientTotal(Food::calories)
            if (protein != null) text("${protein.amount} g protein logged (${protein.entries}/${foods.size} entries)")
            if (calories != null) text("${calories.amount} kcal logged (${calories.entries}/${foods.size} entries)")
            gap(10); button("Add meal", true) { foodDialog(day) }
            gap(8)
            addView(row().apply {
                addView(action("‹ Earlier") { foodOffset--; render() }, LinearLayout.LayoutParams(0, -2, 1f))
                if (foodOffset < 0) addView(action("Newer ›") { foodOffset++; render() },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6) })
            })
        }
        foods.forEachIndexed { index, food ->
            body.panel {
                text(food.name, 18, bright, true)
                val details = listOfNotNull(food.protein?.let { "$it g protein" }, food.calories?.let { "$it kcal" })
                if (details.isNotEmpty()) { gap(3); text(details.joinToString("  \u00b7  ")) }
                gap(7); button("Remove meal") {
                    ask("Remove meal?", food.name, "Remove") { if (save { journal.removeFood(day, index) }) render(true) }
                }
            }
        }
        body.section("Food that supports training")
        body.panel {
            text("Build a flexible plate", 20, bright, true); gap(6)
            text("Pair a protein food with a carbohydrate, a fruit or vegetable, and a source of fat. For example: dal, rice, vegetables and curd, or tofu, noodles and greens.")
            gap(8)
            val advice = when (profile?.goal) {
                Goal.MUSCLE -> "If training stalls and you're frequently hungry, try adding a regular snack or a slightly larger meal before changing your whole diet."
                Goal.STRENGTH -> "Regular meals and a familiar carb-containing snack before training can help you arrive fueled."
                else -> "Start with regular meals and keep water available. Track protein or calories only if that information is useful to you."
            }
            text(advice)
        }
    }

    private fun LinearLayout.bullets(items: List<String>) {
        items.forEach { gap(5); text("\u2022  $it") }
    }

    private fun LinearLayout.sources(ids: List<String>) {
        ids.distinct().forEach { id ->
            val reference = guidance.references.getValue(id)
            gap(6); button(reference.title) { browser(reference.url) }
        }
    }

    private fun showGuides(recovery: Boolean) {
        val title = if (recovery) "Recovery guide" else "Physique guides"
        heading(if (recovery) "RECOVERY / HABITS" else "TRAIN / PRIORITIES", title, guidance.audience)
        val guides = if (recovery) guidance.recovery else guidance.physique
        for (guide in guides) body.panel {
            text(guide.title, 20, bright, true)
            bullets(guide.steps)
            sources(guide.references)
        }
        body.panel { text("Scope & safety", 18, bright, true); bullets(guidance.boundaries.drop(1)) }
    }

    private fun showNutrition() {
        val guide = guidance.nutrition
        heading("NUTRITION / ESTIMATES", "Diet calculator", "Optional estimates for generally healthy adults. You can skip them and use the meal ideas.")
        body.panel(true) {
            text("Before you calculate", 20, bright, true)
            bullets(listOf(guidance.audience, guidance.boundaries.first()))
            gap(8)
            val confirmation = CheckBox(this@MainActivity).apply { text = getString(R.string.confirm_calculator_audience) }
            addView(confirmation)
            val goals = Goal.entries.filter { it.contentId != null }
            val goal = select("Nutrition goal", goals, profile?.goal?.takeIf { it in goals } ?: Goal.STRENGTH) { it.label }
            button("Enter calculator inputs", true) {
                if (confirmation.isChecked) nutritionDialog(guide.goals.getValue(requireNotNull(goal().contentId)))
                else confirmation.error = "Confirm that this estimate is appropriate for you, or skip to the meal ideas."
            }
        }
        body.section("Indian meal examples", "Meal ideas, not portioned recipes or exact macro menus.")
        guide.meals.forEach { pattern ->
            body.panel {
                text(pattern.title, 20, bright, true)
                pattern.meals.forEach { (meal, foods) ->
                    gap(8); text(meal, 14, lime, true); text(foods)
                }
            }
        }
        body.panel { text("Protein through the day", 20, bright, true); bullets(guide.timing) }
        body.panel { text("How estimates work", 20, bright, true); bullets(guide.energyInstructions + guide.macros); sources(guide.references) }
    }

    private fun nutritionDialog(goal: NutritionGoal) {
        val form = form()
        val age = form.field("Age (years)", input = InputType.TYPE_CLASS_NUMBER)
        val height = form.field("Height (cm)", input = decimal)
        val weight = form.field("Weight (kg)", input = decimal)
        form.text(guidance.nutrition.energyInstructions.first(), 13)
        val equation = form.select("Mifflin–St Jeor equation", listOf(null) + EnergyEquation.entries, null) {
            it?.label ?: "Select an original equation"
        }
        val factors = guidance.nutrition.factors
        val activity = form.select("Usual activity", factors, factors.first()) { it.label }
        val defaultAdjustment = if (goal.id == Goal.FAT_LOSS.contentId) goal.adjustments.last() else goal.adjustments.first()
        val adjust = form.field("Daily adjustment (${goal.adjustments.first()} to ${goal.adjustments.last()} kcal)",
            defaultAdjustment.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED)
        val protein = form.field("Protein (${number(goal.protein.first())}–${number(goal.protein.last())} g/kg)", number(goal.protein.first()), decimal)
        val fat = form.field("Fat (% of energy; ${number(goal.fat.first() * 100)}–${number(goal.fat.last() * 100)})",
            number(100 * (goal.fat.first() + goal.fat.last()) / 2), decimal)
        form.text(goal.note)
        form.gap(6); val error = form.text("", 14, bright)
        dialog("Estimate calories and macros", form, positive = "Calculate") {
            try {
                val estimate = estimateNutrition(age.raw().toIntOrNull() ?: 0, height.decimal() ?: 0.0,
                    weight.decimal() ?: 0.0, requireNotNull(equation()) { "Select an equation or skip the calculation." },
                    activity(), goal, requireNotNull(adjust.raw().toIntOrNull()) { "Enter a whole-number calorie adjustment." },
                    protein.decimal() ?: 0.0, (fat.decimal() ?: 0.0) / 100)
                message("Estimated daily intake",
                    "Maintenance: ${number(kotlin.math.round(estimate.maintenance))} kcal\n" +
                        "With adjustment: ${number(kotlin.math.round(estimate.target))} kcal\n\n" +
                        "Protein: ${number(estimate.protein)} g\nFat: ${number(estimate.fat)} g\nCarbs: ${number(estimate.carbs)} g\n\n" +
                        "These are starting estimates, not minimums or prescriptions. Nothing is saved.")
                true
            } catch (e: IllegalArgumentException) {
                error.text = e.message
                error.requestFocus()
                false
            }
        }
    }

    private fun foodDialog(day: LocalDate) {
        val form = form()
        val name = form.field("Meal or food name")
        val protein = form.field("Protein (g, optional)", input = InputType.TYPE_CLASS_NUMBER)
        val calories = form.field("Energy (kcal, optional)", input = InputType.TYPE_CLASS_NUMBER)
        dialog("Add food \u00b7 ${date(day)}", form) {
            val p = protein.raw().toIntOrNull()?.takeIf { it in 0..1000 }
            val c = calories.raw().toIntOrNull()?.takeIf { it in 0..10000 }
            when {
                name.raw().length !in 1..120 -> { name.error = "Enter a name of 1 to 120 characters"; false }
                protein.raw().isNotEmpty() && p == null -> { protein.error = "Enter 0 to 1000 g, or leave blank"; false }
                calories.raw().isNotEmpty() && c == null -> { calories.error = "Enter 0 to 10000 kcal, or leave blank"; false }
                else -> save { journal.saveFood(day, Food(name.raw(), p, c)) }.also { if (it) render(true) }
            }
        }
    }

    private fun checkinDialog() {
        val day = today
        val old = journal.recovery(day)
        val form = form()
        val energy = form.select("Energy", (1..5).toList(), old?.energy ?: 3) {
            when (it) { 1 -> "1 - Low"; 5 -> "5 - High"; else -> it.toString() }
        }
        val sleep = form.field("Hours slept (optional)", old?.sleep?.let(::number).orEmpty(), decimal)
        val weight = form.field("Body weight in kg (optional)", old?.weight?.let(::number).orEmpty(), decimal)
        val note = form.field("Recovery note (optional)", old?.note.orEmpty())
        dialog("Recovery check-in", form) {
            val h = sleep.decimal()?.takeIf { it in 0.0..24.0 }
            val w = weight.decimal()?.takeIf { it > 0.0 && it <= 1000.0 }
            when {
                sleep.raw().isNotEmpty() && h == null -> { sleep.error = "Enter 0 to 24 hours, or leave blank"; false }
                weight.raw().isNotEmpty() && w == null -> { weight.error = "Enter a positive weight, or leave blank"; false }
                note.raw().length > 250 -> { note.error = "Use up to 250 characters"; false }
                else -> save { journal.saveRecovery(day, Recovery(w, h, energy(), note.raw())) }.also { if (it) render(true) }
            }
        }
    }

    private fun showHistory() {
        val workouts = journal.workouts()
        val checkins = journal.checkins()
        val volume = workouts.weeklyVolume(today)
        heading("JOURNAL / ON THIS DEVICE", "Progress", "Look for patterns over time, not a perfect day.")
        body.panel(true) {
            text("Last 7 days", 23, bright, true); gap(5)
            text("${count(volume.workouts, "workout")}  \u00b7  ${count(volume.workingSets, "working set")}", 16, lime, true)
            gap(10); button("Recovery check-in") { checkinDialog() }
            gap(6); button("Recovery guide") { open("recovery") }
        }
        weeklySummary()
        body.section("Training calendar", "Last 13 weeks. Brighter squares mean more working sets.")
        body.panel {
            val daily = dailySets(workouts)
            val active = daily.keys.count { it > today.minusWeeks(13) }
            addView(HeatmapView(this@MainActivity, daily, today, 13, border, lime, bright).apply {
                contentDescription = "Training calendar: workouts on $active days in the last 13 weeks"
            }, -1, -2)
            gap(6); text("Mon at the top, this week on the right. Today is outlined.", 12)
        }
        personalRecords(workouts)
        bodyLog()
        body.section("Workout history")
        if (workouts.isEmpty()) body.panel { text("Finish a workout to see your actual sets, reps and load here.") }
        workouts.take(30).forEachIndexed { index, item ->
            body.panel {
                text(item.name, 18, bright, true); gap(3)
                text("${date(item.date)}  \u00b7  ${count(item.movements.values.sumOf { it.size }, "set")}")
                gap(6); button("View logged sets") { historyIndex = index; open("history-detail") }
            }
        }
        if (workouts.size > 30) body.text("Showing the latest 30 workouts on this device.")
        body.section("Recovery history")
        if (checkins.isEmpty()) body.panel { text("Start with energy. Sleep and body weight are optional. On a low-energy day, take it easier or rest.") }
        checkins.take(14).forEach { (day, checkin) ->
            body.panel {
                text(date(day), 18, bright, true); gap(3)
                text(listOfNotNull("Energy ${checkin.energy}/5", checkin.sleep?.let { "${number(it)} h sleep" },
                    checkin.weight?.let { "${number(it)} kg" }).joinToString("  \u00b7  "))
                if (checkin.note.isNotEmpty()) text(checkin.note)
            }
        }
        if (checkins.size > 14) body.text("Showing the latest 14 check-ins.")
    }

    private fun personalRecords(workouts: List<Workout>) {
        body.section("Personal records", "From your completed sets. Estimated 1RM uses loaded sets of up to 12 reps.")
        val best = workouts.flatMap { it.movements.entries }.groupBy({ it.key }, { it.value }).map { (id, lists) ->
            val ex = training.exercise(id)
            ex to recordOf(lists.flatten(), ex.seconds)
        }.sortedBy { it.first.name }
        if (best.isEmpty()) { body.panel { text("Finish a workout and your best sets will appear here.") }; return }
        body.panel {
            best.forEachIndexed { i, (ex, record) ->
                if (i > 0) gap(10)
                text(ex.name, 16, bright, true)
                text(listOfNotNull(
                    record.estimatedMax?.let { "e1RM ${number(Math.round(it * 10) / 10.0)} kg" },
                    record.heaviest?.let { "best ${number(it.kg)} kg \u00d7 ${it.quantity}" },
                    record.bestUnloaded?.let { if (ex.seconds) "longest $it s" else "most reps $it" }
                ).joinToString("  \u00b7  "), 13)
            }
        }
    }

    private val bodyLabels = mapOf("weight" to "Body weight (kg)", "waist" to "Waist (cm)", "chest" to "Chest (cm)",
        "arm" to "Upper arm (cm)", "hips" to "Hips (cm)", "thigh" to "Thigh (cm)")

    private fun bodyLog() {
        val entries = journal.body()
        body.section("Body log", "Weight and tape measurements. Trends over weeks matter more than single days.")
        body.panel {
            button("Log weight & measurements", true) { bodyDayChooser() }
            if (entries.isEmpty()) { gap(8); text("Add your first entry. Measure at the same time of day, relaxed, with the tape snug but not tight.") }
            BodyEntry.fields.forEach { field ->
                val points = entries.mapNotNull { (d, e) -> e.value(field)?.let { d to it } }
                if (points.isEmpty()) return@forEach
                gap(14); text(bodyLabels.getValue(field), 15, bright, true)
                val change = points.last().second - points.first().second
                text("Latest ${number(points.last().second)}" + if (points.size > 1) "  \u00b7  ${if (change >= 0) "+" else "\u2212"}${number(Math.abs(change))} since ${date(points.first().first)}" else "", 13)
                if (points.size > 1) {
                    gap(6); addView(LineChartView(this@MainActivity, points.takeLast(60), lime, border, muted).apply {
                        contentDescription = "${bodyLabels.getValue(field)} chart from ${number(points.first().second)} to ${number(points.last().second)}"
                    }, -1, -2)
                }
            }
        }
    }

    private fun bodyDayChooser() {
        val names = (0..30).map { when (it) { 0 -> "Today"; 1 -> "Yesterday"; else -> "$it days ago" } }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Which day?").setItems(names) { _, i -> bodyDialog(today.minusDays(i.toLong())) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun bodyDialog(day: LocalDate) {
        val old = journal.body(day) ?: BodyEntry()
        val form = form()
        form.text("Leave a field blank to clear it. Saved for ${date(day)}.", 13); form.gap(6)
        val inputs = BodyEntry.fields.associateWith { form.field(bodyLabels.getValue(it), old.value(it)?.let(::number).orEmpty(), decimal) }
        dialog("Body log", form) {
            val values = inputs.mapValues { (field, input) ->
                val v = input.decimal()
                val limit = if (field == "weight") 1000.0 else 300.0
                if (input.raw().isNotEmpty() && (v == null || v <= 0.0 || v > limit)) { input.error = "Enter a positive number, or leave blank"; return@dialog false }
                v
            }
            save { journal.saveBody(day, BodyEntry(values["weight"], values["waist"], values["chest"], values["arm"], values["hips"], values["thigh"])) }
                .also { if (it) render(true) }
        }
    }

    private fun showReminders() {
        val saved = journal.reminders
        heading("APP / REMINDERS", "Workout reminders", "A nudge on the days you choose. Nothing leaves this device.")
        val days = mutableSetOf<DayOfWeek>().apply { addAll(saved.days.ifEmpty { profile?.let(training::plan).orEmpty().map { DayOfWeek.of(it.day + 1) } }) }
        var hour = saved.hour
        var minute = saved.minute
        body.panel {
            val enabled = CheckBox(this@MainActivity).apply { text = "Remind me to train"; setTextColor(bright); isChecked = saved.enabled; id = R.id.reminder_enabled }
            addView(enabled)
            gap(8); text("Days", 15, bright, true)
            DayOfWeek.entries.forEach { day ->
                addView(CheckBox(this@MainActivity).apply {
                    text = day.getDisplayName(TextStyle.FULL, locale); setTextColor(bright); isChecked = day in days
                    setOnCheckedChangeListener { _, on -> if (on) days += day else days -= day }
                })
            }
            gap(8)
            val time = action("Time: %02d:%02d".format(locale, hour, minute)) {}
            time.setOnClickListener {
                android.app.TimePickerDialog(this@MainActivity, { _, h, m ->
                    hour = h; minute = m; time.text = "Time: %02d:%02d".format(locale, h, m)
                }, hour, minute, android.text.format.DateFormat.is24HourFormat(this@MainActivity)).show()
            }
            addView(time)
            gap(10); button("Save reminders", true) {
                if (enabled.isChecked && days.isEmpty()) { message("Choose a day", "Pick at least one day for reminders."); return@button }
                if (save { journal.reminders = ReminderSettings(enabled.isChecked, days.toSet(), hour, minute) }) {
                    Reminders.schedule(this@MainActivity)
                    if (enabled.isChecked && !RestNotification.hasPermission(this@MainActivity))
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 63)
                    Toast.makeText(this@MainActivity, if (enabled.isChecked) "Reminders saved" else "Reminders off", Toast.LENGTH_SHORT).show()
                    render(true)
                }
            }
        }
        body.panel {
            text("Delivery", 17, bright, true); gap(4)
            text(when {
                !RestNotification.hasPermission(this@MainActivity) -> "Notifications are off for this app, so reminders can't appear."
                Reminders.canUseExact(this@MainActivity) -> "Exact timing is allowed. Reminders arrive at the chosen minute and return after a restart."
                else -> "Reminders arrive within about 10 minutes of the chosen time and return after a restart. Allow exact alarms for on-the-minute timing."
            })
            if (!Reminders.canUseExact(this@MainActivity)) {
                gap(8); button("Allow exact timing") {
                    startActivity(Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                }
            }
            if (!RestNotification.hasPermission(this@MainActivity)) {
                gap(8); button("Allow notifications") { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 63) }
            }
        }
    }

    private fun showHistoryDetail() {
        val workout = journal.workouts().getOrNull(historyIndex) ?: return
        heading("JOURNAL / WORKOUT", workout.name, date(workout.date))
        workout.movements.forEach { (id, entries) ->
            val ex = training.exercise(id)
            body.panel {
                text(ex.name, 19, bright, true); gap(5)
                entries.forEachIndexed { index, entry -> text("${index + 1}. ${setLine(ex, entry)}") }
            }
        }
    }

    private fun showSettings() {
        heading("APP / PRIVACY", "Settings", "Your profile, workout logs, meals and check-ins stay on this device.")
        body.panel {
            text("App updates", 22, bright, true)
            gap(4); text("Installed version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            gap(5); text(if (BuildConfig.UPDATE_REPO.isBlank())
                "Automatic discovery is off. For a private release, sign into GitHub in your browser and download the signed APK manually."
                else "Check on demand for a signed APK on ${BuildConfig.UPDATE_REPO}. Android asks you before installing.")
            if (BuildConfig.UPDATE_REPO.isNotBlank()) {
                gap(8); button(if (updateInProgress) "Update check in progress" else "Check for updates", true) { checkUpdates() }
                gap(6); button("Open public release page") { browser("https://github.com/${BuildConfig.UPDATE_REPO}/releases") }
            }
            if (BuildConfig.PRIVATE_REPO.isNotBlank()) {
                gap(6); button("Open private release page") { browser("https://github.com/${BuildConfig.PRIVATE_REPO}/releases") }
            }
        }
        body.panel {
            text(getString(R.string.workout_reminders), 22, bright, true); gap(4)
            text(journal.reminders.let { r -> if (!r.enabled || r.days.isEmpty()) "Off" else
                r.days.sorted().joinToString(", ") { it.getDisplayName(TextStyle.SHORT, locale) } + " at %02d:%02d".format(locale, r.hour, r.minute) })
            gap(8); button("Set reminders") { open("reminders") }
        }
        body.panel {
            text("On-device data", 22, bright, true); gap(5)
            text("No account, analytics or cloud backup. Clearing app data or uninstalling removes your logs.")
            gap(8); button("Erase local journal") {
                ask("Erase all local data?", "This permanently removes your profile and training, food and recovery logs.", "Erase data") {
                    if (save { journal.clear() }) { clearRest(); Reminders.schedule(this@MainActivity); tab = Tab.TODAY; screen = ""; render() }
                }
            }
        }
        body.text("This app offers general training and nutrition guidance for adults, not medical advice.", 13)
    }

    private fun browser(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: android.content.ActivityNotFoundException) {
            android.util.Log.w("GymTrainer", "No browser available", e)
            message("Browser unavailable", "Open $url in a browser on your device.")
        }
    }
    private fun message(title: String, description: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(description).setPositiveButton("OK", null).show()
    }
    private fun checkUpdates() {
        if (updateInProgress) return
        runUpdate({ updater.check() }) { release ->
            if (release == null) message("No update available", "You already have the latest compatible release.")
            else ask("Update to ${release.name}?", "Download and verify the official signed APK before opening Android's installer.", "Download") {
                runUpdate({ updater.download(release) }) { installUpdate() }
            }
        }
    }
    private fun <T> runUpdate(operation: () -> T, complete: (T) -> Unit) {
        updateInProgress = true; render(true)
        Thread {
            val result = runCatching(operation)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                updateInProgress = false; render(true)
                result.onSuccess(complete).onFailure {
                    android.util.Log.w("GymTrainer", "Update failed", it)
                    message("Update unavailable", it.message ?: "Could not complete the update.")
                }
            }
        }.start()
    }
    private fun installUpdate() {
        if (!packageManager.canRequestPackageInstalls()) {
            ask("Allow installs from Gym Trainer?", "Android requires this setting for sideloaded updates. Return to the app afterward to open the installer.", "Open Android settings") {
                try { startActivityForResult(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")), 61) }
                catch (e: android.content.ActivityNotFoundException) {
                    android.util.Log.w("GymTrainer", "Installer settings unavailable", e)
                    message("Android settings unavailable", "Open the release page to download and install the APK manually.")
                }
            }
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(ApkProvider.uri(this), "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: android.content.ActivityNotFoundException) {
            android.util.Log.w("GymTrainer", "Package installer unavailable", e)
            message("Installer unavailable", "Download the APK from the release page and open it from your browser.")
        }
    }
    @Deprecated("Returns from Android's per-source installation settings.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 61 && packageManager.canRequestPackageInstalls()) installUpdate()
    }
}
