package com.sanayu.music.cinema

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Configuration for an explicitly authorized GSLB / server discovery endpoint.
 * Does not embed private GSLB credentials or impersonate another application.
 */
data class ServerDiscoveryConfig(
    val discoveryUrls: List<String> = emptyList(),
    val fallbackDomains: List<String> = emptyList(),
    val region: String = "",
    val language: String = "en",
    val cacheTtlMs: Long = 30 * 60_000L,
    val failureCooldownMs: Long = 60_000L,
) {
    val validDiscoveryUrls: List<String>
        get() = discoveryUrls.map(String::trim).filter {
            it.isNotEmpty() && MediaServiceRegistry.isHttpsUrl(it) && MediaServiceRegistry.isApiBaseUrl(it)
        }.distinct()

    val validFallbackBaseUrls: List<String>
        get() = fallbackDomains.map { normalizeBaseUrl(it) }.filter {
            it.isNotEmpty() && MediaServiceRegistry.isHttpsUrl(it) && MediaServiceRegistry.isApiBaseUrl(it)
        }.distinct()
}

@Serializable
data class DiscoveredServer(
    val baseUrl: String,
    val region: String = "",
    val priority: Int = 100,
    val weight: Int = 100,
    val healthy: Boolean = true,
    val latencyMs: Long = 0L,
) {
    val host: String get() = MediaServiceRegistry.extractHost(baseUrl).orEmpty()
}

@Serializable
data class ServerDiscoverySnapshot(
    val servers: List<DiscoveredServer>,
    val region: String,
    val language: String,
    val fetchedAtEpochMs: Long,
    val expiresAtEpochMs: Long,
    val fromFallback: Boolean = false,
) {
    fun isExpired(nowEpochMs: Long): Boolean = nowEpochMs >= expiresAtEpochMs
}

/**
 * Configurable GSLB / server discovery client with response validation, TTL caching,
 * health checks, and fallback server selection.
 */
