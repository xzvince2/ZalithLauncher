package com.movtery.zalithlauncher.ui.fragment.download.addon

import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.event.sticky.SelectInstallTaskEvent
import com.movtery.zalithlauncher.feature.log.Logging
import com.google.gson.JsonParser
import com.movtery.zalithlauncher.feature.mod.modloader.CleanroomDownloadTask
import com.movtery.zalithlauncher.feature.mod.modloader.ModVersionListAdapter
import com.movtery.zalithlauncher.feature.version.install.Addon
import com.movtery.zalithlauncher.task.TaskExecutors
import com.movtery.zalithlauncher.ui.subassembly.modlist.ModListFragment
import com.movtery.zalithlauncher.utils.ZHTools
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.utils.DownloadUtils
import org.greenrobot.eventbus.EventBus
import java.util.concurrent.Future

class DownloadCleanroomFragment : ModListFragment() {
    companion object {
        const val TAG: String = "DownloadCleanroomFragment"
    }

    override fun refreshCreatedView() {
        setIcon(ContextCompat.getDrawable(fragmentActivity!!, R.drawable.ic_cleanroom))
        setTitleText("Cleanroom")
        setLink("https://github.com/CleanroomMC/Cleanroom")
        setReleaseCheckBoxGone() //隐藏“仅展示正式版”选择框，在这里没有用处
    }

    override fun initRefresh(): Future<*> {
        return loadAsync()
    }

    override fun refresh(): Future<*> {
        return loadAsync()
    }

    private fun loadAsync(): Future<*> {
        return TaskExecutors.getDefault().submit {
            runCatching {
                TaskExecutors.runInUIThread {
                    cancelFailedToLoad()
                    componentProcessing(true)
                }
                processModDetails(loadVersionList())
            }.getOrElse { e ->
                TaskExecutors.runInUIThread {
                    componentProcessing(false)
                    setFailedToLoad(e.toString())
                }
                Logging.e("DownloadCleanroomFragment", Tools.printToString(e))
            }
        }
    }

    /** Releases which have an installer, newest first */
    private fun loadVersionList(): List<String> {
        val json = DownloadUtils.downloadString("https://api.github.com/repos/CleanroomMC/Cleanroom/releases?per_page=100")
        return JsonParser.parseString(json).asJsonArray.mapNotNull { element ->
            val release = element.asJsonObject
            val tag = release.get("tag_name").asString
            tag.takeIf {
                release.getAsJsonArray("assets").any {
                    it.asJsonObject.get("name").asString == "cleanroom-$tag-installer.jar"
                }
            }
        }
    }

    private fun processModDetails(versions: List<String>) {
        if (versions.isEmpty()) {
            TaskExecutors.runInUIThread {
                componentProcessing(false)
                setFailedToLoad(getString(R.string.version_install_no_versions))
            }
            return
        }

        val adapter = ModVersionListAdapter(R.drawable.ic_cleanroom, versions)
        adapter.setOnItemClickListener { version: Any? ->
            if (isTaskRunning()) return@setOnItemClickListener false

            val versionString = version.toString()
            EventBus.getDefault().postSticky(
                SelectInstallTaskEvent(Addon.CLEANROOM, versionString, CleanroomDownloadTask(versionString))
            )
            ZHTools.onBackPressed(requireActivity())
            true
        }

        currentTask?.apply { if (isCancelled) return }

        TaskExecutors.runInUIThread {
            val recyclerView = recyclerView
            runCatching {
                recyclerView.layoutManager = LinearLayoutManager(fragmentActivity!!)
                recyclerView.adapter = adapter
            }.getOrElse { e ->
                Logging.e("Set Adapter", Tools.printToString(e))
            }

            componentProcessing(false)
            recyclerView.scheduleLayoutAnimation()
        }
    }
}
