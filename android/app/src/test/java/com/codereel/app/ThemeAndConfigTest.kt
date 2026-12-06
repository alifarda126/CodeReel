package com.codereel.app

import com.codereel.app.ui.theme.HypeThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeAndConfigTest {
    @Test
    fun themeModeResolutionMatchesAllFourThemes() {
        assertEquals(HypeThemeMode.LIGHT, HypeThemeMode.fromId("light"))
        assertEquals(HypeThemeMode.NILA, HypeThemeMode.fromId("nila"))
        assertEquals(HypeThemeMode.ARANG, HypeThemeMode.fromId("arang"))
        assertEquals(HypeThemeMode.HITAM, HypeThemeMode.fromId("hitam"))
        assertEquals(HypeThemeMode.NILA, HypeThemeMode.fromId("unknown"))
    }

    @Test
    fun buildConfigPublicPlaceholdersHaveNoHardcodedSecrets() {
        assertTrue(BuildConfig.API_BASE_URL.startsWith("http"))
        assertEquals("codereel://masuk", BuildConfig.AUTH_REDIRECT_URI)
        assertEquals("codereel://oauth", BuildConfig.OPENROUTER_REDIRECT_URI)
    }
}
