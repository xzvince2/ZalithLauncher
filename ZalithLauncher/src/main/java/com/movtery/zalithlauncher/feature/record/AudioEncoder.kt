package com.movtery.zalithlauncher.feature.record

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import com.movtery.zalithlauncher.feature.log.Logging
import java.nio.ByteOrder

/**
 * Encodes the tapped game audio to AAC on its own thread
 */
class AudioEncoder(private val rate: Int, private val output: Output, withMic: Boolean) {
    interface Output {
        fun onAudioFormat(format: MediaFormat)
        fun onAudioSample(data: java.nio.ByteBuffer, info: MediaCodec.BufferInfo)
        fun onAudioFailed()
    }

    @Volatile private var stopping = false
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 160_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, CHUNK * 4)
        }
        configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    }

    //Recording continues with game audio only if the microphone can't be opened
    private val microphone = if (!withMic) null else runCatching { Microphone(rate) }
        .onFailure { e -> Logging.e("AudioEncoder", "Failed to open the microphone", e) }
        .getOrNull()

    private val thread = Thread({
        runCatching { run() }.onFailure { e ->
            Logging.e("AudioEncoder", "Audio recording failed", e)
            output.onAudioFailed()
        }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        microphone?.release()
    }, "record-audio")

    fun start() {
        codec.start()
        thread.start()
    }

    /** Waits for the remaining audio to be written */
    fun stop() {
        stopping = true
        thread.join(2000)
    }

    private fun run() {
        val samples = ShortArray(CHUNK * 2)
        val info = MediaCodec.BufferInfo()
        //Same clock as the timestamps of the video frames
        val startUs = System.nanoTime() / 1000
        var frames = 0L
        var ended = false
        while (true) {
            val expected = (System.nanoTime() / 1000 - startUs) * rate / 1_000_000
            if (!ended && (stopping || expected - frames >= CHUNK)) {
                val index = codec.dequeueInputBuffer(10_000)
                if (index >= 0) {
                    val timeUs = startUs + frames * 1_000_000 / rate
                    if (stopping) {
                        codec.queueInputBuffer(index, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        ended = true
                    } else {
                        samples.fill(0)
                        var count = AudioTap.read(samples) / 2
                        //Pad with silence only when the game falls clearly behind, to stay in sync
                        if (expected - frames > rate / 5) count = CHUNK
                        if (count > 0) {
                            microphone?.mixInto(samples, count)
                            val buffer = codec.getInputBuffer(index)!!
                            buffer.order(ByteOrder.nativeOrder()).asShortBuffer().put(samples, 0, count * 2)
                            codec.queueInputBuffer(index, 0, count * 4, timeUs, 0)
                            frames += count
                        } else {
                            codec.queueInputBuffer(index, 0, 0, timeUs, 0)
                        }
                    }
                }
            } else Thread.sleep(5)

            while (true) {
                val index = codec.dequeueOutputBuffer(info, 0)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    output.onAudioFormat(codec.outputFormat)
                    continue
                }
                if (index < 0) break
                val data = codec.getOutputBuffer(index)
                if (data != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    output.onAudioSample(data, info)
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        }
    }

    private companion object {
        /** Frames per buffer */
        const val CHUNK = 1024
    }
}
