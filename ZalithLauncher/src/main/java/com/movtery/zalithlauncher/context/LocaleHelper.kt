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
            if (AllSettings.launcherTheme.getValue() != "amoled") return LocaleHelper(context)
            //Only the overridden fields are set, everything else follows the system
            val amoled = Configuration().apply {
                fontScale = 0f
                mcc = 999
            }
            return LocaleHelper(context.createConfigurationContext(amoled))
        }
    }
}