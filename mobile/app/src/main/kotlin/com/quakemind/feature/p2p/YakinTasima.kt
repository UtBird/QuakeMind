package com.quakemind.feature.p2p

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import com.quakemind.core.data.p2p.P2pDeposu
import com.quakemind.core.data.p2p.P2pOturumu
import com.quakemind.sync.scheduler.SyncScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** Ekranda yazılan P2P durumu. */
sealed interface YakinDurum {
    data object Kapali : YakinDurum
    data object IzinYok : YakinDurum
    /** Play Hizmetleri yok ya da eski (bazı Huawei'ler): Nearby çalışmaz. */
    data object HizmetYok : YakinDurum
    data class Aciyor(val baglanti: Int) : YakinDurum
    data class Hata(val neden: String) : YakinDurum
}

/** P2P için gereken çalışma zamanı izinleri (A-P10). */
fun yakinIzinleri(): Array<String> = when {
    Build.VERSION.SDK_INT >= 33 -> arrayOf(
        Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE,
        Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.NEARBY_WIFI_DEVICES,
    )
    Build.VERSION.SDK_INT >= 31 -> arrayOf(
        Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE,
        Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION,
    )
    else -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
}

fun yakinIzinVar(context: Context) = yakinIzinleri().all {
    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
}

/** Pil %20 altında ve şarjda değilse yalnız kendi zarfı taşınır (A-P9). */
fun pilDusuk(context: Context): Boolean {
    val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
    val seviye = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val olcek = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    val sarj = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    if (seviye < 0 || olcek <= 0) return false
    return !sarj && seviye * 100 / olcek < 20
}

/**
 * Nearby Connections (`P2P_CLUSTER`) üstünde telefonlar arası taşıma (A-P1). Aynı anda hem duyurur
 * hem arar; karşılaşan iki telefon [P2pOturumu] ile değiş-tokuş eder ve ayrılır. Uç adı rastgele,
 * her açılışta değişir (sözleşme §7: kalıcı kimlik yayınlanmaz). Bağlantı onayı otomatiktir: içerik
 * şifreli ve imzalı, kabul edilen zarf yine doğrulanır.
 *
 * Yalnız uygulama ön plandayken ve kullanıcı açtıysa çalışır; arka plan hizmeti yok (DEVIR §4.3).
 * **Gerçek iki telefonda sınanmadı**: protokol sahte taşımayla sınandı (P2pDeposuTest).
 */
