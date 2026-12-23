package com.smartmanoj.dnd

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.TelecomManager
import android.util.Log

/** The buttons on the call alert. */
class ActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // Each button stops the backup alarm sound.
        Notifier.cancelAlarm(context)
        val telecom = context.getSystemService(TelecomManager::class.java) ?: return
        try {
            @Suppress("DEPRECATION")
            when (intent.action) {
                ACTION_ANSWER -> {
                    telecom.acceptRingingCall()
                    telecom.showInCallScreen(false)
                }
                ACTION_DECLINE -> telecom.endCall()
            }
        } catch (e: SecurityException) {
            Log.w(Engine.TAG, "The Phone permission is necessary for ${intent.action}", e)
            Store(context).log(
                System.currentTimeMillis(),
                "The button did not work: the Phone permission is off."
            )
        }
    }

    companion object {
        const val ACTION_ANSWER = "com.smartmanoj.dnd.ANSWER"
        const val ACTION_DECLINE = "com.smartmanoj.dnd.DECLINE"
        const val ACTION_STOP = "com.smartmanoj.dnd.STOP"
    }
}
