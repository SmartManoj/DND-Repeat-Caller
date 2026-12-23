package com.smartmanoj.dnd

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Setup, status and the list of recent calls. */
class MainActivity : Activity(), SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var store: Store
    private lateinit var statusView: TextView
    private lateinit var detailView: TextView
    private lateinit var grantButton: Button
    private lateinit var zenView: TextView
    private lateinit var pauseView: TextView
    private lateinit var logView: TextView
    private var roleAskedAt = 0L

    /** Do Not Disturb can change while this screen is open, for example from Quick Settings. */
    private val zenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.main)
        store = Store(this)
        Notifier.ensureChannels(this)

        statusView = findViewById(R.id.status)
        detailView = findViewById(R.id.detail)
        grantButton = findViewById(R.id.grant)
        zenView = findViewById(R.id.zen)
        pauseView = findViewById(R.id.pause)
        logView = findViewById(R.id.log)

        grantButton.setOnClickListener { requestMissing() }
        findViewById<Switch>(R.id.enabled).apply {
            isChecked = store.enabled
            setOnCheckedChangeListener { _, on ->
                store.enabled = on
                refresh()
            }
        }
        findViewById<Switch>(R.id.backup).apply {
            isChecked = store.backupAlarm
            setOnCheckedChangeListener { _, on -> store.backupAlarm = on }
        }
        findViewById<Button>(R.id.zenSettings).setOnClickListener {
            openSettings(Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS))
        }
        findViewById<Button>(R.id.appSettings).setOnClickListener { openAppSettings() }
        findViewById<Button>(R.id.clearLog).setOnClickListener {
            store.clearLog()
            refreshLog()
        }
    }

    override fun onResume() {
        super.onResume()
        store.prefs.registerOnSharedPreferenceChangeListener(this)
        val zenChanges = IntentFilter(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
        zenChanges.addAction(NotificationManager.ACTION_NOTIFICATION_POLICY_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(zenReceiver, zenChanges, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(zenReceiver, zenChanges)
        }
        refresh()
    }

    override fun onPause() {
        store.prefs.unregisterOnSharedPreferenceChangeListener(this)
        unregisterReceiver(zenReceiver)
        super.onPause()
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        if (key == Store.KEY_LOG) runOnUiThread { refreshLog() }
    }

    // ---- Permissions ----

    private val wanted: List<String>
        get() = buildList {
            add(Manifest.permission.READ_PHONE_STATE)
            // The Play variant gets the number from the call screening service.
            if (!BuildConfig.SCREENING_ROLE) add(Manifest.permission.READ_CALL_LOG)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.ANSWER_PHONE_CALLS)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }

    private fun missing(): List<String> =
        wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    private fun label(permission: String): String = when (permission) {
        Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS -> "Phone"
        Manifest.permission.READ_CALL_LOG -> "Call logs"
        Manifest.permission.READ_CONTACTS -> "Contacts"
        else -> "Notifications"
    }

    private fun requestMissing() {
        val missing = missing()
        when {
            missing.isNotEmpty() -> requestPermissions(missing.toTypedArray(), REQUEST_PERMISSIONS)
            roleMissing() -> requestRole()
            Notifier.trackingBlocked(this) -> openAppSettings()
            fullScreenBlocked() -> openSettings(
                Intent(
                    Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                    Uri.fromParts("package", packageName, null)
                )
            )
        }
    }

    /** The Play variant gets the caller's number only as the phone's "Caller ID & spam app". */
    private fun roleMissing(): Boolean = BuildConfig.SCREENING_ROLE && !Screening.roleHeld(this)

    private fun requestRole() {
        val roles = getSystemService(RoleManager::class.java)
        if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
            roleAskedAt = SystemClock.elapsedRealtime()
            // Android accepts a role request only from an activity that waits for the result.
            @Suppress("DEPRECATION")
            startActivityForResult(
                roles.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING),
                REQUEST_ROLE
            )
        } else {
            openDefaultApps()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        // After two refusals Android shows no dialog: the request comes back at once.
        val noDialog = SystemClock.elapsedRealtime() - roleAskedAt < 700
        if (requestCode == REQUEST_ROLE && roleMissing() && noDialog) openDefaultApps()
        refresh()
    }

    private fun openDefaultApps() {
        openSettings(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
    }

    /** Opens a settings page. Not each phone has each page: then the main settings open. */
    private fun openSettings(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (e2: ActivityNotFoundException) {
                // No settings app: there is nothing to open.
            }
        }
    }

    /** Android 14 and later can refuse the full-screen call screen of an app. */
    private fun fullScreenBlocked(): Boolean =
        Build.VERSION.SDK_INT >= 34 &&
            !getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        // Android shows no dialog after two refusals. Then only the settings page can help.
        val blocked = missing().any { !shouldShowRequestPermissionRationale(it) }
        if (code == REQUEST_PERMISSIONS && blocked && results.all { it != PackageManager.PERMISSION_GRANTED }) {
            openAppSettings()
        }
        refresh()
    }

    private fun openAppSettings() {
        openSettings(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        )
    }

    // ---- Status ----

    private fun refresh() {
        val missing = missing()
        val optional = if (BuildConfig.SCREENING_ROLE) {
            // Android sends calls from contacts to the screening service only with Contacts.
            setOf(Manifest.permission.ANSWER_PHONE_CALLS)
        } else {
            setOf(Manifest.permission.READ_CONTACTS, Manifest.permission.ANSWER_PHONE_CALLS)
        }
        val critical = missing.filterNot { it in optional }
        val noRole = roleMissing()
        val blocked = Notifier.trackingBlocked(this)
        val noFullScreen = fullScreenBlocked()

        statusView.text = when {
            !store.enabled -> "Off"
            critical.isNotEmpty() || noRole || blocked -> "Setup is necessary"
            else -> "Ready"
        }
        val lines = mutableListOf<String>()
        if (missing.isNotEmpty()) {
            lines += "Permissions that are off: " + missing.map(::label).distinct().joinToString(", ") + "."
        }
        if (Manifest.permission.READ_CONTACTS in missing && critical.isEmpty()) {
            lines += "Without Contacts, the app shows no names."
        }
        if (BuildConfig.SCREENING_ROLE && Manifest.permission.READ_CONTACTS in missing) {
            lines += "Without Contacts, Android does not tell the app about calls from your contacts."
        }
        if (noRole) {
            lines += "This app is not the phone's \"Caller ID & spam app\". Android gives the " +
                "caller's number only to that app. This app allows all calls: it blocks no call. " +
                "Android uses only one such app, so the app that has this role now loses it."
        }
        if (blocked && Manifest.permission.POST_NOTIFICATIONS !in missing) {
            lines += "Notifications of this app are off. Turn on the app's notifications and the " +
                "category \"Call tracking (silent)\"."
        }
        if (noFullScreen) {
            lines += "Full-screen notifications of this app are off. The phone rings, but the call " +
                "screen does not open on a locked phone."
        }
        if (lines.isEmpty()) {
            lines += if (store.enabled) {
                "If the same number calls again in 15 minutes, the phone rings during Do Not Disturb."
            } else {
                "The app is off. It does nothing for incoming calls."
            }
        }
        detailView.text = lines.joinToString("\n")
        grantButton.visibility =
            if (missing.isNotEmpty() || noRole || blocked || noFullScreen) View.VISIBLE else View.GONE
        grantButton.text =
            if (missing.isEmpty() && noRole) "Set as Caller ID & spam app" else "Allow permissions"

        zenView.text = zenText()
        pauseView.text = pauseText()
        refreshLog()
    }

    private fun zenText(): String {
        val zen = ZenState.read(getSystemService(NotificationManager::class.java))
        return when {
            !zen.on -> "Do Not Disturb is off now. All calls ring."
            !zen.priority -> "Do Not Disturb is on in a mode that silences all calls. No call can ring."
            !zen.policyKnown -> "Do Not Disturb is on."
            zen.callsFromAnyone -> "Do Not Disturb is on. Calls allowed from: anyone. All calls ring."
            zen.repeatCallersAllowed ->
                "Do Not Disturb is on. Calls allowed from: ${zen.callSendersText}. Repeat callers: allowed."
            else ->
                "Do Not Disturb is on. Calls allowed from: ${zen.callSendersText}. Repeat callers: NOT allowed.\n" +
                    "To let repeat callers ring, open the active mode, then People > Calls, and turn on " +
                    "\"Allow repeat callers\"."
        }
    }

    private fun pauseText(): String {
        val exempt = Build.VERSION.SDK_INT < 30 || packageManager.isAutoRevokeWhitelisted
        return if (exempt) {
            "Android will not pause this app when you do not open it."
        } else {
            "Android pauses apps that you do not open for some months, and removes their permissions. " +
                "In App settings, turn off \"Pause app activity if unused\"."
        }
    }

    private fun refreshLog() {
        val format = SimpleDateFormat("d MMM HH:mm", Locale.getDefault())
        val lines = store.logLines()
        logView.text = if (lines.isEmpty()) {
            "No calls yet."
        } else {
            lines.joinToString("\n\n") { (time, text) -> format.format(Date(time)) + "\n" + text }
        }
    }

    private companion object {
        const val REQUEST_PERMISSIONS = 1
        const val REQUEST_ROLE = 2
    }
}
