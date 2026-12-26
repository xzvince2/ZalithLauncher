package com.movtery.zalithlauncher.context

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import com.movtery.zalithlauncher.setting.AllSettings
import com.movtery.zalithlauncher.setting.Settings
import com.movtery.zalithlauncher.utils.path.PathManager
import net.kdt.pojavlaunch.prefs.LauncherPreferences

class LocaleHelper(context: Context) : ContextWrapper(context) {
    companion object {
        fun setLocale(context: Context): ContextWrapper {
            //初始化路径
            PathManager.initContextConstants(context)
            //刷新启动器设置
            Settings.refreshSettings()

            LauncherPreferences.loadPreferences()
            val amoled = AllSettings.launcherTheme.getValue() == "amoled"
            //The order matches the values-mnc99x folders
            val accent = listOf("dynamic", "velvet", "amethyst", "ocean", "forest", "sunset").indexOf(AllSettings.launcherAccent.getValue())
            if (!amoled && accent < 0) return LocaleHelper(context)
            //Only the overridden fields are set, everything else follows the system
            val override = Configuration().apply {
                fontScale = 0f
                if (amoled) mcc = 999
                if (accent >= 0) mnc = 990 + accent
            }
            return LocaleHelper(context.createConfigurationContext(override))
        }
    }
}