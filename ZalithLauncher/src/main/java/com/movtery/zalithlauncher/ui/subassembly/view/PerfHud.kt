package com.movtery.zalithlauncher.ui.subassembly.view

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.BatteryManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.SeekBar
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.renderer.Renderers
import com.movtery.zalithlauncher.setting.AllSettings
import com.movtery.zalithlauncher.utils.platform.MemoryUtils
import org.lwjgl.glfw.CallbackBridge
import java.io.File
import kotlin.math.abs

/**
 * A one line performance bar over the game, every item can be turned off.
 * Values the phone doesn't let apps read are shown as N/A or left out.
 */
class PerfHud(private val activity: Activity) {
    private enum class Item(val title: Int, val color: String) {
        RENDERER(R.string.perf_hud_renderer, "#FFD54F"),
        GPU_NAME(R.string.perf_hud_gpu_name, "#90CAF9"),
        GPU(R.string.perf_hud_gpu, "#E040FB"),
        CPU(R.string.perf_hud_cpu, "#4DD0E1"),
        CPU_TEMP(R.string.perf_hud_cpu_temp, "#4DD0E1"),
        RAM(R.string.perf_hud_ram, "#A5D6A7"),
        POWER(R.string.perf_hud_power, "#FFAB66"),
        BATTERY_TEMP(R.string.perf_hud_battery_temp, "#EF5350"),
        FPS(R.string.perf_hud_fps, "#76FF03")
    }

    private var view: TextView? = null
    private var thread: HandlerThread? = null
    private var lastCpuTime = 0L
    private var lastTime = 0L

    private val gpuName: String by lazy { readGpuName() ?: "GPU" }
    private val cpuSensor: File? by lazy { findCpuSensor() }

    fun refresh() {
        if (AllSettings.perfHud.getValue()) start() else stop()
    }

    private fun start() {
        if (thread != null) return
        val text = view ?: TextView(activity).apply {
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(Color.WHITE)
            setBackgroundColor(backgroundFor(AllSettings.perfHudOpacity.getValue()))
            val pad = (6 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 3, pad, pad / 3)
            activity.addContentView(this, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ))
            makeDraggable(this)
            view = this
        }
        text.visibility = View.VISIBLE

