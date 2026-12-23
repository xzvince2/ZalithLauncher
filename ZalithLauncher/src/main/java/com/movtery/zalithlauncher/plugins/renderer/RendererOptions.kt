package com.movtery.zalithlauncher.plugins.renderer

import android.content.Context
import android.content.pm.ApplicationInfo
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.movtery.zalithlauncher.feature.log.Logging
import com.movtery.zalithlauncher.utils.path.PathManager
import org.json.JSONObject
import java.io.File

/**
 * One user adjustable environment variable of a "v2" renderer plugin
 */
class RendererOption(
    val type: Type,
    val key: String,
    val title: String,
    /** Choices of a SELECT option, the first one is the default */
    val choices: List<String>,
    /** The value set by a TOGGLE option, or the default of a TEXT option */
    val value: String,
    /** Whether the variable is applied by default, null when it can't be turned off */
    val enabled: Boolean?
) {
    enum class Type { TOGGLE, SELECT, TEXT }
}

class RendererV2Config(
    val displayName: String,
    val rendererId: String,
    val glName: String,
    val eglName: String,
    val dlopen: List<String>,
    val env: Map<String, String>,
    val options: List<RendererOption>
) {
    companion object {
        private const val NATIVE_PREFIX = "**|"

        /** Reads the "fclPlugin_V2" description of a renderer plugin, null if it has none */
        fun read(context: Context, info: ApplicationInfo): RendererV2Config? {
            val metaData = info.metaData ?: return null
            val configId = metaData.getInt("fclPlugin_V2", 0).takeIf { it != 0 } ?: return null
            return runCatching {
                val resources = context.packageManager.getResourcesForApplication(info)
                val json = JsonParser.parseString(resources.getString(configId)).asJsonObject

                fun nativePath(path: String) =
                    if (path.startsWith(NATIVE_PREFIX)) "${info.nativeLibraryDir}/${path.removePrefix(NATIVE_PREFIX)}"
                    else path

                fun JsonObject.string(name: String): String? =
                    get(name)?.takeUnless { it.isJsonNull }?.asString

                fun title(entry: JsonObject, fallback: String): String {
                    val name = entry.get("title")?.takeUnless { it.isJsonNull }?.asJsonObject?.string("key")
                    val id = name?.let { metaData.getInt(it, 0) } ?: 0
                    return if (id != 0) resources.getString(id) else fallback
                }

                val env = mutableMapOf<String, String>()
                val options = mutableListOf<RendererOption>()
                json.getAsJsonArray("env").map { it.asJsonObject }.forEach { entry ->
                    val key = entry.string("key") ?: return@forEach
                    when (entry.string("type")?.substringAfterLast('.')) {
                        "NormalEnv" -> env[key] = nativePath(entry.string("value").orEmpty())
                        "ToggleableEnv" -> options.add(RendererOption(
                            RendererOption.Type.TOGGLE, key, title(entry, key), emptyList(),
                            nativePath(entry.string("value").orEmpty()),
                            entry.get("toggle")?.asBoolean ?: true
                        ))
                        "SelectableEnv" -> {
                            val items = entry.getAsJsonObject("items")
                            val choices = listOf(items.string("defaultValue").orEmpty()) +
                                    items.getAsJsonArray("values").map { it.asString }
                            val check = entry.get("check")
                            options.add(RendererOption(
                                RendererOption.Type.SELECT, key, title(entry, key), choices.distinct(), "",
                                if (check == null) true else if (check.isJsonNull) null else check.asBoolean
                            ))
                        }
                        "CustomizableEnv" -> options.add(RendererOption(
                            RendererOption.Type.TEXT, key, title(entry, key), emptyList(),
                            entry.string("defaultValue").orEmpty(), null
                        ))
                    }
                }

                //The launcher looks libraries up inside the plugin's library directory
                fun libraryName(path: String) = path.removePrefix(NATIVE_PREFIX).removePrefix("${info.nativeLibraryDir}/")

                RendererV2Config(
                    displayName = json.string("displayName") ?: info.packageName,
                    rendererId = json.string("rendererId")!!,
                    glName = libraryName(json.string("rendererGLPath")!!),
                    eglName = nativePath(json.string("rendererEGLPath")!!),
                    dlopen = json.getAsJsonArray("dlopenLibPaths")?.map { libraryName(it.asString) } ?: emptyList(),
                    env = env,
                    options = options
                )
            }.onFailure { e ->
                Logging.e("RendererV2", "Failed to read the config of ${info.packageName}", e)
            }.getOrNull()
        }
    }
}

/** The user's choices, stored per plugin package */
object RendererOptionStore {
    private fun file(packageName: String) = File(PathManager.DIR_FILE, "renderer_options/$packageName.json")

    fun load(packageName: String): JSONObject =
        runCatching { JSONObject(file(packageName).readText()) }.getOrElse { JSONObject() }

    fun save(packageName: String, config: JSONObject) {
        file(packageName).apply {
            parentFile?.mkdirs()
            writeText(config.toString())
        }
    }

    /** The environment variables to apply at launch */
    @JvmStatic
    fun environment(plugin: ApkRendererPlugin): Map<String, String> {
        val config = load(plugin.packageName)
        return buildMap {
            plugin.options.forEach { option ->
                val saved = config.optJSONObject(option.key)
                val enabled = saved?.optBoolean("enabled", option.enabled ?: true) ?: option.enabled ?: true
                when (option.type) {
                    RendererOption.Type.TOGGLE -> if (enabled) put(option.key, option.value)
                    RendererOption.Type.SELECT -> if (enabled) {
                        val value = saved?.optString("value")?.takeIf { it in option.choices }
                        put(option.key, value ?: option.choices.first())
                    }
                    RendererOption.Type.TEXT -> {
                        val value = if (saved?.has("value") == true) saved.optString("value") else option.value
                        if (value.isNotEmpty()) put(option.key, value)
                    }
                }
            }
        }
    }
}
