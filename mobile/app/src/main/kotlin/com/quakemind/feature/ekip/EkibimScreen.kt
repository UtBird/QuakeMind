package com.quakemind.feature.ekip

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quakemind.core.designsystem.*
import com.quakemind.core.model.ZamanBicimi
import com.quakemind.core.model.gorevDurumAdi
import com.quakemind.core.model.sonrakiAdim
import com.quakemind.core.network.real.EkipGorevi
import com.quakemind.feature.location.rememberDeviceLocationRequest

@Composable
fun EkibimRoute(
    onBack: () -> Unit,
    onShowOnMap: (Double, Double) -> Unit,
    viewModel: EkibimViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val requestLocation = rememberDeviceLocationRequest { granted ->
        if (granted) viewModel.setSharing(true) else viewModel.locationDenied()
    }
    EkibimScreen(
        state = state,
        onBack = onBack,
        onRefresh = viewModel::refresh,
        onAdvance = viewModel::advance,
        onSharing = { if (it) requestLocation() else viewModel.setSharing(false) },
        onShowOnMap = onShowOnMap,
    )
}

/** Afetzedenin seçtiği durum (web `etiketler.ts` `DURUM_ETIKETI`). */
private val SOS_DURUMU = mapOf("kritik" to "Mahsur kaldım", "yuksek" to "Yaralı var", "orta" to "Yardım gerekli")

private val IHTIYAC_ADI = mapOf(
    "su" to "Su", "gida" to "Gıda", "barinma" to "Barınma", "isinma" to "Isınma",
    "ilac" to "İlaç, ilk yardım", "tuvalet" to "Tuvalet, hijyen",
)

