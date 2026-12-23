package com.smartmanoj.dnd.testcaller

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.util.Log

/**
 * A phone line without a network. Android handles its calls the same as SIM calls: the Do Not
 * Disturb check, the ringer, the default dialer's call screen and the PHONE_STATE broadcast.
 */
class FakeConnectionService : ConnectionService() {

    private val handler = Handler(Looper.getMainLooper())

    override fun onCreateIncomingConnection(
        account: PhoneAccountHandle?,
        request: ConnectionRequest,
    ): Connection {
        val address = request.extras?.getParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, Uri::class.java)
            ?: request.address
        val secs = request.extras?.getInt(Cmd.EXTRA_SECS, 6) ?: 6
        Log.i(TAG, "incoming connection from $address, ends after $secs s")
        val connection = FakeConnection()
        connection.setAddress(address, TelecomManager.PRESENTATION_ALLOWED)
        connection.setRinging()
        // The caller gives up.
        handler.postDelayed({ connection.end(DisconnectCause.MISSED) }, secs * 1000L)
        return connection
    }

    override fun onCreateIncomingConnectionFailed(account: PhoneAccountHandle?, request: ConnectionRequest?) {
        Log.e(TAG, "Android refused the incoming call")
    }
}

class FakeConnection : Connection() {

    fun end(cause: Int) {
        if (state == STATE_DISCONNECTED) return
        Log.i(TAG, "call ends, cause=$cause")
        setDisconnected(DisconnectCause(cause))
        destroy()
    }

    override fun onAnswer() {
        Log.i(TAG, "answered")
        setActive()
    }

    override fun onAnswer(videoState: Int) = onAnswer()

    override fun onReject() = end(DisconnectCause.REJECTED)

    override fun onDisconnect() = end(DisconnectCause.LOCAL)

    override fun onAbort() = end(DisconnectCause.CANCELED)
}
