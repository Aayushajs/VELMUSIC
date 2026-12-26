package com.sanayu.music.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.sanayu.music.utils.DebugFaults
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withTimeoutOrNull

enum class NetworkQuality { Offline, Weak, Good, Excellent }

/** The way out to the internet as Android describes it. [downKbps] is its estimate, or 0 when it has none. */
data class Connection(val quality: NetworkQuality, val downKbps: Int = 0, val metered: Boolean = false) {
    val isWeak get() = quality == NetworkQuality.Weak
    val isOffline get() = quality == NetworkQuality.Offline
}

/** Mobile data slower than this gets the smallest streams and pictures. */
const val WEAK_LINK_KBPS = 1_000
private const val FAST_LINK_KBPS = 10_000

/**
 * Only mobile data is judged slow by its number: Android's figure for Wi-Fi is the speed of the radio, not
 * of the line behind it. Wi-Fi counts as weak when Android itself couldn't reach the internet through it.
 */
fun connectionOf(online: Boolean, validated: Boolean, cellular: Boolean, downKbps: Int, metered: Boolean): Connection {
    val quality = when {
        !online -> NetworkQuality.Offline
        !validated || (cellular && downKbps in 1 until WEAK_LINK_KBPS) -> NetworkQuality.Weak
        downKbps >= FAST_LINK_KBPS && !metered -> NetworkQuality.Excellent
        else -> NetworkQuality.Good
    }
    return Connection(quality, if (online) downKbps.coerceAtLeast(0) else 0, metered)
}

private fun NetworkCapabilities?.connection(): Connection {
    val read = connectionOf(
        online = this?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
        validated = this?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
        cellular = this?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true,
        downKbps = this?.linkDownstreamBandwidthKbps ?: 0,
        metered = this?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false,
    )
    if (read.isOffline) return read
    return when (DebugFaults.weakNetworkOverride) {
        true -> read.copy(quality = NetworkQuality.Weak)
        false -> if (read.isWeak) read.copy(quality = NetworkQuality.Good) else read
        null -> read
    }
}

private fun Context.connectionFlow(): Flow<Connection> = callbackFlow {
    val manager = getSystemService(ConnectivityManager::class.java)
    trySend(connectionNow())
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) {
            trySend(Connection(NetworkQuality.Offline))
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            trySend(capabilities.connection())
        }
    }
    val registered = runCatching { manager.registerDefaultNetworkCallback(callback) }.isSuccess
    awaitClose { if (registered) runCatching { manager.unregisterNetworkCallback(callback) } }
}.distinctUntilChanged()

/** The connection this moment, for a decision made once. An answer that can't be read counts as good. */
fun Context.connectionNow(): Connection = runCatching {
    val manager = getSystemService(ConnectivityManager::class.java)
    manager.activeNetwork?.let(manager::getNetworkCapabilities).connection()
}.getOrDefault(Connection(NetworkQuality.Good))

private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
private var shared: StateFlow<Connection>? = null

/** One watch on the network for the whole app, kept from the first look on so that [StateFlow.value] is always true. */
@Synchronized
fun Context.connectionShared(): StateFlow<Connection> =
    shared ?: applicationContext.let { app -> app.connectionFlow().stateIn(scope, SharingStarted.Eagerly, app.connectionNow()) }.also { shared = it }

private const val OFFLINE_RETRY_MS = 30_000L

/** The pause before connecting again: [waitMs], but over at once when the internet comes back. */
suspend fun Context.pauseBeforeRetry(waitMs: Long) = pauseBeforeRetry(waitMs, connectionShared())

internal suspend fun pauseBeforeRetry(waitMs: Long, network: Flow<Connection>, offline: Boolean = (network as? StateFlow)?.value?.isOffline == true) {
    // Without a network there is no use in trying often.
    withTimeoutOrNull(if (offline) maxOf(waitMs, OFFLINE_RETRY_MS) else waitMs) {
        network.dropWhile { !it.isOffline }.first { !it.isOffline }
    }
}
