package com.calorie.app.data

import android.annotation.SuppressLint
import android.content.Context
import com.calorie.app.logic.Activity
import com.calorie.app.logic.ActivitySource
import com.calorie.app.logic.CookedGuess
import com.calorie.app.logic.Pace
import com.calorie.app.logic.Pricing
import com.calorie.app.logic.PrefsPlan
import com.calorie.app.logic.Provider
import com.calorie.app.logic.Recognizer
import com.calorie.app.logic.ProfileData
import com.calorie.app.logic.Sex
import java.time.LocalDate
import java.time.ZoneId

class Prefs(context: Context) {
    companion object {
        const val THEME_SYSTEM = "system"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"

        /** Scheme built by the app from the system color (logic/Palette). */
        const val COLORS_APP = "app"
        /** The system Material You scheme as is. */
        const val COLORS_SYSTEM = "system"

        const val KEY_UNKNOWN = "unknown"
        const val KEY_OK = "ok"
        const val KEY_BAD = "bad"
    }

    private val sp = context.getSharedPreferences("calorie", Context.MODE_PRIVATE)

    var sex: Sex?
        get() = Sex.byKey(sp.getString("sex", null))
        set(v) = sp.edit().putString("sex", v?.key).apply()

    /**
     * Birth date; null - not set. Profiles saved before the full date keep only the year:
     * then July 1 of that year, which is what the age was computed from before.
     */
    var birthDate: LocalDate?
        get() = when {
            sp.contains("birth_date") -> LocalDate.ofEpochDay(sp.getLong("birth_date", 0))
            sp.getInt("birth_year", 0) > 0 -> LocalDate.of(sp.getInt("birth_year", 0), 7, 1)
            else -> null
        }
        set(v) {
            val e = sp.edit().remove("birth_year")
            if (v == null) e.remove("birth_date") else e.putLong("birth_date", v.toEpochDay())
            e.apply()
        }

    /** Only the birth year is known (old profile): show the year, not a made-up date. */
    val birthYearOnly: Boolean get() = !sp.contains("birth_date") && sp.getInt("birth_year", 0) > 0

    /** Height, cm; 0 - not set. */
    var heightCm: Int
        get() = sp.getInt("height_cm", 0)
        set(v) = sp.edit().putInt("height_cm", v).apply()

    var activity: Activity
        get() = Activity.byKey(sp.getString("activity", null)) ?: Activity.LIGHT
        set(v) = sp.edit().putString("activity", v.key).apply()

    var pace: Pace
        get() = Pace.byKey(sp.getString("pace", null)) ?: Pace.NORMAL
        set(v) = sp.edit().putString("pace", v.key).apply()

    /** Activity level measured from walks and workouts (Pulsar or Health Connect) instead of the manual one, when there is enough data. */
    var activityFromPulsar: Boolean
        get() = sp.getBoolean("activity_from_pulsar", true)
        set(v) = sp.edit().putBoolean("activity_from_pulsar", v).apply()

    /**
     * Where walks and workouts come from. Not in the backup: Health Connect access belongs to
     * the phone, like the language.
     */
    var activitySource: ActivitySource
        get() = ActivitySource.byKey(sp.getString("activity_source", null)) ?: ActivitySource.AUTO
        set(v) = sp.edit().putString("activity_source", v.key).apply()

    /**
     * Diary and weight log mirrored to Health Connect (HealthConnectExport). Off by default: it
     * writes the user's data into a store other apps read. Not in the backup, like the source.
     */
    var hcExport: Boolean
        get() = sp.getBoolean("hc_export", false)
        set(v) = sp.edit().putBoolean("hc_export", v).apply()

    /** Expenditure from the weight trend ahead of Pulsar and the manual level, when there is enough data. */
    var activityFromWeight: Boolean
        get() = sp.getBoolean("activity_from_weight", true)
        set(v) = sp.edit().putBoolean("activity_from_weight", v).apply()

    /** Target weight, kg; 0 - not set (then just lose weight at the chosen pace). */
    var goalKg: Float
        get() = sp.getFloat("goal_kg", 0f)
        set(v) = sp.edit().putFloat("goal_kg", v).apply()