        val worker = HandlerThread("PerfHud").apply { start() }
        thread = worker
        lastCpuTime = Process.getElapsedCpuTime()
        lastTime = SystemClock.elapsedRealtime()
        val handler = Handler(worker.looper)
        handler.post(object : Runnable {
            override fun run() {
                val line = runCatching { buildLine() }.getOrNull()
                activity.runOnUiThread { line?.let { text.text = it } }
                handler.postDelayed(this, AllSettings.gameMenuInfoRefreshRate.getValue().toLong())
            }
        })
    }

    fun stop() {
        thread?.quit()
        thread = null
        view?.visibility = View.GONE
    }

    private fun backgroundFor(opacity: Int) = Color.argb(opacity * 255 / 100, 0, 0, 0)

    fun bindOpacity(seekBar: SeekBar, label: TextView) {
        seekBar.max = 100
        seekBar.progress = AllSettings.perfHudOpacity.getValue()
        label.text = activity.getString(R.string.perf_hud_opacity, seekBar.progress)
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                label.text = activity.getString(R.string.perf_hud_opacity, progress)
                view?.setBackgroundColor(backgroundFor(progress))
            }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {
                AllSettings.perfHudOpacity.put(bar.progress).save()
            }
        })
    }

    private fun freeWidth(bar: View) = ((bar.parent as View).width - bar.width).coerceAtLeast(0).toFloat()

    private fun freeHeight(bar: View) = ((bar.parent as View).height - bar.height).coerceAtLeast(0).toFloat()

    private fun place(bar: View) {
        bar.x = AllSettings.perfHudX.getValue().coerceIn(0f, 1f) * freeWidth(bar)
        bar.y = AllSettings.perfHudY.getValue().coerceIn(0f, 1f) * freeHeight(bar)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeDraggable(bar: View) {
        var dragging = false
        var offsetX = 0f
        var offsetY = 0f
        //The text changes width as the values change
        bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (!dragging) place(bar) }
        bar.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    bar.animate().cancel()
                    dragging = true
                    offsetX = bar.x - event.rawX
                    offsetY = bar.y - event.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    bar.x = event.rawX + offsetX
                    bar.y = event.rawY + offsetY
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    //Snap back inside if it was dragged past an edge
                    val x = bar.x.coerceIn(0f, freeWidth(bar))
                    val y = bar.y.coerceIn(0f, freeHeight(bar))
                    AllSettings.perfHudX.put(if (freeWidth(bar) > 0) x / freeWidth(bar) else 0f).save()
                    AllSettings.perfHudY.put(if (freeHeight(bar) > 0) y / freeHeight(bar) else 0f).save()
                    bar.animate().x(x).y(y).setDuration(200).withEndAction { dragging = false }.start()
                }
            }
            true
        }
    }

    fun chooseItems() {
        val items = Item.values()
        val hidden = hiddenItems()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.perf_hud_items)
            .setMultiChoiceItems(
                items.map { activity.getString(it.title) }.toTypedArray(),
                BooleanArray(items.size) { items[it].name !in hidden }
            ) { _, index, checked ->
                val set = hiddenItems().toMutableSet()
                if (checked) set.remove(items[index].name) else set.add(items[index].name)
                AllSettings.perfHudHidden.put(set.joinToString(",")).save()
            }
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun hiddenItems(): Set<String> =
        AllSettings.perfHudHidden.getValue().split(',').filter { it.isNotEmpty() }.toSet()

    private fun buildLine(): CharSequence {
        val hidden = hiddenItems()
        val battery = activity.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val line = SpannableStringBuilder()

        fun add(item: Item, label: String, value: String?) {
            if (item.name in hidden || value == null) return
            if (line.isNotEmpty()) line.append(" | ")
            val start = line.length
            line.append(label)
            line.setSpan(ForegroundColorSpan(Color.parseColor(item.color)), start, line.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (value.isNotEmpty()) line.append(" ").append(value)
        }

        add(Item.RENDERER, runCatching { Renderers.getCurrentRenderer().getRendererName() }.getOrDefault("?"), "")
        if (Item.GPU_NAME.name !in hidden) add(Item.GPU_NAME, gpuName, "")
        add(Item.GPU, "GPU", readGpuLoad()?.let { "$it%" } ?: "N/A")
        add(Item.CPU, "CPU", "${readCpuUsage()}%")
        //Joined to the CPU usage when both are shown
        val cpuTemp = cpuSensor?.let { readTemperature(it) }?.let { "$it°C" }
        if (Item.CPU.name in hidden) add(Item.CPU_TEMP, "CPU", cpuTemp)
        else if (Item.CPU_TEMP.name !in hidden && cpuTemp != null) line.append(" ").append(cpuTemp)

        val total = MemoryUtils.getTotalDeviceMemory(activity)
        add(Item.RAM, "RAM", if (total > 0) "${MemoryUtils.getUsedDeviceMemory(activity) * 100 / total}%" else null)
        add(Item.POWER, "PWR", readPower(battery))
        val batteryTemp = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        add(Item.BATTERY_TEMP, "BAT", if (batteryTemp > 0) "${batteryTemp / 10}°C" else null)
        add(Item.FPS, "FPS", CallbackBridge.getCurrentFps().toString())
        return line
    }

    /** How much of all cores the game uses. Android doesn't let apps read the whole system's usage */
    private fun readCpuUsage(): Long {
        val cpuTime = Process.getElapsedCpuTime()
        val time = SystemClock.elapsedRealtime()
        val cores = Runtime.getRuntime().availableProcessors()
        val usage = (cpuTime - lastCpuTime) * 100 / ((time - lastTime).coerceAtLeast(1) * cores)
        lastCpuTime = cpuTime
        lastTime = time
        return usage.coerceIn(0, 100)
    }

    private fun readFile(path: String): String? = runCatching { File(path).readText().trim() }.getOrNull()

    private fun readGpuLoad(): Int? = listOf(
        "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage", //Adreno
        "/sys/class/misc/mali0/device/utilization",     //Mali
        "/sys/kernel/ged/hal/gpu_utilization"           //MediaTek
    ).firstNotNullOfOrNull { path ->
        readFile(path)?.takeWhile { it.isDigit() }?.toIntOrNull()?.takeIf { it in 0..100 }
    }

    private fun findCpuSensor(): File? = File("/sys/class/thermal").listFiles()?.firstOrNull { zone ->
        readFile("${zone.path}/type")?.contains("cpu", true) == true && readTemperature(File(zone, "temp")) != null
    }?.let { File(it, "temp") }

    private fun readTemperature(file: File): Int? {
        val raw = readFile(file.path)?.toIntOrNull() ?: return null
        return (if (raw > 1000) raw / 1000 else raw).takeIf { it in 1..150 }
    }

    private fun readPower(battery: Intent?): String? {
        val manager = activity.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        var current = abs(manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW).toLong())
        val voltage = battery?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        if (current == 0L || current >= Int.MAX_VALUE || voltage <= 0) return null
        //Should be microamperes, but some phones report milliamperes
        if (current < 20000) current *= 1000
        return String.format("%.1fW", current / 1_000_000.0 * voltage / 1000.0)
    }

    /** The phone's GPU, asked from a small offscreen context of our own */
    private fun readGpuName(): String? = runCatching {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return@runCatching null
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        EGL14.eglChooseConfig(display, intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE
        ), 0, configs, 0, 1, count, 0)
        val context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        val surface = EGL14.eglCreatePbufferSurface(display, configs[0],
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(display, surface, surface, context)
        val name = GLES20.glGetString(GLES20.GL_RENDERER)
        //The display is shared with the game, so don't terminate it
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, surface)
        EGL14.eglDestroyContext(display, context)
        name
    }.getOrNull()
}
