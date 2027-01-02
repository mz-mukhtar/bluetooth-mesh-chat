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
    /** Off by default: notifications then carry no name or text. */
    var previews: Boolean
        get() = settings.getBoolean("previews", false)
        set(value) { settings.edit().putBoolean("previews", value).apply() }
    /** Off by default: when on, this phone tells nearby sharing phones about its links. */
    var topology: Boolean
        get() = settings.getBoolean("topology", false)
        set(value) { settings.edit().putBoolean("topology", value).apply() }
    /** Off by default: when on, a relaying phone also carries public channels it did not join. */
    var carry: Boolean
        get() = settings.getBoolean("carry", false)
        set(value) { settings.edit().putBoolean("carry", value).apply() }
    var relay: Boolean
        get() = settings.getBoolean("relay", false)
        set(value) { settings.edit().putBoolean("relay", value).apply() }

    companion object { val THEMES = setOf("system", "light", "dark") }
}
