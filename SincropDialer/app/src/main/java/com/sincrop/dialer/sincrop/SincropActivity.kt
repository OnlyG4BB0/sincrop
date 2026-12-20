package com.sincrop.dialer.sincrop

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sincrop.dialer.call.CallManager
import com.sincrop.dialer.data.ContactsRepo
import com.sincrop.dialer.ui.Avatar
import com.sincrop.dialer.ui.CallGreen
import com.sincrop.dialer.ui.CallRed
import com.sincrop.dialer.ui.SincropTheme
import com.sincrop.dialer.ui.SincropViolet
import kotlinx.coroutines.delay

class SincropActivity : ComponentActivity() {
    companion object {
        private const val EXTRA_NUMBER = "number"
        private const val EXTRA_REJECT = "reject"
        private const val EXTRA_ACCEPT = "accept"

        /** rejectIncoming: rifiuta la chiamata normale e richiama con Sincrop. accept: risponde a una Sincrop in arrivo. */
        fun intent(ctx: Context, number: String, rejectIncoming: Boolean = false, accept: Boolean = false) =
            Intent(ctx, SincropActivity::class.java)
                .putExtra(EXTRA_NUMBER, number)
                .putExtra(EXTRA_REJECT, rejectIncoming)
                .putExtra(EXTRA_ACCEPT, accept)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private var pendingAction: (() -> Unit)? = null
    private val micLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        pendingAction?.invoke(); pendingAction = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        if (savedInstanceState == null) handle(intent)
        val fallback = intent.getStringExtra(EXTRA_NUMBER).orEmpty()
        setContent { SincropTheme { SincropScreen(fallback, onClose = { finishAndRemoveTask() }) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent) {
        val number = i.getStringExtra(EXTRA_NUMBER).orEmpty()
        when {
            i.getBooleanExtra(EXTRA_REJECT, false) -> {
                // Prima si chiude la chiamata dell'operatore, poi parte Sincrop.
                CallManager.reject()
                withMic { SincropService.call(this, number) }
            }
            i.getBooleanExtra(EXTRA_ACCEPT, false) -> withMic { SincropService.accept(this) }
        }
    }

    private fun withMic(action: () -> Unit) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) action()
        else { pendingAction = action; micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
    }

    fun answer() = withMic { SincropService.accept(this) }

    private val screenLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        if (r.resultCode == RESULT_OK && data != null) SincropService.instance?.startScreenShare(r.resultCode, data)
    }

    fun toggleScreenShare() {
        if (Sincrop.sharing.value) SincropService.instance?.stopScreenShare()
        else screenLauncher.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
    }
}

private enum class Pane { Call, Board, Screen }

