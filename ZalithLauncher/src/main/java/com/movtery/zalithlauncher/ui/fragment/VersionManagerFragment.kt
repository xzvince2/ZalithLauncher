package com.movtery.zalithlauncher.ui.fragment

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.movtery.anim.AnimPlayer
import com.movtery.anim.animations.Animations
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.databinding.FragmentVersionManagerBinding
import com.movtery.zalithlauncher.feature.mod.modpack.ModPackExporter
import com.movtery.zalithlauncher.ui.dialog.SelectOptionDialog
import com.movtery.zalithlauncher.feature.version.NoVersionException
import com.movtery.zalithlauncher.feature.version.Version
import com.movtery.zalithlauncher.feature.version.VersionsManager
import com.movtery.zalithlauncher.task.Task
import com.movtery.zalithlauncher.task.TaskExecutors
import com.movtery.zalithlauncher.ui.dialog.TipDialog
import com.movtery.zalithlauncher.utils.ZHTools
import com.movtery.zalithlauncher.utils.file.FileDeletionHandler
import net.kdt.pojavlaunch.Tools
import java.io.File

class VersionManagerFragment : FragmentWithAnim(R.layout.fragment_version_manager), View.OnClickListener {
    companion object {
        const val TAG: String = "VersionManagerFragment"
    }

    private lateinit var binding: FragmentVersionManagerBinding

