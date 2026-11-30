package com.quakemind.feature.sunucu

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quakemind.core.designsystem.QuakeCard
import com.quakemind.core.designsystem.ScreenHeader
import com.quakemind.core.designsystem.Zinc500
import com.quakemind.core.network.yerel.YerelSunucu

@Composable
fun YerelSunucuRoute(
    onBack: () -> Unit,
    onGiris: () -> Unit,
    viewModel: YerelSunucuViewModel = hiltViewModel(),
) {
    val sunucu by viewModel.sunucu.collectAsStateWithLifecycle()
    val durum by viewModel.durum.collectAsStateWithLifecycle()
    YerelSunucuScreen(
        sunucu = sunucu,
        durum = durum,
        onQr = viewModel::qrOkundu,
        onCanliyaDon = viewModel::canliyaDon,
        onBack = onBack,
        onGiris = onGiris,
    )
}

/**
 * İnternet yokken laptopun açtığı erişim noktasındaki sunucuya bağlanma (J-196).
 * Konsolda Profil › Telefon bağlantısı ekranındaki QR okutulur.
 */
@Composable
fun YerelSunucuScreen(
    sunucu: YerelSunucu?,
    durum: BaglantiDurumu,
    onQr: (String) -> Unit,
    onCanliyaDon: () -> Unit,
    onBack: () -> Unit,
    onGiris: () -> Unit,
) {
    val context = LocalContext.current
    var kameraAcik by rememberSaveable { mutableStateOf(false) }
    var kameraIzniYok by remember { mutableStateOf(false) }
    var elleMetin by rememberSaveable { mutableStateOf("") }
    val izinIste = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { verildi ->
        kameraAcik = verildi
        kameraIzniYok = !verildi
    }
    val kameraAc = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            kameraAcik = true
        } else {
            izinIste.launch(Manifest.permission.CAMERA)
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        ScreenHeader("Yerel sunucu", subtitle = "İnternet yokken laptopa bağlan", onBack = onBack)
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                "İnternet kesikken uygulama, laptopun açtığı erişim noktasındaki QuakeMind sunucusuyla çalışır. " +
                    "Telefonu o Wi-Fi ağına bağla, konsolda Profil › Telefon bağlantısı ekranındaki QR'ı okut.",
                style = MaterialTheme.typography.bodyMedium,
                color = Zinc500,
            )

            QuakeCard {
                Text("Şu an bağlı olunan", style = MaterialTheme.typography.labelLarge, color = Zinc500)
                Text(
                    sunucu?.let { "Yerel sunucu: ${it.adres}" } ?: "Canlı sunucu (internet)",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (sunucu != null) {
                    TextButton(onClick = onCanliyaDon, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Canlı sunucuya dön")
                    }
                }
            }

            when (durum) {
                BaglantiDurumu.Bos -> Unit
                BaglantiDurumu.Deneniyor -> Column(
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator()
                    Text("Sunucu deneniyor…", style = MaterialTheme.typography.bodyMedium)
                }
                is BaglantiDurumu.Baglandi -> QuakeCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text("Bağlandı: ${durum.adres}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Bu sunucuda ayrıca giriş yapman ya da misafir oturumu açman gerekiyor; canlı sunucudaki oturumun buraya taşınmaz.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Zinc500,
                    )
                    Button(onClick = onGiris, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Giriş ekranına git")
                    }
                }
                is BaglantiDurumu.Hata -> Text(
                    durum.mesaj,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }

            if (kameraAcik && durum !is BaglantiDurumu.Baglandi) {
                QrKamera(onKod = onQr, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
                OutlinedButton(onClick = { kameraAcik = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Kamerayı kapat")
                }
            } else {
                Button(
                    onClick = kameraAc,
                    enabled = durum != BaglantiDurumu.Deneniyor,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("QR okut")
                }
            }
            if (kameraIzniYok) {
                Text(
                    "Kamera izni verilmedi. QR metnini aşağıya yapıştırabilirsin.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Zinc500,
                )
            }

            Text("Kamera yoksa", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = elleMetin,
                onValueChange = { elleMetin = it },
                label = { Text("QR metni") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
                onClick = { onQr(elleMetin) },
                enabled = elleMetin.isNotBlank() && durum != BaglantiDurumu.Deneniyor,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text("Bu metinle bağlan")
            }
        }
    }
}
