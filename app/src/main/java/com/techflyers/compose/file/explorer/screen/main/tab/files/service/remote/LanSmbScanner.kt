package com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.*
import java.util.*
import java.util.concurrent.ConcurrentHashMap

class LanSmbScanner(private val context: Context) {
    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _servers = MutableStateFlow<List<LanSmbServer>>(emptyList())
    val servers: StateFlow<List<LanSmbServer>> = _servers.asStateFlow()

    private var scanJob: Job? = null
    private var nsdDiscoveryListener: NsdManager.DiscoveryListener? = null

    fun startScan(scope: CoroutineScope) {
        stopScan()
        _isScanning.value = true
        _servers.value = emptyList()

        val foundMap = ConcurrentHashMap<String, LanSmbServer>()

        fun emitServer(server: LanSmbServer) {
            val ip = server.address.hostAddress ?: return
            val existing = foundMap[ip]
            if (existing == null || (existing.host == ip && server.host != ip)) {
                foundMap[ip] = server
                val sorted = foundMap.values.sorted()
                _servers.value = sorted
            }
        }

        scanJob = scope.launch(Dispatchers.IO) {
            try {
                // 1. Start mDNS discovery (_smb._tcp)
                launch {
                    startMdnsDiscovery { emitServer(it) }
                }

                // 2. Scan local IPv4 subnets (NetBIOS + Port 445 TCP probe)
                val localAddresses = getLocalAddresses()
                val semaphore = Semaphore(40)
                coroutineScope {
                    for (localAddress in localAddresses) {
                        for (targetAddress in localAddress.getSubnetAddresses()) {
                            if (!isActive) break
                            launch {
                                semaphore.withPermit {
                                    probeAddress(targetAddress) { emitServer(it) }
                                }
                            }
                        }
                    }
                }
            } catch (_: CancellationException) {
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                withContext(NonCancellable) {
                    stopMdnsDiscovery()
                    _isScanning.value = false
                }
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        stopMdnsDiscovery()
        _isScanning.value = false
    }

    private suspend fun probeAddress(address: Inet4Address, onFound: (LanSmbServer) -> Unit) {
        // Strategy A: NetBIOS Name Service lookup (UDP 137)
        val netbiosHost = queryNetbiosName(address)

        if (!netbiosHost.isNullOrBlank()) {
            onFound(LanSmbServer(host = netbiosHost, address = address, discoveryMethod = "NetBIOS"))
            return
        }

        // Strategy B: Port 445 Direct TCP Socket Probe (Windows 10/11 & Linux Samba with NetBIOS disabled)
        val portOpen = withContext(Dispatchers.IO) {
            isPortOpen(address, 445, timeoutMs = 400)
        }

        if (portOpen) {
            var hostName = try {
                address.canonicalHostName
            } catch (_: Throwable) {
                null
            }
            if (hostName.isNullOrBlank() || hostName == address.hostAddress) {
                hostName = try {
                    address.hostName
                } catch (_: Throwable) {
                    null
                }
            }
            if (hostName.isNullOrBlank() || hostName == address.hostAddress) {
                hostName = "SMB Server (${address.hostAddress})"
            }

            onFound(LanSmbServer(host = hostName, address = address, discoveryMethod = "Port 445"))
        }
    }

    private fun isPortOpen(address: InetAddress, port: Int, timeoutMs: Int): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(address, port), timeoutMs)
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    /** NetBIOS node status (NBSTAT) query on UDP 137; returns the host's unique machine name. */
    private fun queryNetbiosName(address: InetAddress): String? {
        try {
            // Name "*" padded with zero bytes, type NBSTAT
            val request = nbnsRequest("*", pad = 0, type = 0x21, flags = 0)

            DatagramSocket().use { socket ->
                socket.soTimeout = 1000
                socket.send(DatagramPacket(request, request.size, address, 137))
                val buf = ByteArray(1024)
                val response = DatagramPacket(buf, buf.size)
                socket.receive(response)
                // Answer: header(12) + name(34) + type/class/ttl/rdlength(10), then a name count and 18-byte entries
                if (response.length <= 56) return null
                val count = buf[56].toInt() and 0xFF
                for (i in 0 until count) {
                    val o = 57 + i * 18
                    if (o + 18 > response.length) break
                    val suffix = buf[o + 15].toInt() and 0xFF
                    val isGroup = buf[o + 16].toInt() and 0x80 != 0
                    if (!isGroup && (suffix == 0x00 || suffix == 0x20)) {
                        return String(buf, o, 15, Charsets.ISO_8859_1).trim().ifEmpty { null }
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return null
    }

    companion object {
        /** NetBIOS name service request (RFC 1002): 12-byte header with one question, encoded name, class IN. */
        private fun nbnsRequest(name: String, pad: Int, type: Int, flags: Int): ByteArray {
            val request = ByteArray(50)
            request[1] = 0x01
            request[2] = (flags shr 8).toByte()
            request[3] = flags.toByte()
            request[5] = 0x01
            request[12] = 0x20
            // 16 raw bytes (name, padding, then the suffix 0x20 for "file server" or 0x00 for "*"), each split into two nibble letters
            for (i in 0 until 16) {
                val b = if (i == 15) (if (name == "*") 0 else 0x20) else name.getOrNull(i)?.code ?: pad
                request[13 + 2 * i] = ('A'.code + (b shr 4 and 0xF)).toByte()
                request[14 + 2 * i] = ('A'.code + (b and 0xF)).toByte()
            }
            request[47] = type.toByte()
            request[49] = 0x01
            return request
        }

        /** Broadcast NetBIOS name query, for bare server names ("NAS") that DNS cannot resolve. */
        fun resolveNetbiosName(name: String): InetAddress? {
            if (name.isEmpty() || name.length > 15 || name.contains('.') || name.contains(':')) return null
            try {
                // Flags: recursion desired + broadcast; type NB
                val request = nbnsRequest(name.uppercase(Locale.ROOT), pad = 0x20, type = 0x20, flags = 0x0110)
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    socket.soTimeout = 2000
                    socket.send(DatagramPacket(request, request.size, InetAddress.getByName("255.255.255.255"), 137))
                    val buf = ByteArray(576)
                    val response = DatagramPacket(buf, buf.size)
                    socket.receive(response)
                    // Positive answer: header(12) + name(34) + type/class/ttl/rdlength(10) + NB flags(2), then the IPv4 address
                    if (response.length < 62 || buf[3].toInt() and 0x0F != 0) return null
                    return InetAddress.getByAddress(buf.copyOfRange(58, 62))
                }
            } catch (_: Throwable) {
            }
            return null
        }
    }

    private fun startMdnsDiscovery(onFound: (LanSmbServer) -> Unit) {
        try {
            val nsdManager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
                ?: return

            nsdDiscoveryListener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (serviceInfo.serviceType.contains("_smb._tcp")) {
                        try {
                            nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}

                                override fun onServiceResolved(resolved: NsdServiceInfo) {
                                    val resolvedAddress = resolved.host
                                    if (resolvedAddress != null) {
                                        val host = resolved.serviceName.ifBlank { resolvedAddress.hostAddress ?: "" }
                                        onFound(LanSmbServer(host = host, address = resolvedAddress, discoveryMethod = "mDNS"))
                                    }
                                }
                            })
                        } catch (_: Throwable) {
                        }
                    }
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    try {
                        nsdManager.stopServiceDiscovery(this)
                    } catch (_: Throwable) {}
                }
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }

            nsdManager.discoverServices("_smb._tcp", NsdManager.PROTOCOL_DNS_SD, nsdDiscoveryListener)
        } catch (_: Throwable) {
        }
    }

    private fun stopMdnsDiscovery() {
        val listener = nsdDiscoveryListener ?: return
        nsdDiscoveryListener = null
        try {
            val nsdManager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
            nsdManager?.stopServiceDiscovery(listener)
        } catch (_: Throwable) {
        }
    }

    private fun getLocalAddresses(): List<Inet4Address> {
        val result = mutableListOf<Inet4Address>()
        try {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val wifiIp = wifiManager?.connectionInfo?.ipAddress ?: 0
            if (wifiIp != 0) {
                val bytes = byteArrayOf(
                    (wifiIp and 0xff).toByte(),
                    ((wifiIp shr 8) and 0xff).toByte(),
                    ((wifiIp shr 16) and 0xff).toByte(),
                    ((wifiIp shr 24) and 0xff).toByte()
                )
                val addr = InetAddress.getByAddress(bytes)
                if (addr is Inet4Address && addr.isSiteLocalAddress) {
                    result.add(addr)
                }
            }
        } catch (_: Throwable) {
        }

        try {
            for (networkInterface in NetworkInterface.getNetworkInterfaces()) {
                if (!networkInterface.isUp || networkInterface.isLoopback) continue
                for (addr in networkInterface.inetAddresses) {
                    if (addr is Inet4Address && addr.isSiteLocalAddress && !result.contains(addr)) {
                        result.add(addr)
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return result
    }

    private fun Inet4Address.getSubnetAddresses(): Sequence<Inet4Address> = sequence {
        val addressBytes = address.clone()
        for (i in 0..99) {
            for (j in 0..2) {
                val lastBit = 100 * j + i
                if (lastBit in 1..254) {
                    addressBytes[3] = lastBit.toByte()
                    try {
                        val genAddr = InetAddress.getByAddress(addressBytes) as? Inet4Address
                        if (genAddr != null) {
                            yield(genAddr)
                        }
                    } catch (_: Throwable) {
                    }
                }
            }
        }
    }
}
