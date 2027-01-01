package org.offlinemesh.chat

import android.content.Context

/** Local appearance and next-start participation choices; never starts a service. */
internal class UiPreferences(context: Context) {
    private val settings = context.applicationContext.getSharedPreferences("ui", 0)
    var theme: String
        get() = settings.getString("theme", "system")?.takeIf { it in THEMES } ?: "system"
        set(value) {
            require(value in THEMES)
            settings.edit().putString("theme", value).apply()
        }
    var relay: Boolean
        get() = settings.getBoolean("relay", false)
        set(value) { settings.edit().putBoolean("relay", value).apply() }

    companion object { val THEMES = setOf("system", "light", "dark") }
}
