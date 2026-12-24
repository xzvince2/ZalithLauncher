package com.movtery.zalithlauncher.feature.download.install

import com.movtery.zalithlauncher.feature.download.enums.Classify
import com.movtery.zalithlauncher.feature.mod.ModFileInfo
import com.movtery.zalithlauncher.feature.download.platform.AbstractPlatformHelper
import com.movtery.zalithlauncher.utils.file.FileTools
import java.io.File
import java.util.Properties
import java.util.WeakHashMap
import android.annotation.SuppressLint
import androidx.recyclerview.widget.RecyclerView
import com.movtery.zalithlauncher.feature.download.item.InfoItem
import com.movtery.zalithlauncher.task.TaskExecutors
import com.movtery.zalithlauncher.utils.path.PathManager

/**
 * Finds downloads that are already in the current instance, by file name
 */
object InstalledFiles {
    private const val DISABLED = ".disabled"
    private val PREFIX = Regex("^\\[[^\\]]*] ")
    private val VERSION_SUFFIX = Regex("[ _\\-+]+[vr]?\\d.*$|_r\\d.*$")

    private fun normalize(name: String) = name.removeSuffix(DISABLED).replace(PREFIX, "")

    /** Disabled copies and copies with a "[name] " prefix count too */
    fun find(dir: File, fileName: String): File? {
        val file = File(fileName)
        val wanted = normalize("${FileTools.ensureValidFilename(file.nameWithoutExtension)}.${file.extension}")
        return dir.listFiles()?.firstOrNull { it.isFile && normalize(it.name) == wanted }
    }

    private fun simplify(name: String) = name.lowercase().filter { it.isLetterOrDigit() }

    private fun directory(classify: Classify): File? = when (classify) {
        Classify.MOD -> AbstractPlatformHelper.getModsPath()
        Classify.RESOURCE_PACK -> AbstractPlatformHelper.getResourcePackPath()
        Classify.SHADER_PACK -> AbstractPlatformHelper.getShaderPackPath()
        else -> null
    }

    /**
     * Names to compare projects against: what installed mods call themselves (name and id),
     * or the file names of packs. Reads files, so call off the main thread
     */
    fun installedKeys(classify: Classify): Set<String> = runCatching {
        val files = directory(classify)?.listFiles() ?: return@runCatching emptySet()
        if (classify == Classify.MOD) {
            files.flatMap { ModFileInfo.modKeys(it) }.map { simplify(it) }.toSet()
        } else {
            //"Name_v1.2.zip" counts as "name": drop the extension and a trailing version
            files.map { normalize(it.name).removeSuffix(".zip") }
                .flatMap { listOf(it, it.replace(VERSION_SUFFIX, "")) }
                .map { simplify(it) }.toSet()
        }
    }.getOrDefault(emptySet())

    /**
     * Search results don't say which files they have. What was downloaded here is remembered,
     * anything else is compared by title and slug
     */
    fun isProjectInstalled(item: InfoItem, keys: Set<String>): Boolean = runCatching {
        val dir = directory(item.classify) ?: return@runCatching false
        if (recorded(item).any { find(dir, it) != null }) return@runCatching true
        //"Iris Shaders [Fabric]" style titles: ignore bracketed extras
        listOf(item.title.replace(Regex("\\s*[\\[(].*?[\\])]"), ""), item.slug)
            .map { simplify(it) }
            .any { it.isNotEmpty() && it in keys }
    }.getOrDefault(false)

    private fun recordFile() = File(PathManager.DIR_DATA, "installed_downloads.properties")

    private val records: Properties by lazy {
        Properties().apply { runCatching { recordFile().inputStream().use { load(it) } } }
    }

    private fun key(item: InfoItem) = "${item.platform.name}:${item.projectId}"

    private fun recorded(item: InfoItem): List<String> = synchronized(records) {
        records.getProperty(key(item))?.split('/') ?: emptyList()
    }

    /** Remembers which file a project was downloaded as */
    fun record(item: InfoItem, fileName: String) {
        synchronized(records) {
            records.setProperty(key(item), (recorded(item) + fileName).distinct().takeLast(10).joinToString("/"))
            runCatching { recordFile().outputStream().use { records.store(it, null) } }
        }
    }

    private val observers = WeakHashMap<RecyclerView.Adapter<*>, Unit>()

    /** Lists that show installed marks are redrawn when a download finishes */
    fun observe(adapter: RecyclerView.Adapter<*>) {
        synchronized(observers) { observers[adapter] = Unit }
    }

    @SuppressLint("NotifyDataSetChanged")
    fun notifyChanged() {
        TaskExecutors.runInUIThread {
            synchronized(observers) { observers.keys.toList() }.forEach { it.notifyDataSetChanged() }
        }
    }

    /** Modpacks and worlds are unpacked, so they can't be told apart this way */
    fun isInstalled(classify: Classify, fileName: String): Boolean = runCatching {
        val dir = directory(classify)
        dir != null && find(dir, fileName) != null
    }.getOrDefault(false)
}
