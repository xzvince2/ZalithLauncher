package com.movtery.zalithlauncher.feature.mod.modloader

import com.kdt.mcgui.ProgressLayout
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.feature.version.VersionsManager
import com.movtery.zalithlauncher.feature.version.install.CleanroomInstaller
import com.movtery.zalithlauncher.feature.version.install.InstallTask
import com.movtery.zalithlauncher.utils.path.PathManager
import net.kdt.pojavlaunch.Tools.DownloaderFeedback
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper
import net.kdt.pojavlaunch.utils.DownloadUtils
import java.io.File

class CleanroomDownloadTask(private val version: String) : InstallTask, DownloaderFeedback {
    override fun run(customName: String): File? {
        val installer = File(PathManager.DIR_CACHE, "cleanroom-installer.jar")
        try {
            updateProgress(0, 1)
            DownloadUtils.downloadFileMonitored(
                "https://github.com/CleanroomMC/Cleanroom/releases/download/$version/cleanroom-$version-installer.jar",
                installer, ByteArray(8192), this
            )
            CleanroomInstaller.install(installer, customName)
            VersionsManager.refresh("CleanroomDownloadTask")
        } finally {
            installer.delete()
            ProgressLayout.clearProgress(ProgressLayout.INSTALL_RESOURCE)
        }
        return null
    }

    override fun updateProgress(curr: Long, max: Long) {
        ProgressKeeper.submitProgress(
            ProgressLayout.INSTALL_RESOURCE,
            ((curr.toFloat() / max.toFloat()) * 100f).toInt(),
            R.string.mod_download_progress,
            version
        )
    }
}
