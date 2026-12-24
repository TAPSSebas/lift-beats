package app.liftbeats.spike

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.ParcelUuid
import app.liftbeats.link.Invite
import app.liftbeats.link.PacketLink
import app.liftbeats.link.RoomTag
import app.liftbeats.link.StreamLink
import app.liftbeats.link.UdpLink
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.concurrent.thread

/** A room that this phone can see. A room without a [host] name only welcomes people with an invite. */
class FoundRoom(
    val tag: ByteArray, val host: String?, val hasWifi: Boolean, val rssi: Int?, val seenAt: Long,
    internal val lan: InetSocketAddress? = null, internal val device: BluetoothDevice? = null, internal val psm: Int = 0,
) {
    val overBluetooth get() = device != null
    val key = tag.joinToString("") { "%02x".format(it) } + if (overBluetooth) "b" else "w"
}

/** What a hosting phone announces. */
data class Announcement(val invite: Invite, val name: String?, val hasWifi: Boolean, val port: Int)

/**
 * Finds rooms without the internet: over the Wi-Fi network both phones are on (or one phone's
 * hotspot), and over Bluetooth Low Energy, which also carries the voice when Wi-Fi cannot.
 */
@SuppressLint("MissingPermission") // MainActivity obtains permissions before any of this runs.
class Nearby(private val context: Context, private val log: (String) -> Unit) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val _rooms = MutableStateFlow<List<FoundRoom>>(emptyList())
    val rooms = _rooms.asStateFlow()

    val bluetoothReady get() = adapter?.isEnabled == true && adapter.bluetoothLeScanner != null

    // --- Announcing ---

    private var server: BluetoothServerSocket? = null
    private var advertiser: AdvertiseCallback? = null
    private var registration: NsdManager.RegistrationListener? = null

    /** Accepts Bluetooth friends until [stopAnnouncing]. Returns false if this phone cannot. */
    fun acceptBluetooth(onFriend: (PacketLink) -> Unit): Boolean {
        if (!bluetoothReady || adapter?.bluetoothLeAdvertiser == null) return false
        // Insecure means no Android pairing screen. Lift Beats encrypts everything itself.
        val s = try { adapter.listenUsingInsecureL2capChannel() } catch (e: IOException) { log("Bluetooth is not available: ${e.message}"); return false }
        server = s
        thread(name = "lift-bluetooth", isDaemon = true) {
            try { while (true) onFriend(s.accept().asLink()) } catch (_: IOException) { /* Closed. */ }
        }
        return true
    }

    /** Call again whenever something changes, and at least every hour, because the tag expires. */
    fun announce(a: Announcement) {
        stopAdvertising()
        val tag = RoomTag.of(a.invite)
        if (connectivity.wifiNetwork() != null) {
            val info = NsdServiceInfo().apply {
                serviceType = TYPE
                serviceName = a.name ?: "Lift Beats"
                port = a.port
                setAttribute("t", tag.joinToString("") { "%02x".format(it) })
                setAttribute("v", if (a.name != null) "1" else "0")
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(info: NsdServiceInfo) {}
                override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) = log("Cannot announce the room on Wi-Fi (error $error)")
                override fun onServiceUnregistered(info: NsdServiceInfo) {}
                override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) {}
            }
            registration = listener
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }
        val le = adapter?.takeIf { it.isEnabled }?.bluetoothLeAdvertiser ?: return
        val psm = server?.psm ?: return
        val flags = (if (a.hasWifi) HAS_WIFI else 0) or (if (a.name != null) WELCOMES else 0)
        val data = ByteBuffer.allocate(RoomTag.SIZE + 3).put(tag).putShort(psm.toShort()).put(flags.toByte()).array()
        val callback = object : AdvertiseCallback() {
            override fun onStartFailure(error: Int) = log("Cannot announce the room over Bluetooth (error $error)")
        }
        advertiser = callback
        le.startAdvertising(
            AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH).setConnectable(true).build(),
            AdvertiseData.Builder().addServiceData(SERVICE, data).build(),
            AdvertiseData.Builder().apply { a.name?.let { addManufacturerData(NO_COMPANY, it.shorten(MAX_BLE_NAME)) } }.build(),
            callback,
        )
    }

    private fun stopAdvertising() {
        registration?.let { runCatching { nsd.unregisterService(it) } }
        registration = null
        advertiser?.let { runCatching { adapter?.bluetoothLeAdvertiser?.stopAdvertising(it) } }
        advertiser = null
    }

    fun stopAnnouncing() {
        stopAdvertising()
        runCatching { server?.close() }
        server = null
    }

    // --- Looking ---

    private var scan: ScanCallback? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private val unresolved = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    /** Fills [rooms] until [stopLooking]. */
    fun look(wifi: Boolean = true, bluetooth: Boolean = true) {
        stopLooking()
        _rooms.value = emptyList()
        if (wifi && connectivity.wifiNetwork() != null) {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(type: String) {}
                override fun onDiscoveryStopped(type: String) {}
                override fun onStartDiscoveryFailed(type: String, error: Int) = log("Cannot look for rooms on Wi-Fi (error $error)")
                override fun onStopDiscoveryFailed(type: String, error: Int) {}
                override fun onServiceFound(info: NsdServiceInfo) { synchronized(unresolved) { unresolved += info }; resolveNext() }
                override fun onServiceLost(info: NsdServiceInfo) = _rooms.update { all -> all.filter { it.overBluetooth || it.host != info.serviceName } }
            }
            discovery = listener
            nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }
        if (bluetooth && bluetoothReady) {
            val callback = object : ScanCallback() {
                override fun onScanResult(type: Int, result: ScanResult) { result.toRoom()?.let(::found) }
                override fun onScanFailed(error: Int) = log("Cannot look for rooms over Bluetooth (error $error)")
            }
            scan = callback
            adapter!!.bluetoothLeScanner!!.startScan(
                listOf(ScanFilter.Builder().setServiceData(SERVICE, ByteArray(0)).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback,
            )
        }
    }

    fun stopLooking() {
        scan?.let { runCatching { adapter?.bluetoothLeScanner?.stopScan(it) } }
        scan = null
        discovery?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        discovery = null
        synchronized(unresolved) { unresolved.clear() }
    }

    private fun found(room: FoundRoom) = _rooms.update { all ->
        val now = System.currentTimeMillis()
        // Bluetooth has no goodbye, so rooms that went silent fade out.
        all.filter { it.key != room.key && (!it.overBluetooth || now - it.seenAt < FORGET_MS) } + room
    }

    private fun ScanResult.toRoom(): FoundRoom? {
        val b = ByteBuffer.wrap(scanRecord?.getServiceData(SERVICE)?.takeIf { it.size >= RoomTag.SIZE + 3 } ?: return null)
        val tag = ByteArray(RoomTag.SIZE).also(b::get)
        val psm = b.short.toInt() and 0xffff
        val flags = b.get().toInt()
        val name = scanRecord?.getManufacturerSpecificData(NO_COMPANY)?.let { String(it) }
        return FoundRoom(tag, if (flags and WELCOMES != 0) name ?: "A friend" else null, flags and HAS_WIFI != 0, rssi, System.currentTimeMillis(), device = device, psm = psm)
    }

    /** Older Android versions can only look up one address at a time. */
    @Suppress("DEPRECATION")
    private fun resolveNext() {
        val next = synchronized(unresolved) { if (resolving) return; unresolved.removeFirstOrNull()?.also { resolving = true } } ?: return
        fun done() { synchronized(unresolved) { resolving = false }; resolveNext() }
        nsd.resolveService(next, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, error: Int) = done()
            override fun onServiceResolved(info: NsdServiceInfo) {
                val tag = info.attributes["t"]?.let { String(it) }?.takeIf { it.length == RoomTag.SIZE * 2 }
                    ?.chunked(2)?.mapNotNull { it.toIntOrNull(16)?.toByte() }?.toByteArray()
                val address = info.host as? Inet4Address
                if (tag != null && tag.size == RoomTag.SIZE && address != null) {
                    val name = info.serviceName.takeIf { info.attributes["v"]?.let { v -> String(v) } == "1" }
                    found(FoundRoom(tag, name, true, null, System.currentTimeMillis(), lan = InetSocketAddress(address, info.port)))
                }
                done()
            }
        })
    }

    /** Looks for the room that [invite] belongs to. */
    suspend fun find(invite: Invite, timeoutMs: Long, wifi: Boolean = true, bluetooth: Boolean = true): FoundRoom? {
        look(wifi, bluetooth)
        return try {
            withTimeoutOrNull(timeoutMs) {
                rooms.first { all -> all.any { RoomTag.matches(it.tag, invite) } }.first { RoomTag.matches(it.tag, invite) }
            }
        } finally { stopLooking() }
    }

    /** Opens a link to [room]; returns it with the peer to talk to. */
    suspend fun open(room: FoundRoom): Pair<PacketLink, Any> = withContext(Dispatchers.IO) {
        if (room.lan != null) {
            val socket = DatagramSocket()
            // Without this, a phone with mobile data might send there instead.
            connectivity.wifiNetwork()?.bindSocket(socket)
            return@withContext UdpLink(socket) to room.lan
        }
        val socket = room.device!!.createInsecureL2capChannel(room.psm)
        val timer = CompletableDeferred<Unit>()
        // connect() has no time limit of its own; closing the socket ends it.
        val guard = thread(isDaemon = true) {
            try { Thread.sleep(CONNECT_MS); if (!timer.isCompleted) socket.close() } catch (_: InterruptedException) { /* Connected. */ }
        }
        try {
            socket.connect()
            timer.complete(Unit)
        } catch (e: IOException) {
            runCatching { socket.close() }
            throw LinkException("Bluetooth could not connect. Move closer and try again.")
        } finally { guard.interrupt() }
        socket.asLink() to StreamLink.PEER
    }

    private fun BluetoothSocket.asLink() = StreamLink(inputStream, outputStream) { close() }

    private companion object {
        const val TYPE = "_liftbeats._udp"
        val SERVICE = ParcelUuid(UUID.fromString("6c1f7a52-9d0e-4b57-8a3c-2f5b1e0d4c11"))
        /** Reserved for software without a Bluetooth company number. */
        const val NO_COMPANY = 0xFFFF
        const val HAS_WIFI = 1
        const val WELCOMES = 2
        const val MAX_BLE_NAME = 26
        const val FORGET_MS = 12_000L
        const val CONNECT_MS = 10_000L
    }
}

@Suppress("DEPRECATION") // The replacement needs a callback; one look is enough here.
fun ConnectivityManager.wifiNetwork(): Network? = allNetworks.firstOrNull {
    getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
}

/** Cuts to [max] bytes without splitting a character. */
private fun String.shorten(max: Int): ByteArray {
    var s = this
    while (s.toByteArray().size > max) s = s.substring(0, s.offsetByCodePoints(s.length, -1))
    return s.toByteArray()
}
