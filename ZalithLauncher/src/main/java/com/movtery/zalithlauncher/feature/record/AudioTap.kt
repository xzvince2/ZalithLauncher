package com.movtery.zalithlauncher.feature.record

import com.movtery.zalithlauncher.feature.log.Logging

/**
 * Native side in audio_tap.c. [install] has to run before the game opens its audio device.
 */
object AudioTap {
    private var loaded = false

    @JvmStatic
    fun install() {
        runCatching {
            System.loadLibrary("audiotap")
            nativeInstall()
            loaded = true
        }.onFailure { e -> Logging.e("AudioTap", "Game audio can't be recorded", e) }
    }

    /** @return the sample rate of the game audio, 0 if there is none to record */
    fun start(): Int = if (loaded) nativeSetCapturing(true) else 0

    fun stop() {
        if (loaded) nativeSetCapturing(false)
    }

    fun read(out: ShortArray): Int = nativeRead(out, out.size)

    @JvmStatic private external fun nativeInstall()
    @JvmStatic private external fun nativeSetCapturing(enable: Boolean): Int
    @JvmStatic private external fun nativeRead(out: ShortArray, max: Int): Int
}
