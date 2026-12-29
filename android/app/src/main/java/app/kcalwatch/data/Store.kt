package app.kcalwatch.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import app.kcalwatch.core.Body
import app.kcalwatch.core.Calories
import app.kcalwatch.core.DaySnapshot
import app.kcalwatch.core.DayView
import app.kcalwatch.core.EnergyRules
import app.kcalwatch.core.FoodEntry
import app.kcalwatch.food.OpenQuestion
import java.time.LocalDate
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** All that the app keeps. It stays on the phone. */
class Store(context: Context, private val box: SecretBox = KeystoreSecretBox()) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("kcalwatch", Context.MODE_PRIVATE)

    var intervalsKey: String? by Secret("intervals_key")
    var claudeKey: String? by Secret("claude_key")
    var stravaApp: StravaApp?
        get() = readSecret("strava_app", StravaApp.serializer())
        set(value) = writeSecret("strava_app", value, StravaApp.serializer())
    var stravaTokens: StravaTokens?
        get() = readSecret("strava_tokens", StravaTokens.serializer())
        set(value) = writeSecret("strava_tokens", value, StravaTokens.serializer())

    /** Set while the person is on Strava's page: the answer has to carry the same word. */
    var stravaState: String?
        get() = prefs.getString("strava_state", null)
        set(value) = prefs.edit { putString("strava_state", value) }

    /** Strava has announced a new address for 2027, so it can be changed without a new version. */
    var stravaBase: String
        get() = prefs.getString("strava_base", null) ?: StravaApi.DEFAULT_BASE
        set(value) = prefs.edit {
            putString("strava_base", value.takeIf { it.isNotBlank() && it != StravaApi.DEFAULT_BASE })
        }

    var body: Body
        get() = read("body", Body.serializer()) ?: Body()
        set(value) = write("body", value, Body.serializer())
    var lifestyle: Double
        get() = prefs.getFloat("lifestyle", 1.2f).toString().toDouble()
        set(value) = prefs.edit { putFloat("lifestyle", value.toFloat()) }
    var goal: Int
        get() = prefs.getInt("goal", 0)
        set(value) = prefs.edit { putInt("goal", value) }
    var gymMet: Double
        get() = prefs.getFloat("gym_met", Calories.DEFAULT_GYM_MET.toFloat()).toString().toDouble()
        set(value) = prefs.edit { putFloat("gym_met", value.toFloat()) }

    var snapshot: DaySnapshot?
        get() = read("snapshot", DaySnapshot.serializer())
        set(value) = write("snapshot", value, DaySnapshot.serializer())

    /** Open while the Claude app has a dictation whose answer has not come back yet. */
    var question: OpenQuestion?
        get() = read("question", OpenQuestion.serializer())
        set(value) = write("question", value, OpenQuestion.serializer())

    val rules get() = EnergyRules(body, lifestyle, goal)
    val configured get() = !intervalsKey.isNullOrBlank()

    fun food(day: LocalDate): List<FoodEntry> = diary()[day.toString()].orEmpty()

    fun addFood(day: LocalDate, entries: List<FoodEntry>) = changeFood(day) { it + entries }

    fun removeFood(day: LocalDate, which: (FoodEntry) -> Boolean) =
        changeFood(day) { list -> list.filterNot(which) }

    fun dayView(today: LocalDate = LocalDate.now()): DayView =
        DayView.of(today, snapshot, food(today), rules)

    fun listen(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.registerOnSharedPreferenceChangeListener(listener)

    fun unlisten(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)

    private fun changeFood(day: LocalDate, change: (List<FoodEntry>) -> List<FoodEntry>) =
        synchronized(lock) {
            val oldest = day.minusDays(KEEP_DAYS).toString()
            val next = diary().filterKeys { it >= oldest } + (day.toString() to change(food(day)))
            write("diary", next, diaryShape)
        }

    private fun diary(): Map<String, List<FoodEntry>> = read("diary", diaryShape).orEmpty()

    private fun <T> read(key: String, shape: KSerializer<T>): T? =
        prefs.getString(key, null)?.let { decode(it, shape) }

    private fun <T> write(key: String, value: T?, shape: KSerializer<T>) = prefs.edit {
        if (value == null) remove(key) else putString(key, AppJson.encodeToString(shape, value))
    }

    private fun <T> readSecret(key: String, shape: KSerializer<T>): T? =
        prefs.getString(key, null)?.let(box::open)?.let { decode(it, shape) }

    private fun <T> writeSecret(key: String, value: T?, shape: KSerializer<T>) = prefs.edit {
        if (value == null) remove(key)
        else putString(key, box.seal(AppJson.encodeToString(shape, value)))
    }

    private fun <T> decode(text: String, shape: KSerializer<T>): T? = try {
        AppJson.decodeFromString(shape, text)
    } catch (_: SerializationException) {
        null
    }

    private inner class Secret(private val key: String) {
        operator fun getValue(store: Store, property: Any?): String? =
            prefs.getString(key, null)?.let(box::open)

        operator fun setValue(store: Store, property: Any?, value: String?) = prefs.edit {
            val clean = value?.trim()
            if (clean.isNullOrEmpty()) remove(key) else putString(key, box.seal(clean))
        }
    }

    private companion object {
        const val KEEP_DAYS = 60L
        val lock = Any()
        val diaryShape = MapSerializer(String.serializer(), ListSerializer(FoodEntry.serializer()))
    }
}
