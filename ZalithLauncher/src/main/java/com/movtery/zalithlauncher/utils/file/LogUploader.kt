package com.movtery.zalithlauncher.utils.file

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.feature.log.Logging
import com.movtery.zalithlauncher.task.Task
import com.movtery.zalithlauncher.task.TaskExecutors
import com.movtery.zalithlauncher.utils.path.PathManager
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Uploads the latest game log to mclo.gs and copies the link
 */
object LogUploader {
    //mclo.gs limits, the end of a log is the useful part
    private const val MAX_LINES = 25000
    private const val MAX_CHARS = 5 * 1024 * 1024
    private val TOKEN = Regex("(--accessToken[\\s,=]+|accessToken[\"']?\\s*[:=]\\s*[\"']?|token:)[A-Za-z0-9._\\-]{16,}")

    @JvmStatic
    fun upload(context: Context) {
        Task.runTask {
            val log = File(PathManager.DIR_GAME_HOME, "latestlog.txt")
                .takeIf { it.isFile }
                ?: File(PathManager.DIR_LAUNCHER_LOG, "latestcrash.txt")
            val text = log.readText().takeLast(MAX_CHARS)
                .lines().takeLast(MAX_LINES).joinToString("\n")
                .replace(TOKEN) { "${it.groupValues[1]}<removed>" }
            post(text)
        }.ended(TaskExecutors.getAndroidUI()) { url ->
            if (url != null) {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("mclo.gs", url))
                Toast.makeText(context, context.getString(R.string.logs_uploaded, url), Toast.LENGTH_LONG).show()
            }
        }.onThrowable { e ->
            Logging.e("LogUploader", "Failed to upload the log", e)
            TaskExecutors.runInUIThread {
                Toast.makeText(context, context.getString(R.string.logs_upload_failed, e.message), Toast.LENGTH_LONG).show()
            }
        }.execute()
    }

    private fun post(content: String): String {
        val connection = URL("https://api.mclo.gs/1/log").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            connection.outputStream.use { it.write("content=${URLEncoder.encode(content, "UTF-8")}".toByteArray()) }
            val response = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            if (!response.optBoolean("success")) error(response.optString("error"))
            return response.getString("url")
        } finally {
            connection.disconnect()
        }
    }
}
