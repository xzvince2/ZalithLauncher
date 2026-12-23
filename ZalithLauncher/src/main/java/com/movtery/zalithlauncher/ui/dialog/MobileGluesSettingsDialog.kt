package com.movtery.zalithlauncher.ui.dialog

import android.app.Activity
import android.app.AlertDialog
import android.os.Environment
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.utils.StoragePermissionsUtils
import org.json.JSONObject
import java.io.File

/**
 * Edits MobileGlues' config.json, the same file its plugin app writes
 */
object MobileGluesSettingsDialog {
    private class Option(val key: String, val title: String, val values: List<Int>, val labels: List<String>, val default: Int) {
        constructor(key: String, title: String, labels: List<String>, default: Int = 0) :
                this(key, title, labels.indices.toList(), labels, default)
    }

    private val onOff = listOf("Off", "On")

    private val options = listOf(
        Option("enableANGLE", "ANGLE", listOf("Prefer off", "Prefer on", "Force off", "Force on")),
        Option("enableNoError", "Ignore GL errors", listOf("Auto", "Off", "Level 1", "Level 2")),
        Option("enableExtComputeShader", "Compute shader extension", onOff),
        Option("enableExtTimerQuery", "Timer query extension", onOff, 1),
        Option("enableExtDirectStateAccess", "Direct state access extension", onOff),
        Option("maxGlslCacheSize", "Shader cache", listOf(0, 32, 64, 128, 256), listOf("Off", "32 MB", "64 MB", "128 MB", "256 MB"), 32),
        Option("angleDepthClearFixMode", "ANGLE depth clear fix", listOf("Off", "Mode 1", "Mode 2")),
        Option(
            "customGLVersion", "OpenGL version",
            listOf(0, 32, 33, 40, 41, 42, 43, 44, 45, 46),
            listOf("Default", "3.2", "3.3", "4.0", "4.1", "4.2", "4.3", "4.4", "4.5", "4.6"), 0
        ),
        Option("fsr1Setting", "FSR1 upscaling", listOf("Off", "Ultra quality", "Quality", "Balanced", "Performance"))
    )

    fun show(activity: Activity) {
        //The config lives in shared storage
        StoragePermissionsUtils.checkPermissions(activity)
        if (!StoragePermissionsUtils.checkPermissions()) {
            StoragePermissionsUtils.checkPermissions(activity = activity, title = R.string.generic_warning, permissionGranted = null)
            return
        }

        val file = File(Environment.getExternalStorageDirectory(), "MG/config.json")
        //Keys this dialog doesn't know about are kept as they are
        val config = runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }

        val padding = (16 * activity.resources.displayMetrics.density).toInt()
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, padding / 2)
        }
        val spinners = options.map { option ->
            layout.addView(TextView(activity).apply { text = option.title })
            val spinner = Spinner(activity).apply {
                adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, option.labels)
                val index = option.values.indexOf(config.optInt(option.key, option.default))
                setSelection(if (index >= 0) index else option.values.indexOf(option.default))
            }
            layout.addView(spinner)
            spinner
        }

        AlertDialog.Builder(activity)
            .setTitle(R.string.setting_mobileglues_title)
            .setView(ScrollView(activity).apply { addView(layout) })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                options.forEachIndexed { i, option ->
                    config.put(option.key, option.values[spinners[i].selectedItemPosition])
                }
                runCatching {
                    file.parentFile?.mkdirs()
                    file.writeText(config.toString(2))
                }.onFailure { e -> Toast.makeText(activity, e.toString(), Toast.LENGTH_LONG).show() }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
