package com.sanayu.music.partner

import com.sanayu.music.call.IceInfo
import com.sanayu.music.call.PastCall
import com.sanayu.music.call.PastCalls
import com.sanayu.music.together.TogetherJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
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

@Serializable
data class AlbumPhoto(val id: Long, val mine: Boolean = false, val text: String = "", val at: Long = 0)

@Serializable
private data class Album(val photos: List<AlbumPhoto> = emptyList())

@Serializable
private data class SavedPhoto(val photo: Long)

@Serializable
private data class SavedVoice(val voice: Long)

@Serializable
data class PairRoom(val code: String, val key: String)

internal class PartnerApiException(val status: Int) : IOException("Server answered $status")

/** The /v1/pairs half of the Together server (server/together/src/pair.js). */
internal class PartnerApi(private val base: () -> String?) {
    private val http: OkHttpClient by lazy {
        com.music.innertube.SharedHttp.client.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private val hasty: OkHttpClient by lazy { http.newBuilder().callTimeout(2_500, TimeUnit.MILLISECONDS).build() }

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

    suspend fun room(credential: String): PairRoom =
        TogetherJson.decodeFromString(PairRoom.serializer(), call("POST", "/v1/pairs/room", credential, buildJsonObject {}))

    suspend fun heard(credential: String, song: PartnerSong) {
        call("POST", "/v1/pairs/heard", credential, TogetherJson.encodeToJsonElement(PartnerSong.serializer(), song).jsonObject)
    }

    /** Message [id] reached this phone. Given up on soon: a new try gets through faster than one that hangs. */
    suspend fun got(credential: String, id: Long) {
        call("POST", "/v1/pairs/got", credential, buildJsonObject { put("id", id) }, hasty)
    }

    suspend fun album(credential: String): List<AlbumPhoto> =
        TogetherJson.decodeFromString(Album.serializer(), call("GET", "/v1/pairs/photos", credential)).photos

    suspend fun calls(credential: String): List<PastCall> =
        TogetherJson.decodeFromString(PastCalls.serializer(), call("GET", "/v1/pairs/calls", credential)).calls

    /** What two phones find each other with. */
    suspend fun ice(credential: String): IceInfo =
        TogetherJson.decodeFromString(IceInfo.serializer(), call("GET", "/v1/pairs/ice", credential))

    suspend fun savePhoto(credential: String, jpeg: ByteArray): Long =
        TogetherJson.decodeFromString(SavedPhoto.serializer(), upload("photos", credential, jpeg, "image/jpeg")).photo

    suspend fun saveVoice(credential: String, audio: ByteArray): Long =
        TogetherJson.decodeFromString(SavedVoice.serializer(), upload("voices", credential, audio, "audio/mp4")).voice

    suspend fun voice(credential: String, id: Long): ByteArray = withContext(Dispatchers.IO) {
        val server = base() ?: throw IOException("No server is set")
        val request = Request.Builder().url("$server/v1/pairs/voices/$id").header("Authorization", "Bearer $credential").build()
        http.newBuilder().callTimeout(60, TimeUnit.SECONDS).build().newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw PartnerApiException(response.code)
            response.body?.bytes() ?: throw IOException("Nothing came back")
        }
    }

    private suspend fun upload(kind: String, credential: String, bytes: ByteArray, type: String): String = withContext(Dispatchers.IO) {
        val server = base() ?: throw IOException("No server is set")
        val request = Request.Builder()
            .url("$server/v1/pairs/$kind")
            .header("Authorization", "Bearer $credential")
            .post(bytes.toRequestBody(type.toMediaType()))
            .build()
        // A slow connection needs longer for a picture than for a few words.
        http.newBuilder().callTimeout(90, TimeUnit.SECONDS).build().newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw PartnerApiException(response.code)
            text
        }
    }

    private fun decode(text: String) = TogetherJson.decodeFromString(PairLink.serializer(), text)

    private suspend fun call(method: String, path: String, credential: String?, body: JsonObject? = null, by: OkHttpClient = http): String =
        withContext(Dispatchers.IO) {
            val server = base() ?: throw IOException("No server is set")
            val request = Request.Builder()
                .url(server + path)
                .method(method, body?.toString()?.toRequestBody("application/json".toMediaType()))
                .apply { if (credential != null) header("Authorization", "Bearer $credential") }
                .build()
            by.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw PartnerApiException(response.code)
                text
            }
        }
}
