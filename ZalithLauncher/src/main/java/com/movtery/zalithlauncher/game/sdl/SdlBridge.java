package com.movtery.zalithlauncher.game.sdl;

import android.app.Activity;
import android.util.Log;
import android.view.Surface;
import android.view.ViewGroup;

import org.libsdl.app.SDL;
import org.libsdl.app.SDLActivity;
import org.libsdl.app.SDLSurface;

/** Minimal SDL integration: rendering only, controls are not wired up yet */
public final class SdlBridge {
    private static volatile boolean sdlEnabled;

    public static boolean getSdlEnabled() { return sdlEnabled; }
    public static boolean getSdlImeAutoShowEnabled() { return false; }
    public static void requestComposeFocus() {}
    public static boolean setNativeTextInputActive(boolean active) { return false; }

    /** Must be called on the UI thread. Needs no native libraries. */
    public static void prepareSurface(Activity activity, Surface surface, ViewGroup layout) {
        try {
            if (SDLActivity.getSDLSurface() == null) {
                SDL.initialize();
                SDL.setContext(activity);
                SDLActivity.externalInitialize(new SDLSurface(activity), layout, surface);
            } else {
                SDLSurface.setNativeSurface(surface);
            }
        } catch (Throwable e) {
            Log.e("SdlBridge", "Failed to prepare the SDL surface", e);
        }
    }

    /** SDL isn't told about new sizes by the GLFW path, so pass them on */
    public static void resize(int width, int height) {
        if (!sdlEnabled) return;
        try {
            SDLSurface surface = SDLActivity.getSDLSurface();
            if (surface != null) {
                surface.surfaceChanged();
                surface.nativeResize(width, height);
            }
        } catch (Throwable e) {
            Log.e("SdlBridge", "Failed to resize the SDL surface", e);
        }
    }

    /** Called when the game calls SDL_Init */
    public static synchronized boolean enable(int width, int height) {
        if (sdlEnabled) return true;
        try {
            System.loadLibrary("SDL3");
            System.loadLibrary("SDL2");
            SDL.setupJNI();
            sdlEnabled = true;
            SDLSurface surface = SDLActivity.getSDLSurface();
            if (surface != null) {
                surface.surfaceChanged();
                if (width > 0 && height > 0) surface.nativeResize(width, height);
            }
            return true;
        } catch (Throwable e) {
            sdlEnabled = false;
            Log.e("SdlBridge", "Failed to enable SDL", e);
            return false;
        }
    }
}
