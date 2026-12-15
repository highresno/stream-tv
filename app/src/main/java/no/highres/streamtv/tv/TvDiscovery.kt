package no.highres.streamtv.tv

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import no.highres.streamtv.core.airplay.AirPlayReceiver
import java.net.Inet4Address
import java.net.InetAddress
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceListener

/** Finds AirPlay receivers on the Wi-Fi with mDNS. Runs only while someone is looking. */
class TvDiscovery(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _tvs = MutableStateFlow<List<AirPlayReceiver>>(emptyList())
    val tvs: StateFlow<List<AirPlayReceiver>> = _tvs
    private var jmdns: JmDNS? = null
    private var lock: WifiManager.MulticastLock? = null
    private var stopJob: Job? = null
    private var users = 0

    private val listener = object : ServiceListener {
        override fun serviceAdded(event: ServiceEvent) {
            event.dns.requestServiceInfo(event.type, event.name, 3000)
        }
        override fun serviceRemoved(event: ServiceEvent) {
            _tvs.value = _tvs.value.filterNot { it.name == event.name }
        }
        override fun serviceResolved(event: ServiceEvent) {
            val info = event.info
            val host = info.inet4Addresses.firstOrNull()?.hostAddress ?: return
            val txt = info.propertyNames.toList().associateWith { info.getPropertyString(it) ?: "" }
            val tv = AirPlayReceiver.fromTxt(info.name, host, info.port, txt)
            if (!tv.supportsVideo) return
            _tvs.value = (_tvs.value.filterNot { it.id == tv.id } + tv).sortedBy { it.name }
        }
    }

    /** Start (or keep) searching. Pair every [acquire] with a [release]. */
    @Synchronized
    fun acquire() {
        users++
        stopJob?.cancel()
        if (jmdns != null) return
        scope.launch { start() }
    }

    @Synchronized
    fun release() {
        users = (users - 1).coerceAtLeast(0)
        if (users == 0) {
            stopJob?.cancel()
            stopJob = scope.launch { delay(60_000); stop() }
        }
    }

    private fun start() {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val ip = wifiAddress() ?: return
        synchronized(this) {
            if (jmdns != null) return
            lock = wifi.createMulticastLock("streamtv-mdns").apply { setReferenceCounted(false); acquire() }
            jmdns = runCatching { JmDNS.create(ip, "streamtv") }.getOrNull()?.also {
                it.addServiceListener(TYPE, listener)
            }
        }
    }

    @Synchronized
    private fun stop() {
        jmdns?.let { j -> runCatching { j.removeServiceListener(TYPE, listener); j.close() } }
        jmdns = null
        lock?.let { runCatching { it.release() } }
        lock = null
    }

    /** IPv4 address of the Wi-Fi (or ethernet) network, or null when not on a local network. */
    fun wifiAddress(): InetAddress? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.allNetworks.firstOrNull { n ->
            cm.getNetworkCapabilities(n)?.let {
                it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            } == true
        } ?: return null
        val lp: LinkProperties = cm.getLinkProperties(network) ?: return null
        return lp.linkAddresses.map { it.address }.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
    }

    companion object {
        private const val TYPE = "_airplay._tcp.local."
    }
}
