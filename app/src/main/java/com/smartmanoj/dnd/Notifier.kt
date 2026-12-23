package com.smartmanoj.dnd

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * All notifications of the app.
 *
 * Android records a caller for its "repeat callers" rule when a notification with the category
 * CALL and a person with a tel: address is removed. Truecaller's call notification has no person,
 * so Android records nothing. The notifications below supply that person.
 */
object Notifier {
    const val CH_CALLS = "calls"
    const val CH_RECORD = "record"
    const val CH_ALARM = "alarm"

    private const val ID_CALL = 1
    private const val ID_RECORD = 2
    private const val ID_ALARM = 3

    /** No call rings for longer than this. Android then removes the notification by itself. */
    private const val RING_TIMEOUT_MS = 90_000L

    private const val GREEN = 0xFF1B8A5A.toInt()

    private fun manager(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)

    fun ensureChannels(ctx: Context) {
        val calls = NotificationChannel(
            CH_CALLS, "Calls that ring through Do Not Disturb", NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Shows the caller when Do Not Disturb lets a call ring. " +
                "The phone itself makes the sound."
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val record = NotificationChannel(
            CH_RECORD, "Call tracking (silent)", NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "Tells Android who called. Shown for a moment only. Keep this on."
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        val alarm = NotificationChannel(
            CH_ALARM, "Backup alarm for repeat callers", NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Rings on the alarm volume if Android does not ring for a repeat caller."
            // The alarm usage lets the sound through Do Not Disturb, the same as a clock alarm.
            setSound(
                Settings.System.DEFAULT_RINGTONE_URI,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 1000, 1000)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager(ctx).createNotificationChannels(listOf(calls, record, alarm))
    }

    /** True if the user turned off a notification category that the app cannot work without. */
    fun trackingBlocked(ctx: Context): Boolean {
        val nm = manager(ctx)
        if (!nm.areNotificationsEnabled()) return true
        return nm.getNotificationChannel(CH_RECORD)?.importance == NotificationManager.IMPORTANCE_NONE
    }

    private fun telUri(number: String): String = Uri.fromParts("tel", number, null).toString()

    private fun base(ctx: Context, channel: String, number: String, name: String?): Notification.Builder =
        Notification.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setColor(GREEN)
            .setCategory(Notification.CATEGORY_CALL)
            .addPerson(Person.Builder().setUri(telUri(number)).setName(name ?: number).build())
            .setShowWhen(true)
            .setLocalOnly(true)

    /**
     * Tells Android that [number] called now. The notification is posted and removed at once:
     * Android records the caller when the notification is removed.
     */
    fun record(ctx: Context, number: String) {
        val n = base(ctx, CH_RECORD, number, null)
            .setContentTitle("Call tracked")
            .setContentText(number)
            .setTimeoutAfter(5_000)
            .build()
        val nm = manager(ctx)
        nm.notify(ID_RECORD, n)
        nm.cancel(ID_RECORD)
    }

    /**
     * Shows a call that Do Not Disturb lets ring. Android hides Truecaller's own call notification
     * in this case, because that notification does not say who calls.
     */
    fun showCall(ctx: Context, number: String, name: String?, repeat: Boolean, count: Int) {
        val who = name ?: number
        val person = Person.Builder().setUri(telUri(number)).setName(who).setImportant(true).build()
        val screen = callScreen(ctx, number, name, repeat, count, alarm = false)
        val decline = actionIntent(ctx, ActionReceiver.ACTION_DECLINE, 1)
        val answer = actionIntent(ctx, ActionReceiver.ACTION_ANSWER, 2)
        val b = Notification.Builder(ctx, CH_CALLS)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setColor(GREEN)
            .setCategory(Notification.CATEGORY_CALL)
            .addPerson(person)
            .setContentTitle(who)
            // The caller is in the text too: with a large font, Android cuts the title line
            // down to nothing, because the app name is in the same line.
            .setContentText(
                if (repeat) "$who: call $count in 15 minutes"
                else "$who: allowed through Do Not Disturb"
            )
            .setSubText(if (name != null) number else null)
            .setOngoing(true)
            .setShowWhen(true)
            .setLocalOnly(true)
            .setTimeoutAfter(RING_TIMEOUT_MS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(screen)
            // On a locked phone, this turns the screen on and opens the call screen.
            .setFullScreenIntent(screen, true)
        if (Build.VERSION.SDK_INT >= 31) {
            // The standard look of an incoming call, with Answer and Decline buttons.
            b.setStyle(Notification.CallStyle.forIncomingCall(person, decline, answer))
        } else {
            b.addAction(Notification.Action.Builder(null, "Decline", decline).build())
            b.addAction(Notification.Action.Builder(null, "Answer", answer).build())
        }
        manager(ctx).notify(ID_CALL, b.build())
    }

    /** Removes the call notification. Android records the caller at this moment. */
    fun cancelCall(ctx: Context) = manager(ctx).cancel(ID_CALL)

    /**
     * Rings on the alarm volume until the call ends or the user reacts.
     * [quiet] is for tests: the same alert on a channel without sound.
     */
    fun alarm(ctx: Context, number: String, name: String?, count: Int, quiet: Boolean = false) {
        val who = name ?: number
        val screen = callScreen(ctx, number, name, repeat = true, count = count, alarm = true)
        val text = "$who: call $count in 15 minutes. Android did not ring, so this alarm rings."
        val n = Notification.Builder(ctx, if (quiet) CH_CALLS else CH_ALARM)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setColor(GREEN)
            .setCategory(Notification.CATEGORY_ALARM)
            // The caller is first in the text: with a large font, Android shows only the start of
            // each line, and the title line has less space than the text line.
            .setContentTitle("Repeat caller")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSubText(if (name != null) number else null)
            .setOngoing(true)
            .setShowWhen(true)
            .setLocalOnly(true)
            .setTimeoutAfter(RING_TIMEOUT_MS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(screen)
            .setFullScreenIntent(screen, true)
            // Two buttons only: with a large font, three buttons show "De…", "Ans…" and "Sto…".
            // "Stop sound" is on the call screen, which opens with a tap on this alert.
            .addAction(action(ctx, "Decline", ActionReceiver.ACTION_DECLINE, 1))
            .addAction(action(ctx, "Answer", ActionReceiver.ACTION_ANSWER, 2))
            .build()
        // Repeat the sound until the notification is removed, the same as a ringtone.
        n.flags = n.flags or Notification.FLAG_INSISTENT
        manager(ctx).notify(ID_ALARM, n)
    }

    fun cancelAlarm(ctx: Context) = manager(ctx).cancel(ID_ALARM)

    private fun actionIntent(ctx: Context, action: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, code,
            Intent(ctx, ActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun action(ctx: Context, title: String, action: String, code: Int): Notification.Action =
        Notification.Action.Builder(null, title, actionIntent(ctx, action, code)).build()

    private fun callScreen(
        ctx: Context, number: String, name: String?, repeat: Boolean, count: Int, alarm: Boolean,
    ): PendingIntent = PendingIntent.getActivity(
        ctx, if (alarm) 1 else 0,
        IncomingCallActivity.intent(ctx, number, name, repeat, count, alarm),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}
