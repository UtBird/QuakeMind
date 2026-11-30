package com.quakemind.core.network.yerel

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.core.content.getSystemService
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.SocketFactory

/**
 * Yerel sunucu isteklerini Wi-Fi ağına bağlar (G-19).
 *
 * İnternetsiz erişim noktasında Android, internet doğrulanmadığı için varsayılan
 * trafiği mobil veriye bırakabilir; o zaman `10.42.0.1` gibi bir adrese mobil
 * veriden gidilmeye çalışılır ve sunucuya hiç ulaşılmaz. Bu sınıf internet
 * yeteneği ARAMADAN Wi-Fi ağını bulur ve soketleri o ağdan açar.
 *
 * Wi-Fi ağı her soket açılışında o anda sorulur (`guncelAg`). Eskiden yalnız ağ
 * geri çağrısı (`onAvailable`) dolduruyordu; geri çağrı ilk istekten SONRA
 * geldiğinde ilk deneme varsayılan ağdan (mobil veri) gidiyordu (30 Kasım 2026,
 * S24 Ultra, hotspot denemesi: istek sunucuya hiç ulaşmadı).
 *
 * Yalnız yerel sunucu istemcisi kullanır; canlı sunucu istekleri dokunulmadan
 * sistemin varsayılan ağından gider.
 */
@Singleton
class WifiAgi @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val cm: ConnectivityManager? get() = context.getSystemService()
    private val sonAg = AtomicReference<Network?>(null)
    @Volatile private var izleniyor = false

    /** Ağ değişikliklerini izlemeye başlar (bir kez). */
    fun izle() {
        if (izleniyor) return
        val cm = cm ?: return
        synchronized(this) {
            if (izleniyor) return
            val istek = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(istek, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { sonAg.set(network) }
                override fun onLost(network: Network) { sonAg.compareAndSet(network, null) }
            })
            izleniyor = true
        }
    }

    /**
     * Şu anki Wi-Fi ağı; yoksa null. Geri çağrıyı beklemez: sistemdeki ağlar
     * arasından Wi-Fi taşıyanı o anda bulur. Varsayılan ağ Wi-Fi ise o seçilir.
     */
    @Suppress("DEPRECATION") // allNetworks: bağlı bütün ağları geri çağrısız veren tek yol
    fun guncelAg(): Network? {
        val cm = cm ?: return sonAg.get()
        fun wifiMi(ag: Network) =
            cm.getNetworkCapabilities(ag)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        cm.activeNetwork?.takeIf(::wifiMi)?.let { return it.also(sonAg::set) }
        sonAg.get()?.takeIf(::wifiMi)?.let { return it }
        return cm.allNetworks.firstOrNull(::wifiMi)?.also(sonAg::set)
    }

    /** Her soketi açıldığı anda geçerli Wi-Fi ağından açan fabrika. */
    val soketFabrikasi: SocketFactory = object : SocketFactory() {
        private fun f(): SocketFactory = guncelAg()?.socketFactory ?: getDefault()
        override fun createSocket(): Socket = f().createSocket()
        override fun createSocket(host: String?, port: Int): Socket = f().createSocket(host, port)
        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
            f().createSocket(host, port, localHost, localPort)
        override fun createSocket(host: InetAddress?, port: Int): Socket = f().createSocket(host, port)
        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
            f().createSocket(address, port, localAddress, localPort)
    }
}
