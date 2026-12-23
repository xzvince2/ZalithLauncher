package com.movtery.zalithlauncher.plugins.driver

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import com.movtery.zalithlauncher.setting.AllSettings
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/**
 * FCL 驱动器插件
 * [FCL DriverPlugin.kt](https://github.com/FCL-Team/FoldCraftLauncher/blob/main/FCLauncher/src/main/java/com/tungsten/fclauncher/plugins/DriverPlugin.kt)
 */
object DriverPluginManager {
    private val driverList: MutableList<Driver> = mutableListOf()

    @JvmStatic
    fun getDriverNameList(): List<String> = driverList.map { it.driver }

    private lateinit var currentDriver: Driver

    @JvmStatic
    fun setDriverByName(driverName: String) {
        currentDriver = driverList.find { it.driver == driverName } ?: driverList[0]
    }

    @JvmStatic
    fun getDriver(): Driver = currentDriver

    /**
     * 初始化驱动器
     * @param reset 是否清除已有插件
     */
    fun initDriver(context: Context, reset: Boolean) {
        if (reset) driverList.clear()
        driverList.add(Driver("Turnip", context.applicationInfo.nativeLibraryDir))
        File(context.filesDir, IMPORT_DIR).listFiles()?.forEach { addImported(context, it) }
        setDriverByName(AllSettings.driver.getValue())
    }

    private const val IMPORT_DIR = "custom_drivers"

    private fun addImported(context: Context, directory: File) {
        runCatching {
            val meta = JSONObject(File(directory, "meta.json").readText())
            val library = meta.getString("libraryName")
            if (!File(directory, library).isFile) return
            val name = meta.optString("name", directory.name)
            driverList.removeAll { it.driver == name }
            driverList.add(Driver(name, context.applicationInfo.nativeLibraryDir, directory.absolutePath, library))
        }.onFailure { Log.w("DriverPluginManager", "Skipped driver in $directory", it) }
    }

    /** Imports an adrenotools-format driver zip (meta.json and the library). Returns success */
    fun importDriver(context: Context, zip: File): Boolean = runCatching {
        val directory = File(File(context.filesDir, IMPORT_DIR), zip.nameWithoutExtension)
        directory.deleteRecursively()
        directory.mkdirs()
        ZipFile(zip).use { archive ->
            archive.entries().asSequence().filter { !it.isDirectory }.forEach { entry ->
                // Only the file name is used, so entries can't escape the directory
                val target = File(directory, File(entry.name).name)
                archive.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
            }
        }
        val meta = JSONObject(File(directory, "meta.json").readText())
        check(File(directory, meta.getString("libraryName")).isFile)
        addImported(context, directory)
        true
    }.getOrElse {
        Log.e("DriverPluginManager", "Failed to import $zip", it)
        false
    }

    /**
     * 通用 FCL 插件
     */
    fun parsePlugin(info: ApplicationInfo) {
        if (info.flags and ApplicationInfo.FLAG_SYSTEM == 0) {
            val metaData = info.metaData ?: return
            if (metaData.getBoolean("fclPlugin", false)) {
                val driver = metaData.getString("driver") ?: return
                val nativeLibraryDir = info.nativeLibraryDir
                driverList.add(
                    Driver(
                        driver,
                        nativeLibraryDir
                    )
                )
            }
        }
    }
}