@Composable
fun EkibimScreen(
    state: EkibimUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onAdvance: (durum: String, not: String?, olaySuruyor: Boolean) -> Unit,
    onSharing: (Boolean) -> Unit,
    onShowOnMap: (Double, Double) -> Unit,
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        ScreenHeader("Ekibim", subtitle = "Açık görevin ve sıradaki adım", onBack = onBack)
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Koordinasyonun sana verdiği görevi buradan yürütürsün: yola çıkınca, varınca ve iş bitince bildir.",
                    fontSize = 13.sp, color = Zinc600, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRefresh, enabled = !state.loading) { Text(if (state.loading) "Yükleniyor…" else "Yenile") }
            }
            state.error?.let { Text(it, fontSize = 13.sp, color = AfetCrimson) }
            val data = state.data
            if (data != null && data.ekip == null) {
                QuakeCard { Text("Hesabın bir ekibe bağlı değil. Koordinasyondan seni bir ekibe eklemesini iste.", fontSize = 14.sp, color = Zinc700) }
            }
            data?.ekip?.let { ekip ->
                QuakeCard {
                    Text(ekip.ad, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
                    Text(
                        listOfNotNull(ekip.kurum, ekip.kisiSayisi?.let { "$it kişi" }, if (ekip.durum == "hizmet-disi") "hizmet dışı" else null).joinToString(" · "),
                        fontSize = 12.sp, color = Zinc600,
                    )
                    if (ekip.uyeler.isNotEmpty()) Text("Hesaplar: " + ekip.uyeler.joinToString(", "), fontSize = 12.sp, color = Zinc600)
                }
            }
            val gorev = data?.gorev
            if (data?.ekip != null && gorev == null) {
                QuakeCard { Text("Açık görevin yok. Koordinasyon görev verince burada görünür.", fontSize = 14.sp, color = Zinc700) }
            }
            if (gorev != null) {
                GorevKarti(gorev, state.busy, onAdvance, onShowOnMap)
                QuakeCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Konumumu paylaş", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
                            Text(
                                "Ekran açıkken koordinasyon ve yardım bekleyen kişi ekibin nerede olduğunu görür. Görev bitince durur.",
                                fontSize = 12.sp, color = Zinc600,
                            )
                        }
                        Switch(checked = state.sharing, onCheckedChange = onSharing)
                    }
                    state.lastSentAt?.let {
                        Text(
                            "Son gönderim: ${ZamanBicimi.goster(it)}" + (state.lastAccuracyM?.let { a -> " · ±${a.toInt()} m" } ?: ""),
                            fontSize = 12.sp, color = Zinc600,
                        )
                    }
                    state.locationError?.let { Text(it, fontSize = 12.sp, color = AfetCrimson) }
                }
            }
            state.message?.let { Text(it, fontSize = 13.sp, color = Zinc700) }
            if (!data?.gecmis.isNullOrEmpty()) {
                Text("Son görevler", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
                data!!.gecmis.forEach { g ->
                    QuakeCard {
                        Text(g.hedef?.etiket ?: SOS_DURUMU[g.hedef?.oncelik]?.let { "SOS · $it" } ?: g.hedef?.mahalle ?: if (g.gorev.hedefTur == "sos") "SOS" else "İhbar", fontSize = 14.sp, color = Zinc950)
                        Text(
                            gorevDurumAdi(g.gorev.durum) + (g.gorev.bitti?.let { " · ${ZamanBicimi.goster(it)}" } ?: ""),
                            fontSize = 12.sp, color = Zinc600,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GorevKarti(
    g: EkipGorevi,
    busy: Boolean,
    onAdvance: (String, String?, Boolean) -> Unit,
    onShowOnMap: (Double, Double) -> Unit,
) {
    var not by rememberSaveable(g.gorev.id) { mutableStateOf("") }
    var olaySuruyor by rememberSaveable(g.gorev.id) { mutableStateOf(false) }
    var iptalAcik by rememberSaveable(g.gorev.id) { mutableStateOf(false) }
    val sonraki = sonrakiAdim(g.gorev.durum)
    QuakeCard {
        Text(if (g.gorev.hedefTur == "sos") "SOS çağrısı" else "İhbar", fontSize = 12.sp, color = Zinc500)
        Text(
            g.hedef?.etiket ?: g.olay?.etiket ?: SOS_DURUMU[g.hedef?.oncelik] ?: g.hedef?.mahalle ?: "Görev",
            fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Zinc950,
        )
        g.hedef?.mahalle?.let { Text(it, fontSize = 12.sp, color = Zinc600) }
        Text("Aşama: ${gorevDurumAdi(g.gorev.durum)} · ${g.gorev.kisiSayisi} kişi gönderildi", fontSize = 13.sp, color = Zinc700)
        g.gorev.yolSureDk?.let { dk ->
            Text("Yoldan ~${g.gorev.yolMesafeM?.let { "%.1f".format(it / 1000.0) + " km, " } ?: ""}$dk dk (hız varsayımı, trafik yok)", fontSize = 12.sp, color = Zinc600)
        } ?: g.gorev.kalanM?.let { Text("Kuş uçuşu ${"%.1f".format(it / 1000.0)} km", fontSize = 12.sp, color = Zinc600) }
        g.olay?.let { o ->
            o.metin?.takeIf { it.isNotBlank() }?.let { Text("Not: $it", fontSize = 13.sp, color = Zinc700) }
            val bilgi = listOfNotNull(
                o.kisiSayisi?.let { "$it kişi" },
                o.ihtiyaclar.takeIf { it.isNotEmpty() }?.joinToString(", ") { IHTIYAC_ADI[it] ?: it },
                when (o.konumKaynagi) {
                    "gps" -> "konum GPS" + (o.konumDogrulukM?.let { " ±$it m" } ?: "")
                    "manuel" -> "konum haritadan seçildi"
                    "mahalle" -> "konum mahalle merkezi (yaklaşık)"
                    "metin" -> "konum metinden çıkarıldı"
                    else -> null
                },
            )
            if (bilgi.isNotEmpty()) Text(bilgi.joinToString(" · "), fontSize = 12.sp, color = Zinc600)
        }
        val lat = g.hedef?.lat
        val lon = g.hedef?.lon
        // J-202: web gibi göreve giden rota (sunucu kapanmalardan kaçınarak hesaplar).
        if (g.kapanmadanGecer > 0) {
            Text(
                "Başka yol olmadığı için rota bilinen ${g.kapanmadanGecer} kapanmadan geçiyor.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold,
            )
        }
        var showRoute by rememberSaveable(g.gorev.id) { mutableStateOf(false) }
        Row {
            if (g.rota.size >= 2) {
                TextButton(onClick = { showRoute = !showRoute }) {
                    Text(if (showRoute) "Haritayı gizle" else "Rotayı haritada göster")
                }
            }
            if (lat != null && lon != null) {
                TextButton(onClick = { onShowOnMap(lat, lon) }) { Text("Olay yerini haritada gör") }
            }
        }
        if (showRoute && g.rota.size >= 2) {
            val hedef = if (lat != null && lon != null) com.quakemind.core.model.GeoPoint(lat, lon) else g.rota.last()
            val ekip = g.gorev.ekipKonumu?.let { com.quakemind.core.model.GeoPoint(it.lat, it.lon) }
            val camera = de.afarber.openmapview.compose.rememberCameraPositionState {
                position = de.afarber.openmapview.CameraPosition(de.afarber.openmapview.LatLng(39.0, 35.0), 6f)
            }
            // Rota tümüyle görünsün: kutunun ortası, yakınlaştırma rotanın en uzun kenarına göre.
            androidx.compose.runtime.LaunchedEffect(g.rota) {
                val enlem = g.rota.map { it.latitude }
                val boylam = g.rota.map { it.longitude }
                val kenar = maxOf(enlem.max() - enlem.min(), boylam.max() - boylam.min()).coerceAtLeast(0.002)
                val zoom = (kotlin.math.ln(360.0 / kenar) / kotlin.math.ln(2.0) - 0.5).toFloat().coerceIn(10f, 17f)
                camera.position = de.afarber.openmapview.CameraPosition(
                    de.afarber.openmapview.LatLng((enlem.max() + enlem.min()) / 2, (boylam.max() + boylam.min()) / 2), zoom,
                )
            }
            Box(Modifier.fillMaxWidth().height(260.dp)) {
                com.quakemind.feature.map.OsmMapPanel(
                    earthquakes = emptyList(),
                    mapPoints = emptyList(),
                    location = ekip,
                    cameraPositionState = camera,
                    modifier = Modifier.fillMaxSize(),
                    rota = g.rota,
                    focus = hedef,
                )
            }
            Text("Mavi çizgi rota, nokta ekibin son konumu, işaret olay yeri.", fontSize = 11.sp, color = Zinc600)
        }
        if (sonraki != null) {
            if (sonraki.first == "tamamlandi") {
                OutlinedTextField(
                    value = not, onValueChange = { if (it.length <= 300) not = it },
                    label = { Text("Not (isteğe bağlı)") }, modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = olaySuruyor, onCheckedChange = { olaySuruyor = it })
                    Text("Olay sürüyor (başka ekip ya da ekipman lazım; kayıt kapanmaz, sıraya döner)", fontSize = 12.sp, color = Zinc700)
                }
            }
            Button(
                onClick = { onAdvance(sonraki.first, not.ifBlank { null }, olaySuruyor) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (busy) "Kaydediliyor…" else sonraki.second) }
        }
        if (!iptalAcik) {
            OutlinedButton(onClick = { iptalAcik = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Gidemiyoruz (iptal)") }
        } else {
            Text("İptalin nedenini yaz; olay yeniden sıraya girer.", fontSize = 12.sp, color = Zinc700)
            OutlinedTextField(
                value = not, onValueChange = { if (it.length <= 300) not = it },
                label = { Text("Neden") }, modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { iptalAcik = false }) { Text("Vazgeç") }
                Button(onClick = { onAdvance("iptal", not, false) }, enabled = !busy && not.isNotBlank()) { Text("Görevi iptal et") }
            }
        }
    }
}