class ServerDiscoveryManager(
    private val config: ServerDiscoveryConfig,
    private val transport: MovieBoxTransport,
    private val authorization: MovieBoxAuthProvider = MovieBoxAuthProvider.Missing,
    private val identityProvider: ClientIdentityProvider? = null,
    private val healthCheckPath: String = "",
    private val clockEpochMs: () -> Long = System::currentTimeMillis,
) {
    @Volatile
    private var cachedSnapshot: ServerDiscoverySnapshot? = null

    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()

    /** Returns the cached snapshot when still valid. */
    fun cached(): ServerDiscoverySnapshot? =
        cachedSnapshot?.takeUnless { it.isExpired(clockEpochMs()) }

    /**
     * Resolves an ordered list of API server candidates:
     * 1. Valid cached discovery snapshot (unless [forceRefresh]).
     * 2. Configured authorized GSLB discovery URLs in order.
     * 3. Stale cached snapshot (if previously valid).
     * 4. Configured HTTPS fallback domains.
     */
    suspend fun discover(forceRefresh: Boolean = false): MovieBoxResult<ServerDiscoverySnapshot> {
        val now = clockEpochMs()
        if (!forceRefresh) {
            cachedSnapshot?.takeUnless { it.isExpired(now) }?.let { return MovieBoxResult.Success(it) }
        }

        val authHeaders = authorization.authorization()?.headers.orEmpty()
        var lastFailure: MovieBoxResult<Nothing>? = null

        for (rawUrl in config.validDiscoveryUrls) {
            val url = rawUrl + query(
                buildMap {
                    if (config.region.isNotBlank()) put("region", config.region)
                    if (config.language.isNotBlank()) put("lang", config.language)
                },
            )
            val headers = buildMap {
                identityProvider?.standardHeaders()?.let(::putAll)
                put("Accept", "application/json")
                putAll(authHeaders)
            }
            val res = try {
                transport.execute(MovieBoxRequest("GET", url, headers))
            } catch (e: java.net.UnknownHostException) {
                lastFailure = MovieBoxResult.Error(MovieBoxError.DnsFailure(e.message.orEmpty()))
                continue
            } catch (e: java.net.SocketTimeoutException) {
                lastFailure = MovieBoxResult.Error(MovieBoxError.Timeout(e.message.orEmpty()))
                continue
            } catch (e: java.io.IOException) {
                lastFailure = MovieBoxResult.Error(MovieBoxError.Network(e.message.orEmpty()))
                continue
            }
            if (res.status !in 200..299) {
                lastFailure = MovieBoxResult.HttpFailure(res)
                continue
            }
            when (val parsed = parseDiscoveryResponse(res.body, config.region, config.language, now, config.cacheTtlMs)) {
                is MovieBoxResult.Success -> {
                    if (parsed.value.servers.isNotEmpty()) {
                        cachedSnapshot = parsed.value
                        return parsed
                    }
                    lastFailure = MovieBoxResult.Error(MovieBoxError.InvalidResponse("Discovery response contained no valid HTTPS API servers"))
                }
                is MovieBoxResult.Error -> lastFailure = parsed
                is MovieBoxResult.Blocked -> lastFailure = parsed
                is MovieBoxResult.HttpFailure -> lastFailure = parsed
            }
        }

        // Fallback to previously cached valid response before static fallback domains.
        cachedSnapshot?.takeIf { it.servers.isNotEmpty() }?.let { return MovieBoxResult.Success(it) }

        val fallbacks = config.validFallbackBaseUrls.mapIndexed { idx, baseUrl ->
            DiscoveredServer(baseUrl = baseUrl, region = config.region, priority = idx + 1)
        }
        if (fallbacks.isNotEmpty()) {
            val fallbackSnapshot = ServerDiscoverySnapshot(
                servers = fallbacks,
                region = config.region,
                language = config.language,
                fetchedAtEpochMs = now,
                expiresAtEpochMs = now + config.cacheTtlMs.coerceAtMost(5 * 60_000L),
                fromFallback = true,
            )
            cachedSnapshot = fallbackSnapshot
            return MovieBoxResult.Success(fallbackSnapshot)
        }

        return lastFailure ?: MovieBoxResult.Blocked(MovieBoxBlock.AUTH_CONFIGURATION_REQUIRED)
    }

    /**
     * Selects the best available server not currently in failure cooldown, preferring matching
     * region, healthy status, lower priority number, and lower measured latency.
     */
    fun selectServer(snapshot: ServerDiscoverySnapshot? = cachedSnapshot): DiscoveredServer? {
        val now = clockEpochMs()
        val pool = snapshot?.servers?.takeIf { it.isNotEmpty() }
            ?: config.validFallbackBaseUrls.mapIndexed { idx, url -> DiscoveredServer(url, config.region, priority = idx + 1) }
        if (pool.isEmpty()) return null
        val available = pool.filter { it.healthy && now >= (cooldownUntilMs[it.baseUrl] ?: 0L) }
        val candidates = available.ifEmpty { pool }
        return candidates.minWithOrNull(
            compareBy<DiscoveredServer>(
                { if (config.region.isNotBlank() && it.region.equals(config.region, ignoreCase = true)) 0 else 1 },
                { if (it.healthy) 0 else 1 },
                { it.priority },
                { it.latencyMs },
            ),
        )
    }

    /** Marks a server temporarily unavailable after connection/5xx failures so failover picks another. */
    fun recordFailure(baseUrl: String) {
        cooldownUntilMs[normalizeBaseUrl(baseUrl)] = clockEpochMs() + config.failureCooldownMs
    }

    /** Clears cooldown state when a server succeeds again. */
    fun recordSuccess(baseUrl: String) {
        cooldownUntilMs.remove(normalizeBaseUrl(baseUrl))
    }

    /** Runs a non-intrusive health check against each discovered server and updates health/latency. */
    suspend fun healthCheck(snapshot: ServerDiscoverySnapshot): ServerDiscoverySnapshot {
        val updated = snapshot.servers.map { server ->
            val target = if (healthCheckPath.isNotBlank()) {
                server.baseUrl.trimEnd('/') + if (healthCheckPath.startsWith('/')) healthCheckPath else "/$healthCheckPath"
            } else {
                server.baseUrl
            }
            val start = clockEpochMs()
            val ok = try {
                val res = transport.execute(MovieBoxRequest("GET", target, mapOf("Accept" to "application/json")))
                res.status in 200..399
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            val latency = (clockEpochMs() - start).coerceAtLeast(0L)
            if (ok) recordSuccess(server.baseUrl) else recordFailure(server.baseUrl)
            server.copy(healthy = ok, latencyMs = latency)
        }
        return snapshot.copy(servers = updated).also { cachedSnapshot = it }
    }

    fun clearCache() {
        cachedSnapshot = null
        cooldownUntilMs.clear()
    }

    companion object {
        private val JsonParser = Json { ignoreUnknownKeys = true; isLenient = true }

        /** Parses authorized GSLB JSON into a validated [ServerDiscoverySnapshot]. */
        fun parseDiscoveryResponse(
            body: String,
            region: String,
            language: String,
            nowEpochMs: Long,
            defaultTtlMs: Long = 30 * 60_000L,
        ): MovieBoxResult<ServerDiscoverySnapshot> {
            val root = runCatching { JsonParser.parseToJsonElement(body).jsonObject }.getOrElse {
                return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Malformed GSLB JSON: ${it.message}"))
            }
            val code = (root["code"] as? JsonPrimitive)?.intOrNull
            if (code != null && code != 0) {
                val msg = (root["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                return MovieBoxResult.Error(MovieBoxError.ApiError(code, msg))
            }
            val data = (root["data"] as? JsonObject) ?: root
            val ttlSec = (data["ttl"] as? JsonPrimitive)?.intOrNull
                ?: (root["ttl"] as? JsonPrimitive)?.intOrNull
            val effectiveTtlMs = ttlSec?.takeIf { it > 0 }?.let { it * 1_000L } ?: defaultTtlMs

            val array = (data["servers"] as? JsonArray)
                ?: (data["hosts"] as? JsonArray)
                ?: (data["domains"] as? JsonArray)
                ?: (root["servers"] as? JsonArray)
                ?: (root["domains"] as? JsonArray)
                ?: JsonArray(emptyList())

            val servers = array.mapIndexedNotNull { idx, el ->
                parseServer(el, defaultPriority = idx + 1, defaultRegion = region)
            }.distinctBy { it.baseUrl }

            return MovieBoxResult.Success(
                ServerDiscoverySnapshot(
                    servers = servers,
                    region = (data["region"] as? JsonPrimitive)?.contentOrNull ?: region,
                    language = language,
                    fetchedAtEpochMs = nowEpochMs,
                    expiresAtEpochMs = nowEpochMs + effectiveTtlMs,
                ),
            )
        }

        private fun parseServer(element: JsonElement, defaultPriority: Int, defaultRegion: String): DiscoveredServer? {
            val rawBase = when (element) {
                is JsonPrimitive -> element.contentOrNull
                is JsonObject -> (element["baseUrl"] as? JsonPrimitive)?.contentOrNull
                    ?: (element["url"] as? JsonPrimitive)?.contentOrNull
                    ?: (element["domain"] as? JsonPrimitive)?.contentOrNull
                    ?: (element["host"] as? JsonPrimitive)?.contentOrNull
                else -> null
            } ?: return null

            val normalized = normalizeBaseUrl(rawBase)
            if (!MediaServiceRegistry.isHttpsUrl(normalized) || !MediaServiceRegistry.isApiBaseUrl(normalized)) {
                return null
            }
            val obj = element as? JsonObject
            val region = (obj?.get("region") as? JsonPrimitive)?.contentOrNull ?: defaultRegion
            val priority = (obj?.get("priority") as? JsonPrimitive)?.intOrNull ?: defaultPriority
            val weight = (obj?.get("weight") as? JsonPrimitive)?.intOrNull ?: 100
            return DiscoveredServer(
                baseUrl = normalized,
                region = region,
                priority = priority,
                weight = weight,
            )
        }
    }
}

private fun normalizeBaseUrl(raw: String): String {
    val trimmed = raw.trim().trimEnd('/')
    if (trimmed.isEmpty()) return ""
    return if ("://" in trimmed) trimmed else "https://$trimmed"
}
