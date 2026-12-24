package com.movtery.zalithlauncher.ui.dialog

import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.analysis.AnalyzeManager
import io.github.rosemoe.sora.lang.analysis.SimpleAnalyzeManager
import io.github.rosemoe.sora.lang.styling.MappedSpans
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.lang.styling.TextStyle
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme

/**
 * A small highlighter for config files (JSON, JSON5, TOML, properties, YAML):
 * comments, strings, keys, numbers, constants and sections
 */
class ConfigLanguage(extension: String) : EmptyLanguage() {
    private val slashComments = extension in setOf("json", "json5", "mcmeta", "conf")
    private val hashComments = extension in setOf("toml", "properties", "cfg", "conf", "yml", "yaml", "ini")

    private val analyzer = object : SimpleAnalyzeManager<Any>() {
        override fun analyze(text: StringBuilder, delegate: Delegate<Any>): Styles = highlight(text) { delegate.isCancelled }
    }

    override fun getAnalyzeManager(): AnalyzeManager = analyzer

    private fun highlight(text: CharSequence, cancelled: () -> Boolean): Styles {
        val spans = MappedSpans.Builder()
        val normal = TextStyle.makeStyle(EditorColorScheme.TEXT_NORMAL)
        var line = 0
        var lineStart = 0
        var i = 0
        spans.addIfNeeded(0, 0, normal)

        fun style(start: Int, end: Int, color: Int) {
            spans.addIfNeeded(line, start - lineStart, TextStyle.makeStyle(color))
            var index = start
            // A token over several lines keeps its color on each of them
            while (index < end) {
                if (text[index] == '\n') {
                    line++
                    lineStart = index + 1
                }
                index++
            }
            spans.addIfNeeded(line, end - lineStart, normal)
        }

        fun endOfLine(from: Int): Int {
            var index = from
            while (index < text.length && text[index] != '\n') index++
            return index
        }

        fun after(from: Int, value: String): Int {
            val found = text.indexOf(value, from)
            return if (found < 0) text.length else found + value.length
        }

        /** Whether what ends here is a key, followed by ':' or '=' */
        fun isKey(end: Int): Boolean {
            var index = end
            while (index < text.length && (text[index] == ' ' || text[index] == '\t')) index++
            return index < text.length && (text[index] == ':' || text[index] == '=')
        }

        fun startsLine(index: Int) = text.substring(lineStart, index).isBlank()

        while (i < text.length && !cancelled()) {
            val c = text[i]
            val next = if (i + 1 < text.length) text[i + 1] else ' '
            val end: Int
            when {
                c == '\n' -> {
                    line++
                    lineStart = i + 1
                    i++
                    continue
                }
                slashComments && c == '/' && next == '/' -> {
                    end = endOfLine(i)
                    style(i, end, EditorColorScheme.COMMENT)
                }
                slashComments && c == '/' && next == '*' -> {
                    end = after(i + 2, "*/")
                    style(i, end, EditorColorScheme.COMMENT)
                }
                hashComments && (c == '#' || (c == ';' && startsLine(i))) -> {
                    end = endOfLine(i)
                    style(i, end, EditorColorScheme.COMMENT)
                }
                hashComments && c == '[' && startsLine(i) -> {
                    end = endOfLine(i)
                    style(i, end, EditorColorScheme.FUNCTION_NAME)
                }
                c == '"' || c == '\'' -> {
                    val triple = "$c$c$c"
                    end = if (text.startsWith(triple, i)) after(i + 3, triple) else {
                        var index = i + 1
                        while (index < text.length && text[index] != c && text[index] != '\n') {
                            if (text[index] == '\\' && index + 1 < text.length && text[index + 1] != '\n') index++
                            index++
                        }
                        if (index < text.length && text[index] == c) index + 1 else index
                    }
                    style(i, end, if (isKey(end)) EditorColorScheme.ATTRIBUTE_NAME else EditorColorScheme.LITERAL)
                }
                c.isLetterOrDigit() || c == '_' || (c == '-' && next.isDigit()) -> {
                    var index = i + 1
                    while (index < text.length && (text[index].isLetterOrDigit() || text[index] in "_.-+")) index++
                    end = index
                    val word = text.substring(i, end)
                    when {
                        isKey(end) -> style(i, end, EditorColorScheme.ATTRIBUTE_NAME)
                        word == "true" || word == "false" || word == "null" ->
                            style(i, end, EditorColorScheme.KEYWORD)
                        c.isDigit() || c == '-' -> style(i, end, EditorColorScheme.KEYWORD)
                    }
                }
                c in "{}[],:=" -> {
                    end = i + 1
                    style(i, end, EditorColorScheme.OPERATOR)
                }
                else -> end = i + 1
            }
            i = end
        }

        spans.determine(line)
        spans.addNormalIfNull()
        return Styles(spans.build())
    }
}
