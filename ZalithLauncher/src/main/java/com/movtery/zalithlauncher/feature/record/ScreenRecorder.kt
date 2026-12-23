package com.movtery.zalithlauncher.feature.record

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.widget.Toast
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.feature.log.Logging
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

/**
 * Records the game surface by copying the app's own frames, so no screen capture permission is needed.
 * Game audio is included through [AudioTap]; touch controls are not part of the recording.
 */
object ScreenRecorder {
    private const val TAG = "ScreenRecorder"

    class Quality(val label: String, val maxHeight: Int, val bitsPerPixel: Float)

    @JvmField
    val QUALITIES = arrayOf(
        Quality("Low (480p)", 480, 0.08f),
        Quality("Medium (720p)", 720, 0.10f),
        Quality("High (1080p)", 1080, 0.12f)
    )

    private var session: Session? = null

    @JvmStatic
    fun isRecording() = session != null

    /** Must be called on the UI thread */
    @JvmStatic
    fun start(context: Context, source: View?, fps: Int, quality: Quality, withMic: Boolean): Boolean {
        if (session != null) return true
        if (source == null || source.width <= 0 || source.height <= 0) return false
        return runCatching {
            session = Session(context.applicationContext, source, fps, quality, withMic).apply { begin() }
        }.onFailure { e ->
            Logging.e(TAG, "Failed to start recording", e)
            Toast.makeText(context, e.toString(), Toast.LENGTH_LONG).show()
        }.isSuccess
    }

    /** Must be called on the UI thread */
    @JvmStatic
    fun stop() {
        session?.end()
        session = null
    }

    private class Session(val context: Context, val source: View, val fps: Int, quality: Quality, val withMic: Boolean) {
        //Encoders want even sizes, multiples of 16 are the safest
        private val scale = min(1f, quality.maxHeight.toFloat() / min(source.width, source.height))
        private val width = ((source.width * scale).toInt() / 16 * 16).coerceAtLeast(16)
        private val height = ((source.height * scale).toInt() / 16 * 16).coerceAtLeast(16)
        private val bitRate = (width * height * fps * quality.bitsPerPixel).toInt()

        private val captureThread = HandlerThread("record-capture").apply { start() }
        private val encodeThread = HandlerThread("record-encode").apply { start() }
        private val capture = Handler(captureThread.looper)
        private val main = Handler(Looper.getMainLooper())
        private val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

        private lateinit var codec: MediaCodec
        private lateinit var input: Surface
        private lateinit var muxer: RecordingMuxer
        private var audio: AudioEncoder? = null
        private var uri: Uri? = null
        private var descriptor: ParcelFileDescriptor? = null
        private var savedName = ""

        @Volatile private var stopping = false
        private var busy = false
        private var nextFrame = 0L

        fun begin() {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }
            val rate = AudioTap.start()
            muxer = RecordingMuxer(createMuxer(), rate > 0)
            if (rate > 0) {
                audio = runCatching { AudioEncoder(rate, audioOutput, withMic).apply { start() } }
                    .onFailure { e -> Logging.e(TAG, "Recording without audio", e) }
                    .getOrNull()
            }
            if (audio == null) muxer.dropAudio()
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.setCallback(callback, Handler(encodeThread.looper))
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            input = codec.createInputSurface()
            codec.start()
            nextFrame = SystemClock.uptimeMillis()
            capture.post(tick)
        }

        fun end() {
            stopping = true
            capture.post {
                runCatching { codec.signalEndOfInputStream() }.onFailure { e ->
                    Logging.e(TAG, "Failed to end the stream", e)
                }
            }
        }

        private fun createMuxer(): MediaMuxer {
            val name = "Minecraft_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.mp4"
            val output = MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, name)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/ZalithLauncher")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Cannot create the video file")
                descriptor = context.contentResolver.openFileDescriptor(uri!!, "rw") ?: error("Cannot open the video file")
                savedName = "Movies/ZalithLauncher/$name"
                return MediaMuxer(descriptor!!.fileDescriptor, output)
            }
            val file = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), name)
            savedName = file.absolutePath
            return MediaMuxer(file.absolutePath, output)
        }

        private val tick: Runnable = object : Runnable {
            override fun run() {
                if (stopping) return
                nextFrame += 1000L / fps
                val now = SystemClock.uptimeMillis()
                if (nextFrame < now) nextFrame = now
                capture.postAtTime(this, nextFrame)
                if (!busy) grab()
            }
        }

        private fun grab() {
            busy = true
            try {
                when (source) {
                    is SurfaceView -> PixelCopy.request(source, bitmap, { result ->
                        if (result == PixelCopy.SUCCESS) encode()
                        busy = false
                    }, capture)
                    is TextureView -> {
                        val texture = source as TextureView
                        main.post {
                            val copied = runCatching {
                                if (texture.isAvailable) {
                                    texture.getBitmap(bitmap)
                                    true
                                } else false
                            }.getOrDefault(false)
                            capture.post {
                                if (copied) encode()
                                busy = false
                            }
                        }
                    }
                    else -> busy = false
                }
            } catch (e: IllegalArgumentException) {
                //The surface is gone for now
                busy = false
            }
        }

        private fun encode() {
            if (stopping) return
            runCatching {
                val canvas = input.lockHardwareCanvas()
                try {
                    canvas.drawBitmap(bitmap, 0f, 0f, null)
                } finally {
                    input.unlockCanvasAndPost(canvas)
                }
            }.onFailure { e -> Logging.e(TAG, "Failed to encode a frame", e) }
        }

        private val audioOutput = object : AudioEncoder.Output {
            override fun onAudioFormat(format: MediaFormat) = muxer.setAudioFormat(format)
            override fun onAudioSample(data: java.nio.ByteBuffer, info: MediaCodec.BufferInfo) =
                muxer.write(false, data, info)
            override fun onAudioFailed() = muxer.dropAudio()
        }

        private val callback = object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {}

            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
                muxer.setVideoFormat(format)
            }

            override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                val data = codec.getOutputBuffer(index)
                if (data != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    muxer.write(true, data, info)
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) release()
            }

            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
                Logging.e(TAG, "Encoder error", e)
                stopping = true
                release()
            }
        }

        private fun release() {
            stopping = true
            audio?.stop()
            AudioTap.stop()
            val saved = muxer.finish()
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { input.release() }
            runCatching { descriptor?.close() }
            uri?.let {
                runCatching {
                    if (saved) {
                        val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                        context.contentResolver.update(it, values, null, null)
                    } else context.contentResolver.delete(it, null, null)
                }
            }
            captureThread.quitSafely()
            encodeThread.quitSafely()
            main.post {
                if (session === this) session = null
                val message = if (saved) context.getString(R.string.record_saved, savedName)
                else context.getString(R.string.record_failed)
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }
}
