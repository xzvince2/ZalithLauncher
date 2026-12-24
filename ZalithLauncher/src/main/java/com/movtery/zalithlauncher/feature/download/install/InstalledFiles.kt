package com.movtery.zalithlauncher.feature.download.install

import com.movtery.zalithlauncher.feature.download.enums.Classify
import com.movtery.zalithlauncher.feature.mod.ModFileInfo
import com.movtery.zalithlauncher.feature.download.platform.AbstractPlatformHelper
import com.movtery.zalithlauncher.utils.file.FileTools
import java.io.File

/**
 * Finds downloads that are already in the current instance, by file name
 */
object InstalledFiles {
    private const val DISABLED = ".disabled"
    private val PREFIX = Regex("^\\[[^\\]]*] ")

    private fun normalize(name: String) = name.removeSuffix(DISABLED).replace(PREFIX, "")

    /** Disabled copies and copies with a "[name] " prefix count too */
    fun find(dir: File, fileName: String): File? {
        val file = File(fileName)
        val wanted = normalize("${FileTools.ensureValidFilename(file.nameWithoutExtension)}.${file.extension}")
        return dir.listFiles()?.firstOrNull { it.isFile && normalize(it.name) == wanted }
    }

    private fun simplify(name: String) = name.lowercase().filter { it.isLetterOrDigit() }

    /**
     * Search results don't say which files they have, so compare the project's title
     * with the names installed mods give themselves
     */
    fun installedModNames(): Set<String> = runCatching {
        AbstractPlatformHelper.getModsPath().listFiles()
            ?.mapNotNull { ModFileInfo.modName(it) }
            ?.map { simplify(it) }
            ?.toSet()
    }.getOrNull() ?: emptySet()

    fun matches(names: Set<String>, title: String): Boolean =
        //"Sodium" and "Iris Shaders [Fabric]" style titles: ignore bracketed extras
        simplify(title.replace(Regex("\\s*[\\[(].*?[\\])]"), "")) in names

    /** Modpacks and worlds are unpacked, so they can't be told apart this way */
    fun isInstalled(classify: Classify, fileName: String): Boolean = runCatching {
        val dir = when (classify) {
            Classify.MOD -> AbstractPlatformHelper.getModsPath()
            Classify.RESOURCE_PACK -> AbstractPlatformHelper.getResourcePackPath()
            Classify.SHADER_PACK -> AbstractPlatformHelper.getShaderPackPath()
            else -> null
        }
        dir != null && find(dir, fileName) != null
    }.getOrDefault(false)
}
