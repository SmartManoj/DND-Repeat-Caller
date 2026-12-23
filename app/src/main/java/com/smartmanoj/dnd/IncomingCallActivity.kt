package com.smartmanoj.dnd

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import java.lang.ref.WeakReference

/**
 * A full-screen call screen with Answer and Decline. It shows on top of the lock screen and turns
 * the screen on. It is necessary because Do Not Disturb hides Truecaller's own call notification.
 */
class IncomingCallActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())

    /** Closes the screen if the call stopped and the app was not told (for example after a crash). */
    private val watchdog = object : Runnable {
        override fun run() {
            if (!stillRinging()) finish() else handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.call)
        current = WeakReference(this)
        bind(intent)
        findViewById<View>(R.id.answer).setOnClickListener { act(ActionReceiver.ACTION_ANSWER) }
        findViewById<View>(R.id.decline).setOnClickListener { act(ActionReceiver.ACTION_DECLINE) }
        findViewById<View>(R.id.stopSound).setOnClickListener {
            sendBroadcast(Intent(this, ActionReceiver::class.java).setAction(ActionReceiver.ACTION_STOP))
            it.visibility = View.GONE
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        bind(intent)
    }

    override fun onStart() {
        super.onStart()
        handler.removeCallbacks(watchdog)
        watchdog.run()
    }

    override fun onStop() {
        handler.removeCallbacks(watchdog)
        super.onStop()
    }

    override fun onDestroy() {
        if (current?.get() === this) current = null
        super.onDestroy()
    }

    private fun stillRinging(): Boolean {
        val call = Store(this).current ?: return false
        return !call.answered && call.number == intent.getStringExtra(EXTRA_NUMBER)
    }

    private fun bind(i: Intent) {
        val number = i.getStringExtra(EXTRA_NUMBER).orEmpty()
        val name = i.getStringExtra(EXTRA_NAME)
        val repeat = i.getBooleanExtra(EXTRA_REPEAT, false)
        val alarm = i.getBooleanExtra(EXTRA_ALARM, false)
        findViewById<TextView>(R.id.kind).text = if (repeat) "Repeat caller" else "Incoming call"
        findViewById<TextView>(R.id.who).text = name ?: number
        findViewById<TextView>(R.id.number).apply {
            text = number
            visibility = if (name != null) View.VISIBLE else View.GONE
        }
        findViewById<TextView>(R.id.why).text = when {
            alarm -> "Call ${i.getIntExtra(EXTRA_COUNT, 2)} in 15 minutes.\nAndroid did not ring, so the backup alarm rings."
            repeat -> "Call ${i.getIntExtra(EXTRA_COUNT, 2)} in 15 minutes.\nDo Not Disturb lets it ring."
            else -> "Do Not Disturb lets this caller ring."
        }
        findViewById<View>(R.id.stopSound).visibility = if (alarm) View.VISIBLE else View.GONE
    }

    private fun act(action: String) {
        sendBroadcast(Intent(this, ActionReceiver::class.java).setAction(action))
        finish()
    }

    companion object {
        private const val EXTRA_NUMBER = "number"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_REPEAT = "repeat"
        private const val EXTRA_COUNT = "count"
        private const val EXTRA_ALARM = "alarm"

        private var current: WeakReference<IncomingCallActivity>? = null

        fun intent(
            ctx: Context, number: String, name: String?, repeat: Boolean, count: Int, alarm: Boolean,
        ): Intent = Intent(ctx, IncomingCallActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
            .putExtra(EXTRA_NUMBER, number)
            .putExtra(EXTRA_NAME, name)
            .putExtra(EXTRA_REPEAT, repeat)
            .putExtra(EXTRA_COUNT, count)
            .putExtra(EXTRA_ALARM, alarm)

        /** Closes the call screen. Called when the ringing stops. */
        fun close() {
            val activity = current?.get() ?: return
            activity.runOnUiThread { activity.finish() }
        }
    }
}
