package com.sanayu.music.ui.liquid.settings

import com.sanayu.music.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseNotesTest {
    @Test
    fun `bundled current release matches installed version`() {
        assertEquals(BuildConfig.VERSION_NAME, SanayuReleases.first().version)
        assertTrue(SanayuReleases.any { it.version == BuildConfig.VERSION_NAME })
    }

    @Test
    fun `every release says what it is`() {
        SanayuReleases.forEach { assertNotNull(it.version, it.summary) }
    }

    @Test
    fun `future multi digit versions remain ahead of older releases`() {
        val releases = listOf(
            Release("1.2.9", null, null),
            Release("1.2.10", null, null),
            Release("1.2.6", null, null),
        )

        assertEquals(listOf("1.2.10", "1.2.9", "1.2.6"), sortReleaseHistory(releases).map { it.version })
    }
}
