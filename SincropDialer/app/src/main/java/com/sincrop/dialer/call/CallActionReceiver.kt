package com.sincrop.dialer.call

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Azioni dalla notifica che non devono aprire schermate. */
class CallActionReceiver : BroadcastReceiver() {
    companion object {
        const val REJECT = "com.sincrop.dialer.REJECT"
        const val HANGUP = "com.sincrop.dialer.HANGUP"

        fun pending(ctx: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
            ctx, action.hashCode(),
            Intent(ctx, CallActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            REJECT -> CallManager.reject()
            HANGUP -> CallManager.hangup()
        }
    }
}