@Singleton
class YakinTasima @Inject constructor(
    @ApplicationContext private val context: Context,
    private val depo: P2pDeposu,
    private val zamanlayici: SyncScheduler,
) {
    private val _durum = MutableStateFlow<YakinDurum>(YakinDurum.Kapali)
    val durum: StateFlow<YakinDurum> = _durum.asStateFlow()

    private val _karsilasma = MutableStateFlow(0)
    /** Bu açılışta değiş-tokuş yapılan telefon sayısı. */
    val karsilasma: StateFlow<Int> = _karsilasma.asStateFlow()

    suspend fun calis() {
        if (!yakinIzinVar(context)) { _durum.value = YakinDurum.IzinYok; return }
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) != ConnectionResult.SUCCESS) {
            _durum.value = YakinDurum.HizmetYok; return
        }
        val istemci = Nearby.getConnectionsClient(context)
        val ad = "qm-" + Random.nextInt(0x10000, 0xFFFFF).toString(16)
        val oturumlar = mutableMapOf<String, P2pOturumu>()
        val sonGorulen = mutableMapOf<String, Long>()
        val gelenler = Channel<Pair<String, ByteArray>>(Channel.UNLIMITED)
        val zamanlayicilar = mutableMapOf<String, Job>()

        coroutineScope {
            val kapsam: CoroutineScope = this
            fun gonder(uc: String, mesajlar: List<ByteArray>) =
                mesajlar.forEach { istemci.sendPayload(uc, Payload.fromBytes(it)) }

            fun kapat(uc: String) {
                istemci.disconnectFromEndpoint(uc)
                oturumlar.remove(uc)?.let { o -> if (o.alinan > 0) zamanlayici.scheduleP2pSync() }
                zamanlayicilar.remove(uc)?.cancel()
                _durum.value = YakinDurum.Aciyor(oturumlar.size)
            }

            val yasam = object : ConnectionLifecycleCallback() {
                override fun onConnectionInitiated(uc: String, bilgi: ConnectionInfo) {
                    istemci.acceptConnection(uc, object : PayloadCallback() {
                        override fun onPayloadReceived(uc: String, yuk: Payload) {
                            yuk.asBytes()?.let { gelenler.trySend(uc to it) }
                        }
                        override fun onPayloadTransferUpdate(uc: String, g: PayloadTransferUpdate) {}
                    })
                }

                override fun onConnectionResult(uc: String, sonuc: ConnectionResolution) {
                    if (!sonuc.status.isSuccess) return
                    val o = P2pOturumu(depo) { pilDusuk(context) }
                    oturumlar[uc] = o
                    sonGorulen[uc] = System.currentTimeMillis()
                    _karsilasma.value++
                    _durum.value = YakinDurum.Aciyor(oturumlar.size)
                    kapsam.launch(Dispatchers.IO) { gonder(uc, listOf(o.acilis())) }
                    // Değiş-tokuş takılırsa bağlantı açık kalmasın.
                    zamanlayicilar[uc] = kapsam.launch { delay(OTURUM_SURESI_MS); kapat(uc) }
                }

                override fun onDisconnected(uc: String) {
                    oturumlar.remove(uc)?.let { o -> if (o.alinan > 0) zamanlayici.scheduleP2pSync() }
                    zamanlayicilar.remove(uc)?.cancel()
                    _durum.value = YakinDurum.Aciyor(oturumlar.size)
                }
            }

            val kesif = object : EndpointDiscoveryCallback() {
                override fun onEndpointFound(uc: String, bilgi: DiscoveredEndpointInfo) {
                    if (bilgi.serviceId != SERVIS) return
                    val son = sonGorulen[uc]
                    if (son != null && System.currentTimeMillis() - son < YENIDEN_KARSILASMA_MS) return
                    // İki taraf aynı anda istemesin: adı küçük olan ister.
                    if (ad > bilgi.endpointName) return
                    istemci.requestConnection(ad, uc, yasam)
                }
                override fun onEndpointLost(uc: String) {}
            }

            // Gelen mesajlar tek sırada işlenir (oturum durumu yarışmasın).
            launch(Dispatchers.IO) {
                for ((uc, bayt) in gelenler) {
                    val o = oturumlar[uc] ?: continue
                    runCatching { gonder(uc, o.gelen(bayt)) }
                    if (o.karsiBitti) {
                        // Karşının "bitti"si envanterimize yanıttır; bizimki de onun envanterine
                        // yanıt olarak çoktan sıraya girdi. Gönderimin bitmesi için kısa bekleme;
                        // yarım kalan zarf sonraki karşılaşmada yeniden gider (mid tekrarı yok sayılır).
                        delay(3_000)
                        kapat(uc)
                    }
                }
            }

            val strateji = Strategy.P2P_CLUSTER
            try {
                istemci.startAdvertising(ad, SERVIS, yasam, AdvertisingOptions.Builder().setStrategy(strateji).build()).await()
                istemci.startDiscovery(SERVIS, kesif, DiscoveryOptions.Builder().setStrategy(strateji).build()).await()
                _durum.value = YakinDurum.Aciyor(0)
                awaitCancellation()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _durum.value = YakinDurum.Hata(baslatmaHatasi(e))
            } finally {
                istemci.stopAdvertising()
                istemci.stopDiscovery()
                istemci.stopAllEndpoints()
                gelenler.close()
                if (_durum.value is YakinDurum.Aciyor) _durum.value = YakinDurum.Kapali
            }
        }
    }

    private suspend fun <T> com.google.android.gms.tasks.Task<T>.await(): T =
        kotlinx.coroutines.suspendCancellableCoroutine { d ->
            addOnSuccessListener { d.resumeWith(Result.success(it)) }
            addOnFailureListener { d.resumeWith(Result.failure(it)) }
        }

    private companion object {
        const val SERVIS = "com.quakemind.p2p.v1"
        const val OTURUM_SURESI_MS = 60_000L
        const val YENIDEN_KARSILASMA_MS = 5 * 60_000L
    }
}

/**
 * Nearby başlatma hatası afetzedenin anlayacağı dile çevrilir (telefonda bulundu, 10 Aralık:
 * Bluetooth kapalıyken ekranda "8007: STATUS_RADIO_ERROR" yazıyordu).
 */
internal fun baslatmaHatasi(e: Exception): String {
    val kod = (e as? com.google.android.gms.common.api.ApiException)?.statusCode
    return when (kod) {
        com.google.android.gms.nearby.connection.ConnectionsStatusCodes.STATUS_RADIO_ERROR ->
            "Bluetooth kapalı. Bluetooth'u açıp bu anahtarı kapatıp yeniden açın."
        com.google.android.gms.nearby.connection.ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH,
        com.google.android.gms.nearby.connection.ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH_ADMIN,
        com.google.android.gms.nearby.connection.ConnectionsStatusCodes.MISSING_PERMISSION_ACCESS_WIFI_STATE,
        com.google.android.gms.nearby.connection.ConnectionsStatusCodes.MISSING_PERMISSION_CHANGE_WIFI_STATE,
        com.google.android.gms.nearby.connection.ConnectionsStatusCodes.MISSING_PERMISSION_ACCESS_COARSE_LOCATION ->
            "Yakındaki cihaz izni eksik. Ayarlar › Uygulamalar › QuakeMind › İzinler'den açın."
        null -> "Yakındaki telefonlar aranamadı."
        else -> "Yakındaki telefonlar aranamadı (kod $kod). Bluetooth ve Wi-Fi açık mı?"
    }
}
