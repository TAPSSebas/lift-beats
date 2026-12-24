package app.liftbeats.spike

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Handler
import android.provider.Settings
import app.liftbeats.link.Invite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import kotlin.coroutines.resume

class LinkException(message: String) : Exception(message)

/** A joined network: where the host is, and which network sockets must use if it is not the default. */
class Joined(val host: InetAddress, val network: Network?, val how: String)

/**
 * Creates or joins a router-less Wi-Fi network. Wi-Fi Direct comes first; if this phone cannot do
 * it, a local-only hotspot (hosting) or a normal Wi-Fi connection (joining) takes over.
 * Call from the main thread.
 */
@SuppressLint("MissingPermission") // MainActivity obtains permissions before the service starts.
class WifiDirectLink(
    private val context: Context,
    private val log: (String) -> Unit,
    private val status: (String) -> Unit = {},
    private val prefer5Ghz: Boolean = false,
    /** Tests turn this off to exercise the fallbacks. */
    private val allowDirect: Boolean = true,
) {
    private val wifi = context.getSystemService(WifiManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val p2p: WifiP2pManager? = context.getSystemService(WifiP2pManager::class.java)
    private val channel: WifiP2pManager.Channel? =
        p2p?.initialize(context, context.mainLooper) { log("Android closed the Wi-Fi Direct channel") }
    private var request: ConnectivityManager.NetworkCallback? = null
    private var hotspot: WifiManager.LocalOnlyHotspotReservation? = null
    @Volatile private var fallbackUp = false

    /** Facts that explain most connection failures. Contains no names, addresses or keys. */
    suspend fun describe(): String {
        val global = context.contentResolver
        val airplane = Settings.Global.getInt(global, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        val location = context.getSystemService(LocationManager::class.java).isLocationEnabled
        val state = withTimeoutOrNull(ANSWER_MS) {
            suspendCancellableCoroutine { c ->
                if (p2p == null || channel == null) c.resume("missing")
                else p2p.requestP2pState(channel) {
                    if (c.isActive) c.resume(if (it == WifiP2pManager.WIFI_P2P_STATE_ENABLED) "on" else "off")
                }
            }
        } ?: "no answer"
        return "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}; Wi-Fi ${wifi.isWifiEnabled}, " +
            "Wi-Fi Direct $state, airplane $airplane, location $location, 5 GHz ${wifi.is5GHzBandSupported}"
    }

    /** Returns the invite for the network that actually came up. */
    suspend fun host(invite: Invite): Invite {
        requireWifi()
        clear()
        if (allowDirect && p2p != null) {
            val two = "2.4 GHz" to WifiP2pConfig.GROUP_OWNER_BAND_2GHZ
            val five = "5 GHz" to WifiP2pConfig.GROUP_OWNER_BAND_5GHZ
            val auto = "automatic band" to WifiP2pConfig.GROUP_OWNER_BAND_AUTO
            // Every phone can see 2.4 GHz. Many restrict 5 GHz, above all in airplane mode.
            for ((name, band) in if (prefer5Ghz) listOf(five, two, auto) else listOf(two, auto)) {
                val group = tryGroup(config(invite, band), name) ?: continue
                log("Hosting with Wi-Fi Direct on ${group.frequency} MHz")
                return invite
            }
        }
        status("Trying a hotspot instead…")
        log("Wi-Fi Direct is not available; starting a local hotspot")
        clear()
        return startHotspot(invite)
    }

    /** Android accepts the request before the group exists, so success means seeing the group itself. */
    private suspend fun tryGroup(config: WifiP2pConfig, name: String): WifiP2pGroup? {
        val error = action { m, c, l -> m.createGroup(c, config, l) }
        if (error != null) { log("Wi-Fi Direct on $name refused: $error"); clear(); return null }
        val group = withTimeoutOrNull(GROUP_MS) {
            var g = group()
            while (g?.isGroupOwner != true) { delay(250); g = group() }
            g
        }
        if (group == null) { log("Wi-Fi Direct on $name was accepted but never started"); clear() }
        return group
    }

    private suspend fun startHotspot(invite: Invite): Invite {
        val result = CompletableDeferred<Result<WifiManager.LocalOnlyHotspotReservation>>()
        val callback = object : WifiManager.LocalOnlyHotspotCallback() {
            override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation) {
                if (!result.complete(Result.success(reservation))) reservation.close()
            }
            override fun onStopped() { hotspot = null }
            override fun onFailed(reason: Int) {
                val why = when (reason) {
                    ERROR_NO_CHANNEL -> "no free channel"
                    ERROR_INCOMPATIBLE_MODE -> "turn off your own hotspot first"
                    ERROR_TETHERING_DISALLOWED -> "this phone does not allow hotspots"
                    else -> "Android reported error $reason"
                }
                result.complete(Result.failure(LinkException(why)))
            }
        }
        val started = try {
            wifi.startLocalOnlyHotspot(callback, Handler(context.mainLooper))
            withTimeoutOrNull(HOTSPOT_MS) { result.await() } ?: Result.failure(LinkException("it did not start in time"))
        } catch (e: SecurityException) {
            Result.failure(LinkException("Android blocked it. Turn on Location and try again"))
        } catch (e: IllegalStateException) {
            Result.failure(LinkException("one is already starting. Try again in a moment"))
        } finally {
            result.cancel() // A late start is then closed by the callback.
        }
        val reservation = started.getOrElse {
            throw LinkException("This phone could not create a network: ${it.message}. Let the other phone create it instead.")
        }
        hotspot = reservation
        val c = reservation.softApConfiguration
        @Suppress("DEPRECATION") val name = c.ssid
        val pass = c.passphrase
        if (name == null || pass == null) { clear(); throw LinkException("This phone's hotspot has no password, so it was closed.") }
        log("Hosting with a local hotspot")
        return invite.onNetwork(name, pass, c.securityType == SoftApConfiguration.SECURITY_TYPE_WPA3_SAE)
    }

    suspend fun join(invite: Invite): Joined {
        requireWifi()
        clear()
        if (allowDirect && p2p != null && invite.isWifiDirect) {
            val error = action { m, c, l -> m.connect(c, config(invite, null), l) }
            val info = if (error != null) null else withTimeoutOrNull(JOIN_MS) {
                var i = info()
                while (i?.groupFormed != true || i.groupOwnerAddress == null) { delay(250); i = info() }
                i
            }
            if (info != null && !info.isGroupOwner) return Joined(info.groupOwnerAddress, null, "Wi-Fi Direct")
            log("Wi-Fi Direct join failed: ${error ?: "the host was not found in time"}")
            clear()
        }
        status("Android will ask to connect. Tap the network, then Connect")
        return joinAsWifiClient(invite)
    }

    /** False once the underlying link has gone, as opposed to a brief radio dropout. */
    suspend fun isUp(joined: Joined?): Boolean = when {
        joined == null -> hotspot != null || group()?.isGroupOwner == true
        joined.network != null -> fallbackUp
        else -> info()?.groupFormed == true
    }

    suspend fun clear() {
        request?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        request = null
        fallbackUp = false
        hotspot?.close()
        hotspot = null
        action { m, c, l -> m.cancelConnect(c, l) }
        if (group() != null) {
            action { m, c, l -> m.removeGroup(c, l) }
            withTimeoutOrNull(3_000) { while (group() != null) delay(100) }
        }
    }

    fun release() { channel?.close() }

    private suspend fun joinAsWifiClient(invite: Invite): Joined {
        val result = CompletableDeferred<Joined?>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                val host = properties.dhcpServerAddress
                    ?: properties.routes.firstNotNullOfOrNull { it.gateway?.takeIf { g -> g is Inet4Address && !g.isAnyLocalAddress } }
                    ?: return
                fallbackUp = true
                result.complete(Joined(host, network, "normal Wi-Fi"))
            }
            override fun onLost(network: Network) { fallbackUp = false }
            override fun onUnavailable() { result.complete(null) }
        }
        val specifier = WifiNetworkSpecifier.Builder().setSsid(invite.networkName)
            .apply { if (invite.wpa3) setWpa3Passphrase(invite.passphrase) else setWpa2Passphrase(invite.passphrase) }.build()
        connectivity.requestNetwork(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(specifier).build(),
            callback, 60_000,
        )
        request = callback
        return result.await()
            ?: throw LinkException("Could not find or join the host's network. Move closer, turn on Location, and check the host's network is still open.")
    }

    private fun requireWifi() {
        if (!wifi.isWifiEnabled) throw LinkException("Wi-Fi is off. Turn it on; it works in airplane mode too.")
    }

    private fun config(invite: Invite, band: Int?) = WifiP2pConfig.Builder()
        .setNetworkName(invite.networkName).setPassphrase(invite.passphrase)
        .apply { if (band != null) setGroupOperatingBand(band) }.build()

    private suspend fun group(): WifiP2pGroup? = ask { m, c, done -> m.requestGroupInfo(c) { done(it) } }

    private suspend fun info(): WifiP2pInfo? = ask { m, c, done -> m.requestConnectionInfo(c) { done(it) } }

    /** Android sometimes never answers, so nothing here waits for ever. */
    private suspend fun <T> ask(call: (WifiP2pManager, WifiP2pManager.Channel, (T?) -> Unit) -> Unit): T? {
        val m = p2p ?: return null
        val ch = channel ?: return null
        return withTimeoutOrNull(ANSWER_MS) {
            suspendCancellableCoroutine { c -> call(m, ch) { if (c.isActive) c.resume(it) } }
        }
    }

    /** Returns null on success, or a readable reason. */
    private suspend fun action(
        call: (WifiP2pManager, WifiP2pManager.Channel, WifiP2pManager.ActionListener) -> Unit,
    ): String? = ask<String> { m, ch, done ->
        call(m, ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = done(OK)
            override fun onFailure(reason: Int) = done(
                when (reason) {
                    WifiP2pManager.BUSY -> "Wi-Fi is busy"
                    WifiP2pManager.P2P_UNSUPPORTED -> "not supported"
                    WifiP2pManager.NO_PERMISSION -> "the Nearby devices permission is missing"
                    else -> "Android reported error $reason"
                },
            )
        })
    }.let { if (it == OK) null else it ?: "Android did not answer" }

    private companion object {
        const val OK = "ok"
        const val ANSWER_MS = 4_000L
        const val GROUP_MS = 7_000L
        const val JOIN_MS = 20_000L
        const val HOTSPOT_MS = 15_000L
    }
}

fun Joined.socket(): DatagramSocket = DatagramSocket().also { network?.bindSocket(it) }
