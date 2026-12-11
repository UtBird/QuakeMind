package com.quakemind.feature.p2p

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Yakındaki telefonlarla taşıma anahtarı ve durumu (A-P9, A-P10, A-P11). Anahtar açılınca izin
 * istenir; reddedilirse uygulama P2P'siz çalışır.
 */
@Composable
fun YakinPaneli(modifier: Modifier = Modifier, model: YakinViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val acik by model.acik.collectAsStateWithLifecycle()
    val durum by model.durum.collectAsStateWithLifecycle()
    val karsilasma by model.karsilasma.collectAsStateWithLifecycle()
    val tasinan by model.tasinan.collectAsStateWithLifecycle()
    val izin = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { sonuc ->
        model.ayarla(sonuc.values.all { it })
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Yakındaki telefonlarla SOS taşı", style = MaterialTheme.typography.titleSmall)
                Text(
                    "İnternet yokken SOS'lar Bluetooth ve Wi-Fi ile telefondan telefona geçer; internete ilk " +
                        "ulaşan telefon merkeze iletir. İçerik şifreli, taşıyan telefon okuyamaz.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = acik, onCheckedChange = { yeni ->
                if (yeni && !yakinIzinVar(context)) izin.launch(yakinIzinleri()) else model.ayarla(yeni)
            })
        }
        if (acik) {
            val satir = when (val d = durum) {
                YakinDurum.Kapali -> "Uygulama açıkken çalışır."
                YakinDurum.IzinYok -> "Yakındaki cihaz izni verilmedi; P2P kapalı."
                YakinDurum.HizmetYok -> "Bu telefonda Google Play Hizmetleri yok; P2P çalışmaz."
                is YakinDurum.Hata -> "Çalışmadı: ${d.neden}"
                is YakinDurum.Aciyor -> "Açık · bu oturumda $karsilasma telefonla karşılaşıldı" +
                    (if (d.baglanti > 0) " · şu an ${d.baglanti} bağlantı" else "")
            }
            Text(satir, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (tasinan > 0) {
                Text(
                    "Başkalarına ait $tasinan SOS/ihbar taşıyorsun; internete bağlanınca merkeze iletilecek.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