    private var exportFormat = ModPackExporter.Format.MODRINTH
    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> uri?.let { export(it) } }

    private fun openExportDialog(version: Version) {
        SelectOptionDialog(
            requireActivity(), R.string.version_manager_export,
            arrayOf("Modrinth (.mrpack)", "CurseForge (.zip)")
        ) { position ->
            exportFormat = ModPackExporter.Format.entries[position]
            val extension = if (exportFormat == ModPackExporter.Format.MODRINTH) "mrpack" else "zip"
            exportLauncher.launch("${version.getVersionName()}.$extension")
        }.show()
    }

    private fun export(uri: Uri) {
        val activity = requireActivity()
        val version = VersionsManager.getCurrentVersion() ?: return
        val format = exportFormat
        val dialog = ZHTools.showTaskRunningDialog(activity)
        Task.runTask {
            activity.contentResolver.openOutputStream(uri, "wt")!!.use {
                ModPackExporter.export(version, format, it)
            }
        }.ended(TaskExecutors.getAndroidUI()) { result ->
            result ?: return@ended
            var message = activity.getString(R.string.version_manager_export_done, result.referenced, result.bundled)
            if (result.lookupFailed) message += "\n" + activity.getString(R.string.version_manager_export_offline)
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
        }.finallyTask(TaskExecutors.getAndroidUI()) {
            dialog.dismiss()
        }.onThrowable { Tools.showErrorRemote(it) }
            .execute()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = FragmentVersionManagerBinding.inflate(layoutInflater)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val fragment = this
        binding.apply {
            shortcutsMods.setOnClickListener(fragment)
            gamePath.setOnClickListener(fragment)
            resourcePath.setOnClickListener(fragment)
            worldPath.setOnClickListener(fragment)
            shaderPath.setOnClickListener(fragment)
            screenshotPath.setOnClickListener(fragment)
            logsPath.setOnClickListener(fragment)
            crashReportPath.setOnClickListener(fragment)
            versionSettings.setOnClickListener(fragment)
            versionRename.setOnClickListener(fragment)
            versionCopy.setOnClickListener(fragment)
            versionDelete.setOnClickListener(fragment)
            versionExport.setOnClickListener(fragment)
            versionModify.setOnClickListener(fragment)
        }
    }

    private fun File.mustExists(): File {
        if (!exists()) {
            mkdirs()
        }
        return this
    }

    private fun swapFilesFragment(lockPath: File, listPath: File) {
        val bundle = Bundle()
        bundle.putString(FilesFragment.BUNDLE_LOCK_PATH, lockPath.mustExists().absolutePath)
        bundle.putString(FilesFragment.BUNDLE_LIST_PATH, listPath.mustExists().absolutePath)
        bundle.putBoolean(FilesFragment.BUNDLE_QUICK_ACCESS_PATHS, false)

        ZHTools.swapFragmentWithAnim(this, FilesFragment::class.java, FilesFragment.TAG, bundle)
    }

    override fun onClick(v: View) {
        val activity = requireActivity()
        val version: Version = VersionsManager.getCurrentVersion() ?: run {
            Tools.showError(activity, getString(R.string.version_manager_no_installed_version), NoVersionException("There is no installed version"))
            return
        }
        val gameDirPath = version.getGameDir()

        binding.apply {
            when (v) {
                shortcutsMods -> {
                    val bundle = Bundle()
                    bundle.putString(ModsFragment.BUNDLE_ROOT_PATH, File(gameDirPath, "/mods").mustExists().absolutePath)
                    ZHTools.swapFragmentWithAnim(this@VersionManagerFragment, ModsFragment::class.java, ModsFragment.TAG, bundle)
                }
                gamePath -> swapFilesFragment(gameDirPath, gameDirPath)
                resourcePath -> swapFilesFragment(gameDirPath, File(gameDirPath, "/resourcepacks"))
                worldPath -> swapFilesFragment(gameDirPath, File(gameDirPath, "/saves"))
                shaderPath -> swapFilesFragment(gameDirPath, File(gameDirPath, "/shaderpacks"))
                screenshotPath -> swapFilesFragment(gameDirPath, File(gameDirPath, "/screenshots"))
                logsPath -> swapFilesFragment(gameDirPath, File(gameDirPath, "/logs"))
                crashReportPath -> swapFilesFragment(gameDirPath, File(gameDirPath, "/crash-reports"))

                versionSettings -> ZHTools.swapFragmentWithAnim(this@VersionManagerFragment, VersionConfigFragment::class.java, VersionConfigFragment.TAG, null)
                versionRename -> {
                    VersionsManager.openRenameDialog(activity, version) {
                        Tools.backToMainMenu(activity) //重命名前，为了不出现问题，需要退出当前Fragment
                    }
                }
                versionCopy -> VersionsManager.openCopyDialog(activity, version)
                versionExport -> openExportDialog(version)
                versionModify -> ZHTools.swapFragmentWithAnim(
                    this@VersionManagerFragment, VersionSelectorFragment::class.java, VersionSelectorFragment.TAG,
                    Bundle().apply { putString(InstallGameFragment.BUNDLE_MODIFY, version.getVersionName()) }
                )
                versionDelete -> {
                    TipDialog.Builder(activity)
                        .setTitle(R.string.generic_warning)
                        .setMessage(activity.getString(R.string.version_manager_delete_tip, version.getVersionName()))
                        .setWarning()
                        .setConfirmClickListener {
                            FileDeletionHandler(
                                activity,
                                listOf(version.getVersionPath()),
                                Task.runTask {
                                    VersionsManager.refresh("VersionManagerFragment:versionDelete")
                                }.ended(TaskExecutors.getAndroidUI()) {
                                    Tools.backToMainMenu(activity)
                                }
                            ).start()
                        }
                        .showDialog()
                }
                else -> {}
            }
        }
    }

    override fun slideIn(animPlayer: AnimPlayer) {
        binding.apply {
            animPlayer.apply(AnimPlayer.Entry(shortcutsLayout, Animations.BounceInRight))
                .apply(AnimPlayer.Entry(editLayout, Animations.BounceInLeft))
        }
    }

    override fun slideOut(animPlayer: AnimPlayer) {
        binding.apply {
            animPlayer.apply(AnimPlayer.Entry(shortcutsLayout, Animations.FadeOutLeft))
                .apply(AnimPlayer.Entry(editLayout, Animations.FadeOutRight))
        }
    }
}
