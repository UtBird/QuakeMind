package com.quakemind.feature.sos

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.model.GeoPoint
import com.quakemind.core.data.sos.SosDenemesi
import com.quakemind.core.data.sos.SosKuyrugu
import com.quakemind.core.data.sos.YerDeposu
import com.quakemind.core.data.sos.Yerler
import com.quakemind.core.data.sos.yerAra
import com.quakemind.core.model.Ihtiyac
import com.quakemind.core.model.SecilebilirYer
import com.quakemind.core.model.SosDurumu
import com.quakemind.core.model.SosIstegi
import com.quakemind.core.model.SosKaydi
import com.quakemind.core.model.SosKonumKaynagi
import com.quakemind.core.model.SosKuyrukDurumu
import com.quakemind.core.network.monitor.NetworkMonitor
import com.quakemind.sync.scheduler.SyncScheduler
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlin.math.roundToInt
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import javax.inject.Inject

data class SosUiState(
    val location: GeoPoint? = null,
    val accuracyMeters: Float? = null,
    val locationTimeMillis: Long? = null,
    val isLocating: Boolean = false,
    /** GPS yoksa seçilen yer (G-09). GPS konumu alınınca temizlenir. */
    val selectedPlace: SecilebilirYer? = null,
    val status: SosDurumu? = null,
    val peopleCount: Int = 1,
    val needs: Set<Ihtiyac> = emptySet(),
    val note: String = "",
    val isSending: Boolean = false,
    /** Bu hesabın son SOS'u (kuyruktan): bekliyor, gönderildi ya da reddedildi. */
    val lastSos: SosKaydi? = null,
    /** Son SOS'un P2P zarfı varsa verildiği telefon sayısı (A-P11); zarf yoksa null. */
    val p2pIletilen: Int? = null,
    /** Bekleyen SOS için P2P zarfı üretilemedi: telefon hiç sunucuya bağlanmadı, proje anahtarı yok. */
    val p2pAnahtarYok: Boolean = false,
    val error: String? = null,
    val places: Yerler? = null,
    val placesLoading: Boolean = false,
    val placeQuery: String = "",
) {
    val placeResults: List<SecilebilirYer>
        get() = places?.liste?.let { yerAra(it, placeQuery, sinir = 20) }.orEmpty()
    val hasLocation: Boolean get() = location != null || selectedPlace != null

    /** Gösterilecek son SOS: bekleyen hep, sonuçlanmış olan 24 saat. */
    val visibleSos: SosKaydi?
        get() = lastSos?.takeIf {
            it.durum == SosKuyrukDurumu.BEKLIYOR || it.durum == SosKuyrukDurumu.GONDERILIYOR ||
                System.currentTimeMillis() - it.olusturma < 24L * 60 * 60 * 1000
        }
}

