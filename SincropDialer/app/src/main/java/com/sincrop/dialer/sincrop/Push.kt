package com.sincrop.dialer.sincrop

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.sincrop.dialer.BuildConfig
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException

/** Registra sul server il token push di questo telefono, legato al suo numero. */
object Push {
    private val http by lazy { OkHttpClient() }

    private fun registerUrl(): String? {
        val ws = BuildConfig.SINCROP_URL.takeIf { it.isNotEmpty() } ?: return null
        return ws.replaceFirst("ws://", "http://").replaceFirst("wss://", "https://")
            .replace("/sincrop/ws", "/sincrop/register")
    }

    fun register(ctx: Context) {
        if (Prefs.myNumber(ctx) == null || FirebaseApp.getApps(ctx).isEmpty()) return
        FirebaseMessaging.getInstance().token
            .addOnSuccessListener { send(ctx, it) }
            .addOnFailureListener { Log.w("Sincrop", "token push non disponibile", it) }
    }

    fun send(ctx: Context, token: String) {
        val number = Prefs.myNumber(ctx) ?: return
        val url = registerUrl() ?: return
        val body = JSONObject().put("number", number).put("token", token).toString()
            .toRequestBody("application/json".toMediaType())
        val req = Request.Builder().url(url).header("X-Sincrop-Key", BuildConfig.SINCROP_KEY).post(body).build()
        http.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { Log.w("Sincrop", "registrazione push non riuscita", e) }
            override fun onResponse(call: Call, response: Response) { response.close() }
        })
    }
}

/** Riceve la push del server: qualcuno ci richiama con Sincrop, quindi ci colleghiamo subito. */
class SincropPushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        Push.send(this, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (message.data["t"] == "invite") SincropService.listen(this)
    }
}
