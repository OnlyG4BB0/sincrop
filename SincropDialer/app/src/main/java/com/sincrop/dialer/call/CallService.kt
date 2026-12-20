package com.sincrop.dialer.call

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import com.sincrop.dialer.sincrop.SincropService

/** Il sistema si collega a questo servizio quando Sincrop è l'app Telefono predefinita. */
class CallService : InCallService() {

    override fun onCallAdded(call: Call) {
        CallManager.service = this
        CallManager.added(call)
        // Anche se la schermata non si apre (app chiusa, telefono bloccato) restiamo raggiungibili su Sincrop.
        SincropService.listen(this)
        CallNotification.update(this, call, call.stateCompat())
        try {
            startActivity(InCallActivity.intent(this))
        } catch (_: Exception) {
            // Con lo schermo bloccato ci pensa la notifica a schermo intero.
        }
    }

    override fun onCallRemoved(call: Call) {
        CallManager.removed(call)
        val next = CallManager.call.value
        if (next == null) CallNotification.cancel(this)
        else CallNotification.update(this, next, next.stateCompat())
    }

    @Deprecated("Deprecated in API 34")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        CallManager.audioState.value = audioState
    }

    override fun onDestroy() {
        if (CallManager.service == this) CallManager.service = null
        super.onDestroy()
    }
}