    /** User-defined kcal target instead of the calculated one; 0 - calculate from the profile. */
    var customKcal: Int
        get() = sp.getInt("custom_kcal", 0)
        set(v) = sp.edit().putInt("custom_kcal", v).apply()

    /** The user has read and accepted the disclaimer about the calculated target. */
    /**
     * The goal page has been opened at least once. Until then the target silently uses the
     * default pace, and Today asks to set the goal.
     */
    var goalSeen: Boolean
        get() = sp.getBoolean("goal_seen", false)
        set(v) = sp.edit().putBoolean("goal_seen", v).apply()

    var disclaimerAccepted: Boolean
        get() = sp.getBoolean("disclaimer_accepted", false)
        set(v) = sp.edit().putBoolean("disclaimer_accepted", v).apply()

    var theme: String
        get() = sp.getString("theme", THEME_SYSTEM) ?: THEME_SYSTEM
        set(v) = sp.edit().putString("theme", v).apply()

    /** COLORS_APP / COLORS_SYSTEM. Not in the backup: how the system scheme looks is the phone's. */
    var colors: String
        get() = sp.getString("colors", COLORS_APP) ?: COLORS_APP
        set(v) = sp.edit().putString("colors", v).apply()

    /** Result of the last Claude key check: KEY_OK / KEY_BAD / KEY_UNKNOWN. */
    var keyStatus: String
        get() = sp.getString("key_status", KEY_UNKNOWN) ?: KEY_UNKNOWN
        set(v) = sp.edit().putString("key_status", v).apply()

    /** The same for the Gemini key. */
    var geminiKeyStatus: String
        get() = sp.getString("gemini_key_status", KEY_UNKNOWN) ?: KEY_UNKNOWN
        set(v) = sp.edit().putString("gemini_key_status", v).apply()

    fun keyStatus(p: Provider) = if (p == Provider.GEMINI) geminiKeyStatus else keyStatus

    fun setKeyStatus(p: Provider, v: String) = if (p == Provider.GEMINI) geminiKeyStatus = v else keyStatus = v

    /**
     * Whether the Gemini key is on the paid tier (billing linked to its project). Google does not
     * tell the tier to the key, so the user sets it; it changes only how the cost is shown and
     * whether the privacy note warns about the free tier.
     */
    var geminiPaid: Boolean
        get() = sp.getBoolean("gemini_paid", false)
        set(v) = sp.edit().putBoolean("gemini_paid", v).apply()

    /** Recognizer asked first; the others are asked only when it is gone. */
    var recognizer: Recognizer
        get() = Recognizer.byKey(sp.getString("recognizer", null))
        set(v) = sp.edit().putString("recognizer", v.key).apply()

    /** The user's own "100 g weigh cooked" numbers, see [CookedGuess]. */
    var cookedMine: Map<String, Double>
        get() = CookedGuess.decode(sp.getString("cooked_mine", null))
        set(v) = sp.edit().putString("cooked_mine", CookedGuess.encode(v)).apply()

    /**
     * When a recognizer last answered "model not found", 0 - never. Only shown in settings:
     * every request still tries the chosen one first, so a stray 404 does not lock it out.
     */
    fun goneAt(r: Recognizer): Long = sp.getLong("gone_" + r.key, 0)

    fun setGone(r: Recognizer, at: Long) = sp.edit().putLong("gone_" + r.key, at).apply()

    /**
     * Spending counter of one provider since `since`. nanoUsd is added at the price of the
     * model that answered (prices change with the model, so tokens alone would reprice the
     * past); for Gemini it is what the requests would cost on the paid tier. today - requests
     * since Google's midnight (Pacific time): its free daily limit counts by that day.
     */
    class Usage(val requests: Int, val input: Long, val output: Long, val nanoUsd: Long, val since: Long, val today: Int)

    /** Claude keeps its keys from before Gemini, so the old counter goes on. */
    private fun usageKey(p: Provider, name: String) = when (p) {
        Provider.CLAUDE -> if (name == "since") "usage_since" else "ai_$name"
        Provider.GEMINI -> "gem_$name"
    }

