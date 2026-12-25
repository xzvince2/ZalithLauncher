package com.movtery.zalithlauncher.feature.version.install

import android.content.Context
import android.net.Uri
import android.widget.Toast
import com.google.gson.JsonParser
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.feature.customprofilepath.ProfilePathHome
import com.movtery.zalithlauncher.feature.log.Logging
import com.movtery.zalithlauncher.feature.version.VersionsManager
import com.movtery.zalithlauncher.task.TaskExecutors
import com.movtery.zalithlauncher.utils.path.PathManager
import java.io.File
import java.util.zip.ZipFile

/**
 * Cleanroom's installer wants to run a second Java, which Android does not allow. All it does is
 * write a version json and unpack its libraries, so that is done here instead.
 */
object CleanroomInstaller {
    /** Returns false when the file is some other jar. Blocking */
    @JvmStatic
    fun tryInstall(context: Context, uri: Uri): Boolean {
        val temp = File(PathManager.DIR_CACHE, "cleanroom-installer.jar")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { input.copyTo(it) }
            } ?: return false

            val name = runCatching {
                ZipFile(temp).use { zip -> install(zip) }
            }.getOrElse {
                Logging.e("CleanroomInstaller", "Failed to install", it)
                return false
            } ?: return false

            VersionsManager.refresh("CleanroomInstaller")
            TaskExecutors.runInUIThread {
                Toast.makeText(context, context.getString(R.string.cleanroom_installed, name), Toast.LENGTH_LONG).show()
            }
            return true
        } finally {
            temp.delete()
        }
    }

    /** Installs a downloaded installer as the version [name]. Blocking */
    fun install(installer: File, name: String) {
        ZipFile(installer).use { zip ->
            requireNotNull(install(zip, name)) { "Not a supported Cleanroom installer" }
        }
    }

    private fun install(zip: ZipFile, name: String? = null): String? {
        fun text(entry: String) = zip.getEntry(entry)?.let { zip.getInputStream(it).reader().readText() }

        val profile = text("install_profile.json")?.let { JsonParser.parseString(it).asJsonObject } ?: return null
        if (!profile.has("cleanroomVersion")) return null
        val json = text("version.json") ?: return null
        val versionJson = JsonParser.parseString(json).asJsonObject
        val id = name ?: versionJson.get("id").asString
        versionJson.addProperty("id", id)
        require(!id.contains('/') && !id.contains("..")) { "Bad version id: $id" }

        val libraries = File(ProfilePathHome.getLibrariesHome()).canonicalFile
        zip.entries().asSequence()
            .filter { !it.isDirectory && it.name.startsWith("maven/") }
            .forEach { entry ->
                val target = File(libraries, entry.name.removePrefix("maven/")).canonicalFile
                require(target.path.startsWith(libraries.path + File.separator)) { "Bad entry: ${entry.name}" }
                target.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
            }

        val folder = File(ProfilePathHome.getVersionsHome(), id)
        folder.mkdirs()
        File(folder, "$id.json").writeText(versionJson.toString())
        return id
    }
}
