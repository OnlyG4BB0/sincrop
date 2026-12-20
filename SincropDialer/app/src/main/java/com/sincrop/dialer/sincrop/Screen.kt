package com.sincrop.dialer.sincrop

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.concurrent.thread

private const val TYPE_VIDEO: Byte = 2
private const val FLAG_CONFIG = 1
private const val FLAG_KEY = 2

/**
 * Invia lo schermo del telefono in H.264 leggero. Il display virtuale produce
 * fotogrammi solo quando lo schermo cambia, quindi da fermo non consuma quasi nulla.
 */
class ScreenSharer(
    private val ctx: Context,
    private val projection: MediaProjection,
    private val send: (ByteArray) -> Unit,
    private val onStopped: () -> Unit,
) {
    val width: Int
    val height: Int
    private val dpi: Int
    @Volatile private var running = false
    private var encoder: MediaCodec? = null
    private var input: Surface? = null
    private var display: VirtualDisplay? = null
    private var drain: Thread? = null
    @Volatile private var lastConfig: ByteArray? = null

    init {
        val bounds = ctx.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
        val realW = minOf(bounds.width(), bounds.height())
        val realH = maxOf(bounds.width(), bounds.height())
        width = 480
        height = ((width.toFloat() * realH / realW) / 16).toInt() * 16
        dpi = maxOf(120, ctx.resources.displayMetrics.densityDpi * width / realW)
    }

    fun start() {
        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 150_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 10)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 5)
            setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, 10f)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        input = enc.createInputSurface()
        enc.start()
        encoder = enc
        running = true

        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                Handler(Looper.getMainLooper()).post { if (running) { stop(); onStopped() } }
            }
        }, Handler(Looper.getMainLooper()))
        display = projection.createVirtualDisplay(
            "sincrop-screen", width, height, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, input, null, null
        )

        drain = thread(name = "sincrop-screen") {
            val info = MediaCodec.BufferInfo()
            try {
                while (running) {
                    val idx = enc.dequeueOutputBuffer(info, 100_000)
                    if (idx < 0) continue
                    if (info.size > 0) {
                        val data = ByteArray(info.size)
                        enc.getOutputBuffer(idx)!!.apply { position(info.offset); get(data) }
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                        if (config) lastConfig = data
                        val flags = (if (config) FLAG_CONFIG else 0) or (if (key) FLAG_KEY else 0)
                        send(byteArrayOf(TYPE_VIDEO, flags.toByte()) + data)
                    }
                    enc.releaseOutputBuffer(idx, false)
                }
            } catch (e: Exception) {
                if (running) Log.e("Sincrop", "schermo", e)
            }
        }
    }

    /** L'altro telefono si è appena messo a guardare: rimanda configurazione e un fotogramma completo. */
    fun requestKeyframe() {
        lastConfig?.let { send(byteArrayOf(TYPE_VIDEO, FLAG_CONFIG.toByte()) + it) }
        runCatching {
            encoder?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        }
    }

    fun stop() {
        if (!running) return
        running = false
        display?.release()
        drain?.join(500)
        encoder?.let { runCatching { it.stop() }; it.release() }
        input?.release()
        runCatching { projection.stop() }
    }
}

/** Riceve e mostra lo schermo condiviso dall'altro telefono. */
object RemoteScreen {
    /** Dimensioni dello schermo condiviso, null se l'altro non sta condividendo. */
    val info = MutableStateFlow<Pair<Int, Int>?>(null)
    var requestKeyframe: () -> Unit = {}

    private val lock = Any()
    private var surface: Surface? = null
    private var decoder: MediaCodec? = null
    private var config: ByteArray? = null
    private var pts = 0L
    private var lastRequest = 0L

    fun onRemote(on: Boolean, w: Int, h: Int) {
        if (on) info.value = w to h
        else {
            info.value = null
            synchronized(lock) { release(); config = null }
        }
    }

    fun attach(s: Surface) {
        synchronized(lock) { release(); surface = s }
        askKeyframe(force = true)
    }

    fun detach() {
        synchronized(lock) { release(); surface?.release(); surface = null }
    }

    fun reset() {
        info.value = null
        synchronized(lock) { release(); config = null }
    }

    /** Pacchetto video: [2][flags][dati H.264] */
    fun onPacket(b: ByteArray) {
        if (b.size < 3) return
        val flags = b[1].toInt()
        val data = b.copyOfRange(2, b.size)
        synchronized(lock) {
            if (flags and FLAG_CONFIG != 0) { config = data; return }
            val s = surface ?: return
            val (w, h) = info.value ?: return
            val key = flags and FLAG_KEY != 0
            try {
                if (decoder == null) {
                    val cfg = config
                    if (!key || cfg == null) { askKeyframe(force = false); return }
                    decoder = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                        configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h), s, null, 0)
                        start()
                    }
                    queue(cfg, MediaCodec.BUFFER_FLAG_CODEC_CONFIG)
                }
                queue(data, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                render()
            } catch (e: Exception) {
                Log.w("Sincrop", "decodifica schermo", e)
                release()
            }
        }
    }

    private fun queue(data: ByteArray, flags: Int) {
        val dec = decoder ?: return
        render()
        val i = dec.dequeueInputBuffer(30_000)
        if (i < 0) return
        dec.getInputBuffer(i)!!.apply { clear(); put(data) }
        dec.queueInputBuffer(i, 0, data.size, pts, flags)
        pts += 100_000
    }

    private fun render() {
        val dec = decoder ?: return
        val info = MediaCodec.BufferInfo()
        while (true) {
            val o = dec.dequeueOutputBuffer(info, 5_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue
            if (o < 0) break
            dec.releaseOutputBuffer(o, true)
        }
    }

    private fun askKeyframe(force: Boolean) {
        val now = System.currentTimeMillis()
        if (force || now - lastRequest > 1500) {
            lastRequest = now
            requestKeyframe()
        }
    }

    private fun release() {
        decoder?.let { runCatching { it.stop() }; runCatching { it.release() } }
        decoder = null
    }
}

@Composable
fun RemoteScreenView(w: Int, h: Int, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                        RemoteScreen.attach(Surface(st))
                    }
                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        RemoteScreen.detach(); return true
                    }
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
        },
        modifier = modifier.aspectRatio(w.toFloat() / h),
    )
}
