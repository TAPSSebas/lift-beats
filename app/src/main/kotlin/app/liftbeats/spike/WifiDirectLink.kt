package app.liftbeats.spike

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import app.liftbeats.link.Invite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.coroutines.resume

class LinkException(message: String) : Exception(message)

/** A joined network: where the host is, and which network sockets must use if it is not the default. */
class Joined(val host: InetAddress, val network: Network?, val how: String)

/** Creates or joins a router-less Wi-Fi network. Call from the main thread. */
@SuppressLint("MissingPermission") // MainActivity obtains permissions before the service starts.
class WifiDirectLink(context: Context, private val log: (String) -> Unit) {
    private val wifi = context.getSystemService(WifiManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val p2p: WifiP2pManager = context.getSystemService(WifiP2pManager::class.java)
        ?: throw LinkException("This phone does not support Wi-Fi Direct.")
    private val channel: WifiP2pManager.Channel = p2p.initialize(context, context.mainLooper, null)
        ?: throw LinkException("Wi-Fi Direct could not start. Turn Wi-Fi off and on, then try again.")
    private var request: ConnectivityManager.NetworkCallback? = null
    @Volatile private var fallbackUp = false

    suspend fun host(invite: Invite) {
        requireWifi()
        clear()
        var error = createGroup(config(invite, WifiP2pConfig.GROUP_OWNER_BAND_5GHZ))
        if (error != null) {
            // 5 GHz avoids Bluetooth interference, but region or hardware can forbid it.
            log("5 GHz group refused ($error); trying automatic band")
            error = createGroup(config(invite, WifiP2pConfig.GROUP_OWNER_BAND_AUTO))
        }
        if (error != null) throw LinkException("Could not create the network: $error.")
        val group = withTimeoutOrNull(10_000) {
            var g = group()
            while (g == null || !g.isGroupOwner) { delay(250); g = group() }
            g
        } ?: throw LinkException("The network did not start in time. Turn Wi-Fi off and on, then try again.")
        log("Hosting ${group.networkName} on ${group.frequency} MHz")
    }

    suspend fun join(invite: Invite): Joined {
        requireWifi()
        clear()
        val error = action { p2p.connect(channel, config(invite, null), it) }
        if (error == null) {
            val info = withTimeoutOrNull(20_000) {
                var i = info()
                while (i?.groupFormed != true || i.groupOwnerAddress == null) { delay(250); i = info() }
                i
            }
            if (info != null && !info.isGroupOwner) return Joined(info.groupOwnerAddress, null, "Wi-Fi Direct")
        }
        log("Wi-Fi Direct join failed (${error ?: "timed out"}); asking Android to join as normal Wi-Fi")
        clear()
        return joinAsWifiClient(invite)
    }

    /** False once the underlying link has gone, as opposed to a brief radio dropout. */
    suspend fun isUp(joined: Joined?): Boolean = when {
        joined == null -> group()?.isGroupOwner == true
        joined.network != null -> fallbackUp
        else -> info()?.groupFormed == true
    }

    suspend fun clear() {
        request?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        request = null
        fallbackUp = false
        action { p2p.cancelConnect(channel, it) }
        if (group() != null) {
            action { p2p.removeGroup(channel, it) }
            withTimeoutOrNull(3_000) { while (group() != null) delay(100) }
        }
    }

    fun release() = channel.close()

    private suspend fun joinAsWifiClient(invite: Invite): Joined {
        val result = CompletableDeferred<Joined?>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                val host = properties.dhcpServerAddress ?: return
                fallbackUp = true
                result.complete(Joined(host, network, "normal Wi-Fi"))
            }
            override fun onLost(network: Network) { fallbackUp = false }
            override fun onUnavailable() { result.complete(null) }
        }
        val specifier = WifiNetworkSpecifier.Builder().setSsid(invite.networkName).setWpa2Passphrase(invite.passphrase).build()
        connectivity.requestNetwork(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(specifier).build(),
            callback, 45_000,
        )
        request = callback
        return result.await()
            ?: throw LinkException("Could not find or join the host's network. Move closer and check the host is still open.")
    }

    private fun requireWifi() {
        if (!wifi.isWifiEnabled) throw LinkException("Wi-Fi is off. Turn it on; it works in airplane mode too.")
    }

    private fun config(invite: Invite, band: Int?) = WifiP2pConfig.Builder()
        .setNetworkName(invite.networkName).setPassphrase(invite.passphrase)
        .apply { if (band != null) setGroupOperatingBand(band) }.build()

    private suspend fun createGroup(config: WifiP2pConfig) = action { p2p.createGroup(channel, config, it) }

    private suspend fun group(): WifiP2pGroup? = suspendCancellableCoroutine { c ->
        p2p.requestGroupInfo(channel) { if (c.isActive) c.resume(it) }
    }

    private suspend fun info(): WifiP2pInfo? = suspendCancellableCoroutine { c ->
        p2p.requestConnectionInfo(channel) { if (c.isActive) c.resume(it) }
    }

    /** Returns null on success, or a readable reason. */
    private suspend fun action(call: (WifiP2pManager.ActionListener) -> Unit): String? = suspendCancellableCoroutine { c ->
        call(object : WifiP2pManager.ActionListener {
            override fun onSuccess() { if (c.isActive) c.resume(null) }
            override fun onFailure(reason: Int) {
                if (c.isActive) c.resume(
                    when (reason) {
                        WifiP2pManager.BUSY -> "Wi-Fi is busy"
                        WifiP2pManager.P2P_UNSUPPORTED -> "Wi-Fi Direct is not supported"
                        WifiP2pManager.NO_PERMISSION -> "the Nearby devices permission is missing"
                        else -> "Android reported error $reason"
                    },
                )
            }
        })
    }
}

fun Joined.socket(): DatagramSocket = DatagramSocket().also { network?.bindSocket(it) }
