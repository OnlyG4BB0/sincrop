package com.sincrop.dialer.sincrop

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.projection.MediaProjectionManager
import android.widget.Toast
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.TrafficStats
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.core.app.ServiceCompat
import com.sincrop.dialer.BuildConfig
import com.sincrop.dialer.R
import com.sincrop.dialer.data.ContactsRepo
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Tiene la connessione al server Sincrop. Parte durante ogni chiamata (così chi chiama
 * è raggiungibile se l'altro preme Sincrop) e resta in ascolto per un paio di minuti.
 */
class SincropService : Service() {

    companion object {
        private const val TAG = "Sincrop"
        private const val ACTION_LISTEN = "listen"
        private const val ACTION_CALL = "call"
        private const val ACTION_ACCEPT = "accept"
        private const val ACTION_DECLINE = "decline"
        private const val ACTION_HANGUP = "hangup"
        private const val EXTRA_NUMBER = "number"
        private const val LISTEN_MS = 120_000L
        private const val CH_SERVICE = "sincrop_service"
        private const val CH_RING = "sincrop_ring"
        private const val ID_SERVICE = 20
        private const val ID_RING = 21

        @Volatile var instance: SincropService? = null
            private set

        fun listen(ctx: Context) = start(ctx, ACTION_LISTEN)
        fun call(ctx: Context, number: String) = start(ctx, ACTION_CALL, number)
        fun accept(ctx: Context) = start(ctx, ACTION_ACCEPT)
        fun decline(ctx: Context) = start(ctx, ACTION_DECLINE)
        fun hangup(ctx: Context) = start(ctx, ACTION_HANGUP)

        private fun intent(ctx: Context, action: String, number: String? = null) =
            Intent(ctx, SincropService::class.java).setAction(action).putExtra(EXTRA_NUMBER, number)

        private fun start(ctx: Context, action: String, number: String? = null) {
            if (Prefs.myNumber(ctx) == null && action != ACTION_HANGUP) {
                if (action == ACTION_CALL) Sincrop.call.value = SincropCall.Ended(number.orEmpty(), "Imposta prima il tuo numero in Sincrop")
                return
            }
            try {
                ctx.startForegroundService(intent(ctx, action, number))
            } catch (e: Exception) {
                Log.w(TAG, "avvio servizio non riuscito", e)
            }
        }
    }

    private val http = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).build()
    private val main = Handler(Looper.getMainLooper())
    private var ws: WebSocket? = null
    private var ready = false
    private val outbox = ArrayList<String>()
    private var callId: String? = null
    private var peer = ""
    private var engine: AudioEngine? = null
    private var trafficStart = 0L
    private var sharer: ScreenSharer? = null
    private var projecting = false
    private val link = object : SincropLink {
        override fun relay(o: JSONObject) = sendRelay(o)
        override fun binary(b: ByteArray) { ws?.send(b.toByteString()) }
    }
    private val stopRunnable = Runnable {
        val s = Sincrop.call.value
        if (s is SincropCall.Idle || s is SincropCall.Ended) stopSelf()
    }
    private val trafficTick = object : Runnable {
        override fun run() {
            Sincrop.bytesUsed.value = traffic() - trafficStart
            main.postDelayed(this, 1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        channels()
        BoardState.link = link
        RemoteScreen.requestKeyframe = { sendRelay(JSONObject().put("k", "kf")) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground(withMic = false)
        when (intent?.action) {
            ACTION_LISTEN -> { connect(); scheduleStop(LISTEN_MS) }
            ACTION_CALL -> {
                peer = intent.getStringExtra(EXTRA_NUMBER).orEmpty()
                Sincrop.call.value = SincropCall.Calling(peer, ringing = false)
                main.removeCallbacks(stopRunnable)
                connect()
                send(JSONObject().put("t", "invite").put("to", peer))
            }
            ACTION_ACCEPT -> {
                val s = Sincrop.call.value
                if (s is SincropCall.Incoming) {
                    cancelRing()
                    send(JSONObject().put("t", "accept").put("callId", s.callId))
                }
            }
            ACTION_DECLINE -> {
                callId?.let { send(JSONObject().put("t", "decline").put("callId", it)) }
                endLocal("Rifiutata")
            }
            ACTION_HANGUP -> {
                callId?.let { send(JSONObject().put("t", "hangup").put("callId", it)) }
                endLocal("Chiamata terminata")
            }
        }
        return START_NOT_STICKY
    }

    /** Chiamato quando finisce una chiamata normale: resta raggiungibile ancora un po'. */
    fun extendListen() {
        if (Sincrop.call.value is SincropCall.Idle || Sincrop.call.value is SincropCall.Ended) scheduleStop(LISTEN_MS)
    }

    fun setMuted(on: Boolean) { Sincrop.muted.value = on; engine?.muted = on }
    fun setSpeaker(on: Boolean) { Sincrop.speaker.value = on; engine?.setSpeaker(on) }

    // ---------- rete ----------

    private fun connect() {
        if (ws != null) return
        val me = Prefs.myNumber(this) ?: return
        val req = Request.Builder().url(BuildConfig.SINCROP_URL).header("X-Sincrop-Key", BuildConfig.SINCROP_KEY).build()
        ws = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("t", "hello").put("number", me).toString())
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                main.post { onSignal(JSONObject(text)) }
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val b = bytes.toByteArray()
                if (b.isEmpty()) return
                when (b[0].toInt()) {
                    1 -> engine?.onBundle(b.copyOfRange(1, b.size))
                    2 -> RemoteScreen.onPacket(b)
                    3 -> main.post { BoardState.onImage(b) }
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "connessione persa", t)
                main.post { onDisconnected(webSocket) }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                main.post { onDisconnected(webSocket) }
            }
        })
    }

    private fun onDisconnected(socket: WebSocket) {
        if (ws != socket) return
        ws = null
        ready = false
        when (Sincrop.call.value) {
            is SincropCall.Active, is SincropCall.Calling, is SincropCall.Incoming -> endLocal("Connessione persa")
            else -> Unit
        }
    }

    private fun send(o: JSONObject) {
        if (ready) ws?.send(o.toString()) else outbox += o.toString()
    }

    private fun onSignal(m: JSONObject) {
        when (m.optString("t")) {
            "welcome" -> {
                ready = true
                outbox.forEach { ws?.send(it) }
                outbox.clear()
            }
            "invited" -> callId = m.optString("callId")
            "ringing" -> Sincrop.call.value = SincropCall.Calling(peer, ringing = true)
            "incoming" -> {
                val s = Sincrop.call.value
                if (s is SincropCall.Active || s is SincropCall.Calling) {
                    ws?.send(JSONObject().put("t", "decline").put("callId", m.optString("callId")).toString())
                    return
                }
                callId = m.optString("callId")
                peer = m.optString("from")
                main.removeCallbacks(stopRunnable)
                Sincrop.call.value = SincropCall.Incoming(callId!!, peer)
                showRing()
            }
            "connected" -> startAudio()
            "relay" -> m.optJSONObject("d")?.let { onRelay(it) }
            "ended" -> endLocal(
                when (val r = m.optString("reason")) {
                    "rifiutata" -> "Ha rifiutato la chiamata Sincrop"
                    "chiusa" -> "Chiamata terminata"
                    "" -> "Chiamata terminata"
                    else -> r.replaceFirstChar { it.uppercase() }
                }
            )
        }
    }

    /** Messaggi tra i due telefoni durante la chiamata (lavagna, sticker, schermo). */
    fun sendRelay(o: JSONObject) {
        main.post {
            if (Sincrop.call.value is SincropCall.Active) ws?.send(JSONObject().put("t", "relay").put("d", o).toString())
        }
    }

    private fun onRelay(d: JSONObject) {
        when (d.optString("k")) {
            "screen" -> RemoteScreen.onRemote(d.optBoolean("on"), d.optInt("w"), d.optInt("h"))
            "kf" -> sharer?.requestKeyframe()
            else -> BoardState.onRelay(d)
        }
    }

    // ---------- schermo ----------

    fun startScreenShare(resultCode: Int, data: Intent) {
        if (Sincrop.call.value !is SincropCall.Active || sharer != null) return
        try {
            projecting = true
            goForeground(withMic = true)
            val proj = getSystemService(MediaProjectionManager::class.java).getMediaProjection(resultCode, data)
                ?: throw IllegalStateException("nessuna proiezione")
            val s = ScreenSharer(this, proj, { ws?.send(it.toByteString()) }) { stopScreenShare() }
            sharer = s
            sendRelay(JSONObject().put("k", "screen").put("on", true).put("w", s.width).put("h", s.height))
            s.start()
            Sincrop.sharing.value = true
        } catch (e: Exception) {
            Log.e(TAG, "condivisione schermo", e)
            Toast.makeText(this, "Non riesco a condividere lo schermo", Toast.LENGTH_SHORT).show()
            stopScreenShare()
        }
    }

    fun stopScreenShare() {
        sharer?.stop()
        sharer = null
        if (Sincrop.sharing.value) {
            Sincrop.sharing.value = false
            sendRelay(JSONObject().put("k", "screen").put("on", false))
        }
        if (projecting) {
            projecting = false
            goForeground(withMic = engine != null)
        }
    }

    // ---------- audio ----------

    private fun startAudio() {
        cancelRing()
        Sincrop.call.value = SincropCall.Active(peer, System.currentTimeMillis())
        Sincrop.muted.value = false
        Sincrop.speaker.value = false
        trafficStart = traffic()
        Sincrop.bytesUsed.value = 0
        main.post(trafficTick)
        goForeground(withMic = true)
        engine = AudioEngine(this, SincropAudioConfig()) { bundle ->
            ws?.send((byteArrayOf(1) + bundle).toByteString())
        }.also { it.start() }
    }

    private fun endLocal(reason: String) {
        stopScreenShare()
        RemoteScreen.reset()
        BoardState.reset()
        engine?.stop()
        engine = null
        main.removeCallbacks(trafficTick)
        cancelRing()
        callId = null
        Sincrop.call.value = SincropCall.Ended(peer, reason)
        main.postDelayed({
            if (Sincrop.call.value is SincropCall.Ended) Sincrop.call.value = SincropCall.Idle
        }, 3000)
        goForeground(withMic = false)
        scheduleStop(LISTEN_MS)
    }

    private fun traffic(): Long {
        val uid = Process.myUid()
        return TrafficStats.getUidRxBytes(uid).coerceAtLeast(0) + TrafficStats.getUidTxBytes(uid).coerceAtLeast(0)
    }

    private fun scheduleStop(ms: Long) {
        main.removeCallbacks(stopRunnable)
        main.postDelayed(stopRunnable, ms)
    }

    // ---------- notifiche ----------

    private fun channels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_SERVICE, "Sincrop attivo", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(
            NotificationChannel(CH_RING, "Chiamate Sincrop in arrivo", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
                )
                enableVibration(true)
            }
        )
    }

    private fun goForeground(withMic: Boolean) {
        val text = when (val s = Sincrop.call.value) {
            is SincropCall.Active -> "Chiamata Sincrop in corso"
            is SincropCall.Calling -> "Chiamata Sincrop in uscita…"
            is SincropCall.Incoming -> "Chiamata Sincrop in arrivo"
            else -> "Pronto a ricevere chiamate Sincrop"
        }
        val open = PendingIntent.getActivity(
            this, 0, SincropActivity.intent(this, peer), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(this, CH_SERVICE)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle("Sincrop")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        val call = ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        var types = call
        if (withMic) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (projecting) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        try {
            ServiceCompat.startForeground(this, ID_SERVICE, n, types)
        } catch (e: Exception) {
            Log.w(TAG, "foreground con microfono non permesso, uso solo chiamata", e)
            ServiceCompat.startForeground(this, ID_SERVICE, n, call)
        }
    }

    private fun showRing() {
        val name = ContactsRepo.lookupName(this, peer) ?: peer
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 1, SincropActivity.intent(this, peer), flags)
        val answer = PendingIntent.getActivity(this, 2, SincropActivity.intent(this, peer, accept = true), flags)
        val decline = PendingIntent.getService(this, 3, intent(this, ACTION_DECLINE), flags)
        val icon = Icon.createWithResource(this, R.drawable.ic_call)
        val n = Notification.Builder(this, CH_RING)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle(name)
            .setContentText("Ti richiama con Sincrop")
            .setCategory(Notification.CATEGORY_CALL)
            .setFullScreenIntent(open, true)
            .setContentIntent(open)
            .setOngoing(true)
            .setTimeoutAfter(45_000)
            .addAction(Notification.Action.Builder(icon, "Rifiuta", decline).build())
            .addAction(Notification.Action.Builder(icon, "Rispondi", answer).build())
            .build()
        n.flags = n.flags or Notification.FLAG_INSISTENT
        getSystemService(NotificationManager::class.java).notify(ID_RING, n)
    }

    private fun cancelRing() {
        getSystemService(NotificationManager::class.java).cancel(ID_RING)
    }

    override fun onDestroy() {
        sharer?.stop()
        sharer = null
        if (BoardState.link === link) BoardState.link = null
        engine?.stop()
        engine = null
        main.removeCallbacksAndMessages(null)
        ws?.close(1000, null)
        ws = null
        cancelRing()
        if (instance == this) instance = null
        super.onDestroy()
    }
}
