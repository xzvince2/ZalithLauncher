package com.movtery.zalithlauncher.feature.download.install

import android.content.Context
import android.widget.Toast
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.feature.download.enums.VersionType
import com.movtery.zalithlauncher.feature.download.item.InfoItem
import com.movtery.zalithlauncher.feature.download.item.ModVersionItem
import com.movtery.zalithlauncher.feature.download.item.VersionItem
import com.movtery.zalithlauncher.feature.log.Logging
import com.movtery.zalithlauncher.feature.version.VersionsManager
import com.movtery.zalithlauncher.task.Task
import com.movtery.zalithlauncher.task.TaskExecutors
import com.movtery.zalithlauncher.ui.dialog.ModDependenciesDialog
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper

/**
 * Downloads the newest version of a mod or pack that fits the current instance, straight from the search list
 */
object QuickInstaller {
    private val searching = hashSetOf<String>()

    /** Must be called on the UI thread */
    fun install(context: Context, item: InfoItem) {
        val current = VersionsManager.getCurrentVersion()
        if (current == null) {
            toast(context, context.getString(R.string.version_manager_no_installed_version))
            return
        }
        if (!searching.add(item.projectId)) return
        toast(context, context.getString(R.string.download_quick_searching, item.title))

        val info = current.getVersionInfo()
        val mcVersion = info?.minecraftVersion
        val loaders = info?.loaderInfo?.map { it.name.lowercase() } ?: emptyList()
        val helper = item.platform.helper.copy()

        Task.runTask {
            helper.getVersions(item, false)
                ?.filter { version ->
                    //Only mods depend on the mod loader, packs just need the Minecraft version
                    mcVersion != null && mcVersion in version.mcVersions &&
                            (version !is ModVersionItem || version.modloaders.isEmpty() ||
                                    version.modloaders.any { it.loaderName.lowercase() in loaders })
                }
                ?.sortedWith(
                    compareByDescending<VersionItem> { it.versionType == VersionType.RELEASE }
                        .thenByDescending { it.uploadDate }
                )
                ?.firstOrNull()
        }.ended(TaskExecutors.getAndroidUI()) { version ->
            searching.remove(item.projectId)
            if (version == null) {
                toast(context, context.getString(R.string.download_quick_none))
            } else if (InstalledFiles.isInstalled(item.classify, version.fileName)) {
                toast(context, context.getString(R.string.download_quick_installed, item.title))
            } else {
                val start = {
                    helper.install(context, item, version) { key -> ProgressKeeper.containsProgress(key) }
                }
                val dependencies = (version as? ModVersionItem)?.dependencies.orEmpty()
                if (dependencies.isEmpty()) start()
                else ModDependenciesDialog(context, item, dependencies) { selected ->
                    DependencyInstaller.install(context, helper, version as ModVersionItem, selected)
                    start()
                }.show()
            }
        }.onThrowable { e ->
            TaskExecutors.runInUIThread {
                searching.remove(item.projectId)
                toast(context, e.toString())
            }
            Logging.e("QuickInstaller", "Failed to find a version of ${item.title}", e)
        }.execute()
    }

    private fun toast(context: Context, message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
}
