package com.smartmanoj.dnd

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock

/**
 * The link between the call screening service and the call-state broadcast, for the variant
 * that has no Call logs permission. The service gets the number. The broadcast tells that the
 * phone rings, but it contains no number.
 */
object Screening {

    /** A number is valid for this time. The ringing state usually comes in less than a second. */
    private const val FRESH_MS = 30_000L

    /** The ringing state can come before the screening request. Wait this long for the number. */
    private const val WAIT_MS = 4_000L

    /** Android can report the ringing state of one call more than once. */
    private const val DUPLICATE_MS = 60_000L

    /** True if the user selected this app as the "Caller ID & spam app". */
    fun roleHeld(ctx: Context): Boolean = try {
        ctx.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true
    } catch (e: Exception) {
        false
    }

    /**
     * Called by the screening service. [number] is empty for a call without a number.
     * Returns false if the app is off: then it keeps no caller data.
     */
    fun onScreened(ctx: Context, number: String): Boolean {
        val store = Store(ctx)
        if (!store.enabled) return false
        store.screened = ScreenedCall(number, System.currentTimeMillis(), used = false)
        return true
    }

    /** Called when the phone starts to ring. */
    fun onRinging(ctx: Context) {
        val store = Store(ctx)
        if (!store.enabled) return
        var number = take(store)
        if (number == null) {
            val now = System.currentTimeMillis()
            // A second report of a call that the app handles already.
            val cur = store.current
            if (cur != null && !cur.answered && now - cur.start < DUPLICATE_MS) return
            if (!roleHeld(ctx)) {
                store.log(
                    now,
                    "A call came in, but this app is not the phone's \"Caller ID & spam app\". " +
                        "The caller's number is not available."
                )
                return
            }
            val deadline = SystemClock.elapsedRealtime() + WAIT_MS
            while (number == null && SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(100)
                number = take(store)
            }
        }
        when {
            number != null -> Engine.onRinging(ctx, number)
            !contactsGranted(ctx) -> store.log(
                System.currentTimeMillis(),
                "A call came in, but Android gave no number. Without the Contacts permission, " +
                    "Android does not tell the app about calls from your contacts."
            )
            // Android does not send a hidden number to the screening service.
            else -> Engine.onRinging(ctx, null)
        }
    }

    private fun contactsGranted(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** The number of the call that rings now. Each number is given only one time. */
    private fun take(store: Store): String? {
        val s = store.screened ?: return null
        if (s.used || System.currentTimeMillis() - s.time > FRESH_MS) return null
        store.screened = s.copy(used = true)
        return s.number
    }
}
