package org.wayland.llamaprogrammer

import android.content.Context
import android.net.ConnectivityManager
import org.wayland.commoncore.LlamaServerContract
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL

/**
 * Detector nativo de IP na rede local (Wi-Fi/Hotspot) e portas HTTP ativas do llamafile/llama-server.
 * Opera diretamente via ConnectivityManager, NetworkInterface e /proc/net/tcp sem depender de PRoot.
 */
class EndpointDetector(private val context: Context) {

    data class LlamafileEndpointDetection(
        val lanIps: List<String>,
        val primaryLanIp: String?,
        val activePort: Int?,
        val listeningPorts: List<Int>,
        val lanReachable: Boolean,
        val source: String,
        val summaryUrl: String
    )

    fun getLanIpAddresses(): List<String> {
        val ips = LinkedHashSet<String>()
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork
            val linkProps = cm?.getLinkProperties(network)
            linkProps?.linkAddresses?.forEach { la ->
                val addr = la.address
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    val host = addr.hostAddress
                    if (!host.isNullOrBlank()) ips.add(host)
                }
            }
        } catch (_: Exception) {}

        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress
                        if (!host.isNullOrBlank()) ips.add(host)
                    }
                }
            }
        } catch (_: Exception) {}

        return ips.sortedBy { ip ->
            when {
                ip.startsWith("192.168.") -> 0
                ip.startsWith("10.") -> 1
                ip.startsWith("172.") -> 2
                else -> 3
            }
        }
    }

    private fun readListeningPortsFromProc(): Pair<List<Int>, Set<Int>> {
        val allPorts = LinkedHashSet<Int>()
        val wildcardPorts = LinkedHashSet<Int>()
        listOf("/proc/net/tcp", "/proc/net/tcp6").forEach { path ->
            try {
                val f = File(path)
                if (!f.canRead()) return@forEach
                f.readLines().drop(1).forEach { line ->
                    val cols = line.trim().split(Regex("\\s+"))
                    if (cols.size >= 4 && cols[3] == "0A") { // TCP_LISTEN
                        val localParts = cols[1].split(":")
                        if (localParts.size == 2) {
                            val port = localParts[1].toIntOrNull(16)
                            val addrHex = localParts[0]
                            if (port != null && port in 1024..65535) {
                                allPorts.add(port)
                                val isWildcard = addrHex == "00000000" ||
                                    addrHex == "00000000000000000000000000000000"
                                if (isWildcard) wildcardPorts.add(port)
                            }
                        }
                    }
                }
            } catch (_: Exception) {}
        }
        return allPorts.toList() to wildcardPorts
    }

    private fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int = 200): Boolean {
        return try {
            Socket().use { sock ->
                sock.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun probeLlamaHttpEndpoint(host: String, port: Int): Boolean {
        val paths = listOf(LlamaServerContract.HEALTH_PATH, LlamaServerContract.MODELS_PATH, "/")
        for (path in paths) {
            try {
                val conn = (URL("http://$host:$port$path").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 280
                    readTimeout = 350
                    requestMethod = "GET"
                }
                val code = conn.responseCode
                val serverHdr = conn.getHeaderField("Server")?.lowercase() ?: ""
                val bodyPreview = runCatching {
                    (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.bufferedReader()?.readText()?.take(256)?.lowercase() ?: ""
                }.getOrNull() ?: ""
                conn.disconnect()
                if (path == LlamaServerContract.HEALTH_PATH && code in 200..299) return true
                if (path == LlamaServerContract.MODELS_PATH && code == 200 &&
                    (bodyPreview.contains("model") || bodyPreview.contains("data") || bodyPreview.contains("gguf"))
                ) return true
                if (serverHdr.contains("llama") || bodyPreview.contains("llamafile") || bodyPreview.contains("llama.cpp")) {
                    return true
                }
            } catch (_: Exception) {}
        }
        return false
    }

    fun detectLlamafileEndpoint(preferredPort: Int = LlamaServerContract.DEFAULT_PORT): LlamafileEndpointDetection {
        val lanIps = getLanIpAddresses()
        val primaryIp = lanIps.firstOrNull()
        val (procPorts, wildcardPorts) = readListeningPortsFromProc()

        val candidates = LinkedHashSet<Int>()
        if (LlamaProgrammerService.isServerRunning) candidates.add(LlamaProgrammerService.serverPort)
        if (LlamaProgrammerService.isForwarderRunning) {
            candidates.add(LlamaProgrammerService.forwarderTargetPort)
            candidates.add(LlamaProgrammerService.forwarderPublicPort)
        }
        candidates.add(preferredPort)
        listOf(8080, 8081, 8082, 8000, 11434, 5000, 3000).forEach { candidates.add(it) }
        procPorts.forEach { candidates.add(it) }

        var detectedPort: Int? = null
        var source = "nenhum servidor ativo"
        for (p in candidates) {
            if (isTcpPortOpen("127.0.0.1", p, 180) && probeLlamaHttpEndpoint("127.0.0.1", p)) {
                detectedPort = p
                source = when {
                    LlamaProgrammerService.isServerRunning && LlamaProgrammerService.serverPort == p ->
                        "2º plano (LlamaProgrammerService)"
                    procPorts.contains(p) -> "Termux / Processo local (:$p)"
                    else -> "HTTP /health (:$p)"
                }
                break
            }
        }

        if (detectedPort == null) {
            val fallbackOpen = procPorts.firstOrNull { it in setOf(preferredPort, 8080, 8081, 8082, 8000, 11434) }
            if (fallbackOpen != null) {
                detectedPort = fallbackOpen
                source = "TCP LISTEN (:$fallbackOpen)"
            }
        }

        val effectivePort = detectedPort ?: if (LlamaProgrammerService.isServerRunning) {
            LlamaProgrammerService.serverPort
        } else {
            null
        }
        val lanReachable = if (effectivePort != null) {
            (LlamaProgrammerService.isForwarderRunning && LlamaProgrammerService.forwarderTargetPort == effectivePort) ||
                wildcardPorts.contains(effectivePort) ||
                (primaryIp != null && isTcpPortOpen(primaryIp, effectivePort, 180))
        } else {
            false
        }

        val portForUrl = effectivePort ?: preferredPort
        val urlHost = primaryIp ?: "127.0.0.1"
        return LlamafileEndpointDetection(
            lanIps = lanIps,
            primaryLanIp = primaryIp,
            activePort = effectivePort,
            listeningPorts = procPorts,
            lanReachable = lanReachable,
            source = source,
            summaryUrl = "http://$urlHost:$portForUrl"
        )
    }
}
