package com.aurora.player

import android.app.Application
import java.io.File

/** Saves any crash so the next launch can show it (and the user can copy it) instead of failing silently. */
class AuroraApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        com.aurora.player.data.Settings.init(this)
        com.aurora.player.data.Stats.init(this)
        com.aurora.player.data.Overrides.init(this)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                crashFile(this).writeText(
                    "Aurora ${BuildConfig.VERSION_NAME} · Android ${android.os.Build.VERSION.RELEASE} (${android.os.Build.MODEL})\n\n" +
                        error.stackTraceToString()
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    companion object {
        fun crashFile(app: android.content.Context) = File(app.filesDir, "last_crash.txt")
    }
}
