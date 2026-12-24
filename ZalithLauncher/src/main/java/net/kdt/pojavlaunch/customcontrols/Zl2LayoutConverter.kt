package net.kdt.pojavlaunch.customcontrols

import com.movtery.zalithlauncher.ui.subassembly.customcontrols.ControlInfoData
import net.kdt.pojavlaunch.Tools
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min

/**
 * Converts a ZalithLauncher 2 layout. There are no layers here, so a button that shows a hidden
 * layer becomes a drawer, and one that only hides visible layers becomes the GUI toggle
 */
object Zl2LayoutConverter {
    @JvmStatic
    fun isZl2(json: JSONObject) = json.has("layers") && json.has("editorVersion")

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

    private class Screen(val width: Float, val height: Float)

    @JvmStatic
    fun convert(json: JSONObject): CustomControls {
        val metrics = Tools.currentDisplayMetrics
        val screen = Screen(
            max(metrics.widthPixels, metrics.heightPixels).toFloat(),
            min(metrics.widthPixels, metrics.heightPixels).toFloat()
        )
        val styles = json.optJSONArray("styles").objects().associateBy { it.optString("uuid") }
        val layers = json.getJSONArray("layers").objects()
        val hidden = layers.filter { it.optBoolean("hide") }.associateBy { it.optString("uuid") }

        val buttons = ArrayList<ControlData>()
        val drawers = ArrayList<ControlDrawerData>()
        val joysticks = ArrayList<ControlJoystickData>()

        layers.forEach { layer ->
            layer.optJSONArray("joystickButtons").objects().forEach { joysticks.add(joystick(it, screen)) }
            if (layer.optBoolean("hide")) return@forEach

            layer.optJSONArray("normalButtons").objects().forEach { button ->
                val targets = switchTargets(button)
                val opened = targets.mapNotNull { hidden[it] }
                if (opened.isEmpty()) {
                    buttons.add(button(button, styles, screen, targets.isNotEmpty()))
                } else {
                    val content = ArrayList<ControlData>()
                    opened.forEach { target ->
                        target.optJSONArray("normalButtons").objects()
                            //The drawer button closes it again, so buttons that only do that are dropped
                            .filter { switchTargets(it).isEmpty() }
                            .forEach { content.add(button(it, styles, screen, false)) }
                    }
                    drawers.add(
                        ControlDrawerData(content, button(button, styles, screen, false), ControlDrawerData.Orientation.FREE)
                    )
                }
            }
        }

        val info = ControlInfoData()
        json.optJSONObject("info")?.let {
            info.name = text(it.optJSONObject("name"))
            info.author = text(it.optJSONObject("author"))
            info.desc = text(it.optJSONObject("description"))
            info.version = it.optString("versionName", "1.0")
        }
        return CustomControls(buttons, drawers, joysticks, info).apply { version = 8 }
    }

    private fun text(value: JSONObject?) = value?.optString("default") ?: ""

    private fun switchTargets(button: JSONObject) = button.optJSONArray("clickEvents").objects()
        .filter { it.optString("type") == "switch_layer" }
        .map { it.optString("key") }

    private fun position(fraction: Int, screen: String, size: String) =
        "${fraction / 10000f} * (\${$screen} - \${$size})"

    private fun size(size: JSONObject, axis: String, screen: Screen): Float {
        val pixels = if (size.optString("type") == "percentage") {
            val reference = if (size.optString("${axis}Reference") == "screen_width") screen.width else screen.height
            size.optInt("${axis}Percentage") / 10000f * reference
        } else Tools.dpToPx(size.optDouble("${axis}Dp", 50.0).toFloat())
        return Tools.pxToDp(pixels)
    }

