package com.sincrop.dialer.call

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.telecom.Call
import com.sincrop.dialer.R
import com.sincrop.dialer.data.ContactsRepo
import com.sincrop.dialer.sincrop.SincropActivity

object CallNotification {
    private const val CH_INCOMING = "incoming_calls"
    private const val CH_ONGOING = "ongoing_calls"
    private const val ID = 1

    private fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_INCOMING, "Chiamate in arrivo", NotificationManager.IMPORTANCE_HIGH)
                .apply { setSound(null, null) } // la suoneria la gestisce il sistema
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ONGOING, "Chiamata in corso", NotificationManager.IMPORTANCE_LOW)
        )
    }

    fun update(ctx: Context, call: Call, state: Int) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (state == Call.STATE_DISCONNECTED) { nm.cancel(ID); return }
        channels(ctx)

        val number = call.number()
        val name = ContactsRepo.lookupName(ctx, number) ?: number.ifEmpty { "Numero privato" }
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(ctx, 0, InCallActivity.intent(ctx), flags)
        val icon = Icon.createWithResource(ctx, R.drawable.ic_call)
        val ringing = state == Call.STATE_RINGING

        val b = Notification.Builder(ctx, if (ringing) CH_INCOMING else CH_ONGOING)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle(name)
            .setContentIntent(open)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_CALL)

        if (ringing) {
            val answer = PendingIntent.getActivity(
                ctx, 1, InCallActivity.intent(ctx).setAction(InCallActivity.ACTION_ANSWER), flags
            )
            val sincrop = PendingIntent.getActivity(
                ctx, 2, SincropActivity.intent(ctx, number, rejectIncoming = true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags
            )
            b.setContentText("Chiamata in arrivo")
                .setFullScreenIntent(open, true)
                .addAction(Notification.Action.Builder(icon, "Rifiuta", CallActionReceiver.pending(ctx, CallActionReceiver.REJECT)).build())
                .addAction(Notification.Action.Builder(icon, "Sincrop", sincrop).build())
                .addAction(Notification.Action.Builder(icon, "Rispondi", answer).build())
        } else {
            val connect = call.details.connectTimeMillis
            b.setContentText(
                when (state) {
                    Call.STATE_ACTIVE -> "Chiamata in corso"
                    Call.STATE_HOLDING -> "In attesa"
                    else -> "Chiamata in uscita…"
                }
            )
                .setUsesChronometer(state == Call.STATE_ACTIVE && connect > 0)
                .setWhen(if (connect > 0) connect else System.currentTimeMillis())
                .addAction(Notification.Action.Builder(icon, "Riaggancia", CallActionReceiver.pending(ctx, CallActionReceiver.HANGUP)).build())
        }
        nm.notify(ID, b.build())
    }

    fun cancel(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java).cancel(ID)
    }
}
