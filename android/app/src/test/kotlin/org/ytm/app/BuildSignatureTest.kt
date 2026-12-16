package org.ytm.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildSignatureTest {
    @Test
    fun classifiesOfficialFdroidDebugAndUnofficialBuilds() {
        assertEquals(
            BuildProvenance.OFFICIAL,
            classifyBuildProvenance(
                isDebug = false,
                isFdroid = false,
                packageName = "app.tarane",
                signingSha256 = OFFICIAL_RELEASE_SHA256,
            ),
        )
        assertEquals(
            BuildProvenance.FDROID,
            classifyBuildProvenance(
                isDebug = false,
                isFdroid = true,
                packageName = "app.tarane",
                signingSha256 = "00:11:22",
            ),
        )
        assertEquals(
            BuildProvenance.DEBUG,
            classifyBuildProvenance(
                isDebug = true,
                isFdroid = false,
                packageName = "app.tarane.debug",
                signingSha256 = null,
            ),
        )
        assertEquals(
            BuildProvenance.UNOFFICIAL,
            classifyBuildProvenance(
                isDebug = false,
                isFdroid = false,
                packageName = "app.tarane",
                signingSha256 = "AA:BB:CC",
            ),
        )
        assertEquals(
            BuildProvenance.UNOFFICIAL,
            classifyBuildProvenance(
                isDebug = false,
                isFdroid = false,
                packageName = "com.clone.tarane",
                signingSha256 = OFFICIAL_RELEASE_SHA256,
            ),
        )
    }

    @Test
    fun formatsSha256AsUppercaseColonHex() {
        val formatted = formatCertSha256("tarane".toByteArray())
        assertEquals(95, formatted.length)
        assertTrue(formatted.matches(Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}")))
    }
}
