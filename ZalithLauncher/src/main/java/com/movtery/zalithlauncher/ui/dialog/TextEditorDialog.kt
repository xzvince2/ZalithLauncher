package com.movtery.zalithlauncher.ui.dialog

import com.movtery.zalithlauncher.setting.AllSettings
import android.graphics.Color
import android.app.Dialog
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import io.github.rosemoe.sora.event.PublishSearchResultEvent
import io.github.rosemoe.sora.widget.EditorSearcher
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import io.github.rosemoe.sora.widget.schemes.SchemeDarcula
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
    private lateinit var root: LinearLayout
    private lateinit var toolbar: LinearLayout
    private lateinit var searchBar: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var matches: TextView
    private lateinit var fileName: TextView
    private lateinit var themeButton: Button
    private val preferences = context.getSharedPreferences("text_editor", Context.MODE_PRIVATE)
    private var dark = true
    private var query = ""
    private var jumpPending = false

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
        val extension = file.extension.lowercase()
        // Logs and plain text would only be coloured at random
        if (extension != "txt" && extension != "log") editor.setEditorLanguage(ConfigLanguage(extension))
        editor.setText(savedText)

        fileName = TextView(context).apply {
            text = file.name
            setSingleLine()
            setPadding(24, 0, 24, 0)
        }
        toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(fileName, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addButton(R.string.file_editor_search) { toggleSearch() }
            addButton(R.string.file_editor_go_to_line) { goToLine() }
            themeButton = addButton(R.string.file_editor_light) { applyTheme(!dark) }
            addButton(R.string.file_editor_undo) { editor.undo() }
            addButton(R.string.file_editor_redo) { editor.redo() }
            addButton(R.string.file_editor_save) { save() }
            addButton(R.string.generic_close) { close() }
        }

        searchInput = EditText(context).apply {
            setHint(R.string.file_editor_search)
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setOnEditorActionListener { _, _, _ -> find(true); true }
        }
        matches = TextView(context).apply { setPadding(16, 0, 16, 0) }
        searchBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            addView(searchInput, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(matches)
            addButton(R.string.file_editor_previous) { find(false) }
            addButton(R.string.file_editor_next) { find(true) }
            addButton(R.string.generic_close) { toggleSearch() }
        }
        // Results arrive a moment after searching
        editor.subscribeEvent(PublishSearchResultEvent::class.java) { _, _ ->
            editor.post {
                if (query.isEmpty()) return@post
                matches.text = editor.searcher.matchedPositionCount.toString()
                if (jumpPending && editor.searcher.matchedPositionCount > 0) {
                    jumpPending = false
                    editor.searcher.gotoNext()
                }
            }
        }

        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(toolbar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(searchBar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(editor, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        setContentView(root)
        applyTheme(preferences.getBoolean(KEY_DARK, true))

        window?.apply {
            setLayout(MATCH_PARENT, MATCH_PARENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        setCancelable(false)
        setOnDismissListener { editor.release() }
    }

    private fun LinearLayout.addButton(textId: Int, onClick: () -> Unit): Button {
        val button = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            setText(textId)
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            setPadding(20, 0, 20, 0)
            setOnClickListener { onClick() }
        }
        addView(button, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        return button
    }

    private fun applyTheme(useDark: Boolean) {
        val amoled = AllSettings.launcherTheme.getValue() == "amoled"
        dark = useDark
        preferences.edit().putBoolean(KEY_DARK, useDark).apply()

        editor.colorScheme = (if (useDark) SchemeDarcula() else EditorColorScheme()).apply {
            setColor(EditorColorScheme.ATTRIBUTE_NAME, color(useDark, 0xff9cdcfe, 0xff0451a5))
            setColor(EditorColorScheme.FUNCTION_NAME, color(useDark, 0xffffc66d, 0xff795e26))
            setColor(EditorColorScheme.LITERAL, color(useDark, 0xff6aab73, 0xffa31515))
            setColor(EditorColorScheme.KEYWORD, color(useDark, 0xffcc7832, 0xff0000ff))
            setColor(EditorColorScheme.COMMENT, color(useDark, 0xff808080, 0xff008000))
            setColor(EditorColorScheme.OPERATOR, color(useDark, 0xffd4d4d4, 0xff222222))
            if (useDark && amoled) {
                setColor(EditorColorScheme.WHOLE_BACKGROUND, Color.BLACK)
                setColor(EditorColorScheme.LINE_NUMBER_BACKGROUND, Color.BLACK)
                setColor(EditorColorScheme.CURRENT_LINE, 0xff161616.toInt())
            }
        }

        val background = color(useDark, if (amoled) 0xff000000 else 0xff1e1e1e, 0xfff3f3f3)
        val foreground = color(useDark, 0xffffffff, 0xff000000)
        root.setBackgroundColor(background)
        listOf(toolbar, searchBar).forEach { bar ->
            for (index in 0 until bar.childCount) {
                (bar.getChildAt(index) as? TextView)?.setTextColor(foreground)
            }
        }
        searchInput.setHintTextColor(color(useDark, 0xff909090, 0xff707070))
        themeButton.setText(if (useDark) R.string.file_editor_light else R.string.file_editor_dark)
    }

    private fun color(dark: Boolean, darkColor: Long, lightColor: Long) =
        (if (dark) darkColor else lightColor).toInt()

    private fun toggleSearch() {
        if (searchBar.visibility == View.VISIBLE) {
            searchBar.visibility = View.GONE
            query = ""
            editor.searcher.stopSearch()
        } else {
            searchBar.visibility = View.VISIBLE
            searchInput.requestFocus()
        }
    }

    private fun find(forward: Boolean) {
        val wanted = searchInput.text.toString()
        if (wanted.isEmpty()) return
        if (wanted != query) {
            query = wanted
            jumpPending = true
            matches.text = ""
            editor.searcher.search(wanted, EditorSearcher.SearchOptions(true, false))
            return
        }
        runCatching {
            if (forward) editor.searcher.gotoNext() else editor.searcher.gotoPrevious()
        }
    }

    private fun goToLine() {
        val lines = editor.text.lineCount
        EditTextDialog.Builder(context)
            .setTitle(R.string.file_editor_go_to_line)
            .setHintText("1 - $lines")
            .setInputType(InputType.TYPE_CLASS_NUMBER)
            .setConfirmListener { input, _ ->
                val line = input.text.toString().toIntOrNull()
                if (line != null) editor.jumpToLine(line.coerceIn(1, lines) - 1)
                line != null
            }
            .showDialog()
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
        TipDialog.Builder(context)
            .setTitle(R.string.generic_close)
            .setMessage(R.string.file_editor_discard)
            .setConfirmClickListener { dismiss() }
            .showDialog()
    }

    companion object {
        private const val KEY_DARK = "dark"
        private const val MAX_SIZE = 2L * 1024 * 1024
        private val EXTENSIONS = setOf("json", "json5", "toml", "mcmeta", "txt", "cfg", "conf", "properties", "yml", "yaml", "ini", "log")

        fun canEdit(file: File) = file.isFile && file.extension.lowercase() in EXTENSIONS && file.length() <= MAX_SIZE
    }
}
