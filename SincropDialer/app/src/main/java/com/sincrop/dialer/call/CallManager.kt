package com.sincrop.dialer.call

import android.content.Context
import android.content.Intent
import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.VideoProfile
import com.sincrop.dialer.sincrop.SincropActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Stato condiviso della chiamata corrente, alimentato da [CallService]. */
object CallManager {
    private val calls = mutableListOf<Call>()

    private val _call = MutableStateFlow<Call?>(null)
    val call: StateFlow<Call?> = _call

    private val _state = MutableStateFlow(Call.STATE_NEW)
    val state: StateFlow<Int> = _state

    val audioState = MutableStateFlow<CallAudioState?>(null)

    var service: CallService? = null

    private val callback = object : Call.Callback() {
        override fun onStateChanged(c: Call, newState: Int) {
            if (c == _call.value) _state.value = newState
            service?.let { CallNotification.update(it, c, newState) }
        }
    }

    fun added(c: Call) {
        c.registerCallback(callback)
        calls.add(c)
        _call.value = c
        _state.value = c.stateCompat()
    }

    fun removed(c: Call) {
        c.unregisterCallback(callback)
        calls.remove(c)
        val next = calls.lastOrNull()
        if (next == null) {
            _state.value = Call.STATE_DISCONNECTED
        } else {
            _state.value = next.stateCompat()
        }
        _call.value = next
    }

    fun answer() = _call.value?.answer(VideoProfile.STATE_AUDIO_ONLY)
    fun reject() = _call.value?.reject(false, null)
    fun hangup() = _call.value?.disconnect()

    /** Rifiuta la chiamata dell'operatore e apre la chiamata Sincrop a basso consumo. */
    fun sincrop(context: Context) {
        val c = _call.value ?: return
        context.startActivity(
            SincropActivity.intent(context, c.number(), rejectIncoming = true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    @Suppress("DEPRECATION")
    fun toggleMute() {
        service?.setMuted(!(audioState.value?.isMuted ?: false))
    }

    @Suppress("DEPRECATION")
    fun toggleSpeaker() {
        val s = audioState.value ?: return
        service?.setAudioRoute(
            if (s.route == CallAudioState.ROUTE_SPEAKER) CallAudioState.ROUTE_WIRED_OR_EARPIECE
            else CallAudioState.ROUTE_SPEAKER
        )
    }

    fun toggleHold() {
        val c = _call.value ?: return
        if (_state.value == Call.STATE_HOLDING) c.unhold() else c.hold()
    }

    fun dtmf(ch: Char) {
        _call.value?.let { it.playDtmfTone(ch); it.stopDtmfTone() }
    }
}

@Suppress("DEPRECATION")
fun Call.stateCompat(): Int = if (Build.VERSION.SDK_INT >= 31) details.state else state

fun Call.number(): String = details.handle?.schemeSpecificPart ?: ""
