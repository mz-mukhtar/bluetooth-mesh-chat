package org.offlinemesh.chat

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class UiPreferencesTest {
    @Test fun appearanceAndRelayChoiceSurviveNewUiInstanceWithoutStartingMesh() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("ui", 0).edit().clear().commit()
        val first = UiPreferences(context)
        assertEquals("system", first.theme)
        assertFalse(first.relay)
        first.theme = "light"
        first.relay = true
        val reopened = UiPreferences(context)
        assertEquals("light", reopened.theme)
        assertTrue(reopened.relay)
        reopened.theme = "dark"
        assertEquals("dark", UiPreferences(context).theme)
        assertThrows(IllegalArgumentException::class.java) { reopened.theme = "unknown" }
    }
}