    private fun button(json: JSONObject, styles: Map<String, JSONObject>, screen: Screen, togglesGui: Boolean): ControlData {
        val keycodes = json.optJSONArray("clickEvents").objects()
            .mapNotNull { keycode(it.optString("key")) }
            .toMutableList()
        if (togglesGui) keycodes.add(0, ControlData.SPECIALBTN_TOGGLECTRL)

        val position = json.getJSONObject("position")
        val buttonSize = json.getJSONObject("buttonSize")
        val style = styles[json.optString("buttonStyle")]?.optJSONObject("darkStyle")
        val visibility = json.optString("visibilityType", "always")

        return ControlData(
            text(json.optJSONObject("text")),
            keycodes.take(4).toIntArray(),
            position(position.optInt("x"), "screen_width", "width"),
            position(position.optInt("y"), "screen_height", "height"),
            size(buttonSize, "width", screen),
            size(buttonSize, "height", screen),
            json.optBoolean("isToggleable"),
            style?.optDouble("alpha", 1.0)?.toFloat() ?: 1f,
            style?.optLong("backgroundColor", 0x4D000000)?.toInt() ?: 0x4D000000,
            style?.optLong("borderColor", 0xFFFFFFFF)?.toInt() ?: -1,
            style?.optDouble("borderWidth", 0.0)?.toFloat() ?: 0f,
            style?.optJSONObject("borderRadius")?.optDouble("topStart", 0.0)?.toFloat() ?: 0f,
            visibility != "in_menu",
            visibility != "in_game",
            json.optBoolean("isSwipple"),
            json.optBoolean("isPenetrable")
        )
    }

    private fun joystick(json: JSONObject, screen: Screen): ControlJoystickData {
        val position = json.getJSONObject("position")
        val pixels = json.optInt("sizePercentage", 2500) / 10000f * screen.height
        return ControlJoystickData().apply {
            dynamicX = position(position.optInt("x"), "screen_width", "width")
            dynamicY = position(position.optInt("y"), "screen_height", "height")
            setWidth(pixels)
            setHeight(pixels)
            forwardLock = json.optBoolean("canLock")
        }
    }

    private val namedKeys = mapOf(
        "SPACE" to 32, "APOSTROPHE" to 39, "COMMA" to 44, "MINUS" to 45, "PERIOD" to 46, "SLASH" to 47,
        "SEMICOLON" to 59, "EQUAL" to 61, "LEFT_BRACKET" to 91, "BACKSLASH" to 92, "RIGHT_BRACKET" to 93,
        "GRAVE_ACCENT" to 96, "ESCAPE" to 256, "ENTER" to 257, "TAB" to 258, "BACKSPACE" to 259,
        "INSERT" to 260, "DELETE" to 261, "RIGHT" to 262, "LEFT" to 263, "DOWN" to 264, "UP" to 265,
        "PAGE_UP" to 266, "PAGE_DOWN" to 267, "HOME" to 268, "END" to 269, "CAPS_LOCK" to 280,
        "SCROLL_LOCK" to 281, "NUM_LOCK" to 282, "PRINT_SCREEN" to 283, "PAUSE" to 284,
        "KP_DECIMAL" to 330, "KP_DIVIDE" to 331, "KP_MULTIPLY" to 332, "KP_SUBTRACT" to 333,
        "KP_ADD" to 334, "KP_ENTER" to 335, "KP_EQUAL" to 336, "LEFT_SHIFT" to 340,
        "LEFT_CONTROL" to 341, "LEFT_ALT" to 342, "LEFT_SUPER" to 343, "RIGHT_SHIFT" to 344,
        "RIGHT_CONTROL" to 345, "RIGHT_ALT" to 346, "RIGHT_SUPER" to 347, "MENU" to 348
    )

    private fun keycode(key: String): Int? {
        when (key) {
            "GLFW_MOUSE_BUTTON_LEFT" -> return ControlData.SPECIALBTN_MOUSEPRI
            "GLFW_MOUSE_BUTTON_RIGHT" -> return ControlData.SPECIALBTN_MOUSESEC
            "GLFW_MOUSE_BUTTON_MIDDLE" -> return ControlData.SPECIALBTN_MOUSEMID
            "launcher.event.switch_ime" -> return ControlData.SPECIALBTN_KEYBOARD
            "launcher.event.switch_menu" -> return ControlData.SPECIALBTN_MENU
        }
        if (key.startsWith("launcher.event.scroll_up")) return ControlData.SPECIALBTN_SCROLLUP
        if (key.startsWith("launcher.event.scroll_down")) return ControlData.SPECIALBTN_SCROLLDOWN

        if (!key.startsWith("GLFW_KEY_")) return null
        val name = key.removePrefix("GLFW_KEY_")
        namedKeys[name]?.let { return it }
        //Letters and digits are their own character codes
        if (name.length == 1) return name[0].code
        if (name.startsWith("KP_")) return name.removePrefix("KP_").toIntOrNull()?.plus(320)
        if (name.startsWith("F")) return name.drop(1).toIntOrNull()?.plus(289)
        return null
    }
}
