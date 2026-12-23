package com.smartmanoj.dnd.testcaller

import android.app.Activity
import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.UserManager
import android.provider.Settings
import android.service.notification.Condition
import android.service.notification.ZenPolicy
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.util.Log

const val TAG = "DndTestCaller"
const val ACCOUNT_ID = "dnd-test-line"

/**
 * Runs one test command from adb. It shows nothing on the screen.
 *
 * adb shell am broadcast --include-stopped-packages -n com.smartmanoj.dnd.testcaller/.Cmd
 *     -a com.smartmanoj.dnd.testcaller.CMD --es cmd COMMAND
 *
 * Commands: register, unregister, call (--es number N --ei secs S), zen_on (--ez repeat true),
 * zen_off, ringtone_silent, ringtone_restore.
 */
class Cmd : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        try {
            context.applicationContext.run(intent)
        } catch (t: Throwable) {
            Log.e(TAG, "Command failed: ${intent.getStringExtra("cmd")}", t)
        }
    }

    private fun Context.account() =
        PhoneAccountHandle(ComponentName(this, FakeConnectionService::class.java), ACCOUNT_ID)

    private fun Context.run(i: Intent) {
        val telecom = getSystemService(TelecomManager::class.java)
        val nm = getSystemService(NotificationManager::class.java)
        when (val cmd = i.getStringExtra("cmd")) {
            "register" -> {
                telecom.registerPhoneAccount(
                    PhoneAccount.builder(account(), "DND test line")
                        .setCapabilities(PhoneAccount.CAPABILITY_CALL_PROVIDER)
                        .addSupportedUriScheme(PhoneAccount.SCHEME_TEL)
                        .build()
                )
                val serial = getSystemService(UserManager::class.java)
                    .getSerialNumberForUser(Process.myUserHandle())
                Log.i(TAG, "registered component=${account().componentName.flattenToShortString()} " +
                    "id=$ACCOUNT_ID userSerial=$serial")
            }

            "unregister" -> {
                telecom.unregisterPhoneAccount(account())
                Log.i(TAG, "unregistered")
            }

            "call" -> {
                val number = i.getStringExtra("number") ?: error("number is missing")
                val extras = Bundle().apply {
                    putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, Uri.fromParts("tel", number, null))
                    putInt(EXTRA_SECS, i.getIntExtra("secs", 6))
                }
                telecom.addNewIncomingCall(account(), extras)
                Log.i(TAG, "incoming call from $number requested")
            }

            // A temporary mode: no calls, repeat callers allowed. Android merges it with the
            // modes that are active, and the strictest setting wins.
            "zen_on" -> {
                check(nm.isNotificationPolicyAccessGranted) { "no Do Not Disturb access" }
                removeRules(nm)
                // The same as the owner's own sleep mode: silenced notifications are fully hidden,
                // and no app channel can pass ("Apps that can interrupt: none").
                val policy = ZenPolicy.Builder()
                    .allowCalls(ZenPolicy.PEOPLE_TYPE_NONE)
                    .allowRepeatCallers(i.getBooleanExtra("repeat", true))
                    .allowAlarms(true)
                    .allowMedia(true)
                    .allowMessages(ZenPolicy.PEOPLE_TYPE_NONE)
                    .allowConversations(ZenPolicy.CONVERSATION_SENDERS_NONE)
                    .allowReminders(false)
                    .allowEvents(false)
                    .allowSystem(false)
                    .allowPriorityChannels(false)
                    .showFullScreenIntent(false)
                    .showPeeking(false)
                    .showStatusBarIcons(false)
                    .showBadges(false)
                    .showInAmbientDisplay(false)
                    .showInNotificationList(false)
                    .showLights(true)
                    .build()
                val rule = AutomaticZenRule.Builder("Repeat caller test", CONDITION)
                    .setConfigurationActivity(ComponentName(this, ZenConfig::class.java))
                    .setZenPolicy(policy)
                    .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                    .setType(AutomaticZenRule.TYPE_OTHER)
                    .build()
                val id = nm.addAutomaticZenRule(rule)
                nm.setAutomaticZenRuleState(id, Condition(CONDITION, "test", Condition.STATE_TRUE))
                Log.i(TAG, "zen rule on id=$id filter=${nm.currentInterruptionFilter}")
            }

            "zen_off" -> {
                removeRules(nm)
                Log.i(TAG, "zen rules removed filter=${nm.currentInterruptionFilter}")
            }

            // For tests without sound: a ringtone that is a silent audio file. Android starts its
            // ringer as for each other ringtone, so the test is the same. The ringtone "None" is
            // not sufficient: a Motorola phone with Android 15 played a sound for it. The first
            // ringtone is kept until ringtone_restore.
            "ringtone_silent" -> {
                check(Settings.System.canWrite(this)) { "no permission to change system settings" }
                val prefs = getSharedPreferences(RINGTONE_PREFS, Context.MODE_PRIVATE)
                if (!prefs.contains(KEY_SAVED)) {
                    prefs.edit().putString(KEY_SAVED, ringtone()?.toString().orEmpty()).commit()
                }
                val fileBytes = SilentProvider.file(this).length()
                RingtoneManager.setActualDefaultRingtoneUri(
                    this, RingtoneManager.TYPE_RINGTONE, SilentProvider.URI
                )
                Log.i(TAG, "ringtone silent saved=${prefs.getString(KEY_SAVED, null)} " +
                    "now=${ringtone()} fileBytes=$fileBytes cacheBytes=${ringtoneCacheBytes()}")
            }

            // Puts the ringtone back the same way as the Settings app, which also writes the
            // copy that Android plays before the first unlock.
            "ringtone_restore" -> {
                check(Settings.System.canWrite(this)) { "no permission to change system settings" }
                val prefs = getSharedPreferences(RINGTONE_PREFS, Context.MODE_PRIVATE)
                val saved = prefs.getString(KEY_SAVED, null) ?: error("no saved ringtone")
                val uri = if (saved.isEmpty()) null else Uri.parse(saved)
                RingtoneManager.setActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE, uri)
                check(ringtone()?.toString() == uri?.toString()) { "ringtone is ${ringtone()}, not $uri" }
                prefs.edit().remove(KEY_SAVED).commit()
                Log.i(TAG, "ringtone restored now=${ringtone()} cacheBytes=${ringtoneCacheBytes()}")
            }

            else -> Log.e(TAG, "Unknown command: $cmd")
        }
    }

    private fun Context.ringtone(): Uri? =
        RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE)

    /** The size of the copy that Android plays for a call. -1: no copy. */
    private fun Context.ringtoneCacheBytes(): Int = try {
        contentResolver.openInputStream(RINGTONE_CACHE)?.use { it.readBytes().size } ?: -1
    } catch (e: Exception) {
        -1
    }

    private fun removeRules(nm: NotificationManager) {
        nm.automaticZenRules.keys.forEach { nm.removeAutomaticZenRule(it) }
    }

    companion object {
        const val EXTRA_SECS = "secs"
        private const val RINGTONE_PREFS = "ringtone"
        private const val KEY_SAVED = "saved"
        private val RINGTONE_CACHE: Uri = Uri.parse("content://settings/system/ringtone_cache")
        private val CONDITION: Uri = Uri.parse("condition://com.smartmanoj.dnd.testcaller/test")
    }
}

/** An empty settings screen for the temporary Do Not Disturb rule. */
class ZenConfig : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }
}
