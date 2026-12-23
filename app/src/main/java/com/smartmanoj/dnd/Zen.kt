package com.smartmanoj.dnd

import android.app.NotificationManager
import android.app.NotificationManager.Policy
import android.net.Uri
import android.os.Build
import android.util.Log

/** A snapshot of the Do Not Disturb state. */
class ZenState(val filter: Int, private val policy: Policy?) {

    /** Do Not Disturb is on in one of its three forms. */
    val on: Boolean
        get() = filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY ||
            filter == NotificationManager.INTERRUPTION_FILTER_ALARMS ||
            filter == NotificationManager.INTERRUPTION_FILTER_NONE

    /** The usual form of Do Not Disturb: only priority interruptions get through. */
    val priority: Boolean get() = filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY

    val policyKnown: Boolean get() = policy != null

    val callsAllowed: Boolean
        get() = policy != null && policy.priorityCategories and Policy.PRIORITY_CATEGORY_CALLS != 0

    /** All calls ring, so the dialer's own call screen is not hidden. */
    val callsFromAnyone: Boolean
        get() = priority && callsAllowed && policy?.priorityCallSenders == Policy.PRIORITY_SENDERS_ANY

    val repeatCallersAllowed: Boolean
        get() = priority && policy != null &&
            policy.priorityCategories and Policy.PRIORITY_CATEGORY_REPEAT_CALLERS != 0

    /** Who can call through Do Not Disturb, in words. */
    val callSendersText: String
        get() = when {
            !callsAllowed -> "none"
            policy?.priorityCallSenders == Policy.PRIORITY_SENDERS_ANY -> "anyone"
            policy?.priorityCallSenders == Policy.PRIORITY_SENDERS_CONTACTS -> "contacts"
            policy?.priorityCallSenders == Policy.PRIORITY_SENDERS_STARRED -> "starred contacts"
            else -> "unknown"
        }

    companion object {
        fun read(nm: NotificationManager): ZenState {
            val policy = try {
                if (Build.VERSION.SDK_INT >= 30) nm.consolidatedNotificationPolicy else nm.notificationPolicy
            } catch (e: SecurityException) {
                null
            }
            return ZenState(nm.currentInterruptionFilter, policy)
        }

        /**
         * Asks the system if a call from [number] can ring now. This is the same check that the
         * system makes before it rings. Null if the answer is not available.
         */
        fun systemRings(nm: NotificationManager, number: String): Boolean? {
            if (Build.VERSION.SDK_INT < 33) return null
            return try {
                nm.matchesCallFilter(Uri.fromParts("tel", number, null))
            } catch (e: SecurityException) {
                Log.w(Engine.TAG, "matchesCallFilter needs the Contacts permission")
                null
            }
        }
    }
}
