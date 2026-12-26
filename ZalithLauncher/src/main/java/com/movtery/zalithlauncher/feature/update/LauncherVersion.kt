package com.movtery.zalithlauncher.feature.update

/** A GitHub release that is newer than the installed build */
data class LauncherVersion(
    val versionName: String,
    val notes: String,
    val publishedAt: String,
    val downloadUrl: String,
    val fileSize: Long,
    val isPreRelease: Boolean
)
