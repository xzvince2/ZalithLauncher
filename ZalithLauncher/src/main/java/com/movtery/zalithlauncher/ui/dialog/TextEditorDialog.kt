package com.movtery.zalithlauncher.ui.dialog

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.movtery.zalithlauncher.R
import io.github.rosemoe.sora.widget.CodeEditor
import java.io.File

/**
 * Editor for config files, backed by sora-editor
 */
class TextEditorDialog(context: Context, private val file: File) : Dialog(context, R.style.CustomDialogStyle) {
    private lateinit var editor: CodeEditor
    private var savedText = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        savedText = runCatching { file.readText() }.getOrElse { e ->
            Toast.makeText(context, e.toString(), Toast.LENGTH_LONG).show()
            dismiss()
            return
        }

        editor = CodeEditor(context).apply {
            typefaceText = Typeface.MONOSPACE
            setTextSize(14f)
        }
        editor.setText(savedText)

        val toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = file.name
                setTextColor(Color.WHITE)
                setSingleLine()
                setPadding(24, 0, 24, 0)
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addButton(R.string.file_editor_undo) { editor.undo() }
            addButton(R.string.file_editor_redo) { editor.redo() }
            addButton(R.string.file_editor_save) { save() }
            addButton(R.string.generic_close) { close() }
        }

        setContentView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(30, 30, 30))
            addView(toolbar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(editor, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })

        window?.apply {
            setLayout(MATCH_PARENT, MATCH_PARENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        setCancelable(false)
        setOnDismissListener { editor.release() }
    }

    private fun LinearLayout.addButton(textId: Int, onClick: () -> Unit) {
        addView(Button(context).apply {
            setText(textId)
            isAllCaps = false
            setOnClickListener { onClick() }
        })
    }

    private fun save() {
        val text = editor.text.toString()
        runCatching { file.writeText(text) }
            .onSuccess {
                savedText = text
                Toast.makeText(context, R.string.file_editor_saved, Toast.LENGTH_SHORT).show()
            }
            .onFailure { e -> Toast.makeText(context, e.toString(), Toast.LENGTH_LONG).show() }
    }

    private fun close() {
        if (editor.text.toString() == savedText) {
            dismiss()
            return
        }
        AlertDialog.Builder(context)
            .setMessage(R.string.file_editor_discard)
            .setPositiveButton(android.R.string.ok) { _, _ -> dismiss() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    companion object {
        private const val MAX_SIZE = 2L * 1024 * 1024
        private val EXTENSIONS = setOf("json", "json5", "toml", "mcmeta", "txt", "cfg", "conf", "properties", "yml", "yaml", "ini", "log")

        fun canEdit(file: File) = file.isFile && file.extension.lowercase() in EXTENSIONS && file.length() <= MAX_SIZE
    }
}
