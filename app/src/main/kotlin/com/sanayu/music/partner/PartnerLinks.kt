package com.sanayu.music.partner

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.sanayu.music.together.TogetherJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** One linked phone, or a code still waiting for one, as this phone keeps it. */
@Serializable
internal data class PartnerLink(
    /** "pairId.secret": what opens this pair on the server. */
    val credential: String,
    val code: String? = null,
    val name: String? = null,
    val since: String? = null,
    val meet: String? = null,
    val room: String? = null,
    val theme: String? = null,
    val weather: String? = null,
    /** Their drawn face, as [com.sanayu.music.avatar.Avatar] reads it. */
    val avatar: String? = null,
    val share: Boolean = true,
    val alerts: Boolean = true,
    val notes: Boolean = true,
    val unread: Int = 0,
    val last: String = "",
    val lastMine: Boolean = false,
    val lastAt: Long = 0,
) {
    val id: String get() = credential.substringBefore('.')
}

/** Every link, in one preference. Phones from before there could be several kept one, spread over many keys. */
internal object PartnerLinks {
    private val All = stringPreferencesKey("partnerLinks")
    private val serializer = ListSerializer(PartnerLink.serializer())

    private val OldCredential = stringPreferencesKey("partnerCredential")
    private val OldCode = stringPreferencesKey("partnerCode")
    private val OldName = stringPreferencesKey("partnerName")
    private val OldShare = booleanPreferencesKey("partnerShareListening")
    private val OldAlerts = booleanPreferencesKey("partnerAlerts")
    private val OldNotes = booleanPreferencesKey("partnerDailyNotes")
    private val OldSince = stringPreferencesKey("partnerSince")
    private val OldMeet = stringPreferencesKey("partnerMeet")
    private val OldRoom = stringPreferencesKey("partnerRoomName")
    private val OldWeather = stringPreferencesKey("partnerWeather")
    private val OldTogether = booleanPreferencesKey("partnerTogether")
    private val Old = listOf(OldCredential, OldCode, OldName, OldShare, OldAlerts, OldNotes, OldSince, OldMeet, OldRoom, OldWeather, OldTogether)

    fun read(prefs: Preferences): List<PartnerLink> {
        prefs[All]?.let { return runCatching { TogetherJson.decodeFromString(serializer, it) }.getOrDefault(emptyList()) }
        val credential = prefs[OldCredential]?.takeIf { it.isNotEmpty() } ?: return emptyList()
        return listOf(
            PartnerLink(
                credential = credential,
                code = prefs[OldCode],
                name = prefs[OldName],
                since = prefs[OldSince],
                meet = prefs[OldMeet],
                room = prefs[OldRoom],
                weather = prefs[OldWeather],
                share = prefs[OldShare] ?: true,
                alerts = prefs[OldAlerts] ?: true,
                notes = prefs[OldNotes] ?: true,
            )
        )
    }

    fun write(prefs: MutablePreferences, links: List<PartnerLink>) {
        prefs[All] = TogetherJson.encodeToString(serializer, links)
        Old.forEach { prefs.remove(it) }
    }
}
