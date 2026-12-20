package com.sincrop.dialer.sincrop

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.util.Log
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Voce Sincrop: microfono -> Opus a bassissimo bitrate -> pacchetti raggruppati -> server,
 * e al contrario per l'ascolto. Più frame per messaggio = meno intestazioni di rete.
 */
class AudioEngine(
    private val ctx: Context,
    private val config: SincropAudioConfig,
    private val sendBundle: (ByteArray) -> Unit,
) {
    @Volatile private var running = false
    @Volatile var muted = false
    private val inbox = LinkedBlockingQueue<ByteArray>()
    private var recThread: Thread? = null
    private var playThread: Thread? = null
    private val am = ctx.getSystemService(AudioManager::class.java)
    private var prevMode = AudioManager.MODE_NORMAL

    fun start() {
        if (running) return
        running = true
        prevMode = am.mode
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        setSpeaker(false)
        recThread = thread(name = "sincrop-rec") { safe { recordLoop() } }
        playThread = thread(name = "sincrop-play") { safe { playLoop() } }
    }

    fun stop() {
        if (!running) return
        running = false
        recThread?.join(800)
        playThread?.join(800)
        inbox.clear()
        setSpeaker(false)
        am.mode = prevMode
    }

    @Suppress("DEPRECATION")
    fun setSpeaker(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 31) {
            if (on) {
                am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    ?.let { am.setCommunicationDevice(it) }
            } else {
                am.clearCommunicationDevice()
            }
        } else {
            am.isSpeakerphoneOn = on
        }
    }

    /** Messaggio dal server: [n][len1..lenN][dati...] */
    fun onBundle(b: ByteArray) {
        if (b.isEmpty()) return
        val n = b[0].toInt() and 0xFF
        var off = 1 + n
        if (off > b.size) return
        for (i in 0 until n) {
            val len = b[1 + i].toInt() and 0xFF
            if (off + len > b.size) return
            if (inbox.size > 30) inbox.poll() // evita che il ritardo cresca
            inbox.offer(b.copyOfRange(off, off + len))
            off += len
        }
    }

    private fun bundle(packets: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(packets.size)
        packets.forEach { out.write(it.size) }
        packets.forEach { out.write(it) }
        return out.toByteArray()
    }

    private inline fun safe(block: () -> Unit) {
        try { block() } catch (e: Exception) { Log.e("Sincrop", "audio", e) }
    }

    @SuppressLint("MissingPermission")
    private fun recordLoop() {
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Log.w("Sincrop", "manca il permesso microfono")
            return
        }
        val sr = config.sampleRateHz
        val frameBytes = sr / 50 * 2 // 20 ms di PCM 16 bit mono
        val minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION, sr,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, frameBytes * 8)
        )
        if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(rec.audioSessionId)?.enabled = true
        if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(rec.audioSessionId)?.enabled = true

        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, sr, 1).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, config.bitrateBps)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        rec.startRecording()

        val pcm = ByteArray(frameBytes)
        val info = MediaCodec.BufferInfo()
        val batch = ArrayList<ByteArray>()
        var pts = 0L
        try {
            while (running) {
                var read = 0
                while (read < pcm.size && running) {
                    val r = rec.read(pcm, read, pcm.size - read)
                    if (r <= 0) break
                    read += r
                }
                if (!running || read == 0) continue
                val inIdx = enc.dequeueInputBuffer(10_000)
                if (inIdx >= 0) {
                    enc.getInputBuffer(inIdx)!!.apply { clear(); put(pcm, 0, read) }
                    enc.queueInputBuffer(inIdx, 0, read, pts, 0)
                    pts += read / 2 * 1_000_000L / sr
                }
                while (true) {
                    val o = enc.dequeueOutputBuffer(info, 0)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue
                    if (o < 0) break
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size in 1..255) {
                        val pkt = ByteArray(info.size)
                        enc.getOutputBuffer(o)!!.apply { position(info.offset); get(pkt) }
                        batch += pkt
                    }
                    enc.releaseOutputBuffer(o, false)
                }
                if (batch.size >= config.framesPerMessage) {
                    if (!muted) sendBundle(bundle(batch)) // muto = non si trasmette niente
                    batch.clear()
                }
            }
        } finally {
            runCatching { rec.stop() }; rec.release()
            runCatching { enc.stop() }; enc.release()
        }
    }

    private fun playLoop() {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, 48_000, 1).apply {
            setByteBuffer("csd-0", opusHead(config.sampleRateHz))
            setByteBuffer("csd-1", le64(6_500_000L))   // pre-skip in ns
            setByteBuffer("csd-2", le64(80_000_000L))  // seek pre-roll in ns
        }
        val dec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        dec.configure(fmt, null, null, 0)
        dec.start()
        var track: AudioTrack? = null
        val info = MediaCodec.BufferInfo()
        var pts = 0L
        try {
            while (running) {
                val pkt = inbox.poll(20, TimeUnit.MILLISECONDS)
                if (pkt != null) {
                    val i = dec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        dec.getInputBuffer(i)!!.apply { clear(); put(pkt) }
                        dec.queueInputBuffer(i, 0, pkt.size, pts, 0)
                        pts += 20_000
                    }
                }
                while (true) {
                    val o = dec.dequeueOutputBuffer(info, 0)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track?.release(); track = makeTrack(dec.outputFormat); continue
                    }
                    if (o < 0) break
                    if (info.size > 0) {
                        val t = track ?: makeTrack(dec.outputFormat).also { track = it }
                        val b = ByteArray(info.size)
                        dec.getOutputBuffer(o)!!.apply { position(info.offset); get(b) }
                        t.write(b, 0, b.size)
                    }
                    dec.releaseOutputBuffer(o, false)
                }
            }
        } finally {
            track?.let { runCatching { it.stop() }; it.release() }
            runCatching { dec.stop() }; dec.release()
        }
    }

    private fun makeTrack(f: MediaFormat): AudioTrack {
        val sr = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val ch = if (f.getInteger(MediaFormat.KEY_CHANNEL_COUNT) == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val min = AudioTrack.getMinBufferSize(sr, ch, AudioFormat.ENCODING_PCM_16BIT)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sr).setChannelMask(ch).build()
            )
            .setBufferSizeInBytes(min * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build().also { it.play() }
    }

    private fun opusHead(inputRate: Int): ByteBuffer = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("OpusHead".toByteArray())
        put(1)            // versione
        put(1)            // canali
        putShort(312)     // pre-skip
        putInt(inputRate)
        putShort(0)       // guadagno
        put(0)            // mapping
        flip()
    }

    private fun le64(v: Long): ByteBuffer = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).apply { flip() }
}

/** Impostazioni audio di Sincrop. */
data class SincropAudioConfig(
    val bitrateBps: Int = 6_000,
    val sampleRateHz: Int = 16_000,
    /** 4 frame da 20 ms per messaggio: 80 ms di voce, molte meno intestazioni. */
    val framesPerMessage: Int = 4,
)
