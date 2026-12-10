package com.quakemind.feature.ilpaketi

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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quakemind.core.data.ilpaketi.IlPaketi
import com.quakemind.core.designsystem.*
import com.quakemind.core.model.ZamanBicimi

@Composable
fun IlPaketiRoute(onBack: () -> Unit, viewModel: IlPaketiViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    IlPaketiScreen(
        state = state,
        onBack = onBack,
        onQuery = viewModel::changeQuery,
        onDownload = viewModel::download,
        onRemove = viewModel::remove,
        onRetryList = viewModel::loadProvinces,
    )
}

@Composable
fun IlPaketiScreen(
    state: IlPaketiUiState,
    onBack: () -> Unit,
    onQuery: (String) -> Unit,
    onDownload: (String) -> Unit,
    onRemove: (String) -> Unit,
    onRetryList: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        ScreenHeader("Çevrimdışı il paketi", subtitle = "İnternet yokken toplanma alanları", onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "purpose") {
                Text(
                    "Bağlantı varken ilini indir; internet yokken haritada toplanma alanları ve yakın hastane, " +
                        "eczane, itfaiye, polis buradan gösterilir. Paket bir kayıttır: yerin şu an açık ya da güvenli " +
                        "olduğunu söylemez.",
                    fontSize = 14.sp, color = Zinc600,
                )
            }
            state.message?.let { m -> item(key = "msg") { Text(m, fontSize = 13.sp, color = AfetGreen) } }
            state.error?.let { e ->
                item(key = "err") {
                    Column {
                        Text(e, fontSize = 13.sp, color = AfetCrimson)
                        TextButton(onClick = onRetryList) { Text("Yeniden dene") }
                    }
                }
            }
            if (state.downloaded.isNotEmpty()) {
                item(key = "have_title") { Text("Telefondaki paketler", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Zinc950) }
                items(state.downloaded, key = { "p-" + it.kod }) { pkg ->
                    DownloadedRow(pkg, busy = state.busyCode == pkg.kod, onUpdate = { onDownload(pkg.kod) }, onRemove = { onRemove(pkg.kod) })
                }
            }
            item(key = "add_title") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("İl ekle", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
                    OutlinedTextField(
                        value = state.query,
                        onValueChange = onQuery,
                        label = { Text("İl ara") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (state.loadingList) Text("İl listesi yükleniyor...", fontSize = 13.sp, color = Zinc600)
                }
            }
            items(state.results.take(30), key = { "i-" + it.kod }) { province ->
                QuakeCard(onClick = { onDownload(province.kod) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(province.ad, fontSize = 15.sp, color = Zinc950)
                            Text("${province.toplanmaSayisi} toplanma alanı", fontSize = 12.sp, color = Zinc600)
                        }
                        Text(if (state.busyCode == province.kod) "İniyor..." else "İndir", color = AfetAccent, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadedRow(pkg: IlPaketi, busy: Boolean, onUpdate: () -> Unit, onRemove: () -> Unit) {
    val when_ = remember(pkg.indirildi) { ZamanBicimi.goster(pkg.indirildi) }
    QuakeCard {
        Text(pkg.il, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
        Text("${pkg.toplanma.size} toplanma alanı · ${pkg.hizmetler.size} hizmet noktası · $when_ indirildi", fontSize = 12.sp, color = Zinc600)
        if (pkg.hizmetKapsami.bolgeler.isEmpty()) {
            Text("Bu ilde hizmet noktası verisi üretilmedi; liste boşsa orada hastane yok demek değildir.", fontSize = 12.sp, color = Zinc600)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onUpdate, enabled = !busy) { Text(if (busy) "Denetleniyor..." else "Güncelle") }
            TextButton(onClick = onRemove, enabled = !busy) { Text("Sil") }
        }
    }
}
