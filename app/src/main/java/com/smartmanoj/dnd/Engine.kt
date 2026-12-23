package com.smartmanoj.dnd

import android.Manifest
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import android.provider.ContactsContract.PhoneLookup
import android.telephony.TelephonyManager
import android.util.Log
import java.util.concurrent.Executors

/** Decides what to do when the call state changes. */
object Engine {
    const val TAG = "RepeatCaller"

    /** Android's own time window for repeat callers. */
    const val WINDOW_MS = 15 * 60_000L

    /** The backup alarm uses a slightly shorter window, so it never disagrees with Android. */
    private const val BACKUP_MARGIN_MS = 15_000L

    /** A call that "rings" for longer than this is old data from a missed state change. */
    private const val MAX_RING_MS = 3 * 60_000L

    /** Android starts its ringer in less than one second. After this time, a call is silent. */
    private const val RING_START_GRACE_MS = 3_000L

    private enum class Ring { RINGS, SILENT, OVER }

    /** One thread, so the state changes are handled in the order in which they arrive. */
    private val worker = Executors.newSingleThreadExecutor()

    fun submit(pending: BroadcastReceiver.PendingResult, work: () -> Unit) {
        worker.execute {
            try {
                work()
            } catch (t: Throwable) {
                Log.e(TAG, "Call state handling failed", t)
            } finally {
                pending.finish()
            }
        }
    }

    fun onRinging(ctx: Context, rawNumber: String?) {
        val store = Store(ctx)
        if (!store.enabled) return
        val now = System.currentTimeMillis()
        val number = rawNumber?.trim().orEmpty()
        if (number.isEmpty()) {
            store.log(now, "Hidden number. A call without a number cannot be tracked.")
            return
        }
        // The same call can be reported more than once.
        store.current?.let {
            if (it.number == number && !it.answered && now - it.start < 60_000) return
        }

        val nm = ctx.getSystemService(NotificationManager::class.java)
        val zen = ZenState.read(nm)
        // Ask before this call is recorded: the answer must not include this call itself.
        val systemRings: Boolean? = if (zen.on) ZenState.systemRings(nm, number) else true
        val previous = store.previousCall(number, now)
        val age = previous?.let { now - it.lastSeen }
        val repeat = age != null && age <= WINDOW_MS

        val call = CallEntry(number, now)
        store.current = call
        store.save(call)
        val count = store.callsSince(number, now - WINDOW_MS)

        // Tell Android about this caller at once: the next call can come soon.
        val skipNative = debugFlag(ctx, KEY_DEBUG_SKIP_NATIVE)
        Notifier.ensureChannels(ctx)
        if (!skipNative) Notifier.record(ctx, number)

        val name = contactName(ctx, number)
        val who = if (name != null) "$name ($number)" else number
        val prefix = if (repeat) "Repeat caller (call $count in 15 min). " else ""

        // In these modes Android hides Truecaller's call notification, also for allowed callers.
        val dialerHidden = zen.priority && !zen.callsFromAnyone
        // The app's own rule says that this call must ring.
        val mustRing = repeat && zen.repeatCallersAllowed &&
            age != null && age <= WINDOW_MS - BACKUP_MARGIN_MS
        val silentNote = when {
            repeat && zen.priority && !zen.repeatCallersAllowed ->
                prefix + "Silent: the active mode does not allow repeat callers."
            zen.repeatCallersAllowed -> "Silenced by Do Not Disturb. A second call in 15 min will ring."
            else -> "Silenced by Do Not Disturb."
        }

        var ring: Ring? = null
        val note: String = when {
            !zen.on -> "Do Not Disturb is off. Call tracked."
            zen.callsFromAnyone -> "Do Not Disturb allows all calls. The phone rings."
            systemRings == false && !mustRing -> silentNote
            else -> {
                val audio = ctx.getSystemService(AudioManager::class.java)
                // On vibrate or silent, Android makes no ring sound that the app can find.
                val ringerOff = audio.getStreamVolume(AudioManager.STREAM_RING) == 0
                ring = observeRing(ctx, audio)
                when {
                    ring == Ring.OVER -> prefix + "The call ended before the app started."
                    ring == Ring.RINGS -> {
                        // Removed when the ringing stops.
                        if (dialerHidden) Notifier.showCall(ctx, number, name, repeat, count)
                        if (repeat) prefix + "The phone rings." else "Allowed caller. The phone rings."
                    }
                    mustRing && (!ringerOff || systemRings == false) ->
                        if (store.backupAlarm) {
                            Notifier.alarm(ctx, number, name, count, debugFlag(ctx, KEY_DEBUG_QUIET_ALARM))
                            prefix + "Android did not ring. Backup alarm started."
                        } else {
                            prefix + "Android did not ring. Backup alarm is off."
                        }
                    systemRings == true && ringerOff -> {
                        if (dialerHidden) Notifier.showCall(ctx, number, name, repeat, count)
                        (if (repeat) prefix else "Allowed caller. ") + "The ringer volume is zero: no sound."
                    }
                    else -> silentNote
                }
            }
        }
        store.log(now, "$who: $note")
        Log.i(TAG, "RINGING $number zen=${zen.filter} systemRings=$systemRings repeat=$repeat " +
            "ageMs=$age dialerHidden=$dialerHidden ring=$ring -> $note")
    }

