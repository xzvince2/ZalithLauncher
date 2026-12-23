package com.movtery.zalithlauncher.feature.record

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.nio.ByteBuffer

/**
 * Lets the video and audio encoders share one [MediaMuxer]: it can only start once every
 * track is known, so earlier samples are held back.
 */
class RecordingMuxer(private val muxer: MediaMuxer, private var expectAudio: Boolean) {
    private class Sample(val video: Boolean, val data: ByteBuffer, val info: MediaCodec.BufferInfo)

    private var videoFormat: MediaFormat? = null
    private var audioFormat: MediaFormat? = null
    private var videoTrack = -1
    private var audioTrack = -1
    private var started = false
    private val pending = mutableListOf<Sample>()

    @Synchronized
    fun setVideoFormat(format: MediaFormat) {
        videoFormat = format
        startIfReady()
    }

    @Synchronized
    fun setAudioFormat(format: MediaFormat) {
        audioFormat = format
        startIfReady()
    }

    @Synchronized
    fun dropAudio() {
        expectAudio = false
        startIfReady()
    }

    @Synchronized
    fun write(video: Boolean, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (started) {
            val track = if (video) videoTrack else audioTrack
            if (track >= 0) muxer.writeSampleData(track, data, info)
            return
        }
        data.position(info.offset)
        data.limit(info.offset + info.size)
        val copy = ByteBuffer.allocateDirect(info.size).put(data)
        copy.flip()
        val copyInfo = MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) }
        pending.add(Sample(video, copy, copyInfo))
    }

    private fun startIfReady() {
        val video = videoFormat ?: return
        if (started || (expectAudio && audioFormat == null)) return
        videoTrack = muxer.addTrack(video)
        audioFormat?.let { audioTrack = muxer.addTrack(it) }
        muxer.start()
        started = true
        pending.forEach { write(it.video, it.data, it.info) }
        pending.clear()
    }

    /** @return whether a usable file was written */
    @Synchronized
    fun finish(): Boolean {
        val saved = started && runCatching { muxer.stop() }.isSuccess
        started = false
        runCatching { muxer.release() }
        return saved
    }
}
