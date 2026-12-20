package com.sincrop.dialer.sincrop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import kotlin.math.max

/** Libreria sticker dell'utente: immagini dalla galleria, rimpicciolite e salvate in WebP. */
object Stickers {
    private const val MAX_SIDE = 320

    private fun dir(ctx: Context) = File(ctx.filesDir, "stickers").apply { mkdirs() }
    private fun file(ctx: Context, id: String) = File(dir(ctx), "$id.webp")

    fun list(ctx: Context): List<String> =
        dir(ctx).listFiles()?.sortedByDescending { it.lastModified() }?.map { it.nameWithoutExtension } ?: emptyList()

    fun bytes(ctx: Context, id: String): ByteArray = file(ctx, id).readBytes()

    fun bitmap(ctx: Context, id: String): ImageBitmap? =
        BitmapFactory.decodeFile(file(ctx, id).path)?.asImageBitmap()

    fun delete(ctx: Context, id: String) { file(ctx, id).delete() }

    /** Importa un'immagine e restituisce il suo id (impronta del contenuto). */
    fun import(ctx: Context, uri: Uri): String? = try {
        val src = ImageDecoder.createSource(ctx.contentResolver, uri)
        val bmp = ImageDecoder.decodeBitmap(src) { dec, info, _ ->
            val w = info.size.width
            val h = info.size.height
            val scale = minOf(1f, MAX_SIDE.toFloat() / max(w, h))
            dec.setTargetSize(maxOf(1, (w * scale).toInt()), maxOf(1, (h * scale).toInt()))
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val out = ByteArrayOutputStream()
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        bmp.compress(format, 80, out)
        val data = out.toByteArray()
        val id = MessageDigest.getInstance("SHA-1").digest(data).take(6).joinToString("") { "%02x".format(it) }
        file(ctx, id).writeBytes(data)
        id
    } catch (_: Exception) {
        null
    }
}
