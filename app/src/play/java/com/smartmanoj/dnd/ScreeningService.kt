package com.smartmanoj.dnd

import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log

/**
 * Gets the number of each incoming call. Android calls this service before the phone rings,
 * if the user selected the app as the "Caller ID & spam app".
 */
class ScreeningService : CallScreeningService() {

    override fun onScreenCall(details: Call.Details) {
        // The phone does not ring before this answer. Give it first: allow the call, change nothing.
        respondToCall(details, CallResponse.Builder().build())
        if (details.callDirection != Call.Details.DIRECTION_INCOMING) return
        val number = details.handle?.schemeSpecificPart.orEmpty()
        Screening.onScreened(applicationContext, number)
        Log.i(Engine.TAG, "SCREENED $number")
    }
}
