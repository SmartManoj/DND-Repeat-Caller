package com.smartmanoj.dnd

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.telephony.TelephonyManager

/** Receives the call state. Android starts the app for this broadcast if the app does not run. */
class CallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        // Android sends each state two times: one time with the number and one time without it.
        @Suppress("DEPRECATION")
        val hasNumber = intent.hasExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
        @Suppress("DEPRECATION")
        val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
        val app = context.applicationContext

        Engine.submit(goAsync()) {
            when (state) {
                TelephonyManager.EXTRA_STATE_RINGING -> when {
                    // This variant gets no number here: the number comes from the screening service.
                    BuildConfig.SCREENING_ROLE -> Screening.onRinging(app)
                    hasNumber -> Engine.onRinging(app, number)
                    else -> warnIfNoCallLog(app)
                }
                TelephonyManager.EXTRA_STATE_OFFHOOK -> Engine.onOffhook(app)
                TelephonyManager.EXTRA_STATE_IDLE -> Engine.onIdle(app)
            }
        }
    }

    private fun warnIfNoCallLog(ctx: Context) {
        val granted = ctx.checkSelfPermission(Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            Store(ctx).log(
                System.currentTimeMillis(),
                "A call came in, but the Call logs permission is off. The caller's number is not available."
            )
        }
    }
}
