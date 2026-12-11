package com.quakemind.feature.takip

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quakemind.core.designsystem.*
import com.quakemind.core.model.Bildirim
import com.quakemind.core.model.DurumTonu
import com.quakemind.core.model.ZamanBicimi
import com.quakemind.core.model.afetzedeDurumu
import com.quakemind.core.model.enIleriGorev

@Composable
fun TakipRoute(
    onBack: () -> Unit,
    onShowOnMap: (lat: Double, lon: Double) -> Unit,
    viewModel: TakipViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    TakipScreen(state, onBack, viewModel::refresh, onShowOnMap)
}

private val TUR_ADI = mapOf("sos" to "SOS", "metin" to "Yazılı ihbar", "fotograf" to "Fotoğraf ihbarı", "ihtiyac" to "İhtiyaç talebi")

@Composable
fun TakipScreen(
    state: TakipUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onShowOnMap: (Double, Double) -> Unit,
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        ScreenHeader("Bildirimlerim", subtitle = "Gönderdiğin SOS ve ihbarların durumu", onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "purpose") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Son 7 gün. Ekip görevlendirilince adı, aşaması ve yoldayken nerede olduğu burada görünür.",
                        fontSize = 13.sp, color = Zinc600, modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRefresh, enabled = !state.loading) { Text(if (state.loading) "Yükleniyor…" else "Yenile") }
                }
                state.loadedAt?.let { Text("Son güncelleme: ${ZamanBicimi.goster(it)}", fontSize = 12.sp, color = Zinc500) }
                state.error?.let { Text(it, fontSize = 13.sp, color = AfetCrimson) }
            }
            if (!state.loading && state.error == null && state.items.isEmpty()) {
                item(key = "empty") { Text("Son 7 günde gönderdiğin SOS ya da ihbar yok.", fontSize = 14.sp, color = Zinc600) }
            }
            items(state.items, key = { it.tur + it.id }) { b -> BildirimKarti(b, onShowOnMap) }
        }
    }
}

@Composable
private fun BildirimKarti(b: Bildirim, onShowOnMap: (Double, Double) -> Unit) {
    val ozet = afetzedeDurumu(b)
    val ileri = enIleriGorev(b.gorevler)
    QuakeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(TUR_ADI[b.tur] ?: "Bildirim", fontSize = 12.sp, color = Zinc500, modifier = Modifier.weight(1f))
            Text(ZamanBicimi.goster(b.zaman), fontSize = 12.sp, color = Zinc500)
        }
        Text(b.baslik, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
        b.mahalle?.let { Text(it, fontSize = 12.sp, color = Zinc600) }
        Text(
            ozet.baslik,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = when (ozet.ton) {
                DurumTonu.IYI -> AfetGreen
                DurumTonu.BEKLIYOR -> AfetAmber
                DurumTonu.NOTR -> Zinc700
            },
        )
        Text(ozet.aciklama, fontSize = 13.sp, color = Zinc700)
        if (b.guncellemeSayisi > 0) {
            Text(
                "Açık çağrın varken ${b.guncellemeSayisi} kez yeniden bastın; yeni kayıt açılmadı, bu çağrı güncellendi.",
                fontSize = 12.sp, color = Zinc600,
            )
        }
        val konum = ileri?.ekipKonumu
        if (konum != null) {
            val uzak = ileri.kalanM?.let { if (it >= 1000) " · ${"%.1f".format(it / 1000.0)} km uzakta" else " · $it m uzakta" }.orEmpty()
            Text("Ekip konumu: ${konum.yerAdi ?: "bildirildi"}$uzak" + (konum.zaman?.let { " (${ZamanBicimi.goster(it)})" } ?: ""), fontSize = 12.sp, color = Zinc700)
            TextButton(onClick = { onShowOnMap(konum.lat, konum.lon) }) { Text("Ekibi haritada gör") }
        }
    }
}
