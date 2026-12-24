package com.movtery.zalithlauncher.feature.mod

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.util.LruCache
import android.widget.ImageView
import android.widget.TextView
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.task.TaskExecutors
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.ZipFile

/** Reads a mod's own name and icon from its jar, for the file list */
object ModFileInfo {
    private class Info(val name: String?, val icon: Bitmap?, val id: String? = null)

    private val cache = LruCache<String, Info>(200)
    private val executor = Executors.newFixedThreadPool(2)

    /** Shows the mod's name and icon in the row once read, with the file name below */
    @JvmStatic
    fun bind(file: File?, name: TextView, detail: TextView, detailLayout: android.view.View, image: ImageView) {
        // Rows are recycled: the tag says which file the row shows now
        val key = file?.takeIf { isMod(it) }?.let { "${it.absolutePath}:${it.lastModified()}" }
        name.setTag(R.id.name, key)
        // Rows are recycled, so restore the default before deciding
        image.scaleType = ImageView.ScaleType.CENTER_INSIDE
        image.colorFilter = null
        image.alpha = 1f
        if (file == null || key == null) return

        fun show(info: Info) {
            if (name.getTag(R.id.name) != key) return
            info.icon?.let {
                // Scale small icons up too, so every mod's icon has the same size
                image.scaleType = ImageView.ScaleType.FIT_CENTER
                image.setImageBitmap(it)
                if (file.name.endsWith(ModUtils.DISABLE_JAR_FILE_SUFFIX)) {
                    // Greyed and faded, so disabled mods stand out while keeping their icon
                    image.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
                    image.alpha = 0.4f
                }
            }
            info.name?.let {
                val disabled = file.name.endsWith(ModUtils.DISABLE_JAR_FILE_SUFFIX)
                name.text = if (disabled) "$it (${name.context.getString(R.string.mod_disabled)})" else it
                detail.text = file.name
                detail.visibility = android.view.View.VISIBLE
                detailLayout.visibility = android.view.View.VISIBLE
            }
        }

        cache.get(key)?.let { show(it); return }
        executor.execute {
            val info = runCatching { read(file) }.getOrDefault(Info(null, null))
            cache.put(key, info)
            TaskExecutors.runInUIThread { show(info) }
        }
    }

    /** The name the mod gives itself. Reads the jar, so call off the main thread */
    fun modName(file: File): String? = info(file)?.name

    /** The mod's name and id. Reads the jar, so call off the main thread */
    fun modKeys(file: File): List<String> = info(file)?.let { listOfNotNull(it.name, it.id) } ?: emptyList()

    private fun info(file: File): Info? {
        if (!isMod(file)) return null
        val key = "${file.absolutePath}:${file.lastModified()}"
        return cache.get(key) ?: runCatching { read(file) }.getOrDefault(Info(null, null)).also { cache.put(key, it) }
    }

    private fun isMod(file: File) =
        file.isFile && (file.name.endsWith(ModUtils.JAR_FILE_SUFFIX) || file.name.endsWith(ModUtils.DISABLE_JAR_FILE_SUFFIX))

    private fun read(file: File): Info = ZipFile(file).use { jar ->
        fun text(path: String) = jar.getEntry(path)?.let { jar.getInputStream(it).bufferedReader().use { r -> r.readText() } }

        var name: String? = null
        var icon: String? = null
        var id: String? = null
        val fabric = text("fabric.mod.json")
        val quilt = text("quilt.mod.json")
        val toml = text("META-INF/neoforge.mods.toml") ?: text("META-INF/mods.toml")
        val legacy = text("mcmod.info")
        when {
            fabric != null -> JSONObject(fabric).let {
                name = it.optString("name")
                id = it.optString("id")
                icon = iconPath(it.opt("icon"))
            }
            quilt != null -> JSONObject(quilt).optJSONObject("quilt_loader")?.let { loader ->
                id = loader.optString("id")
                loader.optJSONObject("metadata")?.let {
                    name = it.optString("name")
                    icon = iconPath(it.opt("icon"))
                }
            }
            toml != null -> {
                name = tomlValue(toml, "displayName")
                id = tomlValue(toml, "modId")
                icon = tomlValue(toml, "logoFile")
            }
            legacy != null -> {
                name = jsonString(legacy, "name")
                id = jsonString(legacy, "modid")
                icon = jsonString(legacy, "logoFile")
            }
        }
        val bitmap = icon?.takeIf { it.isNotBlank() }
            ?.let { jar.getEntry(it.removePrefix("/")) }
            // Skip absurdly large images rather than decoding them
            ?.takeIf { it.size in 1..2_000_000 }
            ?.let { jar.getInputStream(it).use { stream -> BitmapFactory.decodeStream(stream) } }
        Info(name?.takeIf { it.isNotBlank() }, bitmap, id?.takeIf { it.isNotBlank() })
    }

    /** "icon" is a path, or an object of sizes to paths */
    private fun iconPath(value: Any?): String? = when (value) {
        is String -> value
        is JSONObject -> value.keys().asSequence().maxByOrNull { it.toIntOrNull() ?: 0 }?.let { value.optString(it) }
        else -> null
    }

    private fun tomlValue(toml: String, key: String) =
        Regex("(?m)^\\s*$key\\s*=\\s*[\"']([^\"']*)[\"']").find(toml)?.groupValues?.get(1)
            // displayName can itself contain quotes, so prefer the double-quoted form
            .let { Regex("(?m)^\\s*$key\\s*=\\s*\"([^\"]*)\"").find(toml)?.groupValues?.get(1) ?: it }

    private fun jsonString(json: String, key: String) =
        Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"").find(json)?.groupValues?.get(1)
}