@HiltViewModel
class SosViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val queue: SosKuyrugu,
    private val placeStore: YerDeposu,
    private val syncScheduler: SyncScheduler,
    networkMonitor: NetworkMonitor,
    private val p2p: com.quakemind.core.data.p2p.P2pDeposu,
) : ViewModel() {
    private val _state = MutableStateFlow(SosUiState())
    val state = _state.asStateFlow()

    /** Basıldığında GPS eskiydi: yeni konum gelince SOS kendiliğinden gider. */
    private var sendAfterLocating = false

    init {
        viewModelScope.launch {
            queue.izle().collect { list ->
                val son = list.firstOrNull()
                _state.update { it.copy(lastSos = son) }
                // Doğrudan gitti: bu telefon zarfını teslim etmez (yine de yayılabilir).
                if (son != null && son.durum != SosKuyrukDurumu.BEKLIYOR && son.durum != SosKuyrukDurumu.GONDERILIYOR) {
                    runCatching { p2p.sosDogrudanGitti(son.yerelId) }
                }
            }
        }
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(queue.izle(), p2p.kendiZarflari()) { liste, zarflar ->
                val son = liste.firstOrNull()
                zarflar.firstOrNull { it.sosYerelId != null && it.sosYerelId == son?.yerelId }?.iletilen
            }.collect { n -> _state.update { it.copy(p2pIletilen = n) } }
        }
        // Bağlantı gelince bekleyen SOS hemen gider; işçiyi beklemez. Yoklama değil, olay.
        viewModelScope.launch {
            networkMonitor.isOnline.distinctUntilChanged().filter { it }.collect { flushQueue() }
        }
    }

    fun selectStatus(status: SosDurumu) =
        _state.update { it.copy(status = if (it.status == status) null else status) }

    fun changePeople(delta: Int) =
        _state.update { it.copy(peopleCount = (it.peopleCount + delta).coerceIn(1, 500)) }

    fun toggleNeed(need: Ihtiyac) =
        _state.update { it.copy(needs = if (need in it.needs) it.needs - need else it.needs + need) }

    fun changeNote(text: String) = _state.update { it.copy(note = text.take(500)) }

    fun changePlaceQuery(text: String) = _state.update { it.copy(placeQuery = text.take(60)) }

    fun selectPlace(place: SecilebilirYer?) = _state.update {
        it.copy(selectedPlace = place, placeQuery = "", error = null)
    }

    /** GPS alınamazsa mahalle listesi (telefondaki kopya da olur). */
    fun loadPlaces() {
        if (_state.value.placesLoading || _state.value.places?.kaynak == Yerler.Kaynak.SUNUCU) return
        viewModelScope.launch {
            _state.update { it.copy(placesLoading = true) }
            val places = placeStore.yerler()
            _state.update { it.copy(places = places, placesLoading = false) }
        }
    }

    fun requestCurrentLocation() {
        if (_state.value.isLocating || _state.value.isSending) return
        viewModelScope.launch {
            _state.update { it.copy(isLocating = true, location = null, locationTimeMillis = null, error = null) }
            try {
                val location = withTimeout(20_000) { acquireLocation() }
                    ?: throw IllegalStateException("Konum sağlayıcısı yeni konum üretemedi.")
                // Only use a fresh provider fix. Do not silently send a cached location.
                if (System.currentTimeMillis() - location.time > 120_000) {
                    throw IllegalStateException("GPS konumu güncel değil.")
                }
                _state.update {
                    it.copy(
                        location = GeoPoint(location.latitude, location.longitude),
                        accuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
                        locationTimeMillis = location.time,
                        selectedPlace = null,
                        isLocating = false,
                        error = null,
                    )
                }
                if (sendAfterLocating) {
                    sendAfterLocating = false
                    sendSos()
                }
            } catch (cancel: CancellationException) {
                sendAfterLocating = false
                _state.update { it.copy(isLocating = false) }
                throw cancel
            } catch (_: Exception) {
                sendAfterLocating = false
                _state.update {
                    it.copy(
                        isLocating = false,
                        error = "Güncel konum alınamadı. Mahalleni seçerek de SOS gönderebilirsin; hayati tehlikede 112'yi ara.",
                    )
                }
                loadPlaces()
            }
        }
    }

    fun sendSos() {
        val snapshot = _state.value
        if (snapshot.isSending) return
        val request = buildRequest(snapshot) ?: return
        viewModelScope.launch {
            _state.update { it.copy(isSending = true, error = null) }
            try {
                val result = queue.bas(request)
                if (result is SosDenemesi.Bekliyor) {
                    syncScheduler.scheduleSosSync()
                    // A-P3: sunucuya ulaşamadı; yakındaki telefonlara verilecek imzalı, şifreli zarf.
                    val yuk = com.quakemind.core.data.p2p.sosYuku(
                        lat = request.lat, lon = request.lon, oncelik = request.oncelik, durumSecildi = request.durumSecildi,
                        konumZamani = if (request.konumKaynagi == SosKonumKaynagi.GPS.kod) snapshot.locationTimeMillis else null,
                        konumDogrulukM = request.konumDogrulukM, metin = request.metin, kisiSayisi = request.kisiSayisi,
                        ihtiyaclar = request.ihtiyaclar,
                    )
                    val zarf = runCatching { p2p.kendiZarfi("sos", yuk, result.kayit.yerelId) }.getOrNull()
                    _state.update { it.copy(p2pAnahtarYok = zarf == null) }
                }
                _state.update { it.copy(isSending = false) }
            } catch (cancel: CancellationException) {
                _state.update { it.copy(isSending = false) }
                throw cancel
            } catch (e: Exception) {
                _state.update {
                    it.copy(isSending = false, error = e.message ?: "SOS kaydedilemedi. 112'yi arayın veya SMS hazırlayın.")
                }
            }
        }
    }

    /** Bekleyen SOS'u şimdi dener (ekrandaki "Şimdi dene"). */
    fun retryNow() {
        viewModelScope.launch { flushQueue() }
    }

    /** Gönderilmemiş SOS'tan vazgeçer. Gönderilmiş SOS sunucuda kalır. */
    fun cancelPending(localId: String) {
        viewModelScope.launch { queue.sil(localId) }
    }

    private suspend fun flushQueue() {
        try {
            if (queue.bekleyenleriGonder()) syncScheduler.scheduleSosSync()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            syncScheduler.scheduleSosSync()
        }
    }

    private fun buildRequest(snapshot: SosUiState): SosIstegi? {
        val gps = snapshot.location
        val place = snapshot.selectedPlace
        val status = snapshot.status
        val common = { lat: Double, lon: Double, source: SosKonumKaynagi, accuracy: Int?, placeName: String? ->
            SosIstegi(
                lat = lat,
                lon = lon,
                oncelik = status?.oncelik ?: SosDurumu.MAHSUR.oncelik,
                durumSecildi = status != null,
                konumKaynagi = source.kod,
                konumDogrulukM = accuracy,
                mahalle = placeName,
                kisiSayisi = snapshot.peopleCount,
                ihtiyaclar = snapshot.needs.map { it.kod }.sorted(),
                metin = snapshot.note.trim().ifBlank { null },
            )
        }
        if (gps != null) {
            val measuredAt = snapshot.locationTimeMillis ?: return null
            if (System.currentTimeMillis() - measuredAt > 120_000) {
                // Eski konumla gönderilmez; konum yenilenir ve SOS ardından kendiliğinden gider.
                _state.update { it.copy(error = "Konum 2 dakikadan eski; yenileniyor, ardından SOS gönderilecek.") }
                sendAfterLocating = true
                requestCurrentLocation()
                return null
            }
            return common(gps.latitude, gps.longitude, SosKonumKaynagi.GPS, snapshot.accuracyMeters?.roundToInt(), null)
        }
        if (place != null) return common(place.lat, place.lon, SosKonumKaynagi.MAHALLE, null, place.ad)
        _state.update { it.copy(error = "SOS için konum gerekli: GPS konumunu al ya da mahalleni seç.") }
        return null
    }

    /**
     * GPS ve ağ konumu aynı anda istenir (telefonda bulundu, 10 Aralık: kapalı alanda GPS 20 sn'de
     * konum vermedi, ağ konumu ±18 m verdi). İlk gelen konum ±30 m ya da daha iyiyse o; değilse
     * daha iyisi için en çok 6 sn daha beklenir. Doğruluk SOS'la gider, ekip görür.
     */
    @SuppressLint("MissingPermission")
    private suspend fun acquireLocation(): Location? = kotlinx.coroutines.coroutineScope {
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) throw SecurityException("Konum izni verilmedi.")
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = buildList {
            if (fine && manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
            if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
        }
        if (providers.isEmpty()) throw IllegalStateException("Konum servisi kapalı.")
        val fixes = kotlinx.coroutines.channels.Channel<Location>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        val jobs = providers.map { provider -> launch { singleFix(manager, provider)?.let { fixes.send(it) } } }
        launch { jobs.forEach { it.join() }; fixes.close() }
        try {
            var best: Location? = null
            fun better(l: Location) = best == null || (l.hasAccuracy() && (!best!!.hasAccuracy() || l.accuracy < best!!.accuracy))
            kotlinx.coroutines.withTimeoutOrNull(18_000) {
                val first = fixes.receiveCatching().getOrNull() ?: return@withTimeoutOrNull
                best = first
                if (first.hasAccuracy() && first.accuracy <= 30f) return@withTimeoutOrNull
                kotlinx.coroutines.withTimeoutOrNull(6_000) {
                    for (l in fixes) if (better(l)) best = l
                }
            }
            best
        } finally {
            jobs.forEach { it.cancel() }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun singleFix(manager: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { continuation ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val cancelSignal = CancellationSignal()
                continuation.invokeOnCancellation { cancelSignal.cancel() }
                manager.getCurrentLocation(provider, cancelSignal, context.mainExecutor) { location ->
                    if (continuation.isActive) continuation.resume(location)
                }
            } else {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        manager.removeUpdates(this)
                        if (continuation.isActive) continuation.resume(location)
                    }
                    override fun onProviderDisabled(provider: String) {
                        manager.removeUpdates(this)
                        if (continuation.isActive) continuation.resume(null)
                    }
                }
                continuation.invokeOnCancellation { manager.removeUpdates(listener) }
                manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
            }
        }
}
