package com.smartmanoj.dnd

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import org.json.JSONArray
import org.json.JSONObject

/** One incoming call. [end] is 0 until the call is finished. */
data class CallEntry(
    val number: String,
    val start: Long,
    val end: Long = 0,
    val answered: Boolean = false,
) {
    /** The last time that this call was seen (the end of the call, if known). */
    val lastSeen: Long get() = maxOf(start, end)

    fun toJson(): JSONObject = JSONObject()
        .put("n", number).put("s", start).put("e", end).put("a", answered)

    companion object {
        fun fromJson(o: JSONObject) =
            CallEntry(o.getString("n"), o.getLong("s"), o.optLong("e"), o.optBoolean("a"))
    }
}

/**
 * A number that the call screening service got. [used] is true after the app connected the
 * number to a call that rings.
 */
data class ScreenedCall(val number: String, val time: Long, val used: Boolean)

/** Settings, the call history and the activity log. All data stays on the phone. */
class Store(ctx: Context) {
    private val app = ctx.applicationContext
    val prefs: SharedPreferences = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(v) = prefs.edit().putBoolean(KEY_ENABLED, v).apply()

    var backupAlarm: Boolean
        get() = prefs.getBoolean(KEY_BACKUP_ALARM, true)
        set(v) = prefs.edit().putBoolean(KEY_BACKUP_ALARM, v).apply()

    /** The incoming call that rings or is active now. */
    var current: CallEntry?
        get() = prefs.getString(KEY_CURRENT, null)?.let { parse(it) }
        set(v) {
            prefs.edit().apply {
                if (v == null) remove(KEY_CURRENT) else putString(KEY_CURRENT, v.toJson().toString())
            }.commit()
        }

    /** The last number from the call screening service. Only the Play variant uses this. */
    var screened: ScreenedCall?
        get() {
            val number = prefs.getString(KEY_SCREENED_NUMBER, null) ?: return null
            return ScreenedCall(
                number,
                prefs.getLong(KEY_SCREENED_TIME, 0),
                prefs.getBoolean(KEY_SCREENED_USED, false)
            )
        }
        set(v) {
            prefs.edit().apply {
                if (v == null) {
                    remove(KEY_SCREENED_NUMBER).remove(KEY_SCREENED_TIME).remove(KEY_SCREENED_USED)
                } else {
                    putString(KEY_SCREENED_NUMBER, v.number)
                    putLong(KEY_SCREENED_TIME, v.time)
                    putBoolean(KEY_SCREENED_USED, v.used)
                }
            }.commit()
        }

    fun history(): List<CallEntry> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).map { CallEntry.fromJson(a.getJSONObject(it)) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Adds [call] to the history, or replaces the entry of the same call. */
    fun save(call: CallEntry) {
        val list = history().filterNot { it.number == call.number && it.start == call.start } + call
        val a = JSONArray()
        list.sortedBy { it.start }.takeLast(MAX_HISTORY).forEach { a.put(it.toJson()) }
        prefs.edit().putString(KEY_HISTORY, a.toString()).commit()
    }

    /** The newest call from [number] that started before [before]. */
    fun previousCall(number: String, before: Long): CallEntry? =
        history().filter { it.start < before && sameNumber(it.number, number) }.maxByOrNull { it.lastSeen }

    /** The number of calls from [number] that were seen at or after [since]. */
    fun callsSince(number: String, since: Long): Int =
        history().count { it.lastSeen >= since && sameNumber(it.number, number) }

    fun log(time: Long, text: String) {
        val a = try {
            JSONArray(prefs.getString(KEY_LOG, "[]"))
        } catch (e: Exception) {
            JSONArray()
        }
        a.put(JSONObject().put("t", time).put("m", text))
        val trimmed = JSONArray()
        for (i in maxOf(0, a.length() - MAX_LOG) until a.length()) trimmed.put(a.get(i))
        prefs.edit().putString(KEY_LOG, trimmed.toString()).commit()
    }

    /** Log lines, newest first. */
    fun logLines(): List<Pair<Long, String>> = try {
        val a = JSONArray(prefs.getString(KEY_LOG, "[]"))
        (a.length() - 1 downTo 0).map { a.getJSONObject(it).let { o -> o.getLong("t") to o.getString("m") } }
    } catch (e: Exception) {
        emptyList()
    }

    fun clearLog() = prefs.edit().remove(KEY_LOG).apply()

    private fun parse(raw: String): CallEntry? = try {
        CallEntry.fromJson(JSONObject(raw))
    } catch (e: Exception) {
        null
    }

    /** True if [a] and [b] are the same phone number, with or without the country code. */
    fun sameNumber(a: String, b: String): Boolean {
        if (a == b) return true
        return try {
            if (Build.VERSION.SDK_INT >= 31) {
                val iso = app.getSystemService(TelephonyManager::class.java)?.networkCountryIso.orEmpty()
                PhoneNumberUtils.areSamePhoneNumber(a, b, iso)
            } else {
                @Suppress("DEPRECATION")
                PhoneNumberUtils.compare(a, b)
            }
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        private const val FILE = "state"
        const val KEY_ENABLED = "enabled"
        const val KEY_BACKUP_ALARM = "backup_alarm"
        private const val KEY_CURRENT = "current"
        private const val KEY_HISTORY = "history"
        private const val KEY_SCREENED_NUMBER = "screened_number"
        private const val KEY_SCREENED_TIME = "screened_time"
        private const val KEY_SCREENED_USED = "screened_used"
        const val KEY_LOG = "log"
        private const val MAX_HISTORY = 40
        private const val MAX_LOG = 60
    }
}
