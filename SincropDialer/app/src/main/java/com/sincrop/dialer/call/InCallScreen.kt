package com.sincrop.dialer.call

import android.telecom.Call
import android.telecom.CallAudioState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sincrop.dialer.data.ContactsRepo
import com.sincrop.dialer.ui.Avatar
import com.sincrop.dialer.ui.CallGreen
import com.sincrop.dialer.ui.CallRed
import com.sincrop.dialer.ui.DialGrid
import com.sincrop.dialer.ui.SincropViolet
import kotlinx.coroutines.delay

@Composable
fun InCallScreen(onProximity: (Boolean) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val call by CallManager.call.collectAsState()
    val state by CallManager.state.collectAsState()
    val audio by CallManager.audioState.collectAsState()

    var number by remember { mutableStateOf("") }
    LaunchedEffect(call) { call?.let { number = it.number() } }
    val name = remember(number) { ContactsRepo.lookupName(ctx, number) }

    LaunchedEffect(call, state) {
        if (call == null || state == Call.STATE_DISCONNECTED) {
            delay(900)
            onClose()
        }
    }
    val speaker = audio?.route == CallAudioState.ROUTE_SPEAKER
    LaunchedEffect(state, speaker) {
        onProximity(state != Call.STATE_RINGING && state != Call.STATE_DISCONNECTED && !speaker)
    }

    val connectTime = call?.details?.connectTimeMillis ?: 0L
    val elapsed by produceState(0L, state, connectTime) {
        while (state == Call.STATE_ACTIVE && connectTime > 0) {
            value = (System.currentTimeMillis() - connectTime) / 1000
            delay(500)
        }
    }

    val status = when (state) {
        Call.STATE_RINGING -> "Chiamata in arrivo"
        Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_NEW, Call.STATE_SELECT_PHONE_ACCOUNT -> "Chiamata in corso…"
        Call.STATE_ACTIVE -> "%d:%02d".format(elapsed / 60, elapsed % 60)
        Call.STATE_HOLDING -> "In attesa"
        Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> "Chiamata terminata"
        else -> ""
    }
    val title = name ?: number.ifEmpty { "Numero privato" }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(32.dp))
        Text(status, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        Avatar(title, 112.dp)
        Spacer(Modifier.height(20.dp))
        Text(title, fontSize = 32.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface)
        if (name != null) {
            Text(number, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.weight(1f))
        if (state == Call.STATE_RINGING) {
            IncomingButtons(
                onReject = { CallManager.reject() },
                onSincrop = { CallManager.sincrop(ctx) },
                onAnswer = { CallManager.answer() },
            )
        } else {
            OngoingControls(state = state, muted = audio?.isMuted == true, speaker = speaker)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun IncomingButtons(onReject: () -> Unit, onSincrop: () -> Unit, onAnswer: () -> Unit) {
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 1f, targetValue = 1.12f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "scale"
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
        RoundAction("Rifiuta", Icons.Filled.CallEnd, CallRed, onReject)
        RoundAction("Sincrop", Icons.Filled.GraphicEq, SincropViolet, onSincrop, caption = "dati ridotti")
        RoundAction("Rispondi", Icons.Filled.Call, CallGreen, onAnswer, Modifier.scale(pulse))
    }
}

@Composable
private fun RoundAction(
    label: String, icon: ImageVector, color: Color, onClick: () -> Unit,
    modifier: Modifier = Modifier, caption: String? = null,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(96.dp)) {
        Box(
            modifier.size(72.dp).clip(CircleShape).background(color).clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) { Icon(icon, label, tint = Color.White, modifier = Modifier.size(32.dp)) }
        Spacer(Modifier.height(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        if (caption != null) {
            Text(caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun OngoingControls(state: Int, muted: Boolean, speaker: Boolean) {
    var showPad by rememberSaveable { mutableStateOf(false) }
    var dtmf by rememberSaveable { mutableStateOf("") }

    if (showPad) {
        Text(dtmf, fontSize = 28.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        Spacer(Modifier.height(8.dp))
        DialGrid(onKey = { dtmf += it; CallManager.dtmf(it) })
        Toggle("Nascondi", Icons.Filled.Dialpad, true) { showPad = false }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Toggle("Muto", Icons.Filled.MicOff, muted) { CallManager.toggleMute() }
            Toggle("Tastierino", Icons.Filled.Dialpad, false) { showPad = true }
            Toggle("Vivavoce", Icons.AutoMirrored.Filled.VolumeUp, speaker) { CallManager.toggleSpeaker() }
            Toggle("Attesa", Icons.Filled.Pause, state == Call.STATE_HOLDING) { CallManager.toggleHold() }
        }
    }
    Spacer(Modifier.height(32.dp))
    Box(
        Modifier.size(width = 96.dp, height = 64.dp).clip(CircleShape).background(CallRed)
            .clickable { CallManager.hangup() },
        contentAlignment = Alignment.Center
    ) { Icon(Icons.Filled.CallEnd, "Riaggancia", tint = Color.White, modifier = Modifier.size(32.dp)) }
}

@Composable
private fun Toggle(label: String, icon: ImageVector, active: Boolean, onClick: () -> Unit) {
    val bg = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest
    val fg = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(80.dp)) {
        Box(
            Modifier.size(64.dp).clip(CircleShape).background(bg).clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) { Icon(icon, label, tint = fg) }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}
