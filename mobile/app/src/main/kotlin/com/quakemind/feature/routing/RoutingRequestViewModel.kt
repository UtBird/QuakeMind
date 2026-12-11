package com.quakemind.feature.routing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.model.Cevre
import com.quakemind.core.model.GeoPoint
import com.quakemind.core.model.MapPoint
import com.quakemind.core.model.YurumeRotasi
import com.quakemind.core.network.api.MapService
import com.quakemind.core.network.real.BackendException
import com.quakemind.core.network.real.CevreService
import com.quakemind.core.network.real.userMessage
import com.quakemind.feature.location.DeviceLocationProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RouteTarget(val point: GeoPoint, val label: String)

data class RoutingRequestUiState(
    val origin: GeoPoint? = null,
    val originAccuracyM: Float? = null,
    /** Başlangıç cihaz konumu değil, elle girildi. */
    val originManual: Boolean = false,
    val locating: Boolean = false,
    val locationError: String? = null,
    val places: List<MapPoint> = emptyList(),
    val placesError: String? = null,
    val target: RouteTarget? = null,
    val route: YurumeRotasi? = null,
    val isLoading: Boolean = false,
    val error: String? = null,
    /** Kendi yol ağımız rota veremedi (404): dış servis rotası önerilir, kullanıcı açıkça ister. */
    val streetRouteOffered: Boolean = false,
    val cevre: Cevre? = null,
)

/**
 * Yürüme rotası (G-11). Başlangıç cihaz konumu (izin yoksa elle). Hedef yakın yerlerden ya da
 * haritaya dokunarak seçilir; seçilince rota kendiliğinden istenir. Asıl rota kendi yol ağımızdan
 * (hasar cezalı); 404'te dış servis rotası yalnız kullanıcı isterse istenir (konum dışarı gider).
 */
@HiltViewModel
class RoutingRequestViewModel @Inject constructor(
    private val cevreService: CevreService,
    private val mapService: MapService,
    private val location: DeviceLocationProvider,
    private val altlik: com.quakemind.feature.map.altlik.AltlikDeposu,
) : ViewModel() {
    private val _state = MutableStateFlow(RoutingRequestUiState())
    val state = _state.asStateFlow()
    private var routeJob: Job? = null

    fun locate() {
        if (_state.value.locating) return
        viewModelScope.launch {
            _state.update { it.copy(locating = true, locationError = null) }
            try {
                val fix = location.currentFix()
                setOriginInternal(fix.point, fix.accuracyMetres, manual = false)
            } catch (c: CancellationException) {
                throw c
            } catch (_: SecurityException) {
                _state.update { it.copy(locating = false, locationError = "Konum izni verilmedi. Başlangıcı elle girebilirsin.") }
            } catch (_: Exception) {
                _state.update { it.copy(locating = false, locationError = "Konum alınamadı. GPS'i açıp yeniden dene ya da başlangıcı elle gir.") }
            }
        }
    }

    fun locationDenied() {
        _state.update { it.copy(locating = false, locationError = "Konum izni verilmedi. Başlangıcı elle girebilirsin.") }
    }

    fun setManualOrigin(point: GeoPoint) = setOriginInternal(point, null, manual = true)

    private fun setOriginInternal(point: GeoPoint, accuracy: Float?, manual: Boolean) {
        _state.update { it.copy(origin = point, originAccuracyM = accuracy, originManual = manual, locating = false, locationError = null) }
        viewModelScope.launch {
            try {
                val places = mapService.nearby(point, 3.0)
                _state.update { it.copy(places = places.sortedBy { p -> p.distanceMeters }, placesError = null) }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                _state.update { it.copy(placesError = "Yakın yerler alınamadı; hedefi haritaya dokunarak seçebilirsin.") }
            }
        }
        viewModelScope.launch { runCatching { altlik.hazirla(point.latitude, point.longitude) } }
        viewModelScope.launch {
            runCatching { cevreService.cevre(point, 3.0) }.onSuccess { c -> _state.update { it.copy(cevre = c) } }
        }
        _state.value.target?.let { requestRoute() }
    }

    fun selectPlace(place: MapPoint) = selectTarget(RouteTarget(GeoPoint(place.latitude, place.longitude), place.title))

    fun selectOnMap(point: GeoPoint) = selectTarget(RouteTarget(point, "Haritada seçilen nokta"))

    private fun selectTarget(target: RouteTarget) {
        _state.update { it.copy(target = target, route = null, error = null, streetRouteOffered = false) }
        requestRoute()
    }

    fun requestRoute() {
        val origin = _state.value.origin ?: return
        val target = _state.value.target ?: return
        if (origin == target.point) {
            _state.update { it.copy(error = "Başlangıç ve hedef aynı.") }
            return
        }
        routeJob?.cancel()
        routeJob = viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null, route = null, streetRouteOffered = false) }
            try {
                val route = cevreService.yurumeRotasi(origin, target.point)
                _state.update { it.copy(isLoading = false, route = route) }
            } catch (c: CancellationException) {
                throw c
            } catch (e: BackendException) {
                if (e.statusCode == 404) {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            streetRouteOffered = true,
                            error = e.userMessage().ifBlank { "Bu bölge için yol ağımız yok." },
                        )
                    }
                } else {
                    _state.update { it.copy(isLoading = false, error = e.userMessage().ifBlank { "Rota alınamadı." }) }
                }
            } catch (_: Exception) {
                _state.update { it.copy(isLoading = false, error = "Sunucuya ulaşılamadı; rota alınamadı.") }
            }
        }
    }

    /** Dış servis (OSRM). Başlangıç ve hedef o servise gider; ekran bunu düğmede yazar. */
    fun requestStreetRoute() {
        val origin = _state.value.origin ?: return
        val target = _state.value.target ?: return
        routeJob?.cancel()
        routeJob = viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            try {
                val route = cevreService.sokakRotasi(origin, target.point)
                _state.update { it.copy(isLoading = false, route = route, streetRouteOffered = false) }
            } catch (c: CancellationException) {
                throw c
            } catch (e: BackendException) {
                _state.update {
                    it.copy(
                        isLoading = false,
                        // İnternetsiz kipte yeniden istemek sonucu değiştirmez; öneri kalkar.
                        streetRouteOffered = it.streetRouteOffered && !e.offlineFeature,
                        error = if (e.offlineFeature) "Sunucu internetsiz kipte; dış rota servisi kullanılamıyor. Hedefin yönü ve kuş uçuşu uzaklığı aşağıda yazıyor."
                        else e.userMessage().ifBlank { "Sokak rotası alınamadı." },
                    )
                }
            } catch (_: Exception) {
                _state.update { it.copy(isLoading = false, error = "Sunucuya ulaşılamadı; rota alınamadı.") }
            }
        }
    }
}