@Composable
private fun SincropScreen(fallbackNumber: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx as SincropActivity
    val state by Sincrop.call.collectAsState()

    val number = when (val s = state) {
        is SincropCall.Calling -> s.number
        is SincropCall.Incoming -> s.number
        is SincropCall.Active -> s.number
        is SincropCall.Ended -> s.number
        SincropCall.Idle -> fallbackNumber
    }.ifEmpty { fallbackNumber }
    val name = remember(number) { ContactsRepo.lookupName(ctx, number) }
    val title = name ?: number.ifEmpty { "Numero privato" }

    // Chiamata finita: mostra il motivo e chiude.
    var seenActive by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (state !is SincropCall.Idle) seenActive = true
        if (state is SincropCall.Ended) { delay(2500); onClose() }
        if (state is SincropCall.Idle && seenActive) onClose()
    }

    val bg = Modifier
        .fillMaxSize()
        .background(Brush.verticalGradient(listOf(Color(0xFF1B1238), Color(0xFF2C1F66))))
        .safeDrawingPadding()

    val s = state
    if (s is SincropCall.Active) {
        ActiveCall(bg, title, name, number, s.since, activity)
        return
    }

    val dots by produceState(0) { while (true) { delay(450); value = (value + 1) % 4 } }
    val status = when (s) {
        is SincropCall.Calling -> if (s.ringing) "Squilla su Sincrop" + ".".repeat(dots) else "Connessione Sincrop" + ".".repeat(dots)
        is SincropCall.Incoming -> "Ti richiama con Sincrop"
        is SincropCall.Ended -> s.reason
        else -> "Connessione Sincrop" + ".".repeat(dots)
    }

    Column(bg.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(24.dp))
        Badge()
        Spacer(Modifier.height(32.dp))
        Avatar(title, 112.dp)
        Spacer(Modifier.height(20.dp))
        Text(title, fontSize = 30.sp, color = Color.White, textAlign = TextAlign.Center)
        if (name != null) Text(number, color = Color.White.copy(alpha = 0.7f))
        Spacer(Modifier.height(12.dp))
        Text(status, color = Color.White.copy(alpha = 0.85f), fontSize = 18.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(32.dp))
        InfoCard(null, 0)
        Spacer(Modifier.weight(1f))
        when (s) {
            is SincropCall.Incoming -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Round("Rifiuta", Icons.Filled.CallEnd, CallRed) { SincropService.decline(ctx) }
                Round("Rispondi", Icons.Filled.Call, CallGreen) { activity.answer() }
            }
            is SincropCall.Ended -> Unit
            else -> Round("Annulla", Icons.Filled.CallEnd, CallRed) { SincropService.hangup(ctx); onClose() }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ActiveCall(bg: Modifier, title: String, name: String?, number: String, since: Long, activity: SincropActivity) {
    val ctx = LocalContext.current
    val muted by Sincrop.muted.collectAsState()
    val speaker by Sincrop.speaker.collectAsState()
    val sharing by Sincrop.sharing.collectAsState()
    val bytes by Sincrop.bytesUsed.collectAsState()
    val remote by RemoteScreen.info.collectAsState()
    val tick by BoardState.remoteTick.collectAsState()
    var pane by remember { mutableStateOf(Pane.Call) }

    // Se l'altro condivide lo schermo o inizia a disegnare, lo mostriamo subito.
    LaunchedEffect(remote) {
        pane = if (remote != null) Pane.Screen else if (pane == Pane.Screen) Pane.Call else pane
    }
    LaunchedEffect(tick) { if (tick > 0 && pane == Pane.Call) pane = Pane.Board }

    val elapsed by produceState(0L, since) {
        while (true) { value = (System.currentTimeMillis() - since) / 1000; delay(500) }
    }

    Column(bg.padding(horizontal = 16.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Avatar(title, 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontSize = 18.sp, maxLines = 1)
                Text(
                    "%d:%02d · %.0f KB".format(elapsed / 60, elapsed % 60, bytes / 1024.0),
                    color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp
                )
            }
            Badge()
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (pane) {
                Pane.Call -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(title, 120.dp)
                    Spacer(Modifier.height(16.dp))
                    Text(title, fontSize = 28.sp, color = Color.White, textAlign = TextAlign.Center)
                    if (name != null) Text(number, color = Color.White.copy(alpha = 0.7f))
                    if (sharing) {
                        Spacer(Modifier.height(8.dp))
                        Text("Stai condividendo il tuo schermo", color = Color(0xFFFFD54F))
                    }
                    Spacer(Modifier.height(20.dp))
                    InfoCard(bytes, elapsed)
                }
                Pane.Board -> BoardView(Modifier.fillMaxSize())
                Pane.Screen -> remote?.let { (w, h) ->
                    RemoteScreenView(w, h, Modifier.clip(RoundedCornerShape(16.dp)))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Toggle("Muto", Icons.Filled.MicOff, muted) { SincropService.instance?.setMuted(!muted) }
            Toggle("Vivavoce", Icons.AutoMirrored.Filled.VolumeUp, speaker) { SincropService.instance?.setSpeaker(!speaker) }
            Toggle("Schermo", Icons.Filled.ScreenShare, sharing) { activity.toggleScreenShare() }
            Toggle("Lavagna", Icons.Filled.Draw, pane == Pane.Board) {
                pane = if (pane == Pane.Board) (if (remote != null) Pane.Screen else Pane.Call) else Pane.Board
            }
        }
        Spacer(Modifier.height(14.dp))
        Round("Chiudi", Icons.Filled.CallEnd, CallRed) { SincropService.hangup(ctx) }
    }
}

@Composable
private fun Badge() {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(SincropViolet).padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.GraphicEq, null, tint = Color.White, modifier = Modifier.size(16.dp))
        Text("  SINCROP", color = Color.White, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontSize = 13.sp)
    }
}

@Composable
private fun InfoCard(bytes: Long?, elapsed: Long) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.08f)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val cfg = SincropAudioConfig()
        Info("Voce", "OPUS · ${cfg.bitrateBps / 1000} kbps · mono")
        Info("Pacchetti", "${cfg.framesPerMessage * 20} ms di voce per invio")
        if (bytes != null) {
            Info("Dati usati", "%.1f KB".format(bytes / 1024.0))
            if (elapsed >= 5) Info("Media", "%.0f KB al minuto".format(bytes / 1024.0 / elapsed * 60))
        }
    }
}

@Composable
private fun Round(label: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(color).clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) { Icon(icon, label, tint = Color.White, modifier = Modifier.size(32.dp)) }
        Spacer(Modifier.height(8.dp))
        Text(label, color = Color.White)
    }
}

@Composable
private fun Toggle(label: String, icon: ImageVector, active: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(80.dp)) {
        Box(
            Modifier.size(56.dp).clip(CircleShape)
                .background(if (active) Color.White else Color.White.copy(alpha = 0.12f))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) { Icon(icon, label, tint = if (active) Color(0xFF2C1F66) else Color.White) }
        Spacer(Modifier.height(6.dp))
        Text(label, color = Color.White, fontSize = 13.sp)
    }
}

@Composable
private fun Info(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Color.White.copy(alpha = 0.6f))
        Text(value, color = Color.White)
    }
}
