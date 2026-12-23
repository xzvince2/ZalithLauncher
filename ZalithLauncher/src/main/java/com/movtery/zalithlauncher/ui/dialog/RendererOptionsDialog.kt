package com.movtery.zalithlauncher.ui.dialog

import android.app.Activity
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import com.movtery.zalithlauncher.databinding.DialogRendererOptionsBinding
import com.movtery.zalithlauncher.plugins.renderer.ApkRendererPlugin
import com.movtery.zalithlauncher.plugins.renderer.RendererOption
import com.movtery.zalithlauncher.plugins.renderer.RendererOptionStore
import org.json.JSONObject

/**
 * Settings a renderer plugin declares for itself
 */
class RendererOptionsDialog(
    private val activity: Activity,
    private val plugin: ApkRendererPlugin
) : FullScreenDialog(activity) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = DialogRendererOptionsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val config = RendererOptionStore.load(plugin.packageName)
        val layout = binding.contentView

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

        binding.closeButton.setOnClickListener { dismiss() }
        binding.confirmButton.setOnClickListener {
            writers.forEach { it() }
            RendererOptionStore.save(plugin.packageName, config)
            dismiss()
        }
        binding.resetButton.setOnClickListener {
            RendererOptionStore.save(plugin.packageName, JSONObject())
            dismiss()
        }
    }
}
