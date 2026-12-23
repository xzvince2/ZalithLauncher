package com.movtery.zalithlauncher.ui.dialog

import android.app.Activity
import android.app.AlertDialog
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.plugins.renderer.ApkRendererPlugin
import com.movtery.zalithlauncher.plugins.renderer.RendererOption
import com.movtery.zalithlauncher.plugins.renderer.RendererOptionStore
import org.json.JSONObject

/**
 * Settings a renderer plugin declares for itself
 */
object RendererOptionsDialog {
    fun show(activity: Activity, plugin: ApkRendererPlugin) {
        val config = RendererOptionStore.load(plugin.packageName)
        val padding = (16 * activity.resources.displayMetrics.density).toInt()
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, padding / 2)
        }

        //Each entry writes its current state into the config when confirmed
        val writers = plugin.options.map { option ->
            val saved = config.optJSONObject(option.key)
            val checkBox = option.enabled?.let { default ->
                CheckBox(activity).apply {
                    text = option.title
                    isChecked = saved?.optBoolean("enabled", default) ?: default
                    layout.addView(this)
                }
            }
            if (checkBox == null) layout.addView(TextView(activity).apply { text = option.title })

            val value: (() -> String)? = when (option.type) {
                RendererOption.Type.TOGGLE -> null
                RendererOption.Type.SELECT -> {
                    val spinner = Spinner(activity).apply {
                        adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, option.choices)
                        setSelection(option.choices.indexOf(saved?.optString("value")).coerceAtLeast(0))
                    }
                    layout.addView(spinner)
                    ({ option.choices[spinner.selectedItemPosition] })
                }
                RendererOption.Type.TEXT -> {
                    val editText = EditText(activity).apply {
                        setSingleLine()
                        setText(if (saved?.has("value") == true) saved.optString("value") else option.value)
                    }
                    layout.addView(editText)
                    ({ editText.text.toString().trim() })
                }
            }

            val writer: () -> Unit = {
                val entry = JSONObject()
                checkBox?.let { entry.put("enabled", it.isChecked) }
                value?.let { entry.put("value", it()) }
                config.put(option.key, entry)
            }
            writer
        }

        AlertDialog.Builder(activity)
            .setTitle(R.string.setting_renderer_options_title)
            .setView(ScrollView(activity).apply { addView(layout) })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                writers.forEach { it() }
                RendererOptionStore.save(plugin.packageName, config)
            }
            .setNeutralButton(R.string.generic_reset) { _, _ ->
                RendererOptionStore.save(plugin.packageName, JSONObject())
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
