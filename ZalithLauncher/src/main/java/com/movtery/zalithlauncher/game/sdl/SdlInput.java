package com.movtery.zalithlauncher.game.sdl;

import android.view.KeyEvent;
import android.view.MotionEvent;

import org.libsdl.app.SDLActivity;
import org.libsdl.app.SDLInputConnection;

/** Forwards the launcher's GLFW-style input to SDL */
public final class SdlInput {
    private static int buttons;
    private static float lastX, lastY;
    private static volatile boolean relative;

    public static void setRelative(boolean enabled) {
        relative = enabled;
    }

    public static synchronized void cursor(float x, float y) {
        float dx = x - lastX, dy = y - lastY;
        lastX = x;
        lastY = y;
        if (relative) SDLActivity.onNativeMouse(0, MotionEvent.ACTION_MOVE, dx, dy, true);
        else SDLActivity.onNativeMouse(0, MotionEvent.ACTION_MOVE, x, y, false);
    }

    /** GLFW buttons 0, 1, 2 are Android's primary, secondary and tertiary bits */
    public static synchronized void button(int button, boolean down) {
        if (button < 0 || button > 4) return;
        if (down) buttons |= 1 << button;
        else buttons &= ~(1 << button);
        SDLActivity.onNativeMouse(buttons, down ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_UP,
                relative ? 0 : lastX, relative ? 0 : lastY, relative);
    }

    public static void scroll(double x, double y) {
        SDLActivity.onNativeMouse(0, MotionEvent.ACTION_SCROLL, (float) x, (float) y, false);
    }

    public static void key(int glfwKey, boolean down) {
        int code = toAndroid(glfwKey);
        if (code == KeyEvent.KEYCODE_UNKNOWN) return;
        if (down) SDLActivity.onNativeKeyDown(code);
        else SDLActivity.onNativeKeyUp(code);
    }

    public static void text(char character) {
        if (!Character.isISOControl(character)) SDLInputConnection.nativeCommitText(String.valueOf(character), 1);
    }

    private static int toAndroid(int key) {
        if (key >= 'A' && key <= 'Z') return KeyEvent.KEYCODE_A + key - 'A';
        if (key >= '0' && key <= '9') return KeyEvent.KEYCODE_0 + key - '0';
        if (key >= 290 && key <= 301) return KeyEvent.KEYCODE_F1 + key - 290;
        if (key >= 320 && key <= 329) return KeyEvent.KEYCODE_NUMPAD_0 + key - 320;
        switch (key) {
            case 32: return KeyEvent.KEYCODE_SPACE;
            case 39: return KeyEvent.KEYCODE_APOSTROPHE;
            case 44: return KeyEvent.KEYCODE_COMMA;
            case 45: return KeyEvent.KEYCODE_MINUS;
            case 46: return KeyEvent.KEYCODE_PERIOD;
            case 47: return KeyEvent.KEYCODE_SLASH;
            case 59: return KeyEvent.KEYCODE_SEMICOLON;
            case 61: return KeyEvent.KEYCODE_EQUALS;
            case 91: return KeyEvent.KEYCODE_LEFT_BRACKET;
            case 92: return KeyEvent.KEYCODE_BACKSLASH;
            case 93: return KeyEvent.KEYCODE_RIGHT_BRACKET;
            case 96: return KeyEvent.KEYCODE_GRAVE;
            case 256: return KeyEvent.KEYCODE_ESCAPE;
            case 257: return KeyEvent.KEYCODE_ENTER;
            case 258: return KeyEvent.KEYCODE_TAB;
            case 259: return KeyEvent.KEYCODE_DEL;
            case 260: return KeyEvent.KEYCODE_INSERT;
            case 261: return KeyEvent.KEYCODE_FORWARD_DEL;
            case 262: return KeyEvent.KEYCODE_DPAD_RIGHT;
            case 263: return KeyEvent.KEYCODE_DPAD_LEFT;
            case 264: return KeyEvent.KEYCODE_DPAD_DOWN;
            case 265: return KeyEvent.KEYCODE_DPAD_UP;
            case 266: return KeyEvent.KEYCODE_PAGE_UP;
            case 267: return KeyEvent.KEYCODE_PAGE_DOWN;
            case 268: return KeyEvent.KEYCODE_MOVE_HOME;
            case 269: return KeyEvent.KEYCODE_MOVE_END;
            case 280: return KeyEvent.KEYCODE_CAPS_LOCK;
            case 340: return KeyEvent.KEYCODE_SHIFT_LEFT;
            case 341: return KeyEvent.KEYCODE_CTRL_LEFT;
            case 342: return KeyEvent.KEYCODE_ALT_LEFT;
            case 344: return KeyEvent.KEYCODE_SHIFT_RIGHT;
            case 345: return KeyEvent.KEYCODE_CTRL_RIGHT;
            case 346: return KeyEvent.KEYCODE_ALT_RIGHT;
            default: return KeyEvent.KEYCODE_UNKNOWN;
        }
    }
}
