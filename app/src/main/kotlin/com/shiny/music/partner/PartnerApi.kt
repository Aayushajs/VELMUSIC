package com.shiny.music.partner

import com.shiny.music.together.TogetherJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

@Serializable
internal data class PairLink(val pairId: String, val secret: String, val code: String? = null, val partner: String? = null)

@Serializable
internal data class PairView(val you: String? = null, val partner: String? = null, val partnerReachable: Boolean = false)

internal class PartnerApiException(val status: Int) : IOException("Server answered $status")

/** The /v1/pairs half of the Together server (server/together/src/pair.js). */
internal class PartnerApi(private val base: () -> String?) {
    private val http: OkHttpClient by lazy {
        com.music.innertube.SharedHttp.client.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    suspend fun create(name: String): PairLink =
        decode(call("POST", "/v1/pairs", null, buildJsonObject { put("name", name) }))

    suspend fun join(code: String, name: String): PairLink =
        decode(call("POST", "/v1/pairs/join", null, buildJsonObject { put("code", code); put("name", name) }))

    suspend fun view(credential: String): PairView =
        TogetherJson.decodeFromString(PairView.serializer(), call("GET", "/v1/pairs/me", credential))

    suspend fun unlink(credential: String) {
        call("DELETE", "/v1/pairs/me", credential)
    }

    suspend fun pushToken(credential: String, token: String) {
        call("PUT", "/v1/pairs/token", credential, buildJsonObject { put("token", token) })
    }

    suspend fun playing(credential: String, song: PartnerSong) {
        call("POST", "/v1/pairs/playing", credential, buildJsonObject {
            put("id", song.id)
            put("title", song.title)
            put("artist", song.artist)
            put("thumbnail", song.thumbnail)
        })
    }

    suspend fun invite(credential: String, roomCode: String) {
        call("POST", "/v1/pairs/invite", credential, buildJsonObject { put("code", roomCode) })
    }

    private fun decode(text: String) = TogetherJson.decodeFromString(PairLink.serializer(), text)

    private suspend fun call(method: String, path: String, credential: String?, body: JsonObject? = null): String =
        withContext(Dispatchers.IO) {
            val server = base() ?: throw IOException("No server is set")
            val request = Request.Builder()
                .url(server + path)
                .method(method, body?.toString()?.toRequestBody("application/json".toMediaType()))
                .apply { if (credential != null) header("Authorization", "Bearer $credential") }
                .build()
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw PartnerApiException(response.code)
                text
            }
        }
}
