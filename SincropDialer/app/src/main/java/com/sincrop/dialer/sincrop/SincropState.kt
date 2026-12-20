package com.sincrop.dialer.sincrop

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

sealed interface SincropCall {
    data object Idle : SincropCall
    /** Abbiamo premuto Sincrop: invito inviato all'altro telefono. */
    data class Calling(val number: String, val ringing: Boolean) : SincropCall
    /** Qualcuno ci richiama con Sincrop. */
    data class Incoming(val callId: String, val number: String) : SincropCall
    data class Active(val number: String, val since: Long) : SincropCall
    data class Ended(val number: String, val reason: String) : SincropCall
}

object Sincrop {
    val call = MutableStateFlow<SincropCall>(SincropCall.Idle)
    val muted = MutableStateFlow(false)
    val speaker = MutableStateFlow(false)
    /** Byte realmente passati in rete dall'inizio della chiamata (intestazioni comprese). */
    val bytesUsed = MutableStateFlow(0L)
    /** Stiamo condividendo il nostro schermo. */
    val sharing = MutableStateFlow(false)
}

object Prefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("sincrop", Context.MODE_PRIVATE)
    fun myNumber(ctx: Context): String? = sp(ctx).getString("my_number", null)?.takeIf { it.isNotBlank() }
    fun setMyNumber(ctx: Context, n: String) = sp(ctx).edit().putString("my_number", n.trim()).apply()
}
