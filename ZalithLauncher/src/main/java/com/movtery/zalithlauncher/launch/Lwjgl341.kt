package com.movtery.zalithlauncher.launch

import android.system.Os
import com.movtery.zalithlauncher.context.ContextExecutor
import com.movtery.zalithlauncher.utils.path.PathManager
import net.kdt.pojavlaunch.Architecture
import net.kdt.pojavlaunch.JMinecraftVersionList
import java.io.File

/** LWJGL 3.4.1 component, used only by versions that need SDL (26.3+) */
object Lwjgl341 {
    private const val ASSETS = "app_runtime/lwjgl/3.4.1"
    private val dir get() = File(PathManager.DIR_CACHE, "lwjgl-3.4.1")
    val nativesDir get() = File(dir, "natives")

    fun isRequired(version: JMinecraftVersionList.Version): Boolean =
        version.libraries?.any { it.name.startsWith("org.lwjgl:lwjgl-sdl:") } == true

    /** Unpacks the component and returns its classpath */
    fun prepare(): String {
        Os.setenv("ZL_SDL", "1", true)
        val abi = when (Architecture.getDeviceArchitecture()) {
            Architecture.ARCH_ARM -> "armeabi-v7a"
            Architecture.ARCH_ARM64 -> "arm64-v8a"
            Architecture.ARCH_X86 -> "x86"
            else -> "x86_64"
        }
        copyAssets(ASSETS, dir)
        copyAssets("$ASSETS/natives/$abi", nativesDir)

        return dir.listFiles { file -> file.name.endsWith(".jar") && file.name != "lwjgl-lwjglx.jar" }!!
            .sortedWith(compareBy<File> { it.name != "lwjgl.jar" }.thenBy { it.name })
            .joinToString(":") { it.absolutePath }
    }

    /** Copies the files (not the subdirectories) of an assets directory */
    private fun copyAssets(path: String, target: File) {
        val assets = ContextExecutor.getApplication().assets
        target.mkdirs()
        assets.list(path)?.filter { it.contains('.') }?.forEach { name ->
            assets.open("$path/$name").use { input ->
                File(target, name).outputStream().use { input.copyTo(it) }
            }
        }
    }
}
