package com.quakemind.feature.routing

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quakemind.core.designsystem.*
import com.quakemind.core.model.GeoPoint
import com.quakemind.core.model.MapPoint
import com.quakemind.core.model.manevraAdi
import com.quakemind.feature.map.OsmMapPanel
import de.afarber.openmapview.CameraPosition
import de.afarber.openmapview.LatLng
import de.afarber.openmapview.compose.rememberCameraPositionState
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun RoutingScreen(
    state: RoutingRequestUiState,
    onBack: () -> Unit,
    onLocate: () -> Unit = {},
    onManualOrigin: (GeoPoint) -> Unit = {},
    onSelectPlace: (MapPoint) -> Unit = {},
    onSelectOnMap: (GeoPoint) -> Unit = {},
    onRetry: () -> Unit = {},
    onStreetRoute: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val camera = rememberCameraPositionState { position = CameraPosition(LatLng(39.0, 35.0), 6f) }
    LaunchedEffect(state.origin) {
        state.origin?.let { camera.position = CameraPosition(LatLng(it.latitude, it.longitude), 15f) }
    }

    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        ScreenHeader(title = "Tahliye rotası", onBack = onBack, subtitle = "Bulunduğun yerden toplanma alanına ya da sağlık noktasına yürüme yolu")
        Box(Modifier.fillMaxWidth().height(260.dp)) {
            OsmMapPanel(
                earthquakes = emptyList(),
                mapPoints = state.places,
                location = state.origin,
                cameraPositionState = camera,
                modifier = Modifier.fillMaxSize().testTag("route_map"),
                cevre = state.cevre,
                rota = state.route?.koordinatlar.orEmpty(),
                focus = state.target?.point,
                onPointSelected = onSelectPlace,
                onMapTappedAt = { if (state.origin != null) onSelectOnMap(it) },
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "origin") { OriginCard(state, onLocate, onManualOrigin) }
            if (state.origin != null) {
                item(key = "target_hint") {
                    Text(
                        "Nereye? Aşağıdan bir yer seç ya da haritaya dokun. Kırmızı çizgiler bilinen kapalı yollar, turuncu kareler hasar bildirimi olan bölgeler.",
                        fontSize = 13.sp, color = Zinc600,
                    )
                }
            }
            state.target?.let { t -> item(key = "route") { RouteCard(state, t, onRetry, onStreetRoute) } }
            if (state.route != null && state.route.adimlar.isNotEmpty()) {
                item(key = "steps_title") { Text("Adım adım", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Zinc950) }
                items(state.route.adimlar.withIndex().toList(), key = { "step_${it.index}" }) { (i, a) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("${i + 1}.", fontSize = 13.sp, color = Zinc500)
                        Column(Modifier.weight(1f)) {
                            Text(
                                manevraAdi(a.manevra) + (a.yon?.let { " ($it yönüne)" } ?: "") + (a.ad.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                                fontSize = 13.sp, color = Zinc950,
                            )
                            Text(metre(a.uzunlukM), fontSize = 12.sp, color = Zinc600)
                        }
                    }
                }
            }
            state.placesError?.let { item(key = "places_error") { Text(it, fontSize = 12.sp, color = Zinc600) } }
            if (state.places.isNotEmpty()) {
                item(key = "places_title") { Text("Yakındaki yerler", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Zinc950) }
                items(state.places.take(12), key = { "place_${it.id}_${it.type}" }) { p ->
                    Column(
                        Modifier.fillMaxWidth().clickable { onSelectPlace(p) }.padding(vertical = 6.dp),
                    ) {
                        Text(p.title, fontSize = 14.sp, color = if (state.target?.label == p.title) AfetAccent else Zinc950, fontWeight = FontWeight.Medium)
                        Text("${p.statusText} · kuş uçuşu ${metre(p.distanceMeters)}", fontSize = 12.sp, color = Zinc600)
                    }
                    HorizontalDivider(color = Zinc200)
                }
            }
        }
    }
}