    private fun googleDay(): Long = LocalDate.now(ZoneId.of("America/Los_Angeles")).toEpochDay()

    fun usage(p: Provider): Usage {
        val input = sp.getLong(usageKey(p, "in"), 0)
        val output = sp.getLong(usageKey(p, "out"), 0)
        val nanoKey = usageKey(p, "nano_usd")
        // Counters from before nano-dollars were all Haiku 4.5.
        val nano = if (sp.contains(nanoKey) || p != Provider.CLAUDE) sp.getLong(nanoKey, 0) else Pricing.legacyNanoUsd(input, output)
        val today = if (sp.getLong(usageKey(p, "day"), -1) == googleDay()) sp.getInt(usageKey(p, "today"), 0) else 0
        return Usage(sp.getInt(usageKey(p, "requests"), 0), input, output, nano, sp.getLong(usageKey(p, "since"), 0), today)
    }

    fun addUsage(input: Long, output: Long, r: Recognizer = Recognizer.DEFAULT) {
        val p = r.provider
        val u = usage(p)
        val e = sp.edit()
        if (u.since == 0L) e.putLong(usageKey(p, "since"), System.currentTimeMillis())
        e.putInt(usageKey(p, "requests"), u.requests + 1)
            .putLong(usageKey(p, "nano_usd"), u.nanoUsd + Pricing.nanoUsd(input, output, r))
            .putLong(usageKey(p, "in"), u.input + input)
            .putLong(usageKey(p, "out"), u.output + output)
            .putLong(usageKey(p, "day"), googleDay())
            .putInt(usageKey(p, "today"), u.today + 1)
            .apply()
    }

    /** Profile and goal for a backup file. */
    var profile: ProfileData
        get() = ProfileData(
            sex?.key, birthDate?.toEpochDay(), heightCm, activity.key, pace.key, activityFromPulsar, activityFromWeight,
            goalKg.toDouble(), customKcal, goalSeen, disclaimerAccepted, theme,
        )
        set(p) {
            sex = Sex.byKey(p.sex)
            birthDate = p.birthDay?.let { LocalDate.ofEpochDay(it) }
            heightCm = p.heightCm
            // Unknown keys (a newer app) keep the current value.
            Activity.byKey(p.activity)?.let { activity = it }
            Pace.byKey(p.pace)?.let { pace = it }
            activityFromPulsar = p.activityFromPulsar
            activityFromWeight = p.activityFromWeight
            goalKg = p.goalKg.toFloat()
            customKcal = p.customKcal
            goalSeen = p.goalSeen
            disclaimerAccepted = p.disclaimerAccepted
            if (p.theme in listOf(THEME_SYSTEM, THEME_LIGHT, THEME_DARK)) theme = p.theme
        }

    /** Every setting as stored, for moving to another phone. */
    fun all(): Map<String, Any?> = sp.all

    /** Settings from another phone; commit, so they are on disk before the screens reload. */
    @SuppressLint("ApplySharedPref")
    fun apply(plan: PrefsPlan) {
        val e = sp.edit()
        plan.remove.forEach { e.remove(it) }
        plan.put.forEach { (k, v) ->
            @Suppress("UNCHECKED_CAST")
            when (v) {
                is String -> e.putString(k, v)
                is Int -> e.putInt(k, v)
                is Long -> e.putLong(k, v)
                is Float -> e.putFloat(k, v)
                is Boolean -> e.putBoolean(k, v)
                is Set<*> -> e.putStringSet(k, v as Set<String>)
            }
        }
        e.commit()
    }

    /** The daily count stays: it is what Google's limit sees, not the user's tally. */
    fun resetUsage(p: Provider) {
        sp.edit().remove(usageKey(p, "requests")).remove(usageKey(p, "in")).remove(usageKey(p, "out"))
            .putLong(usageKey(p, "nano_usd"), 0).putLong(usageKey(p, "since"), System.currentTimeMillis()).apply()
    }
}
