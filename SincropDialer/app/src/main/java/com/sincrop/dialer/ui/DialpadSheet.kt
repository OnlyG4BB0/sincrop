package com.sincrop.dialer.ui

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sincrop.dialer.data.Contact
import com.sincrop.dialer.data.ContactsRepo

private val tones = mapOf(
    '0' to ToneGenerator.TONE_DTMF_0, '1' to ToneGenerator.TONE_DTMF_1, '2' to ToneGenerator.TONE_DTMF_2,
    '3' to ToneGenerator.TONE_DTMF_3, '4' to ToneGenerator.TONE_DTMF_4, '5' to ToneGenerator.TONE_DTMF_5,
    '6' to ToneGenerator.TONE_DTMF_6, '7' to ToneGenerator.TONE_DTMF_7, '8' to ToneGenerator.TONE_DTMF_8,
    '9' to ToneGenerator.TONE_DTMF_9, '*' to ToneGenerator.TONE_DTMF_S, '#' to ToneGenerator.TONE_DTMF_P,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DialpadSheet(initial: String, contacts: List<Contact>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var number by rememberSaveable { mutableStateOf(initial) }
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_DTMF, 60) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tone?.release() } }

    val digits = ContactsRepo.normalize(number)
    val matches = remember(digits, contacts) {
        if (digits.length < 2) emptyList()
        else contacts.mapNotNull { c ->
            c.numbers.firstOrNull { ContactsRepo.normalize(it).contains(digits) }?.let { c to it }
        }.take(3)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            matches.forEach { (c, n) ->
                Row(
                    Modifier.fillMaxWidth().clickable { number = n }.padding(horizontal = 24.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(c.name, 36.dp, c.photo)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(c.name, style = MaterialTheme.typography.bodyLarge)
                        Text(n, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.width(48.dp))
                Text(
                    number, fontSize = 34.sp, textAlign = TextAlign.Center, maxLines = 1,
                    modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface,
                )
                Box(
                    Modifier.size(48.dp).clip(CircleShape).combinedClickable(
                        onClick = { number = number.dropLast(1) },
                        onLongClick = { number = "" },
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (number.isNotEmpty()) Icon(Icons.AutoMirrored.Filled.Backspace, "Cancella", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            DialGrid(
                onKey = { d ->
                    number += d
                    tones[d]?.let { tone?.startTone(it, 120) }
                },
                onLongKey = { d -> if (d == '0') number += '+' else number += d },
            )
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier.size(width = 96.dp, height = 64.dp).clip(CircleShape).background(CallGreen)
                    .clickable(enabled = number.isNotBlank()) {
                        placeCall(ctx, number)
                        onDismiss()
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Call, "Chiama", tint = Color.White, modifier = Modifier.size(30.dp)) }
            Spacer(Modifier.height(24.dp))
        }
    }
}
