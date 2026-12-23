package com.smartmanoj.dnd

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Test switches for debug builds. Only adb can use them:
 *
 * adb shell am broadcast --include-stopped-packages -n com.smartmanoj.dnd/.DebugReceiver
 *     -a com.smartmanoj.dnd.DEBUG [--ez skip_native true] [--ez quiet_alarm true]
 *     [--es record NUMBER] [--es check NUMBER] [--es show NUMBER] [--ez reset true]
 *     [--es action answer|decline]
 */
class DebugReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val prefs = Store(app).prefs
        if (intent.getBooleanExtra("reset", false)) prefs.edit().clear().commit()
        if (intent.hasExtra("skip_native")) {
            prefs.edit()
                .putBoolean(Engine.KEY_DEBUG_SKIP_NATIVE, intent.getBooleanExtra("skip_native", false))
                .commit()
        }
        if (intent.hasExtra("quiet_alarm")) {
            prefs.edit()
                .putBoolean(Engine.KEY_DEBUG_QUIET_ALARM, intent.getBooleanExtra("quiet_alarm", false))
                .commit()
        }
        Log.i(
            Engine.TAG,
            "DEBUG skip_native=" + prefs.getBoolean(Engine.KEY_DEBUG_SKIP_NATIVE, false) +
                " quiet_alarm=" + prefs.getBoolean(Engine.KEY_DEBUG_QUIET_ALARM, false)
        )

        // The call alert of a repeat caller, for a call that rings or is silent now.
        intent.getStringExtra("show")?.let {
            Notifier.ensureChannels(app)
            Notifier.showCall(app, it, null, repeat = true, count = 2)
        }

        // The same code as the Answer and Decline buttons of the call alert.
        when (intent.getStringExtra("action")) {
            "answer" -> ActionReceiver().onReceive(app, Intent(ActionReceiver.ACTION_ANSWER))
            "decline" -> ActionReceiver().onReceive(app, Intent(ActionReceiver.ACTION_DECLINE))
        }

        val record = intent.getStringExtra("record")
        val check = intent.getStringExtra("check")
        if (record == null && check == null) return
        Engine.submit(goAsync()) {
            val nm = app.getSystemService(NotificationManager::class.java)
            if (check != null) {
                val zen = ZenState.read(nm)
                Log.i(
                    Engine.TAG,
                    "DEBUG check $check: filter=${zen.filter} calls=${zen.callSendersText} " +
                        "repeatAllowed=${zen.repeatCallersAllowed} systemRings=${ZenState.systemRings(nm, check)}"
                )
            }
            if (record != null) {
                Notifier.ensureChannels(app)
                Notifier.record(app, record)
                Log.i(Engine.TAG, "DEBUG recorded $record")
            }
        }
    }
}
