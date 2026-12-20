package com.sincrop.dialer.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

private val avatarColors = listOf(
    0xFFE8DEF8, 0xFFD3E3FD, 0xFFC4EED0, 0xFFFFDAD6, 0xFFFFE08A, 0xFFC2E7FF, 0xFFF9DEDC,
).map { Color(it) }

@Composable
fun Avatar(name: String, size: Dp, photo: String? = null) {
    val ctx = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, photo) {
        value = photo?.let { p ->
            withContext(Dispatchers.IO) {
                try {
                    ctx.contentResolver.openInputStream(Uri.parse(p))?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
                } catch (_: Exception) { null }
            }
        }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(bmp, null, Modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop)
    } else {
        val initial = name.firstOrNull { it.isLetter() }?.uppercaseChar()?.toString() ?: "#"
        Box(
            Modifier.size(size).clip(CircleShape).background(avatarColors[abs(name.hashCode()) % avatarColors.size]),
            contentAlignment = Alignment.Center
        ) {
            Text(initial, color = Color(0xFF1F1F1F), fontSize = (size.value * 0.42f).sp)
        }
    }
}

val dialKeys = listOf(
    '1' to "", '2' to "ABC", '3' to "DEF",
    '4' to "GHI", '5' to "JKL", '6' to "MNO",
    '7' to "PQRS", '8' to "TUV", '9' to "WXYZ",
    '*' to "", '0' to "+", '#' to "",
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DialKey(digit: Char, letters: String, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, textColor: Color = MaterialTheme.colorScheme.onSurface) {
    Box(
        Modifier
            .size(width = 96.dp, height = 64.dp)
            .clip(CircleShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(digit.toString(), fontSize = 30.sp, color = textColor)
            Text(letters, fontSize = 11.sp, color = textColor.copy(alpha = 0.7f), letterSpacing = 1.sp)
        }
    }
}

@Composable
fun DialGrid(onKey: (Char) -> Unit, onLongKey: (Char) -> Unit = {}, textColor: Color = MaterialTheme.colorScheme.onSurface) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        dialKeys.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                row.forEach { (d, l) -> DialKey(d, l, { onKey(d) }, { onLongKey(d) }, textColor) }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

fun placeCall(ctx: Context, number: String) {
    if (number.isBlank()) return
    val uri = Uri.fromParts("tel", number, null)
    if (ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
        ctx.getSystemService(TelecomManager::class.java).placeCall(uri, Bundle())
    } else {
        ctx.startActivity(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