    /**
     * Finds out if Android rings for the call that comes in now. Android sets the audio mode
     * RINGTONE when it starts its ringer. It does not do this for a call that Do Not Disturb
     * silences. This is a direct observation: it is also correct when Android made its decision
     * before the app could tell it about an earlier call.
     */
    private fun observeRing(ctx: Context, audio: AudioManager): Ring {
        val telephony = ctx.getSystemService(TelephonyManager::class.java)
        val deadline = SystemClock.elapsedRealtime() + RING_START_GRACE_MS
        while (true) {
            if (!isRinging(telephony)) return Ring.OVER
            if (audio.mode != AudioManager.MODE_NORMAL) return Ring.RINGS
            if (SystemClock.elapsedRealtime() >= deadline) return Ring.SILENT
            Thread.sleep(150)
        }
    }

    private fun isRinging(telephony: TelephonyManager?): Boolean = try {
        @Suppress("DEPRECATION")
        telephony == null || telephony.callState == TelephonyManager.CALL_STATE_RINGING
    } catch (e: SecurityException) {
        true
    }

    fun onOffhook(ctx: Context) {
        Notifier.cancelCall(ctx)
        Notifier.cancelAlarm(ctx)
        IncomingCallActivity.close()
        val store = Store(ctx)
        val cur = store.current ?: return // An outgoing call.
        if (cur.answered) return
        val now = System.currentTimeMillis()
        if (now - cur.start > MAX_RING_MS) {
            store.current = null
            return
        }
        val answered = cur.copy(answered = true)
        store.current = answered
        store.save(answered)
        Log.i(TAG, "OFFHOOK answered ${cur.number}")
    }

    fun onIdle(ctx: Context) {
        Notifier.cancelCall(ctx)
        Notifier.cancelAlarm(ctx)
        IncomingCallActivity.close()
        val store = Store(ctx)
        val cur = store.current ?: return
        val now = System.currentTimeMillis()
        store.current = null
        store.save(cur.copy(end = now))
        // Android counts the 15 minutes from the end of a call. Record the caller again now.
        if (store.enabled && !debugFlag(ctx, KEY_DEBUG_SKIP_NATIVE)) {
            Notifier.ensureChannels(ctx)
            Notifier.record(ctx, cur.number)
        }
        Log.i(TAG, "IDLE ${cur.number} answered=${cur.answered} durationMs=${now - cur.start}")
    }

    private fun contactName(ctx: Context, number: String): String? {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        return try {
            val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            ctx.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Test switch: the app tells Android nothing, so the backup alarm can be tested. */
    const val KEY_DEBUG_SKIP_NATIVE = "debug_skip_native"

    /** Test switch: the backup alarm makes no sound. */
    const val KEY_DEBUG_QUIET_ALARM = "debug_quiet_alarm"

    /** Test switches work in debug builds only. */
    private fun debugFlag(ctx: Context, key: String): Boolean =
        ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 &&
            Store(ctx).prefs.getBoolean(key, false)
}
