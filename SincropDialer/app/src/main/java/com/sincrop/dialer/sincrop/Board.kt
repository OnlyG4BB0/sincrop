package com.sincrop.dialer.sincrop

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.roundToInt

/** Canale verso l'altro telefono (implementato da SincropService). */
interface SincropLink {
    fun relay(o: JSONObject)
    fun binary(b: ByteArray)
}

/** Tratto: coordinate normalizzate 0..1, spessore in frazione della larghezza della lavagna. */
class BoardStroke(val id: String, val color: Int, val width: Float, val points: SnapshotStateList<Offset>)

data class PlacedSticker(val iid: String, val img: String, val x: Float, val y: Float, val scale: Float)

/**
 * Stato della lavagna condivisa. Le modifiche locali si vedono subito e vengono
 * spedite raggruppate ogni 60 ms per consumare pochi dati.
 */
object BoardState {
    const val TYPE_IMAGE: Byte = 3

    var link: SincropLink? = null
    val strokes = mutableStateListOf<BoardStroke>()
    val placed = mutableStateMapOf<String, PlacedSticker>()
    val images = mutableStateMapOf<String, ImageBitmap>()
    /** Cresce quando l'altro disegna o mette uno sticker. */
    val remoteTick = MutableStateFlow(0)

    private val sentImages = HashSet<String>()
    private val pendingPts = LinkedHashMap<String, MutableList<Offset>>()
    private val pendingMoves = LinkedHashMap<String, PlacedSticker>()
    private val main = Handler(Looper.getMainLooper())
    private var scheduled = false

    private val flush = Runnable {
        scheduled = false
        pendingPts.forEach { (id, pts) ->
            val s = strokes.lastOrNull { it.id == id } ?: return@forEach
            val arr = JSONArray()
            pts.forEach { arr.put((it.x * 1000).roundToInt()); arr.put((it.y * 1000).roundToInt()) }
            link?.relay(
                JSONObject().put("k", "seg").put("id", id).put("c", s.color)
                    .put("w", (s.width * 1000).roundToInt()).put("p", arr)
            )
        }
        pendingPts.clear()
        pendingMoves.values.forEach { link?.relay(stickerJson("move", it)) }
        pendingMoves.clear()
    }

    private fun schedule() {
        if (!scheduled) { scheduled = true; main.postDelayed(flush, 60) }
    }

    fun newId(): String = UUID.randomUUID().toString().take(8)

    // ---------- azioni locali ----------

    fun drawLocal(id: String, color: Int, width: Float, pt: Offset) {
        append(id, color, width, listOf(pt))
        pendingPts.getOrPut(id) { mutableListOf() }.add(pt)
        schedule()
    }

    fun clearLocal() {
        strokes.clear()
        pendingPts.clear()
        link?.relay(JSONObject().put("k", "clear"))
    }

    fun placeLocal(ctx: Context, imgId: String) {
        if (images[imgId] == null) images[imgId] = Stickers.bitmap(ctx, imgId) ?: return
        if (sentImages.add(imgId)) {
            // L'immagine viaggia una sola volta per chiamata.
            val idb = imgId.toByteArray()
            link?.binary(byteArrayOf(TYPE_IMAGE, idb.size.toByte()) + idb + Stickers.bytes(ctx, imgId))
        }
        val p = PlacedSticker(newId(), imgId, 0.5f, 0.5f, 1f)
        placed[p.iid] = p
        link?.relay(stickerJson("place", p))
    }

    fun moveLocal(p: PlacedSticker) {
        placed[p.iid] = p
        pendingMoves[p.iid] = p
        schedule()
    }

    fun deleteLocal(iid: String) {
        placed.remove(iid)
        pendingMoves.remove(iid)
        link?.relay(JSONObject().put("k", "del").put("iid", iid))
    }

    // ---------- dall'altro telefono ----------

    fun onRelay(o: JSONObject) {
        when (o.optString("k")) {
            "seg" -> {
                val arr = o.getJSONArray("p")
                val pts = (0 until arr.length() - 1 step 2).map { Offset(arr.getInt(it) / 1000f, arr.getInt(it + 1) / 1000f) }
                append("r_" + o.getString("id"), o.getInt("c"), o.getInt("w") / 1000f, pts)
                remoteTick.value++
            }
            "clear" -> strokes.clear()
            "place", "move" -> {
                val p = PlacedSticker(
                    o.getString("iid"), o.getString("img"),
                    o.getDouble("x").toFloat(), o.getDouble("y").toFloat(), o.getDouble("s").toFloat()
                )
                placed[p.iid] = p
                if (o.getString("k") == "place") remoteTick.value++
            }
            "del" -> placed.remove(o.getString("iid"))
        }
    }

    fun onImage(b: ByteArray) {
        if (b.size < 3) return
        val n = b[1].toInt() and 0xFF
        if (2 + n > b.size) return
        val id = String(b, 2, n)
        BitmapFactory.decodeByteArray(b, 2 + n, b.size - 2 - n)?.let { images[id] = it.asImageBitmap() }
    }

    fun reset() {
        main.removeCallbacks(flush)
        scheduled = false
        strokes.clear(); placed.clear(); images.clear()
        sentImages.clear(); pendingPts.clear(); pendingMoves.clear()
    }

    private fun append(id: String, color: Int, width: Float, pts: List<Offset>) {
        val s = strokes.lastOrNull { it.id == id }
            ?: BoardStroke(id, color, width, mutableStateListOf()).also { strokes.add(it) }
        s.points.addAll(pts)
    }

    private fun stickerJson(k: String, p: PlacedSticker) = JSONObject()
        .put("k", k).put("iid", p.iid).put("img", p.img)
        .put("x", (p.x * 1000).roundToInt() / 1000.0)
        .put("y", (p.y * 1000).roundToInt() / 1000.0)
        .put("s", (p.scale * 100).roundToInt() / 100.0)
}
