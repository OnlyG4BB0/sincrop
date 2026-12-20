package com.sincrop.dialer.call

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.sincrop.dialer.sincrop.SincropService
import com.sincrop.dialer.ui.SincropTheme

class InCallActivity : ComponentActivity() {
    companion object {
        const val ACTION_ANSWER = "com.sincrop.dialer.ANSWER"
        fun intent(ctx: Context) = Intent(ctx, InCallActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private var proximity: PowerManager.WakeLock? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        handle(intent)
        // Durante ogni chiamata restiamo raggiungibili su Sincrop.
        SincropService.listen(this)
        setContent {
            SincropTheme {
                InCallScreen(onProximity = ::setProximity, onClose = { finishAndRemoveTask() })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        if (i?.action == ACTION_ANSWER) CallManager.answer()
    }

    /** Spegne lo schermo quando il telefono è all'orecchio. */
    private fun setProximity(on: Boolean) {
        if (on) {
            if (proximity == null) {
                val pm = getSystemService(PowerManager::class.java)
                if (pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
                    proximity = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "sincrop:proximity")
                        .apply { acquire(3 * 60 * 60 * 1000L) }
                }
            }
        } else {
            proximity?.let { if (it.isHeld) it.release() }
            proximity = null
        }
    }

    override fun onDestroy() {
        SincropService.instance?.extendListen()
        setProximity(false)
        super.onDestroy()
    }
}
