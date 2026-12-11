package com.quakemind.core.network.sunucu

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bağlı Wi-Fi ağı (A-5). İnternetsiz Wi-Fi'da Android varsayılan trafiği mobil veriye
 * bırakabilir; yerel sunucu istekleri bu ağın soketleriyle açılır ki laptopa gitsin.
 * İnternet doğrulaması (VALIDATED) aranmaz: laptopun erişim noktasında internet yoktur.
 */
@Singleton
class YerelAg @Inject constructor(@ApplicationContext context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val _wifi = MutableStateFlow<Network?>(null)
    val wifi: StateFlow<Network?> = _wifi.asStateFlow()

    init {
        val istek = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching {
            cm?.registerNetworkCallback(istek, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { _wifi.value = network }
                override fun onLost(network: Network) { if (_wifi.value == network) _wifi.value = null }
            })
        }
    }
}
