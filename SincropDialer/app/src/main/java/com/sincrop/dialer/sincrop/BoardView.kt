package com.sincrop.dialer.sincrop

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoFixNormal
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val penColors = listOf(
    Color(0xFF1F1F1F), Color(0xFFD93025), Color(0xFF1A73E8), Color(0xFF1E8E3E), Color(0xFF6E44FF), Color(0xFFF9AB00),
)
private const val PEN = 0.012f
private const val ERASER = 0.06f

@Composable
fun BoardView(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var color by remember { mutableIntStateOf(penColors[0].toArgb()) }
    var eraser by remember { mutableStateOf(false) }
    var showTray by remember { mutableStateOf(false) }

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(
            Modifier
                .weight(1f, fill = false)
                .aspectRatio(3f / 4f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White)
        ) {
            val wPx = constraints.maxWidth.toFloat()
            val hPx = constraints.maxHeight.toFloat()
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(color, eraser) {
                        var id = ""
                        val c = if (eraser) Color.White.toArgb() else color
                        val w = if (eraser) ERASER else PEN
                        fun norm(o: Offset) = Offset(
                            (o.x / size.width).coerceIn(0f, 1f), (o.y / size.height).coerceIn(0f, 1f)
                        )
                        detectDragGestures(
                            onDragStart = { o -> id = BoardState.newId(); BoardState.drawLocal(id, c, w, norm(o)) },
                            onDrag = { change, _ -> change.consume(); BoardState.drawLocal(id, c, w, norm(change.position)) },
                        )
                    }
            ) {
                BoardState.strokes.forEach { s ->
                    val pts = s.points
                    if (pts.isEmpty()) return@forEach
                    val strokeW = s.width * size.width
                    if (pts.size == 1) {
                        drawCircle(Color(s.color), strokeW / 2, Offset(pts[0].x * size.width, pts[0].y * size.height))
                    } else {
                        val path = Path().apply {
                            moveTo(pts[0].x * size.width, pts[0].y * size.height)
                            for (i in 1 until pts.size) lineTo(pts[i].x * size.width, pts[i].y * size.height)
                        }
                        drawPath(path, Color(s.color), style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
            BoardState.placed.values.forEach { p -> StickerOnBoard(p, wPx, hPx) }
        }

        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            penColors.forEach { c ->
                val selected = !eraser && color == c.toArgb()
                Box(
                    Modifier.size(if (selected) 34.dp else 28.dp).clip(CircleShape).background(c)
                        .border(if (selected) 3.dp else 0.dp, Color.White, CircleShape)
                        .clickable { color = c.toArgb(); eraser = false }
                )
            }
            IconButton(onClick = { eraser = !eraser }) {
                Icon(Icons.Filled.AutoFixNormal, "Gomma", tint = if (eraser) Color(0xFFFFD54F) else Color.White)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = { showTray = true }) {
                Icon(Icons.Filled.EmojiEmotions, null, tint = Color.White)
                Text("  Sticker", color = Color.White)
            }
            TextButton(onClick = { BoardState.clearLocal() }) {
                Icon(Icons.Filled.DeleteSweep, null, tint = Color.White)
                Text("  Pulisci", color = Color.White)
            }
        }
    }

    if (showTray) StickerTray(onDismiss = { showTray = false }) { id ->
        BoardState.placeLocal(ctx, id)
        showTray = false
    }
}

@Composable
private fun StickerOnBoard(p: PlacedSticker, wPx: Float, hPx: Float) {
    val img = BoardState.images[p.img] ?: return
    val density = LocalDensity.current
    val side = wPx * 0.28f * p.scale
    val ratio = img.width.toFloat() / img.height
    val w = if (ratio >= 1) side else side * ratio
    val h = if (ratio >= 1) side / ratio else side
    Image(
        img, null,
        Modifier
            .offset { IntOffset((p.x * wPx - w / 2).roundToInt(), (p.y * hPx - h / 2).roundToInt()) }
            .size(with(density) { w.toDp() }, with(density) { h.toDp() })
            .pointerInput(p.iid) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val cur = BoardState.placed[p.iid] ?: return@detectTransformGestures
                    BoardState.moveLocal(
                        cur.copy(
                            x = (cur.x + pan.x / wPx).coerceIn(0f, 1f),
                            y = (cur.y + pan.y / hPx).coerceIn(0f, 1f),
                            scale = (cur.scale * zoom).coerceIn(0.3f, 3.5f),
                        )
                    )
                }
            }
            .pointerInput(p.iid) { detectTapGestures(onDoubleTap = { BoardState.deleteLocal(p.iid) }) }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StickerTray(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ids by remember { mutableStateOf(Stickers.list(ctx)) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        scope.launch {
            withContext(Dispatchers.IO) { uris.forEach { Stickers.import(ctx, it) } }
            ids = Stickers.list(ctx)
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp)) {
            Text("I tuoi sticker", modifier = Modifier.padding(bottom = 4.dp))
            Text(
                "Tocca per metterlo sulla lavagna. Sulla lavagna: trascina per spostare, pizzica per ingrandire, doppio tocco per togliere.",
                color = Color.Gray,
            )
            Spacer(Modifier.height(12.dp))
            LazyVerticalGrid(GridCells.Adaptive(84.dp), contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.height(360.dp)) {
                item {
                    Box(
                        Modifier.padding(6.dp).size(76.dp).clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFFE8DEF8))
                            .clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Filled.AddPhotoAlternate, "Importa dalla galleria", tint = Color(0xFF4A3A8C)) }
                }
                items(ids, key = { it }) { id ->
                    val bmp = remember(id) { Stickers.bitmap(ctx, id) }
                    if (bmp != null) {
                        Image(
                            bmp, null,
                            Modifier.padding(6.dp).size(76.dp).clip(RoundedCornerShape(12.dp))
                                .pointerInput(id) {
                                    detectTapGestures(
                                        onTap = { onPick(id) },
                                        onLongPress = { Stickers.delete(ctx, id); ids = Stickers.list(ctx) },
                                    )
                                }
                        )
                    }
                }
            }
        }
    }
}
