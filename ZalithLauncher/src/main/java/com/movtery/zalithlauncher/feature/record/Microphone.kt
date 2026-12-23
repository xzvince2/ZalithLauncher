package com.movtery.zalithlauncher.feature.record

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

/**
 * Mixes the microphone into the game audio. RECORD_AUDIO has to be granted already.
 */
class Microphone @SuppressLint("MissingPermission") constructor(rate: Int) {
    private val record = AudioRecord(
        MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        //Half a second, so nothing is lost while the encoder is busy
        maxOf(AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), rate)
    )
    private var buffer = ShortArray(0)

    init {
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            error("The microphone is not available")
        }
        record.startRecording()
    }

    /** Adds up to [frames] mono microphone samples onto the interleaved stereo [samples] */
    fun mixInto(samples: ShortArray, frames: Int) {
        if (buffer.size < frames) buffer = ShortArray(frames)
        val count = record.read(buffer, 0, frames, AudioRecord.READ_NON_BLOCKING)
        for (i in 0 until count) {
            for (channel in 0..1) {
                val index = i * 2 + channel
                samples[index] = (samples[index] + buffer[i]).coerceIn(-32768, 32767).toShort()
            }
        }
    }

    fun release() {
        runCatching { record.stop() }
        record.release()
    }
}
