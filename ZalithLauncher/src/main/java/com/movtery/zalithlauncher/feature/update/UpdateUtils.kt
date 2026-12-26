package com.movtery.zalithlauncher.feature.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import com.movtery.zalithlauncher.BuildConfig
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.feature.log.Logging
import com.movtery.zalithlauncher.setting.AllSettings
import com.movtery.zalithlauncher.setting.AllSettings.Companion.ignoreUpdate
import com.movtery.zalithlauncher.task.TaskExecutors
import com.movtery.zalithlauncher.task.TaskExecutors.Companion.runInUIThread
import com.movtery.zalithlauncher.ui.dialog.TipDialog
import com.movtery.zalithlauncher.ui.dialog.UpdateDialog
import com.movtery.zalithlauncher.utils.path.PathManager
import com.movtery.zalithlauncher.utils.ZHTools
import com.movtery.zalithlauncher.utils.path.UrlManager
import com.movtery.zalithlauncher.utils.stringutils.StringUtils
import net.kdt.pojavlaunch.Architecture
import net.kdt.pojavlaunch.Tools
import okhttp3.Call
import okhttp3.Response
import org.apache.commons.io.FileUtils
import org.json.JSONArray
import java.io.File
import java.io.IOException

class UpdateUtils {
    companion object {
        @JvmField
        val sApkFile: File = File(PathManager.DIR_APP_CACHE, "cache.apk")
        private var LAST_UPDATE_CHECK_TIME: Long = 0

        private const val URL_API_RELEASES = "https://api.github.com/repos/xzvince2/ZalithReborn/releases"
        private const val CHECK_COOLDOWN = 5 * 60 * 1000L
        //Releases are tagged like v1.4.1.5. Older alpha tags used another numbering and are skipped
        private val TAG_PATTERN = Regex("""v(\d+\.\d+\.\d+\.\d+)(-.*)?""")

        /**
         * @param force checked from the settings: skips the cooldown and reports the result
         * @param ignore skips the release the user chose to ignore
         */
        @JvmStatic
        fun checkDownloadedPackage(context: Context, force: Boolean, ignore: Boolean) {
            //Debug builds have another package name, a release APK can't update them
            if (BuildConfig.DEBUG) {
                if (force) runInUIThread { ZHTools.openLink(context, UrlManager.URL_RELEASES) }
                return
            }

            val now = ZHTools.getCurrentTimeMillis()
            if (!force && now - LAST_UPDATE_CHECK_TIME < CHECK_COOLDOWN) return
            LAST_UPDATE_CHECK_TIME = now

            TaskExecutors.getDefault().execute {
                runCatching {
                    val latest = fetchLatest(AllSettings.acceptPreReleaseUpdates.getValue())
                    if (latest == null || !isNewer(latest.versionName, BuildConfig.VERSION_NAME)) {
                        if (force) showFailToast(context, context.getString(R.string.update_without))
                    } else if (!ignore || latest.versionName != ignoreUpdate.getValue()) {
                        runInUIThread {
                            val activity = context as? Activity
                            if (activity == null || !(activity.isFinishing || activity.isDestroyed)) {
                                UpdateDialog(context, latest).show()
                            }
                        }
                    }
                }.onFailure { e ->
                    Logging.e("UpdateUtils", "Failed to check for updates", e)
                    if (force) showFailToast(context, context.getString(R.string.update_fail))
                }
            }
        }

        private fun fetchLatest(acceptPreRelease: Boolean): LauncherVersion? {
            val request = UrlManager.createRequestBuilder("$URL_API_RELEASES?per_page=30").build()
            UrlManager.createOkHttpClient().newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Unexpected code ${response.code}")
                val releases = JSONArray(response.body!!.string())

                var latest: LauncherVersion? = null
                for (i in 0 until releases.length()) {
                    val release = releases.getJSONObject(i)
                    val preRelease = release.getBoolean("prerelease")
                    if (release.getBoolean("draft") || (preRelease && !acceptPreRelease)) continue
                    val version = TAG_PATTERN.matchEntire(release.getString("tag_name"))?.groupValues?.get(1) ?: continue
                    if (latest != null && !isNewer(version, latest.versionName)) continue

                    //Prefer the APK for this device, otherwise the universal one
                    val assets = release.getJSONArray("assets")
                    val names = (0 until assets.length()).map { assets.getJSONObject(it) }
                        .associateBy { it.getString("name") }
                    val asset = names["ZalithLauncher-$version-${getArchModel()}.apk"]
                        ?: names["ZalithLauncher-$version.apk"]
                        ?: continue

                    latest = LauncherVersion(
                        version,
                        if (release.isNull("body")) "" else release.getString("body"),
                        release.getString("published_at"),
                        asset.getString("browser_download_url"),
                        asset.getLong("size"),
                        preRelease
                    )
                }
                return latest
            }
        }

        private fun isNewer(version: String, current: String): Boolean {
            val a = version.split('.').map { it.toIntOrNull() ?: 0 }
            val b = current.split('.').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }

        @JvmStatic
        fun showFailToast(context: Context, resString: String) {
            runInUIThread {
                Toast.makeText(context, resString, Toast.LENGTH_SHORT).show()
            }
        }

        @JvmStatic
        fun getArchModel(arch: Int = Tools.DEVICE_ARCHITECTURE): String? {
            if (arch == Architecture.ARCH_ARM64) return "arm64-v8a"
            if (arch == Architecture.ARCH_ARM) return "armeabi-v7a"
            if (arch == Architecture.ARCH_X86_64) return "x86_64"
            if (arch == Architecture.ARCH_X86) return "x86"
            return null
        }

        @JvmStatic
        fun installApk(context: Context, outputFile: File) {
            runInUIThread {
                TipDialog.Builder(context)
                    .setTitle(R.string.update)
                    .setMessage(StringUtils.insertNewline(context.getString(R.string.update_success), outputFile.absolutePath))
                    .setCenterMessage(false)
                    .setCancelable(false)
                    .setConfirmClickListener {
                        //安装
                        val intent = Intent(Intent.ACTION_VIEW)
                        val apkUri = FileProvider.getUriForFile(context, context.packageName + ".provider", outputFile)
                        intent.setDataAndType(apkUri, "application/vnd.android.package-archive")
                        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        context.startActivity(intent)
                    }.showDialog()
            }
        }
    }
}