@Composable
private fun OriginCard(state: RoutingRequestUiState, onLocate: () -> Unit, onManualOrigin: (GeoPoint) -> Unit) {
    var manual by rememberSaveable { mutableStateOf(false) }
    var lat by rememberSaveable { mutableStateOf("") }
    var lon by rememberSaveable { mutableStateOf("") }
    QuakeCard {
        Text("Başlangıç", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
        val o = state.origin
        Text(
            when {
                state.locating -> "Konum alınıyor…"
                o == null -> "Konumun henüz alınmadı."
                state.originManual -> "Elle girilen nokta: ${koordinat(o)}"
                else -> "Konumun: ${koordinat(o)}" + (state.originAccuracyM?.let { " · ±${it.roundToInt()} m" } ?: "")
            },
            fontSize = 13.sp, color = Zinc700,
        )
        state.locationError?.let { Text(it, fontSize = 12.sp, color = AfetCrimson) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onLocate, enabled = !state.locating) { Text(if (o == null) "Konumumu kullan" else "Konumu yenile") }
            TextButton(onClick = { manual = !manual }) { Text(if (manual) "Kapat" else "Elle gir") }
        }
        if (manual) {
            OutlinedTextField(lat, { lat = it }, label = { Text("Enlem (ör. 37.38)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(lon, { lon = it }, label = { Text("Boylam (ör. 37.07)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            val p = parse(lat, lon)
            OutlinedButton(onClick = { p?.let(onManualOrigin); manual = false }, enabled = p != null) { Text("Başlangıç yap") }
        }
    }
}

@Composable
private fun RouteCard(state: RoutingRequestUiState, target: RouteTarget, onRetry: () -> Unit, onStreetRoute: () -> Unit) {
    QuakeCard {
        Text("Hedef: ${target.label}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
        state.origin?.let { o ->
            Text("Kuş uçuşu ${metre(mesafe(o, target.point))}, ${yon(o, target.point)} yönünde", fontSize = 12.sp, color = Zinc600)
        }
        if (state.isLoading) Text("Rota hesaplanıyor…", fontSize = 13.sp, color = Zinc700)
        state.error?.let { Text(it, fontSize = 13.sp, color = AfetCrimson) }
        if (state.streetRouteOffered) {
            Text(
                "İstersen dış servisten (OpenStreetMap yol tarifi) sokak rotası alınabilir. Başlangıç ve hedef o servise gider; " +
                    "sunucu bilinen kapalı yollara karşı denetler ama hasarı ve bilinmeyen yıkık yolu bilmez.",
                fontSize = 12.sp, color = Zinc700,
            )
            OutlinedButton(onClick = onStreetRoute, enabled = !state.isLoading) { Text("Sokak rotası iste") }
        } else if (state.error != null && !state.isLoading) {
            TextButton(onClick = onRetry) { Text("Yeniden dene") }
        }
        state.route?.let { r ->
            Text("${metre(r.uzunlukM)} · yürüyerek ~${r.yuruyusDk} dk", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
            if (r.rotadaKapanma > 0) {
                Text("Rota bilinen ${r.rotadaKapanma} kapalı yoldan geçiyor.", fontSize = 13.sp, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
            }
            if (r.uyari.isNotBlank()) Text(r.uyari, fontSize = 12.sp, color = Zinc700)
            Text("Kaynak: ${r.kaynak}" + if (r.yedek) " (yedek rota)" else "", fontSize = 11.sp, color = Zinc500)
            Text(
                "Rota geçişin güvenli olduğunu garanti etmez; yerel yetkililerin uyarılarına uy.",
                fontSize = 11.sp, color = Zinc600,
            )
        }
    }
}

private fun parse(latInput: String, lonInput: String): GeoPoint? {
    val lat = latInput.trim().replace(',', '.').toDoubleOrNull() ?: return null
    val lon = lonInput.trim().replace(',', '.').toDoubleOrNull() ?: return null
    if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
    return GeoPoint(lat, lon)
}

private fun koordinat(p: GeoPoint) = String.format(Locale.ROOT, "%.5f, %.5f", p.latitude, p.longitude)

internal fun metre(m: Int): String = if (m >= 1000) String.format(Locale.forLanguageTag("tr-TR"), "%.1f km", m / 1000.0) else "$m m"

internal fun mesafe(a: GeoPoint, b: GeoPoint): Int {
    val r = 6_371_000.0
    val dLat = Math.toRadians(b.latitude - a.latitude)
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val h = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(a.latitude)) * cos(Math.toRadians(b.latitude)) * sin(dLon / 2) * sin(dLon / 2)
    return (2 * r * kotlin.math.asin(kotlin.math.sqrt(h.coerceIn(0.0, 1.0)))).roundToInt()
}

/** Sekiz ana yön. */
internal fun yon(a: GeoPoint, b: GeoPoint): String {
    val f1 = Math.toRadians(a.latitude)
    val f2 = Math.toRadians(b.latitude)
    val dl = Math.toRadians(b.longitude - a.longitude)
    val aci = (Math.toDegrees(atan2(sin(dl) * cos(f2), cos(f1) * sin(f2) - sin(f1) * cos(f2) * cos(dl))) + 360) % 360
    return listOf("kuzey", "kuzeydoğu", "doğu", "güneydoğu", "güney", "güneybatı", "batı", "kuzeybatı")[((aci + 22.5) / 45).toInt() % 8]
}
