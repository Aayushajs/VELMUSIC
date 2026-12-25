package com.sanayu.music.partner

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PartnerLinksTest {
    private val oldCredential = stringPreferencesKey("partnerCredential")

    @Test
    fun `the one link of an older version is kept`() {
        val prefs = mutablePreferencesOf(oldCredential to "abc.secret", stringPreferencesKey("partnerName") to "Priya", booleanPreferencesKey("partnerAlerts") to false)
        val link = PartnerLinks.read(prefs).single()
        assertEquals("abc", link.id)
        assertEquals("Priya", link.name)
        assertFalse(link.alerts)
        PartnerLinks.write(prefs, listOf(link, PartnerLink("def.other", name = "Riya")))
        assertNull(prefs[oldCredential])
        assertEquals(listOf("Priya", "Riya"), PartnerLinks.read(prefs).map { it.name })
    }

    @Test
    fun `nobody is linked at first`() = assertEquals(emptyList<PartnerLink>(), PartnerLinks.read(mutablePreferencesOf()))
}
